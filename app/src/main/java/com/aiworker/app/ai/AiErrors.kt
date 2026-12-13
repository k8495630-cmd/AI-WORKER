package com.aiworker.app.ai

import android.util.Log

/**
 * Galtiyon ko aasaan Hindi/Hinglish (ya English) mein badalta hai.
 * Asli English error sirf Logcat mein jaata hai, user ko nahi dikhta.
 */
object AiErrors {
    private const val TAG = "AIWorker"

    fun friendly(e: Throwable, lang: String): String {
        Log.w(TAG, "Error: ${e.javaClass.simpleName}: ${e.message}", e)
        val hi = lang == "hi"
        val g = e as? GeminiException ?: (e.cause as? GeminiException)
        val kind = g?.kind ?: if (e is java.io.IOException) GeminiException.Kind.NETWORK else null
        return when (kind) {
            GeminiException.Kind.BUSY ->
                if (hi) "Google abhi busy hai, thodi der baad try karo." else "Google is busy right now, please try again in a little while."
            GeminiException.Kind.NETWORK ->
                if (hi) "Internet ya VPN check karo, phir dobara bhejo." else "Please check your internet or VPN, then send again."
            GeminiException.Kind.BAD_KEY ->
                if (hi) "API key galat hai, Settings mein nayi key daalo." else "The API key is wrong. Please add a new key in Settings."
            GeminiException.Kind.QUOTA ->
                if (hi) "Aaj ki free limit khatam, kal try karo." else "Today's free limit is used up, please try tomorrow."
            GeminiException.Kind.LOCATION ->
                if (hi) "Is jagah/VPN se Google AI nahi chal raha. VPN band karke try karo." else "Google AI isn't available from this location/VPN. Turn off the VPN and try again."
            GeminiException.Kind.MODEL_NOT_FOUND ->
                if (hi) "Model ka naam galat hai. Settings mein Model 'gemini-flash-lite-latest' karo." else "Model name is wrong. Set Model to 'gemini-flash-lite-latest' in Settings."
            GeminiException.Kind.EMPTY ->
                if (hi) "AI ne jawab nahi diya. Sawal thoda badal kar poocho." else "The AI didn't answer. Try asking in a different way."
            GeminiException.Kind.BAD_REQUEST, null ->
                if (hi) "Kuch gadbad ho gayi, dobara try karo." else "Something went wrong, please try again."
        }
    }

    /** "Soch raha hoon / dobara koshish…" wala chhota status. */
    fun status(s: GeminiClient.Status, lang: String): String {
        val hi = lang == "hi"
        return when {
            s.isFallback -> if (hi) "Doosre model se koshish… (${s.model})" else "Trying another model… (${s.model})"
            s.attempt <= 1 -> if (hi) "Soch raha hoon…" else "Thinking…"
            else -> if (hi) "Dobara koshish kar raha hoon… (${s.attempt - 1}/3)" else "Retrying… (${s.attempt - 1}/3)"
        }
    }
}
