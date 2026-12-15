import asyncio
import os
import re
import secrets
import shutil
import subprocess
import time
from pathlib import Path
from typing import Dict, Tuple

import modal

# --- Modal App, Shared Volume & Distributed Job State ---
app = modal.App("urainada-gpu-api")

jobs_vol = modal.Volume.from_name("urainada-jobs-vol", create_if_missing=True)
jobs_dict = modal.Dict.from_name("urainada-jobs-dict", create_if_missing=True)

DATA_DIR = Path("/data/jobs")
MAX_UPLOAD_MB = 50
MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024 * 1024
MAX_DURATION_SECONDS = 720  # 12 menit
JOB_TTL_SECONDS = 1800  # 30 menit

ALLOWED_EXTENSIONS = {".mp3", ".wav", ".flac", ".ogg", ".m4a"}
ALLOWED_OUTPUT_FILES = {
    "vocals.mp3",
    "no_vocals.mp3",
    "drums.mp3",
    "bass.mp3",
    "guitar.mp3",
    "piano.mp3",
    "other.mp3",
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
WORKER_MEMORY = 8192 if USE_GPU else 8192


@app.function(
    image=gpu_image,
    gpu=WORKER_GPU,
    cpu=WORKER_CPU,
    memory=WORKER_MEMORY,
    timeout=300,
    scaledown_window=15,
    volumes={"/data": jobs_vol},
)
def separate_on_gpu(job_id: str, input_rel_path: str, mode: str) -> None:
    """Runs Demucs v4 (CUDA T4 GPU if unlocked, or 8-core CPU) and writes 256kbps MP3 stems to shared Volume."""
    import torch

    jobs_vol.reload()
    job_dir = DATA_DIR / job_id
    input_path = Path(input_rel_path)
    tmp_dir = Path(f"/tmp/urainada_{job_id}")
    tmp_dir.mkdir(parents=True, exist_ok=True)
    has_cuda = torch.cuda.is_available()
    device = "cuda" if has_cuda else "cpu"
    engine_label = "Modal GPU T4" if has_cuda else "Modal Cloud 8-Core CPU"

    try:
        jobs_dict[job_id] = {
            "status": "processing",
            "mode": mode,
            "engine": f"Demucs v4 ({engine_label})",
            "created_at": time.time(),
        }

        if not input_path.exists():
            raise FileNotFoundError("File input tidak ditemukan di volume.")

        model_name = "htdemucs_6s" if mode == "6stems" else "htdemucs"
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
        if mode == "2stems":
            cmd.insert(5, "--two-stems=vocals")

        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=240)
        if proc.returncode != 0:
            err_tail = (proc.stderr or proc.stdout or "Demucs gagal dijalankan.")[-500:]
            raise RuntimeError(err_tail)

        stem_folder = tmp_dir / model_name / input_path.stem
        if not stem_folder.exists():
            raise RuntimeError("Folder hasil pemisahan GPU tidak ditemukan.")

        expected = (
            ["vocals", "no_vocals"]
            if mode == "2stems"
            else ["vocals", "drums", "bass", "guitar", "piano", "other"]
            if mode == "6stems"
            else ["vocals", "drums", "bass", "other"]
        )

        stems_urls: Dict[str, str] = {}
        for stem in expected:
            wav_file = stem_folder / f"{stem}.wav"
            if not wav_file.exists():
                continue
            mp3_name = f"{stem}.mp3"
            mp3_out = job_dir / mp3_name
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
                    "256k",
                    str(mp3_out),
                ],
                capture_output=True,
                text=True,
                timeout=60,
            )
            if conv.returncode != 0 or not mp3_out.exists():
                raise RuntimeError(f"Gagal mengonversi stem {stem} ke MP3.")

            key = "instrumental" if stem == "no_vocals" else stem
            stems_urls[key] = f"/api/download/{job_id}/{mp3_name}"

        if not stems_urls:
            raise RuntimeError("Tidak ada file stem yang berhasil dibuat.")

        # Remove uploaded original input right away to keep Volume tiny
        input_path.unlink(missing_ok=True)
        cleanup_old_job_dirs()
        jobs_vol.commit()

        jobs_dict[job_id] = {
            "status": "done",
            "mode": mode,
            "engine": f"{engine_label} · {model_name}",
            "stems": stems_urls,
            "vocals_url": stems_urls.get("vocals"),
            "instrumental_url": stems_urls.get("instrumental"),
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
    cpu=0.5,
    memory=1024,
    scaledown_window=60,
    volumes={"/data": jobs_vol},
)
@modal.asgi_app()
def web():
    from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
    from fastapi.middleware.cors import CORSMiddleware
    from fastapi.responses import Response

    vol_lock = asyncio.Lock()

    api = FastAPI(
        title="UraiNada Modal GPU API",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )

    api.add_middleware(
        CORSMiddleware,
        allow_origins=ALLOWED_ORIGINS,
        allow_credentials=False,
        allow_methods=["GET", "POST", "OPTIONS"],
        allow_headers=["Content-Type", "X-API-Key"],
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
            "auth_required": False,
        }

    @api.post("/api/separate")
    async def separate_audio(
        file: UploadFile = File(...),
        mode: str = Form("2stems"),
    ):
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

    @api.get("/api/status/{job_id}")
    async def get_status(job_id: str):
        if not JOB_ID_PATTERN.match(job_id):
            raise HTTPException(status_code=400, detail="Format Job ID tidak valid.")
        job = await jobs_dict.get.aio(job_id)
        if not job:
            raise HTTPException(status_code=404, detail="Job tidak ditemukan atau sudah kedaluwarsa.")
        return job

    @api.get("/api/download/{job_id}/{filename}")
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
