import os
from functools import lru_cache
from typing import List
from pydantic_settings import BaseSettings
from google.cloud import secretmanager


def fetch_gcp_secret(project_id: str, secret_id: str, version_id: str = "latest") -> str:
    if not project_id:
        return ""
    try:
        client = secretmanager.SecretManagerServiceClient()
        name = f"projects/{project_id}/secrets/{secret_id}/versions/{version_id}"
        response = client.access_secret_version(request={"name": name})
        return response.payload.data.decode("UTF-8").strip()
    except Exception:
        return ""


class Settings(BaseSettings):
    environment: str = os.getenv("ENVIRONMENT", "development")
    gcp_project_id: str = os.getenv("GCP_PROJECT_ID", "")
    gcp_region: str = os.getenv("GCP_REGION", "asia-south1")
    cloud_run_service_url: str = os.getenv("CLOUD_RUN_SERVICE_URL", "http://localhost:8080")
    cloud_tasks_queue: str = os.getenv("CLOUD_TASKS_QUEUE", "astra-task-queue")
    gcs_bucket_name: str = os.getenv("GCS_BUCKET_NAME", "")
    gemini_api_key: str = os.getenv("GEMINI_API_KEY", "")
    otp_encryption_key: str = os.getenv("OTP_ENCRYPTION_KEY", "")
    allowed_automation_domains: str = os.getenv("ALLOWED_AUTOMATION_DOMAINS", "")
    otp_ttl_seconds: int = int(os.getenv("OTP_TTL_SECONDS", "180"))
    max_requests_per_minute: int = int(os.getenv("MAX_REQUESTS_PER_MINUTE", "60"))

    @property
    def allowed_domains_list(self) -> List[str]:
        return [d.strip().lower() for d in self.allowed_automation_domains.split(",") if d.strip()]

    def resolve_secrets(self) -> "Settings":
        if self.environment == "production" and self.gcp_project_id:
            if not self.gemini_api_key:
                self.gemini_api_key = fetch_gcp_secret(self.gcp_project_id, "GEMINI_API_KEY")
            if not self.otp_encryption_key:
                self.otp_encryption_key = fetch_gcp_secret(self.gcp_project_id, "OTP_ENCRYPTION_KEY")
        return self


@lru_cache()
def get_settings() -> Settings:
    return Settings().resolve_secrets()
