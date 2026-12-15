package com.astra.ai.network

import com.astra.ai.model.*
import okhttp3.MultipartBody
import retrofit2.http.*

interface AstraApiService {
    @POST("api/v1/chat")
    suspend fun sendMessage(@Body request: ChatRequestDto): ChatResponseDto

    @Multipart
    @POST("api/v1/attachments")
    suspend fun uploadAttachment(@Part file: MultipartBody.Part): AttachmentUploadResponse

    @GET("api/v1/tasks")
    suspend fun getTasks(): List<TaskItem>

    @GET("api/v1/tasks/{taskId}")
    suspend fun getTaskDetail(@Path("taskId") taskId: String): TaskItem

    @POST("api/v1/tasks/{taskId}/otp")
    suspend fun submitOtp(@Path("taskId") taskId: String, @Body body: OtpSubmitDto): Map<String, String>

    @POST("api/v1/tasks/{taskId}/approve")
    suspend fun approveTask(@Path("taskId") taskId: String, @Body body: ApprovalSubmitDto): Map<String, String>

    @POST("api/v1/tasks/{taskId}/cancel")
    suspend fun cancelTask(@Path("taskId") taskId: String): Map<String, String>

    @GET("api/v1/memory")
    suspend fun getMemories(): MemoryListResponse

    @DELETE("api/v1/memory/{memoryId}")
    suspend fun deleteMemory(@Path("memoryId") memoryId: String): Map<String, Boolean>

    @POST("api/v1/profile/phone")
    suspend fun savePhoneWithConsent(@Body body: PhoneSaveDto): Map<String, Boolean>

    @POST("api/v1/profile/fcm-token")
    suspend fun registerFcmToken(@Body body: Map<String, String>): Map<String, Boolean>

    @DELETE("api/v1/user/data")
    suspend fun deleteAllUserData(): Map<String, String>
}
