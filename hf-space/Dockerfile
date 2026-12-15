# Astra AI backend - zero-cost Hugging Face Space (Docker SDK, free CPU).
FROM mcr.microsoft.com/playwright/python:v1.49.1-noble

# Ubuntu noble ships a default "ubuntu" user with uid 1000. Hugging Face Spaces run
# the container as uid 1000, so replace it with our own non-root "user" (uid 1000).
RUN (userdel -r ubuntu 2>/dev/null || true) && useradd -m -u 1000 user

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    HOME=/home/user \
    PATH=/home/user/.local/bin:$PATH \
    PORT=7860 \
    UPLOAD_DIR=/tmp/astra_uploads \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright

WORKDIR /home/user/app

COPY --chown=user:user requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY --chown=user:user app/ ./app/

USER user

EXPOSE 7860

# Single worker: the in-process task queue and the in-memory OTP vault must live in one process.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "7860", "--workers", "1", "--proxy-headers", "--forwarded-allow-ips", "*"]
