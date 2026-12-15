package com.astra.ai.model

import com.google.gson.annotations.SerializedName

enum class TaskState {
    QUEUED,
    RUNNING,
    WAITING_FOR_USER,
    WAITING_FOR_OTP,
    WAITING_FOR_APPROVAL,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val language: String = "auto",
    val linkedTaskId: String? = null,
    val attachmentNames: List<String> = emptyList()
)

data class ChatRequestDto(
    val message: String,
    @SerializedName("preferred_language") val preferredLanguage: String = "auto",
    @SerializedName("attachment_ids") val attachmentIds: List<String> = emptyList(),
    @SerializedName("session_id") val sessionId: String = "default"
)

data class ChatResponseDto(
    val reply: String,
    @SerializedName("detected_language") val detectedLanguage: String,
    @SerializedName("created_task_id") val createdTaskId: String?,
    @SerializedName("task_state") val taskState: TaskState?
)

data class TaskItem(
    @SerializedName("task_id") val taskId: String,
    val goal: String,
    @SerializedName("detected_language") val detectedLanguage: String,
    val state: TaskState,
    @SerializedName("status_message") val statusMessage: String,
    @SerializedName("pending_prompt_reason") val pendingPromptReason: String?,
    @SerializedName("approval_summary") val approvalSummary: Map<String, Any>?,
    @SerializedName("latest_screenshot_base64") val latestScreenshotBase64: String?,
    @SerializedName("result_summary") val resultSummary: String?,
    @SerializedName("error_message") val errorMessage: String?
)

data class OtpSubmitDto(@SerializedName("otp_code") val otpCode: String)
data class ApprovalSubmitDto(val approved: Boolean, @SerializedName("confirmation_note") val note: String? = null)
data class PhoneSaveDto(@SerializedName("phone_number") val phoneNumber: String, @SerializedName("consent_given") val consentGiven: Boolean)
data class MemoryItem(@SerializedName("memory_id") val memoryId: String, val fact: String, val category: String)
data class MemoryListResponse(val memories: List<MemoryItem>)
data class AttachmentUploadResponse(@SerializedName("attachment_id") val attachmentId: String, val filename: String)
