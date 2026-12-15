"""
In-process asyncio task queue (free replacement for Google Cloud Tasks).

- One FastAPI process, N worker coroutines (MAX_CONCURRENT_TASKS).
- A task id already queued or running is not enqueued twice.
- On startup, QUEUED/RUNNING tasks found in Firestore are re-enqueued
  (the Space may have restarted or slept while they were in flight).
"""
import asyncio
import logging
from typing import Awaitable, Callable, Iterable, Optional, Set, Tuple

logger = logging.getLogger(__name__)

TaskRunner = Callable[[str, str], Awaitable[None]]


class InProcessTaskQueue:
    def __init__(self, runner: TaskRunner, concurrency: int = 2) -> None:
        self._runner = runner
        self._concurrency = max(1, concurrency)
        self._queue: Optional[asyncio.Queue] = None
        self._workers: list = []
        self._pending: Set[str] = set()
        self.completed_count = 0
        self.failed_count = 0

    @property
    def started(self) -> bool:
        return bool(self._workers)

    def pending_ids(self) -> Set[str]:
        return set(self._pending)

    async def start(self) -> None:
        if self.started:
            return
        self._queue = asyncio.Queue()
        self._workers = [
            asyncio.create_task(self._worker(i), name=f"astra-task-worker-{i}") for i in range(self._concurrency)
        ]

    async def stop(self) -> None:
        for w in self._workers:
            w.cancel()
        for w in self._workers:
            try:
                await w
            except (asyncio.CancelledError, Exception):
                pass
        self._workers = []

    def enqueue(self, task_id: str, user_id: str) -> bool:
        """Returns False if the task is already queued/running in this process."""
        if self._queue is None:
            raise RuntimeError("Task queue not started")
        if task_id in self._pending:
            return False
        self._pending.add(task_id)
        self._queue.put_nowait((task_id, user_id))
        return True

    def recover(self, tasks: Iterable[Tuple[str, str]]) -> int:
        count = 0
        for task_id, user_id in tasks:
            if self.enqueue(task_id, user_id):
                count += 1
        return count

    async def join(self) -> None:
        if self._queue is not None:
            await self._queue.join()

    async def _worker(self, index: int) -> None:
        assert self._queue is not None
        while True:
            task_id, user_id = await self._queue.get()
            try:
                await self._runner(task_id, user_id)
                self.completed_count += 1
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                self.failed_count += 1
                logger.error("Queued task %s crashed: %s", task_id, str(exc))
            finally:
                self._pending.discard(task_id)
                self._queue.task_done()
