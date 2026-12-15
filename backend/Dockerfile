# Astra AI backend - Render FREE web service (Docker runtime, 512 MB RAM, no card).
# (The Hugging Face variant of this image lives in ../hf-space/Dockerfile.)
FROM mcr.microsoft.com/playwright/python:v1.49.1-noble

# Non-root user (uid 1000) - the Playwright noble image ships "ubuntu" with uid 1000.
RUN (userdel -r ubuntu 2>/dev/null || true) && useradd -m -u 1000 user

# Render injects PORT (default 10000). MAX_CONCURRENT_TASKS=1 keeps one Chromium at a time on 512 MB.
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    HOME=/home/user \
    PATH=/home/user/.local/bin:$PATH \
    PORT=10000 \
    MAX_CONCURRENT_TASKS=1 \
    CHROMIUM_LOW_MEMORY=1 \
    UPLOAD_DIR=/tmp/astra_uploads \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright

WORKDIR /home/user/app

COPY --chown=user:user requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY --chown=user:user app/ ./app/

USER user

EXPOSE 10000

# Single worker: the in-process task queue and the in-memory OTP vault must live in one process.
CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-10000} --workers 1 --proxy-headers --forwarded-allow-ips '*'"]
