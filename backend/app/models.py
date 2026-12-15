from enum import Enum
from typing import Any, Dict, List, Optional
from pydantic import BaseModel, Field


class TaskState(str, Enum):
    QUEUED = "QUEUED"
    RUNNING = "RUNNING"
    WAITING_FOR_USER = "WAITING_FOR_USER"
    WAITING_FOR_OTP = "WAITING_FOR_OTP"
    WAITING_FOR_APPROVAL = "WAITING_FOR_APPROVAL"
    COMPLETED = "COMPLETED"
    FAILED = "FAILED"
    CANCELLED = "CANCELLED"


class ActionType(str, Enum):
    NAVIGATE = "NAVIGATE"
    FILL = "FILL"
    FILL_SAVED_PHONE = "FILL_SAVED_PHONE"
    CLICK = "CLICK"
    REQUEST_OTP = "REQUEST_OTP"
    CHECK_CAPTCHA = "CHECK_CAPTCHA"
    REQUEST_APPROVAL = "REQUEST_APPROVAL"
    EXTRACT_RESULT = "EXTRACT_RESULT"


class PlannedStep(BaseModel):
    step_id: int
    action: ActionType
    selector: Optional[str] = None
    value: Optional[str] = None
    url: Optional[str] = None
    description: str
    is_irreversible_or_payment: bool = False


class ChatRequest(BaseModel):
    message: str = Field(..., min_length=1, max_length=8000)
    preferred_language: Optional[str] = "auto"
    attachment_ids: List[str] = Field(default_factory=list)
    session_id: str = "default"


class ChatResponse(BaseModel):
    reply: str
    detected_language: str
    created_task_id: Optional[str] = None
    task_state: Optional[TaskState] = None


class OtpSubmitRequest(BaseModel):
    otp_code: str = Field(..., min_length=4, max_length=10, pattern=r"^[0-9A-Za-z]+$")


class ApprovalRequest(BaseModel):
    approved: bool
    confirmation_note: Optional[str] = None


class ProfilePhoneUpdate(BaseModel):
    phone_number: str = Field(..., min_length=10, max_length=16)
    consent_given: bool


class MemoryCreateRequest(BaseModel):
    fact: str = Field(..., min_length=2, max_length=500)
    category: str = "general"


TERMINAL_STATES = {TaskState.COMPLETED, TaskState.FAILED, TaskState.CANCELLED}


class TaskRecord(BaseModel):
    task_id: str
    user_id: str
    goal: str
    detected_language: str
    state: TaskState
    current_step_index: int = 0
    steps: List[PlannedStep] = Field(default_factory=list)
    status_message: str = ""
    pending_prompt_reason: Optional[str] = None
    approval_summary: Optional[Dict[str, Any]] = None
    latest_screenshot_url: Optional[str] = None
    latest_screenshot_base64: Optional[str] = None
    result_summary: Optional[str] = None
    error_message: Optional[str] = None
    retry_count: int = 0
    # Local temp attachment ids used by this task (deleted when the task ends)
    attachment_ids: List[str] = Field(default_factory=list)
    # Step index the user explicitly approved (WAITING_FOR_APPROVAL gate)
    approved_step_index: Optional[int] = None
    created_at: str
    updated_at: str
