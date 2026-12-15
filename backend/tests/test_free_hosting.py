import asyncio
import os
import time

import pytest

from app.attachments import LocalAttachmentStore
from app.task_queue import InProcessTaskQueue


# ---------- In-process queue (replaces Cloud Tasks) ----------

@pytest.mark.asyncio
async def test_queue_enqueues_and_runs_dummy_task():
    ran = []

    async def dummy_runner(task_id: str, user_id: str) -> None:
        await asyncio.sleep(0.01)
        ran.append((task_id, user_id))

    queue = InProcessTaskQueue(dummy_runner, concurrency=2)
    await queue.start()
    try:
        assert queue.enqueue("task_a", "user_1") is True
        assert queue.enqueue("task_b", "user_2") is True
        await asyncio.wait_for(queue.join(), timeout=5)
    finally:
        await queue.stop()

    assert sorted(ran) == [("task_a", "user_1"), ("task_b", "user_2")]
    assert queue.completed_count == 2
    assert queue.pending_ids() == set()


@pytest.mark.asyncio
async def test_queue_dedupes_and_survives_failing_task():
    calls = []
    gate = asyncio.Event()

    async def runner(task_id: str, user_id: str) -> None:
        calls.append(task_id)
        await gate.wait()
        if task_id == "boom":
            raise RuntimeError("dummy failure")

    queue = InProcessTaskQueue(runner, concurrency=1)
    await queue.start()
    try:
        assert queue.enqueue("boom", "u") is True
        assert queue.enqueue("boom", "u") is False  # already pending -> not duplicated
        assert queue.enqueue("ok", "u") is True
        gate.set()
        await asyncio.wait_for(queue.join(), timeout=5)
    finally:
        await queue.stop()

    assert calls == ["boom", "ok"]
    assert queue.failed_count == 1
    assert queue.completed_count == 1


@pytest.mark.asyncio
async def test_queue_startup_recovery_reenqueues_interrupted_tasks():
    ran = []

    async def runner(task_id: str, user_id: str) -> None:
        ran.append(task_id)

    queue = InProcessTaskQueue(runner, concurrency=2)
    await queue.start()
    try:
        recovered = queue.recover([("t1", "u1"), ("t2", "u2"), ("t1", "u1")])
        await asyncio.wait_for(queue.join(), timeout=5)
    finally:
        await queue.stop()
    assert recovered == 2
    assert sorted(ran) == ["t1", "t2"]


# ---------- Local temp attachments (replaces Cloud Storage) ----------

def test_attachment_save_and_delete_locally(tmp_path):
    store = LocalAttachmentStore(str(tmp_path / "astra_uploads"), max_age_hours=24)
    aid = store.save("user_alpha", "../../etc/passwd notes.txt", b"hello astra")

    path = store.path_for("user_alpha", aid)
    assert path is not None and path.is_file()
    assert path.read_bytes() == b"hello astra"
    assert str(path).startswith(str(tmp_path / "astra_uploads"))  # no path traversal
    assert oct(path.stat().st_mode & 0o777) == "0o600"

    # Another user cannot see or delete it
    assert store.path_for("user_attacker", aid) is None
    assert store.delete("user_attacker", aid) is False
    assert path.is_file()

    # Description used as Gemini context
    assert "hello astra" in store.describe("user_alpha", aid)

    # Owner deletes it (e.g. when its task finishes)
    assert store.delete("user_alpha", aid) is True
    assert not path.exists()
    assert store.path_for("user_alpha", aid) is None


def test_attachment_purge_after_24h(tmp_path):
    store = LocalAttachmentStore(str(tmp_path / "up"), max_age_hours=24)
    old_id = store.save("u1", "old.pdf", b"%PDF old")
    new_id = store.save("u1", "new.pdf", b"%PDF new")
    old_path = store.path_for("u1", old_id)
    past = time.time() - 25 * 3600
    os.utime(old_path, (past, past))

    assert store.purge_expired() == 1
    assert store.path_for("u1", old_id) is None
    assert store.path_for("u1", new_id) is not None


def test_attachment_rejects_invalid_ids(tmp_path):
    store = LocalAttachmentStore(str(tmp_path / "up"))
    assert store.path_for("u1", "../secret") is None
    assert store.delete("u1", "/etc/passwd") is False
