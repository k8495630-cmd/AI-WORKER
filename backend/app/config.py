"""
Runtime settings for the zero-cost deployment (Hugging Face Space + Firebase Spark).

Every secret comes ONLY from environment variables (HF Space "Secrets").
There is no Google Cloud Secret Manager, Cloud Tasks or Cloud Storage dependency.
"""
import os
from functools import lru_cache
from typing import List
from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    environment: str = os.getenv("ENVIRONMENT", "development")

    # --- Secrets (env only) ---
    gemini_api_key: str = os.getenv("GEMINI_API_KEY", "")
    otp_encryption_key: str = os.getenv("OTP_ENCRYPTION_KEY", "")
    # Full service-account JSON *text* (not a file path), pasted as an HF Space secret.
    firebase_service_account_json: str = os.getenv("FIREBASE_SERVICE_ACCOUNT_JSON", "")
    firebase_project_id: str = os.getenv("FIREBASE_PROJECT_ID", "astra-ai-6842a")

    # --- Automation safety ---
    allowed_automation_domains: str = os.getenv("ALLOWED_AUTOMATION_DOMAINS", "")
    otp_ttl_seconds: int = int(os.getenv("OTP_TTL_SECONDS", "180"))
    max_requests_per_minute: int = int(os.getenv("MAX_REQUESTS_PER_MINUTE", "60"))

    # --- In-process task queue (replaces Cloud Tasks) ---
    max_concurrent_tasks: int = int(os.getenv("MAX_CONCURRENT_TASKS", "1"))  # 1 for Render free (512 MB)
    # Extra Chromium flags (--single-process etc.) to fit in 512 MB on Render free. "0" disables.
    chromium_low_memory: bool = os.getenv("CHROMIUM_LOW_MEMORY", "1").strip().lower() not in ("0", "false", "no")

    # --- Local temporary attachment storage (replaces Cloud Storage) ---
    upload_dir: str = os.getenv("UPLOAD_DIR", "/tmp/astra_uploads")
    upload_max_age_hours: int = int(os.getenv("UPLOAD_MAX_AGE_HOURS", "24"))
    max_upload_bytes: int = int(os.getenv("MAX_UPLOAD_BYTES", str(15 * 1024 * 1024)))

    @property
    def allowed_domains_list(self) -> List[str]:
        return [d.strip().lower() for d in self.allowed_automation_domains.split(",") if d.strip()]


@lru_cache()
def get_settings() -> Settings:
    return Settings()
