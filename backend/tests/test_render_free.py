"""Render free web service checks: $PORT, low-memory Chromium, Blueprint file."""
from pathlib import Path

import yaml

from app.browser_worker import chromium_launch_args

BACKEND = Path(__file__).resolve().parents[1]
REPO = BACKEND.parent


def test_dockerfile_listens_on_render_port():
    text = (BACKEND / "Dockerfile").read_text()
    assert "${PORT:-10000}" in text
    assert "--workers 1" in text


def test_low_memory_chromium_flags():
    args = chromium_launch_args(True)
    for flag in ("--no-sandbox", "--disable-dev-shm-usage", "--single-process"):
        assert flag in args
    assert "--single-process" not in chromium_launch_args(False)


def test_default_concurrency_is_one(monkeypatch):
    monkeypatch.delenv("MAX_CONCURRENT_TASKS", raising=False)
    from app.config import Settings

    assert Settings().max_concurrent_tasks == 1


def test_render_blueprint():
    bp = yaml.safe_load((REPO / "render.yaml").read_text())
    svc = bp["services"][0]
    assert svc["type"] == "web" and svc["runtime"] == "docker" and svc["plan"] == "free"
    assert svc["rootDir"] == "backend" and svc["branch"] == "astra"
    assert svc["healthCheckPath"] == "/health"
    env = {e["key"]: e for e in svc["envVars"]}
    for secret in ("GEMINI_API_KEY", "OTP_ENCRYPTION_KEY", "FIREBASE_SERVICE_ACCOUNT_JSON"):
        assert env[secret]["sync"] is False and "value" not in env[secret]
    assert env["FIREBASE_PROJECT_ID"]["value"] == "astra-ai-6842a"
    assert str(env["MAX_CONCURRENT_TASKS"]["value"]) == "1"
