import asyncio
import logging
import uuid
from contextlib import asynccontextmanager
from typing import List, Optional
from fastapi import BackgroundTasks, Depends, FastAPI, File, HTTPException, Request, UploadFile
from google.cloud import storage
from slowapi import Limiter, _rate_limit_exceeded_handler
from slowapi.errors import RateLimitExceeded
from slowapi.util import get_remote_address

from app.ai_brain import GeminiBrain
from app.browser_worker import IsolatedBrowserExecutor
from app.config import get_settings
from app.database import FirestoreRepository, utc_now_iso
from app.models import (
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

configure_secure_logging()
logger = logging.getLogger(__name__)
settings = get_settings()

limiter = Limiter(key_func=get_remote_address, default_limits=[f"{settings.max_requests_per_minute}/minute"])
repo = FirestoreRepository()
brain = GeminiBrain()
executor = IsolatedBrowserExecutor(repo)


@asynccontextmanager
async def lifespan(app: FastAPI):
    try:
        interrupted = repo.get_interrupted_running_tasks()
        for task in interrupted:
            logger.info("Recovering interrupted task %s", task.task_id)
            asyncio.create_task(executor.execute_task(task.task_id, task.user_id))
    except Exception as exc:
        logger.warning("Startup recovery scan skipped: %s", str(exc))
    yield


app = FastAPI(title="Astra AI Autonomous Backend", version="1.0.0", lifespan=lifespan)
app.state.limiter = limiter
app.add_exception_handler(RateLimitExceeded, _rate_limit_exceeded_handler)


@app.get("/health")
async def health_check():
    return {"status": "ok", "service": "astra-ai-backend", "ai_configured": brain.is_configured}


@app.post("/api/v1/chat", response_model=ChatResponse)
@limiter.limit("30/minute")
async def chat_endpoint(
    request: Request,
    payload: ChatRequest,
    background_tasks: BackgroundTasks,
    user_id: str = Depends(get_current_user_id),
):
    if not brain.is_configured:
        # Honest failure instead of a fake reply.
        raise HTTPException(status_code=503, detail="Backend AI setup pending: GEMINI_API_KEY not configured")
    history = repo.get_recent_chat_history(user_id, payload.session_id, limit=15)
    memories = repo.list_memories(user_id, limit=25)
    attachment_notes = [f"Attachment ID: {aid}" for aid in payload.attachment_ids]

    plan = brain.plan_and_respond(
        user_message=payload.message,
        preferred_language=payload.preferred_language,
        chat_history=history,
        memories=memories,
        attachment_summaries=attachment_notes,
    )

    detected_lang = plan.get("detected_language", "en")
    reply_text = plan.get("reply", "")

    if plan.get("new_memory_fact"):
        repo.add_memory(user_id, plan["new_memory_fact"], category="learned")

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
            created_at=now,
            updated_at=now,
        )
        repo.create_task(task)
        repo.write_audit_log(user_id, "TASK_CREATED", {"task_id": created_task_id, "goal": task.goal})
        background_tasks.add_task(executor.execute_task, created_task_id, user_id)
        task_state = TaskState.QUEUED

    repo.save_chat_message(user_id, payload.session_id, "user", payload.message, detected_lang)
    repo.save_chat_message(user_id, payload.session_id, "assistant", reply_text, detected_lang, created_task_id)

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

    content = await file.read()
    if len(content) > 15 * 1024 * 1024:
        raise HTTPException(status_code=400, detail="File exceeds 15 MB limit")

    attachment_id = f"{uuid.uuid4()}_{file.filename}"
    if settings.gcs_bucket_name:
        client = storage.Client()
        bucket = client.bucket(settings.gcs_bucket_name)
        blob = bucket.blob(f"users/{user_id}/attachments/{attachment_id}")
        blob.upload_from_string(content, content_type=file.content_type)

    repo.write_audit_log(user_id, "ATTACHMENT_UPLOADED", {"attachment_id": attachment_id})
    return {"attachment_id": attachment_id, "filename": file.filename, "size_bytes": len(content)}


@app.get("/api/v1/tasks", response_model=List[TaskRecord])
async def list_tasks(user_id: str = Depends(get_current_user_id)):
    return repo.list_user_tasks(user_id)


@app.get("/api/v1/tasks/{task_id}", response_model=TaskRecord)
async def get_task_detail(task_id: str, user_id: str = Depends(get_current_user_id)):
    task = repo.get_task(task_id, user_id)
    if not task:
        raise HTTPException(status_code=404, detail="Task not found")
    return task


@app.post("/api/v1/tasks/{task_id}/otp")
async def submit_task_otp(
    task_id: str,
    payload: OtpSubmitRequest,
    background_tasks: BackgroundTasks,
    user_id: str = Depends(get_current_user_id),
):
    task = repo.get_task(task_id, user_id)
    if not task or task.state != TaskState.WAITING_FOR_OTP:
        raise HTTPException(status_code=400, detail="Task is not awaiting an OTP")

    otp_vault.store_otp(task_id, user_id, payload.otp_code, ttl_seconds=settings.otp_ttl_seconds)
    repo.update_task(task_id, {"state": TaskState.RUNNING.value, "status_message": "OTP verified, resuming task..."})
    repo.write_audit_log(user_id, "OTP_SUBMITTED_EPHEMERAL", {"task_id": task_id})
    background_tasks.add_task(executor.execute_task, task_id, user_id)
    return {"status": "resuming", "task_id": task_id}


@app.post("/api/v1/tasks/{task_id}/approve")
async def approve_task_action(
    task_id: str,
    payload: ApprovalRequest,
    background_tasks: BackgroundTasks,
    user_id: str = Depends(get_current_user_id),
):
    task = repo.get_task(task_id, user_id)
    if not task or task.state != TaskState.WAITING_FOR_APPROVAL:
        raise HTTPException(status_code=400, detail="Task is not awaiting approval")

    if not payload.approved:
        repo.update_task(
            task_id,
            {"state": TaskState.CANCELLED.value, "status_message": "Cancelled by user before final action."},
        )
        repo.write_audit_log(user_id, "ACTION_REJECTED", {"task_id": task_id})
        return {"status": "cancelled", "task_id": task_id}

    repo.update_task(
        task_id,
        {"state": TaskState.RUNNING.value, "status_message": "Approved by user. Executing final action..."},
    )
    repo.write_audit_log(user_id, "ACTION_APPROVED", {"task_id": task_id})
    background_tasks.add_task(executor.execute_task, task_id, user_id)
    return {"status": "approved_and_resuming", "task_id": task_id}


@app.post("/api/v1/tasks/{task_id}/cancel")
async def cancel_task(task_id: str, user_id: str = Depends(get_current_user_id)):
    task = repo.get_task(task_id, user_id)
    if not task:
        raise HTTPException(status_code=404, detail="Task not found")
    repo.update_task(task_id, {"state": TaskState.CANCELLED.value, "status_message": "Cancelled by user."})
    repo.write_audit_log(user_id, "TASK_CANCELLED", {"task_id": task_id})
    return {"status": "cancelled", "task_id": task_id}


@app.get("/api/v1/history")
async def get_history(session_id: str = "default", user_id: str = Depends(get_current_user_id)):
    return {"messages": repo.get_recent_chat_history(user_id, session_id, limit=50)}


@app.get("/api/v1/memory")
async def get_memories(user_id: str = Depends(get_current_user_id)):
    return {"memories": repo.list_memories(user_id)}


@app.post("/api/v1/memory")
async def create_memory(payload: MemoryCreateRequest, user_id: str = Depends(get_current_user_id)):
    mid = repo.add_memory(user_id, payload.fact, payload.category)
    return {"memory_id": mid}


@app.delete("/api/v1/memory/{memory_id}")
async def remove_memory(memory_id: str, user_id: str = Depends(get_current_user_id)):
    repo.delete_memory(user_id, memory_id)
    return {"deleted": True}


@app.post("/api/v1/profile/phone")
async def update_phone(payload: ProfilePhoneUpdate, user_id: str = Depends(get_current_user_id)):
    if not payload.consent_given:
        raise HTTPException(status_code=400, detail="Explicit consent is required to store phone number.")
    repo.save_verified_phone(user_id, payload.phone_number)
    repo.write_audit_log(user_id, "PHONE_SAVED_WITH_CONSENT", {})
    return {"saved": True}


@app.post("/api/v1/profile/fcm-token")
async def save_fcm(body: dict, user_id: str = Depends(get_current_user_id)):
    token = body.get("fcm_token")
    if token:
        repo.register_fcm_token(user_id, token)
    return {"registered": True}


@app.delete("/api/v1/user/data")
async def erase_user_data(user_id: str = Depends(get_current_user_id)):
    repo.delete_all_user_data(user_id)
    return {"status": "all_user_data_permanently_deleted"}
