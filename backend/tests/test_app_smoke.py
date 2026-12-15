import os
import tempfile

os.environ.setdefault("UPLOAD_DIR", os.path.join(tempfile.mkdtemp(), "astra_uploads"))
os.environ.setdefault("GCE_METADATA_HOST", "127.0.0.1:9")  # never probe a cloud metadata server in tests

from fastapi.testclient import TestClient  # noqa: E402


def test_app_boots_and_health_works_without_cloud_services():
    from app.main import app, task_queue

    with TestClient(app) as client:
        assert task_queue.started
        resp = client.get("/health")
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "ok"
        assert body["queue_pending"] == 0
        # Protected endpoints still require a Firebase ID token
        assert client.get("/api/v1/tasks").status_code in (401, 403)
