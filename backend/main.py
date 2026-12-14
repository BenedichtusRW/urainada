import hmac
import logging
import os
import re
import secrets
import shutil
import subprocess
import threading
import time
from collections import defaultdict, deque
from pathlib import Path
from typing import Deque, Dict, Tuple

from fastapi import BackgroundTasks, FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
logger = logging.getLogger("urainada-api")

# --- Security, Engine & Resource Config (via Environment Variables) ---
MAX_UPLOAD_MB = int(os.getenv("MAX_UPLOAD_MB", "50"))
MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024 * 1024
MAX_DURATION_SECONDS = int(os.getenv("MAX_DURATION_SECONDS", "720"))  # 12 menit
ENGINE_TIMEOUT_SECONDS = int(os.getenv("ENGINE_TIMEOUT_SECONDS", "360"))
JOB_TTL_SECONDS = int(os.getenv("JOB_TTL_SECONDS", "1800"))  # 30 menit
MAX_CONCURRENT_JOBS = int(os.getenv("MAX_CONCURRENT_JOBS", "1"))
MAX_QUEUE_SIZE = int(os.getenv("MAX_QUEUE_SIZE", "8"))
RATE_LIMIT_MAX = int(os.getenv("RATE_LIMIT_MAX", "8"))
RATE_LIMIT_WINDOW_SEC = int(os.getenv("RATE_LIMIT_WINDOW_SEC", "600"))
API_SECRET_KEY = os.getenv("API_SECRET_KEY", "").strip()
ENABLE_DOCS = os.getenv("ENABLE_DOCS", "false").lower() == "true"
MDX_MODEL_FILENAME = os.getenv("MDX_MODEL_FILENAME", "UVR-MDX-NET-Inst_HQ_3.onnx")
MODEL_CACHE_DIR = os.getenv("MODEL_CACHE_DIR", str(Path(__file__).resolve().parent / ".cache" / "models"))

RAW_ORIGINS = os.getenv(
    "ALLOWED_ORIGINS",
    "http://localhost:3000,http://127.0.0.1:3000,http://192.168.56.1:3000",
)
ALLOWED_ORIGINS = [o.strip() for o in RAW_ORIGINS.split(",") if o.strip()]

app = FastAPI(
    title="UraiNada Hybrid AI API",
    docs_url="/docs" if ENABLE_DOCS else None,
    redoc_url="/redoc" if ENABLE_DOCS else None,
    openapi_url="/openapi.json" if ENABLE_DOCS else None,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=ALLOWED_ORIGINS,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Content-Type", "X-API-Key"],
)


@app.middleware("http")
async def add_security_headers(request: Request, call_next):
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Referrer-Policy"] = "no-referrer"
    response.headers["Permissions-Policy"] = "camera=(), microphone=(), geolocation=()"
    if request.url.path.startswith("/api/"):
        response.headers["Cache-Control"] = "no-store"
    return response


BASE_DIR = Path(__file__).resolve().parent
UPLOAD_DIR = BASE_DIR / "uploads"
OUTPUT_DIR = BASE_DIR / "outputs"
UPLOAD_DIR.mkdir(mode=0o750, exist_ok=True)
OUTPUT_DIR.mkdir(mode=0o750, exist_ok=True)
Path(MODEL_CACHE_DIR).mkdir(parents=True, exist_ok=True)

ALLOWED_EXTENSIONS = {".mp3", ".wav", ".flac", ".ogg", ".m4a"}
ALLOWED_OUTPUT_FILES = {
    "no_vocals.wav",
    "vocals.wav",
    "drums.wav",
    "bass.wav",
    "guitar.wav",
    "piano.wav",
    "other.wav",
}
JOB_ID_PATTERN = re.compile(r"^[a-f0-9]{24}$")

JOBS: Dict[str, Dict] = {}
JOBS_LOCK = threading.Lock()
WORKER_SEMAPHORE = threading.Semaphore(MAX_CONCURRENT_JOBS)
RATE_BUCKETS: Dict[str, Deque[float]] = defaultdict(deque)
RATE_LOCK = threading.Lock()


def get_client_ip(request: Request) -> str:
    xff = request.headers.get("x-forwarded-for")
    if xff:
        return xff.split(",")[0].strip()
    return request.client.host if request.client else "unknown"


def verify_api_key(request: Request) -> None:
    if not API_SECRET_KEY:
        return
    provided = request.headers.get("x-api-key", "")
    if not provided or not hmac.compare_digest(provided, API_SECRET_KEY):
        raise HTTPException(status_code=401, detail="API Key tidak valid atau tidak disertakan.")


def enforce_rate_limit(client_ip: str) -> None:
    now = time.time()
    with RATE_LOCK:
        bucket = RATE_BUCKETS[client_ip]
        while bucket and now - bucket[0] > RATE_LIMIT_WINDOW_SEC:
            bucket.popleft()
        if len(bucket) >= RATE_LIMIT_MAX:
            raise HTTPException(
                status_code=429,
                detail="Terlalu banyak permintaan. Coba lagi beberapa menit lagi.",
            )
        bucket.append(now)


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
        if header[:3] == b"ID3":
            return True
        return header[0] == 0xFF and (header[1] & 0xE0) == 0xE0
    return False


def probe_audio_duration(file_path: Path) -> Tuple[bool, float]:
    """Validate genuine audio stream and duration via ffprobe."""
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
        duration = float(raw)
        return duration > 0, duration
    except Exception:
        return False, 0.0


def cleanup_expired_jobs() -> None:
    now = time.time()
    expired_ids = []
    with JOBS_LOCK:
        for jid, info in list(JOBS.items()):
            created = info.get("created_at", now)
            if now - created > JOB_TTL_SECONDS and info.get("status") in {"done", "error"}:
                expired_ids.append(jid)
                JOBS.pop(jid, None)

    for jid in expired_ids:
        out_dir = OUTPUT_DIR / jid
        if out_dir.exists():
            shutil.rmtree(out_dir, ignore_errors=True)


def run_mdx_net_2stems(input_path: Path, stems_dir: Path) -> bool:
    """Jalankan MDX-Net ONNX via audio-separator untuk isolasi vokal ultra-bersih."""
    if not shutil.which("audio-separator"):
        return False

    tmp_dir = stems_dir / "_mdx_tmp"
    tmp_dir.mkdir(parents=True, exist_ok=True)
    cmd = [
        "audio-separator",
        str(input_path),
        "--model_filename",
        MDX_MODEL_FILENAME,
        "--output_format",
        "WAV",
        "--output_dir",
        str(tmp_dir),
        "--model_file_dir",
        MODEL_CACHE_DIR,
    ]
    try:
        subprocess.run(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=ENGINE_TIMEOUT_SECONDS,
            check=True,
        )
        found_inst = False
        for wav in tmp_dir.glob("*.wav"):
            lower = wav.name.lower()
            if "(vocals)" in lower or "vocals" in lower:
                shutil.move(str(wav), str(stems_dir / "vocals.wav"))
            elif "(instrumental)" in lower or "instrumental" in lower or "no_vocals" in lower:
                shutil.move(str(wav), str(stems_dir / "no_vocals.wav"))
                found_inst = True
        return found_inst
    except Exception as exc:
        logger.warning("MDX-Net fallback triggered: %s", exc)
        return False
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


def run_demucs_engine(input_path: Path, stems_dir: Path, mode: str) -> str:
    """Jalankan Demucs v4 (htdemucs / htdemucs_6s) dan standarisasi output ke stems_dir."""
    model_name = "htdemucs_6s" if mode == "6stems" else "htdemucs"
    tmp_dir = stems_dir / "_demucs_tmp"
    tmp_dir.mkdir(parents=True, exist_ok=True)

    cmd = ["demucs", "-n", model_name, "-o", str(tmp_dir)]
    if mode == "2stems":
        cmd.append("--two-stems=vocals")
    cmd.append(str(input_path))

    try:
        subprocess.run(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=ENGINE_TIMEOUT_SECONDS,
            check=True,
        )
        out_folder = tmp_dir / model_name / input_path.stem
        for wav in out_folder.glob("*.wav"):
            if wav.name in ALLOWED_OUTPUT_FILES:
                shutil.move(str(wav), str(stems_dir / wav.name))
        return model_name
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


def run_separation_job(job_id: str, input_path: Path, job_output_dir: Path, mode: str) -> None:
    stems_dir = job_output_dir / "stems"
    stems_dir.mkdir(mode=0o750, parents=True, exist_ok=True)

    with WORKER_SEMAPHORE:
        with JOBS_LOCK:
            if job_id in JOBS:
                JOBS[job_id]["status"] = "processing"

        try:
            engine_used = ""
            if mode == "2stems":
                # Smart Routing: utamakan MDX-Net ONNX (ultra-clean vocals), fallback otomatis ke Demucs
                mdx_ok = run_mdx_net_2stems(input_path, stems_dir)
                if mdx_ok:
                    engine_used = f"mdx-net ({MDX_MODEL_FILENAME})"
                else:
                    engine_used = f"demucs ({run_demucs_engine(input_path, stems_dir, '2stems')})"
            else:
                engine_used = f"demucs ({run_demucs_engine(input_path, stems_dir, mode)})"

            stems: Dict[str, str] = {}
            if mode == "2stems":
                if not (stems_dir / "no_vocals.wav").exists():
                    raise RuntimeError("Output instrumental tidak terbentuk.")
                stems["instrumental"] = f"/api/download/{job_id}/no_vocals.wav"
                if (stems_dir / "vocals.wav").exists():
                    stems["vocals"] = f"/api/download/{job_id}/vocals.wav"
            elif mode == "4stems":
                for key in ("vocals", "drums", "bass", "other"):
                    if (stems_dir / f"{key}.wav").exists():
                        stems[key] = f"/api/download/{job_id}/{key}.wav"
            else:
                for key in ("vocals", "drums", "bass", "guitar", "piano", "other"):
                    if (stems_dir / f"{key}.wav").exists():
                        stems[key] = f"/api/download/{job_id}/{key}.wav"

            if not stems:
                raise RuntimeError("Tidak ada stem audio yang dihasilkan.")

            with JOBS_LOCK:
                JOBS[job_id]["stems"] = stems
                JOBS[job_id]["engine"] = engine_used
                if "instrumental" in stems:
                    JOBS[job_id]["instrumental_url"] = stems["instrumental"]
                elif "other" in stems:
                    JOBS[job_id]["instrumental_url"] = stems["other"]
                if "vocals" in stems:
                    JOBS[job_id]["vocals_url"] = stems["vocals"]
                JOBS[job_id]["status"] = "done"

        except subprocess.TimeoutExpired:
            logger.warning("Job %s timed out after %ss", job_id, ENGINE_TIMEOUT_SECONDS)
            with JOBS_LOCK:
                JOBS[job_id]["status"] = "error"
                JOBS[job_id]["detail"] = "Proses melebihi batas waktu server. Coba audio lebih pendek."
        except Exception as exc:
            logger.exception("Job %s failed: %s", job_id, exc)
            with JOBS_LOCK:
                JOBS[job_id]["status"] = "error"
                JOBS[job_id]["detail"] = "Gagal memproses pemisahan audio di server."
        finally:
            if input_path.exists():
                try:
                    input_path.unlink()
                except OSError:
                    pass
            cleanup_expired_jobs()


@app.get("/")
async def health():
    cleanup_expired_jobs()
    with JOBS_LOCK:
        active_count = sum(1 for j in JOBS.values() if j.get("status") in {"queued", "processing"})
    return {
        "status": "ok",
        "service": "urainada-hybrid-secure",
        "engines": {
            "2stems": "MDX-Net ONNX (fallback Demucs)",
            "4stems": "Demucs htdemucs",
            "6stems": "Demucs htdemucs_6s",
        },
        "modes": ["2stems", "4stems", "6stems"],
        "max_upload_mb": MAX_UPLOAD_MB,
        "max_duration_sec": MAX_DURATION_SECONDS,
        "active_jobs": active_count,
        "auth_required": bool(API_SECRET_KEY),
    }


@app.post("/api/separate")
async def separate_audio(
    request: Request,
    background_tasks: BackgroundTasks,
    file: UploadFile = File(...),
    mode: str = Form("2stems"),
):
    verify_api_key(request)
    enforce_rate_limit(get_client_ip(request))
    cleanup_expired_jobs()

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

    with JOBS_LOCK:
        pending = sum(1 for j in JOBS.values() if j.get("status") in {"queued", "processing"})
        if pending >= MAX_QUEUE_SIZE:
            raise HTTPException(
                status_code=503,
                detail="Antrean server sedang penuh. Coba beberapa saat lagi.",
            )

    first_chunk = await file.read(65536)
    if not first_chunk or not is_valid_audio_magic(first_chunk[:16], ext):
        raise HTTPException(
            status_code=400,
            detail="File bukan audio valid atau tanda tangan header tidak sesuai ekstensi.",
        )

    job_id = secrets.token_hex(12)
    input_path = UPLOAD_DIR / f"{job_id}{ext}"
    job_output_dir = OUTPUT_DIR / job_id

    total_written = 0
    try:
        with input_path.open("wb") as out_f:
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
        input_path.unlink(missing_ok=True)
        raise
    except Exception:
        input_path.unlink(missing_ok=True)
        raise HTTPException(status_code=500, detail="Gagal menyimpan file sementara.")

    ok_audio, dur = probe_audio_duration(input_path)
    if not ok_audio:
        input_path.unlink(missing_ok=True)
        raise HTTPException(status_code=400, detail="Stream audio rusak atau tidak terbaca.")
    if dur > MAX_DURATION_SECONDS:
        input_path.unlink(missing_ok=True)
        raise HTTPException(
            status_code=400,
            detail=f"Durasi lagu melebihi batas {MAX_DURATION_SECONDS // 60} menit.",
        )

    job_output_dir.mkdir(mode=0o750, parents=True, exist_ok=True)
    with JOBS_LOCK:
        JOBS[job_id] = {
            "status": "queued",
            "mode": mode,
            "created_at": time.time(),
        }

    background_tasks.add_task(run_separation_job, job_id, input_path, job_output_dir, mode)
    return {"job_id": job_id, "status": "queued", "mode": mode}


@app.get("/api/status/{job_id}")
async def get_status(request: Request, job_id: str):
    verify_api_key(request)
    if not JOB_ID_PATTERN.match(job_id):
        raise HTTPException(status_code=400, detail="Format Job ID tidak valid.")

    with JOBS_LOCK:
        job = JOBS.get(job_id)
        if not job:
            raise HTTPException(status_code=404, detail="Job tidak ditemukan atau sudah kedaluwarsa.")
        return {k: v for k, v in job.items() if k != "created_at"}


@app.get("/api/download/{job_id}/{filename}")
async def download_result(request: Request, job_id: str, filename: str):
    verify_api_key(request)
    if not JOB_ID_PATTERN.match(job_id):
        raise HTTPException(status_code=400, detail="Format Job ID tidak valid.")
    if filename not in ALLOWED_OUTPUT_FILES:
        raise HTTPException(status_code=400, detail="Nama file tidak valid.")

    target = (OUTPUT_DIR / job_id / "stems" / filename).resolve()
    output_root = OUTPUT_DIR.resolve()
    if not target.is_relative_to(output_root) or not target.exists():
        raise HTTPException(status_code=404, detail="File tidak ditemukan atau sudah dihapus otomatis.")

    return FileResponse(
        path=target,
        media_type="audio/wav",
        filename=f"urainada_{job_id[:8]}_{filename}",
        headers={"Content-Disposition": f'attachment; filename="urainada_{job_id[:8]}_{filename}"'},
    )
