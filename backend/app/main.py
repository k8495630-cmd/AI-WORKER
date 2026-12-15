import asyncio
import logging
import uuid
from contextlib import asynccontextmanager
from typing import List, Optional
from fastapi import Depends, FastAPI, File, HTTPException, Request, UploadFile
from slowapi import Limiter, _rate_limit_exceeded_handler
from slowapi.errors import RateLimitExceeded
from slowapi.util import get_remote_address

from app.attachments import LocalAttachmentStore
from app.config import get_settings
from app.database import utc_now_iso
from app.models import (
    TERMINAL_STATES,
    ApprovalRequest,
    ChatRequest,
    ChatResponse,
    MemoryCreateRequest,
    OtpSubmitRequest,
    ProfilePhoneUpdate,
    TaskRecord,
    TaskState,
)
from app.security import configure_secure_logging, get_current_user_id, otp_vault
from app.task_queue import InProcessTaskQueue

configure_secure_logging()
logger = logging.getLogger(__name__)
settings = get_settings()

limiter = Limiter(key_func=get_remote_address, default_limits=[f"{settings.max_requests_per_minute}/minute"])
attachment_store = LocalAttachmentStore(settings.upload_dir, settings.upload_max_age_hours)


class _Services:
    """Lazily built so /health answers even before Space secrets are configured."""

    def __init__(self) -> None:
        self._repo = None
        self._brain = None
        self._executor = None

    @property
    def repo(self):
        if self._repo is None:
            from app.database import FirestoreRepository

            self._repo = FirestoreRepository()
        return self._repo

    @property
    def brain(self):
        if self._brain is None:
            from app.ai_brain import GeminiBrain

            if not settings.gemini_api_key:
                raise HTTPException(status_code=503, detail="GEMINI_API_KEY is not configured on the server")
            self._brain = GeminiBrain()
        return self._brain

    @property
    def executor(self):
        if self._executor is None:
            from app.browser_worker import IsolatedBrowserExecutor

            self._executor = IsolatedBrowserExecutor(self.repo)
        return self._executor


services = _Services()


async def run_queued_task(task_id: str, user_id: str) -> None:
    """Queue runner: execute the browser task, then drop its temp attachments once it has ended."""
    await services.executor.execute_task(task_id, user_id)
    try:
        task = services.repo.get_task(task_id, user_id)
        if task and task.state in TERMINAL_STATES and task.attachment_ids:
            attachment_store.delete_many(user_id, task.attachment_ids)
    except Exception as exc:
        logger.warning("Attachment cleanup for task %s skipped: %s", task_id, str(exc))


task_queue = InProcessTaskQueue(run_queued_task, concurrency=settings.max_concurrent_tasks)


async def _purge_loop() -> None:
    while True:
        try:
            removed = attachment_store.purge_expired()
            if removed:
                logger.info("Purged %d expired temp attachments", removed)
        except Exception as exc:
            logger.warning("Attachment purge failed: %s", str(exc))
        await asyncio.sleep(3600)


@asynccontextmanager
async def lifespan(app: FastAPI):
    await task_queue.start()
    purge_task = asyncio.create_task(_purge_loop())
    # Recover QUEUED/RUNNING tasks interrupted by a Space restart or sleep.
    try:
        interrupted = services.repo.get_interrupted_running_tasks()
        recovered = task_queue.recover((t.task_id, t.user_id) for t in interrupted)
        if recovered:
            logger.info("Re-enqueued %d interrupted tasks", recovered)
    except Exception as exc:
        logger.warning("Startup recovery scan skipped: %s", str(exc))
    try:
        yield
    finally:
        purge_task.cancel()
        await task_queue.stop()


app = FastAPI(title="Astra AI Autonomous Backend", version="1.1.0-free", lifespan=lifespan)
app.state.limiter = limiter
app.add_exception_handler(RateLimitExceeded, _rate_limit_exceeded_handler)


@app.get("/")
async def root():
    return {"service": "astra-ai-backend", "docs": "/docs", "health": "/health"}


@app.get("/health")
async def health_check():
    return {
        "status": "ok",
        "service": "astra-ai-backend",
        "queue_pending": len(task_queue.pending_ids()),
        "gemini_configured": bool(settings.gemini_api_key),
        "firebase_configured": bool(settings.firebase_service_account_json),
    }


@app.post("/api/v1/chat", response_model=ChatResponse)
@limiter.limit("30/minute")
async def chat_endpoint(
    request: Request,
    payload: ChatRequest,
    user_id: str = Depends(get_current_user_id),
):
    history = services.repo.get_recent_chat_history(user_id, payload.session_id, limit=15)
    memories = services.repo.list_memories(user_id, limit=25)
    valid_attachment_ids: List[str] = []
    attachment_notes: List[str] = []
    for aid in payload.attachment_ids:
        note = attachment_store.describe(user_id, aid)
        if note:
            valid_attachment_ids.append(aid)
            attachment_notes.append(note)

    plan = services.brain.plan_and_respond(
        user_message=payload.message,
        preferred_language=payload.preferred_language,
        chat_history=history,
        memories=memories,
        attachment_summaries=attachment_notes,
    )

    detected_lang = plan.get("detected_language", "en")
    reply_text = plan.get("reply", "")

    if plan.get("new_memory_fact"):
        services.repo.add_memory(user_id, plan["new_memory_fact"], category="learned")

    created_task_id: Optional[str] = None
    task_state: Optional[TaskState] = None

    if plan.get("requires_browser_task") and plan.get("steps"):
        created_task_id = str(uuid.uuid4())
        now = utc_now_iso()
        task = TaskRecord(
            task_id=created_task_id,
            user_id=user_id,
            goal=plan.get("task_goal", payload.message[:120]),
            detected_language=detected_lang,
            state=TaskState.QUEUED,
            steps=plan["steps"],
            status_message="Task queued for isolated cloud browser.",
            attachment_ids=valid_attachment_ids,
            created_at=now,
            updated_at=now,
        )
        services.repo.create_task(task)
        services.repo.write_audit_log(user_id, "TASK_CREATED", {"task_id": created_task_id, "goal": task.goal})
        task_queue.enqueue(created_task_id, user_id)
        task_state = TaskState.QUEUED

    services.repo.save_chat_message(user_id, payload.session_id, "user", payload.message, detected_lang)
    services.repo.save_chat_message(user_id, payload.session_id, "assistant", reply_text, detected_lang, created_task_id)

    return ChatResponse(
        reply=reply_text,
        detected_language=detected_lang,
        created_task_id=created_task_id,
        task_state=task_state,
    )


@app.post("/api/v1/attachments")
async def upload_attachment(
    file: UploadFile = File(...),
    user_id: str = Depends(get_current_user_id),
):
    allowed_types = {
        "application/pdf",
        "image/jpeg",
        "image/png",
        "image/webp",
        "text/plain",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    }
    if file.content_type not in allowed_types:
        raise HTTPException(status_code=400, detail="Unsupported file format")

    content = await file.read(settings.max_upload_bytes + 1)
    if len(content) > settings.max_upload_bytes:
        raise HTTPException(status_code=400, detail="File exceeds 15 MB limit")

    # Free mode: temporary local disk only (deleted after its task ends or after 24h).
    attachment_id = attachment_store.save(user_id, file.filename, content)
    services.repo.write_audit_log(user_id, "ATTACHMENT_UPLOADED", {"attachment_id": attachment_id})
    return {"attachment_id": attachment_id, "filename": file.filename, "size_bytes": len(content)}


@app.get("/api/v1/tasks", response_model=List[TaskRecord])
async def list_tasks(user_id: str = Depends(get_current_user_id)):
    return services.repo.list_user_tasks(user_id)


@app.get("/api/v1/tasks/{task_id}", response_model=TaskRecord)
async def get_task_detail(task_id: str, user_id: str = Depends(get_current_user_id)):
    task = services.repo.get_task(task_id, user_id)
    if not task:
        raise HTTPException(status_code=404, detail="Task not found")
    return task


@app.post("/api/v1/tasks/{task_id}/otp")
async def submit_task_otp(
    task_id: str,
    payload: OtpSubmitRequest,
    user_id: str = Depends(get_current_user_id),
):
    task = services.repo.get_task(task_id, user_id)
    if not task or task.state != TaskState.WAITING_FOR_OTP:
        raise HTTPException(status_code=400, detail="Task is not awaiting an OTP")

    otp_vault.store_otp(task_id, user_id, payload.otp_code, ttl_seconds=settings.otp_ttl_seconds)
    services.repo.update_task(task_id, {"state": TaskState.RUNNING.value, "status_message": "OTP verified, resuming task..."})
    services.repo.write_audit_log(user_id, "OTP_SUBMITTED_EPHEMERAL", {"task_id": task_id})
    task_queue.enqueue(task_id, user_id)
    return {"status": "resuming", "task_id": task_id}


@app.post("/api/v1/tasks/{task_id}/approve")
async def approve_task_action(
    task_id: str,
    payload: ApprovalRequest,
    user_id: str = Depends(get_current_user_id),
):
    task = services.repo.get_task(task_id, user_id)
    if not task or task.state != TaskState.WAITING_FOR_APPROVAL:
        raise HTTPException(status_code=400, detail="Task is not awaiting approval")

    if not payload.approved:
        services.repo.update_task(
            task_id,
            {"state": TaskState.CANCELLED.value, "status_message": "Cancelled by user before final action."},
        )
        services.repo.write_audit_log(user_id, "ACTION_REJECTED", {"task_id": task_id})
        attachment_store.delete_many(user_id, task.attachment_ids)
        return {"status": "cancelled", "task_id": task_id}

    services.repo.update_task(
        task_id,
        {
            "state": TaskState.RUNNING.value,
            "approved_step_index": task.current_step_index,
            "status_message": "Approved by user. Executing final action...",
        },
    )
    services.repo.write_audit_log(user_id, "ACTION_APPROVED", {"task_id": task_id, "step": task.current_step_index})
    task_queue.enqueue(task_id, user_id)
    return {"status": "approved_and_resuming", "task_id": task_id}


@app.post("/api/v1/tasks/{task_id}/cancel")
async def cancel_task(task_id: str, user_id: str = Depends(get_current_user_id)):
    task = services.repo.get_task(task_id, user_id)
    if not task:
        raise HTTPException(status_code=404, detail="Task not found")
    services.repo.update_task(task_id, {"state": TaskState.CANCELLED.value, "status_message": "Cancelled by user."})
    services.repo.write_audit_log(user_id, "TASK_CANCELLED", {"task_id": task_id})
    attachment_store.delete_many(user_id, task.attachment_ids)
    return {"status": "cancelled", "task_id": task_id}


@app.get("/api/v1/history")
async def get_history(session_id: str = "default", user_id: str = Depends(get_current_user_id)):
    return {"messages": services.repo.get_recent_chat_history(user_id, session_id, limit=50)}


@app.get("/api/v1/memory")
async def get_memories(user_id: str = Depends(get_current_user_id)):
    return {"memories": services.repo.list_memories(user_id)}


@app.post("/api/v1/memory")
async def create_memory(payload: MemoryCreateRequest, user_id: str = Depends(get_current_user_id)):
    mid = services.repo.add_memory(user_id, payload.fact, payload.category)
    return {"memory_id": mid}


@app.delete("/api/v1/memory/{memory_id}")
async def remove_memory(memory_id: str, user_id: str = Depends(get_current_user_id)):
    services.repo.delete_memory(user_id, memory_id)
    return {"deleted": True}


@app.post("/api/v1/profile/phone")
async def update_phone(payload: ProfilePhoneUpdate, user_id: str = Depends(get_current_user_id)):
    if not payload.consent_given:
        raise HTTPException(status_code=400, detail="Explicit consent is required to store phone number.")
    services.repo.save_verified_phone(user_id, payload.phone_number)
    services.repo.write_audit_log(user_id, "PHONE_SAVED_WITH_CONSENT", {})
    return {"saved": True}


@app.post("/api/v1/profile/fcm-token")
async def save_fcm(body: dict, user_id: str = Depends(get_current_user_id)):
    token = body.get("fcm_token")
    if token:
        services.repo.register_fcm_token(user_id, token)
    return {"registered": True}


@app.delete("/api/v1/user/data")
async def erase_user_data(user_id: str = Depends(get_current_user_id)):
    services.repo.delete_all_user_data(user_id)
    attachment_store.delete_all_for_user(user_id)
    return {"status": "all_user_data_permanently_deleted"}
