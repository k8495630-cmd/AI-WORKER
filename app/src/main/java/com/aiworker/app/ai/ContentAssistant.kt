package com.aiworker.app.ai

/** Instagram caption aur hashtags banane wala helper. */
class ContentAssistant(private val client: GeminiClient) {
    suspend fun captionAndHashtags(
        topic: String, kind: String, lang: String,
        onStatus: ((GeminiClient.Status) -> Unit)? = null
    ): String {
        val system = """
            You write Instagram ${kind} captions for an Indian creator.
            Write in ${if (lang == "hi") "Hinglish (Hindi in Roman letters) with a little English" else "simple English"}.
            Give: 1) three short caption options (one line each, can use 1-2 emojis),
            2) 15 relevant hashtags mixing popular and niche ones, on one line,
            3) best posting time in India (IST) in one line.
            Do not make false claims. Plain text only.
        """.trimIndent()
        return client.generate(system, listOf(GeminiClient.Turn("user", "Topic: $topic")), onStatus = onStatus)
    }
}
