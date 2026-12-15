import asyncio
import hashlib
import hmac
import os
import re
import secrets
import shutil
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Dict, List, Tuple

import modal

# --- Modal App, Shared Volume & Distributed Job State ---
app = modal.App("urainada-gpu-api")

jobs_vol = modal.Volume.from_name("urainada-jobs-vol", create_if_missing=True)
jobs_dict = modal.Dict.from_name("urainada-jobs-dict", create_if_missing=True)
ratelimit_dict = modal.Dict.from_name("urainada-ratelimit-dict", create_if_missing=True)
auth_secret = modal.Secret.from_name("urainada-cloud-auth")

DATA_DIR = Path("/data/jobs")
MAX_UPLOAD_MB = 50
MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024 * 1024
MAX_DURATION_SECONDS = 720  # 12 menit
JOB_TTL_SECONDS = 1800  # 30 menit
RATE_LIMIT_PER_HOUR = 3
RATE_LIMIT_PER_DAY = 8
TICKET_MAX_SKEW_SECONDS = 900

ALLOWED_EXTENSIONS = {".mp3", ".wav", ".flac", ".ogg", ".m4a"}
ALLOWED_OUTPUT_FILES = {
    "vocals.mp3",
    "no_vocals.mp3",
    "drums.mp3",
    "bass.mp3",
    "guitar.mp3",
    "piano.mp3",
    "other.mp3",
    "other_4s.mp3",
}
JOB_ID_PATTERN = re.compile(r"^[a-f0-9]{24}$")

ALLOWED_ORIGINS = [
    o.strip()
    for o in os.getenv(
        "ALLOWED_ORIGINS",
        "https://urainada.bened.web.id,http://localhost:3000,http://127.0.0.1:3000",
    ).split(",")
    if o.strip()
]

# Lightweight CPU image for FastAPI gateway (uploads, polling, streaming downloads at ~$0 cost)
web_image = (
    modal.Image.debian_slim(python_version="3.11")
    .apt_install("ffmpeg")
    .pip_install("fastapi[standard]>=0.115.0", "python-multipart>=0.0.9")
)

# Dedicated NVIDIA T4 GPU image with Demucs v4 (htdemucs + htdemucs_6s) pre-cached in image
gpu_image = (
    modal.Image.debian_slim(python_version="3.11")
    .apt_install("ffmpeg", "libsndfile1")
    .pip_install(
        "numpy<2",
        "torch==2.5.1",
        "torchaudio==2.5.1",
        "demucs==4.0.1",
        "soundfile>=0.12.1",
    )
    .env({"TORCH_HOME": "/opt/models/torch"})
    .run_commands(
        "python -c \"from demucs.pretrained import get_model; get_model('htdemucs'); get_model('htdemucs_6s')\""
    )
)


def is_valid_audio_magic(header: bytes, ext: str) -> bool:
    if len(header) < 12:
        return False
    if ext == ".wav":
        return header[:4] == b"RIFF" and header[8:12] == b"WAVE"
    if ext == ".flac":
        return header[:4] == b"fLaC"
    if ext == ".ogg":
        return header[:4] == b"OggS"
    if ext == ".m4a":
        return header[4:8] == b"ftyp"
    if ext == ".mp3":
        if b"ID3" in header[:1024]:
            return True
        limit = min(len(header) - 1, 2048)
        for i in range(limit):
            if header[i] == 0xFF and (header[i + 1] & 0xE0) == 0xE0:
                return True
        return False
    return False


def probe_audio_duration(file_path: Path) -> Tuple[bool, float]:
    cmd = [
        "ffprobe",
        "-v",
        "error",
        "-select_streams",
        "a:0",
        "-show_entries",
        "format=duration",
        "-of",
        "default=noprint_wrappers=1:nokey=1",
        str(file_path),
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=15, check=True)
        raw = proc.stdout.strip()
        if not raw:
            return False, 0.0
        dur = float(raw)
        if dur <= 0 or dur != dur:
            return False, 0.0
        return True, dur
    except Exception:
        return False, 0.0


def cleanup_old_job_dirs() -> None:
    if not DATA_DIR.exists():
        return
    now = time.time()
    for entry in DATA_DIR.iterdir():
        if not entry.is_dir():
            continue
        try:
            age = now - entry.stat().st_mtime
            if age > JOB_TTL_SECONDS:
                shutil.rmtree(entry, ignore_errors=True)
        except OSError:
            pass


USE_GPU = os.getenv("MODAL_USE_GPU", "0") == "1"
WORKER_GPU = "T4" if USE_GPU else None
WORKER_CPU = 2.0 if USE_GPU else 8.0
WORKER_MEMORY = 6144 if USE_GPU else 4096


@app.function(
    image=gpu_image,
    gpu=WORKER_GPU,
    cpu=WORKER_CPU,
    memory=WORKER_MEMORY,
    max_containers=2,
    timeout=300,
    scaledown_window=5,
    volumes={"/data": jobs_vol},
)
def separate_on_gpu(job_id: str, input_rel_path: str, mode: str) -> None:
    """Runs Demucs v4 htdemucs_6s ONCE and produces compact 128kbps MP3 stems for fast 2/4/6 Track switching."""
    import numpy as np
    import soundfile as sf
    import torch

    jobs_vol.reload()
    job_dir = DATA_DIR / job_id
    input_path = Path(input_rel_path)
    tmp_dir = Path(f"/tmp/urainada_{job_id}")
    tmp_dir.mkdir(parents=True, exist_ok=True)
    has_cuda = torch.cuda.is_available()
    device = "cuda" if has_cuda else "cpu"
    engine_label = "Modal GPU T4" if has_cuda else "Modal Cloud 8-Core CPU"
    model_name = "htdemucs_6s"

    try:
        jobs_dict[job_id] = {
            "status": "processing",
            "mode": mode,
            "engine": f"Demucs v4 ({engine_label})",
            "created_at": time.time(),
        }

        if not input_path.exists():
            raise FileNotFoundError("File input tidak ditemukan di volume.")

        # Single-pass 6-stem separation yields 6 Track, 4 Track, and 2 Track at 1x compute cost
        cmd = [
            "python",
            "-m",
            "demucs",
            "-d",
            device,
            "-n",
            model_name,
            "-o",
            str(tmp_dir),
            str(input_path),
        ]

        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=240)
        if proc.returncode != 0:
            err_tail = (proc.stderr or proc.stdout or "Demucs gagal dijalankan.")[-500:]
            raise RuntimeError(err_tail)

        stem_folder = tmp_dir / model_name / input_path.stem
        if not stem_folder.exists():
            raise RuntimeError("Folder hasil pemisahan tidak ditemukan.")

        base_stems = ["vocals", "drums", "bass", "guitar", "piano", "other"]
        missing = [s for s in base_stems if not (stem_folder / f"{s}.wav").exists()]
        if missing:
            raise RuntimeError(f"Stem tidak lengkap: {', '.join(missing)}")

        # Build exact unity-gain mixes for 2-track (no_vocals) and 4-track (other_4s) with zero extra AI cost
        def sum_wavs(names: List[str], out_path: Path) -> None:
            arrays = []
            sample_rate = 44100
            for n in names:
                data, sr = sf.read(str(stem_folder / f"{n}.wav"), dtype="float32", always_2d=True)
                sample_rate = sr
                arrays.append(data)
            min_len = min(a.shape[0] for a in arrays)
            mixed = np.zeros_like(arrays[0][:min_len])
            for a in arrays:
                mixed += a[:min_len]
            np.clip(mixed, -1.0, 1.0, out=mixed)
            sf.write(str(out_path), mixed, sample_rate, subtype="PCM_16")

        sum_wavs(["guitar", "piano", "other"], stem_folder / "other_4s.wav")
        sum_wavs(["drums", "bass", "guitar", "piano", "other"], stem_folder / "no_vocals.wav")

        all_wav_names = ["vocals", "no_vocals", "drums", "bass", "guitar", "piano", "other", "other_4s"]

        def encode_mp3(stem_name: str) -> None:
            wav_file = stem_folder / f"{stem_name}.wav"
            mp3_out = job_dir / f"{stem_name}.mp3"
            conv = subprocess.run(
                [
                    "ffmpeg",
                    "-y",
                    "-v",
                    "error",
                    "-i",
                    str(wav_file),
                    "-codec:a",
                    "libmp3lame",
                    "-b:a",
                    "128k",
                    str(mp3_out),
                ],
                capture_output=True,
                text=True,
                timeout=60,
            )
            if conv.returncode != 0 or not mp3_out.exists():
                raise RuntimeError(f"Gagal mengonversi stem {stem_name} ke MP3.")

        with ThreadPoolExecutor(max_workers=4) as pool:
            list(pool.map(encode_mp3, all_wav_names))

        mode_stems: Dict[str, Dict[str, str]] = {
            "2stems": {
                "vocals": f"/api/download/{job_id}/vocals.mp3",
                "instrumental": f"/api/download/{job_id}/no_vocals.mp3",
            },
            "4stems": {
                "vocals": f"/api/download/{job_id}/vocals.mp3",
                "drums": f"/api/download/{job_id}/drums.mp3",
                "bass": f"/api/download/{job_id}/bass.mp3",
                "other": f"/api/download/{job_id}/other_4s.mp3",
            },
            "6stems": {
                "vocals": f"/api/download/{job_id}/vocals.mp3",
                "drums": f"/api/download/{job_id}/drums.mp3",
                "bass": f"/api/download/{job_id}/bass.mp3",
                "guitar": f"/api/download/{job_id}/guitar.mp3",
                "piano": f"/api/download/{job_id}/piano.mp3",
                "other": f"/api/download/{job_id}/other.mp3",
            },
        }
        selected_mode = mode if mode in mode_stems else "2stems"
        stems_urls = mode_stems[selected_mode]

        # Remove uploaded original input right away to keep Volume tiny
        input_path.unlink(missing_ok=True)
        cleanup_old_job_dirs()
        jobs_vol.commit()

        jobs_dict[job_id] = {
            "status": "done",
            "mode": selected_mode,
            "engine": f"{engine_label} · {model_name} (2/4/6 Track)",
            "stems": stems_urls,
            "mode_stems": mode_stems,
            "vocals_url": mode_stems["2stems"]["vocals"],
            "instrumental_url": mode_stems["2stems"]["instrumental"],
            "created_at": time.time(),
        }
    except Exception as exc:
        input_path.unlink(missing_ok=True)
        jobs_vol.commit()
        jobs_dict[job_id] = {
            "status": "error",
            "mode": mode,
            "detail": f"Gagal memproses audio di server GPU: {str(exc)[:220]}",
            "created_at": time.time(),
        }
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


@app.function(
    image=web_image,
    cpu=0.25,
    memory=384,
    scaledown_window=10,
    secrets=[auth_secret],
    volumes={"/data": jobs_vol},
)
@modal.asgi_app()
def web():
    from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile
    from fastapi.middleware.cors import CORSMiddleware
    from fastapi.responses import Response

    vol_lock = asyncio.Lock()
    rl_lock = asyncio.Lock()
    ticket_secret = os.getenv("CLOUD_TICKET_SECRET", "").strip()

    def verify_ticket(request: Request) -> None:
        if not ticket_secret:
            raise HTTPException(status_code=503, detail="Autentikasi server belum siap.")

        origin = request.headers.get("origin")
        if origin and origin not in ALLOWED_ORIGINS:
            raise HTTPException(status_code=403, detail="Origin tidak diizinkan.")

        raw_ticket = (
            request.headers.get("x-urainada-ticket")
            or request.query_params.get("ticket")
            or ""
        ).strip()
        parts = raw_ticket.split(".")
        if len(parts) != 4 or parts[0] != "v1":
            raise HTTPException(status_code=403, detail="Tiket akses tidak valid. Muat ulang halaman UraiNada.")

        _, exp_str, nonce, sig = parts
        if not exp_str.isdigit() or not (16 <= len(nonce) <= 64) or len(sig) != 64:
            raise HTTPException(status_code=403, detail="Format tiket akses tidak valid.")

        now = int(time.time())
        exp = int(exp_str)
        if exp < now or exp > now + TICKET_MAX_SKEW_SECONDS:
            raise HTTPException(status_code=403, detail="Tiket akses kedaluwarsa. Coba ulangi proses.")

        payload = f"v1.{exp_str}.{nonce}"
        expected = hmac.new(
            ticket_secret.encode("utf-8"),
            payload.encode("utf-8"),
            hashlib.sha256,
        ).hexdigest()
        if not hmac.compare_digest(expected, sig.lower()):
            raise HTTPException(status_code=403, detail="Tanda tangan tiket tidak valid.")

    def get_rate_limit_key(request: Request) -> str:
        forwarded = request.headers.get("x-forwarded-for", "")
        fwd_parts = [p.strip() for p in forwarded.split(",") if p.strip()]
        # Use rightmost proxy-appended IP so spoofed client X-Forwarded-For prefixes cannot bypass limits
        client_ip = (
            fwd_parts[-1]
            if fwd_parts
            else (request.client.host if request.client else "unknown")
        )
        return "ip_" + hashlib.sha256(f"urainada-rl:{client_ip}".encode("utf-8")).hexdigest()[:20]

    async def check_or_consume_rate_limit(request: Request, consume: bool) -> None:
        ip_key = get_rate_limit_key(request)
        now = time.time()
        hour_cutoff = now - 3600
        day_cutoff = now - 86400

        async with rl_lock:
            existing: List[float] = await ratelimit_dict.get.aio(ip_key) or []
            recent_day = [ts for ts in existing if ts >= day_cutoff]
            recent_hour = [ts for ts in recent_day if ts >= hour_cutoff]

            if len(recent_hour) >= RATE_LIMIT_PER_HOUR:
                raise HTTPException(
                    status_code=429,
                    detail=f"Batas pemakaian sementara tercapai (maks. {RATE_LIMIT_PER_HOUR} lagu/jam). Coba lagi sebentar atau pakai mode Lokal di Browser pada laptop.",
                )
            if len(recent_day) >= RATE_LIMIT_PER_DAY:
                raise HTTPException(
                    status_code=429,
                    detail=f"Batas pemakaian harian tercapai (maks. {RATE_LIMIT_PER_DAY} lagu/hari). Coba lagi besok atau gunakan mode Lokal di Browser pada laptop.",
                )

            if consume:
                recent_day.append(now)
                await ratelimit_dict.put.aio(ip_key, recent_day)

    api = FastAPI(
        title="UraiNada Modal Cloud API",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )

    api.add_middleware(
        CORSMiddleware,
        allow_origins=ALLOWED_ORIGINS,
        allow_credentials=False,
        allow_methods=["GET", "POST", "OPTIONS"],
        allow_headers=["Content-Type", "X-UraiNada-Ticket"],
    )

    @api.middleware("http")
    async def security_headers(request: Request, call_next):
        response = await call_next(request)
        response.headers["X-Content-Type-Options"] = "nosniff"
        response.headers["Cross-Origin-Resource-Policy"] = "cross-origin"
        if request.url.path.startswith("/api/"):
            response.headers["Cache-Control"] = "no-store"
        return response

    @api.get("/")
    async def health():
        hw = "NVIDIA T4 GPU" if USE_GPU else "Modal Cloud 8-Core CPU"
        return {
            "status": "ok",
            "service": "urainada-modal-cloud",
            "hardware": hw,
            "engines": {
                "2stems": f"Demucs htdemucs ({hw})",
                "4stems": f"Demucs htdemucs ({hw})",
                "6stems": f"Demucs htdemucs_6s ({hw})",
            },
            "modes": ["2stems", "4stems", "6stems"],
            "max_upload_mb": MAX_UPLOAD_MB,
            "max_duration_sec": MAX_DURATION_SECONDS,
            "auth_required": True,
            "rate_limit_per_hour": RATE_LIMIT_PER_HOUR,
        }

    @api.post("/api/separate", dependencies=[Depends(verify_ticket)])
    async def separate_audio(
        request: Request,
        file: UploadFile = File(...),
        mode: str = Form("2stems"),
    ):
        # Phase 1: fast read-only check before reading upload stream (never burns quota on invalid files)
        await check_or_consume_rate_limit(request, consume=False)

        if mode not in {"2stems", "4stems", "6stems"}:
            raise HTTPException(status_code=400, detail="Mode harus 2stems, 4stems, atau 6stems.")
        if not file.filename:
            raise HTTPException(status_code=400, detail="Nama file kosong.")

        ext = Path(file.filename).suffix.lower()
        if ext not in ALLOWED_EXTENSIONS:
            raise HTTPException(
                status_code=400,
                detail="Format tidak didukung. Gunakan mp3, wav, flac, ogg, atau m4a.",
            )

        first_chunk = await file.read(65536)
        if not first_chunk or not is_valid_audio_magic(first_chunk[:4096], ext):
            raise HTTPException(
                status_code=400,
                detail="File bukan audio valid atau header tidak sesuai ekstensi.",
            )

        job_id = secrets.token_hex(12)
        tmp_input = Path(f"/tmp/urainada_upload_{job_id}{ext}")

        total_written = 0
        try:
            with tmp_input.open("wb") as out_f:
                out_f.write(first_chunk)
                total_written += len(first_chunk)
                if total_written > MAX_UPLOAD_BYTES:
                    raise HTTPException(
                        status_code=413,
                        detail=f"Ukuran file melebihi batas maksimum {MAX_UPLOAD_MB} MB.",
                    )
                while True:
                    chunk = await file.read(65536)
                    if not chunk:
                        break
                    total_written += len(chunk)
                    if total_written > MAX_UPLOAD_BYTES:
                        raise HTTPException(
                            status_code=413,
                            detail=f"Ukuran file melebihi batas maksimum {MAX_UPLOAD_MB} MB.",
                        )
                    out_f.write(chunk)
        except HTTPException:
            tmp_input.unlink(missing_ok=True)
            raise
        except Exception:
            tmp_input.unlink(missing_ok=True)
            raise HTTPException(status_code=500, detail="Gagal menyimpan file sementara.")

        ok_audio, dur = probe_audio_duration(tmp_input)
        if not ok_audio:
            tmp_input.unlink(missing_ok=True)
            raise HTTPException(status_code=400, detail="Stream audio rusak atau tidak terbaca.")
        if dur > MAX_DURATION_SECONDS:
            tmp_input.unlink(missing_ok=True)
            raise HTTPException(
                status_code=400,
                detail=f"Durasi lagu melebihi batas {MAX_DURATION_SECONDS // 60} menit.",
            )

        # Phase 2: consume quota only after file format, size, and duration are 100% validated
        try:
            await check_or_consume_rate_limit(request, consume=True)
        except HTTPException:
            tmp_input.unlink(missing_ok=True)
            raise

        job_dir = DATA_DIR / job_id
        input_path = job_dir / f"input{ext}"
        try:
            async with vol_lock:
                job_dir.mkdir(parents=True, exist_ok=True)
                shutil.move(str(tmp_input), str(input_path))
                await jobs_vol.commit.aio()
        except Exception:
            tmp_input.unlink(missing_ok=True)
            shutil.rmtree(job_dir, ignore_errors=True)
            raise HTTPException(status_code=500, detail="Gagal menyinkronkan file ke storage GPU.")

        await jobs_dict.put.aio(
            job_id,
            {
                "status": "queued",
                "mode": mode,
                "created_at": time.time(),
            },
        )
        await separate_on_gpu.spawn.aio(job_id, str(input_path), mode)
        return {"job_id": job_id, "status": "queued", "mode": mode}

    @api.get("/api/status/{job_id}", dependencies=[Depends(verify_ticket)])
    async def get_status(job_id: str):
        if not JOB_ID_PATTERN.match(job_id):
            raise HTTPException(status_code=400, detail="Format Job ID tidak valid.")
        job = await jobs_dict.get.aio(job_id)
        if not job:
            raise HTTPException(status_code=404, detail="Job tidak ditemukan atau sudah kedaluwarsa.")
        return job

    @api.get("/api/download/{job_id}/{filename}", dependencies=[Depends(verify_ticket)])
    async def download_stem(job_id: str, filename: str):
        if not JOB_ID_PATTERN.match(job_id) or filename not in ALLOWED_OUTPUT_FILES:
            raise HTTPException(status_code=400, detail="Parameter unduhan tidak valid.")

        file_path = (DATA_DIR / job_id / filename).resolve()
        if not str(file_path).startswith(str(DATA_DIR.resolve())):
            raise HTTPException(status_code=400, detail="Path unduhan tidak valid.")

        async with vol_lock:
            if not file_path.exists():
                await jobs_vol.reload.aio()
            if not file_path.exists():
                raise HTTPException(status_code=404, detail="File hasil belum tersedia atau sudah dihapus.")
            payload = file_path.read_bytes()

        return Response(
            content=payload,
            media_type="audio/mpeg",
            headers={"Content-Disposition": f'inline; filename="{filename}"'},
        )

    return api
