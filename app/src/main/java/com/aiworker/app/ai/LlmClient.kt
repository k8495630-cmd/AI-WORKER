package com.aiworker.app.ai

/** AI model ka interface (Gemini ya test ke liye nakli client). */
interface LlmClient {
    suspend fun generate(
        system: String,
        turns: List<GeminiClient.Turn>,
        json: Boolean = false,
        onStatus: ((GeminiClient.Status) -> Unit)? = null
    ): String
}
