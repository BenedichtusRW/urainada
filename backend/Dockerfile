FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    TORCH_HOME=/app/.cache/torch \
    MODEL_CACHE_DIR=/app/.cache/models \
    XDG_CACHE_HOME=/app/.cache

RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    libsndfile1 \
    && rm -rf /var/lib/apt/lists/*

# Non-root user (UID 1000 sesuai standar keamanan container & Hugging Face Spaces)
RUN useradd -m -u 1000 appuser

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY main.py .

RUN mkdir -p /app/uploads /app/outputs /app/.cache/torch /app/.cache/models \
    && chown -R appuser:appuser /app \
    && chmod 750 /app/uploads /app/outputs

USER 1000

EXPOSE 7860

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "7860", "--limit-concurrency", "32", "--timeout-keep-alive", "15"]
