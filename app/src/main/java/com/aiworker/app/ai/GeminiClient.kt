package com.aiworker.app.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Gemini API (free tier). API key user khud Settings mein daalta hai,
 * APK mein koi key hardcode nahi hai.
 *
 * v2: busy (503/429/overloaded) ya network error par apne aap 3 baar dobara koshish
 * (1s, 3s, 6s ruk kar), phir fallback models try karta hai. User ka chuna model hamesha pehle.
 */
class GeminiClient(private val apiKey: String, private val model: String) : LlmClient {

    /** role: "user" ya "model". files = is turn ke saath inline_data mein jaane wali files (photo/PDF/video/audio). */
    data class Turn(val role: String, val text: String, val files: List<InlineFile> = emptyList())

    /** App ki apni copy wali file (path), Gemini ko base64 inline_data ke roop mein jaati hai. */
    data class InlineFile(val mime: String, val path: String)

    /** Status batane ke liye: attempt (1 se shuru), kaunsa model, fallback hai ya nahi. */
    data class Status(val attempt: Int, val model: String, val isFallback: Boolean, val rateLimited: Boolean = false)

    override suspend fun generate(
        system: String,
        turns: List<Turn>,
        json: Boolean,
        onStatus: ((Status) -> Unit)?
    ): String {
        val models = (listOf(model.trim().ifEmpty { DEFAULT_PRIMARY }) + FALLBACK_MODELS).distinct()
        var lastError: GeminiException? = null
        var primaryError: GeminiException? = null
        for ((mi, m) in models.withIndex()) {
            val isFallback = mi > 0
            // Primary model: 1 + 3 retries. Fallback models: 1 + 1 retry (taaki bahut der na lage).
            var attempt = 0
            var rateLimited = false
            while (true) {
                attempt++
                onStatus?.invoke(Status(attempt, m, isFallback, rateLimited))
                try {
                    return callOnce(m, system, turns, json)
                } catch (e: GeminiException) {
                    lastError = e
                    if (!isFallback) primaryError = e
                    Log.w(TAG, "Gemini fail model=$m attempt=$attempt kind=${e.kind} http=${e.httpCode}: ${e.detail}", e)
                    when (e.kind) {
                        GeminiException.Kind.BAD_KEY, GeminiException.Kind.LOCATION -> throw e // dobara se fayda nahi
                        GeminiException.Kind.MODEL_NOT_FOUND,
                        GeminiException.Kind.BAD_REQUEST -> break // agla model try karo
                        GeminiException.Kind.QUOTA -> {
                            // Google ki free limit (429): rokte nahi, ruk-ruk kar (backoff) apne aap dobara koshish
                            rateLimited = true
                            val qd = if (isFallback) QUOTA_FALLBACK_DELAYS_MS else QUOTA_DELAYS_MS
                            if (attempt > qd.size) break
                            delay(qd[attempt - 1])
                        }
                        GeminiException.Kind.BUSY, GeminiException.Kind.NETWORK,
                        GeminiException.Kind.EMPTY -> {
                            if (e.httpCode == 429) rateLimited = true
                            val delays = when {
                                e.httpCode == 429 -> if (isFallback) QUOTA_FALLBACK_DELAYS_MS else QUOTA_DELAYS_MS
                                isFallback -> FALLBACK_DELAYS_MS
                                else -> RETRY_DELAYS_MS
                            }
                            if (attempt > delays.size) break
                            delay(delays[attempt - 1])
                        }
                    }
                }
            }
        }
        val best = primaryError?.takeIf { it.kind != GeminiException.Kind.MODEL_NOT_FOUND } ?: lastError
        throw best ?: GeminiException(GeminiException.Kind.BUSY, 0, "no models")
    }

    private suspend fun callOnce(m: String, system: String, turns: List<Turn>, json: Boolean): String =
        withContext(Dispatchers.IO) {
            // Files ke liye JSON mein placeholder rakhte hain, phir unhe base64 mein seedha stream karte hain
            // (poori file ek saath memory mein string banakar nahi), taaki bade video/PDF par app na atke.
            val inline = ArrayList<InlineFile>()
            val body = JSONObject().apply {
                put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                val contents = JSONArray()
                turns.forEach { t ->
                    val parts = JSONArray()
                    t.files.forEach { f ->
                        val token = PLACEHOLDER_PREFIX + inline.size + PLACEHOLDER_SUFFIX
                        inline += f
                        parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", f.mime).put("data", token)))
                    }
                    if (t.text.isNotBlank() || parts.length() == 0) parts.put(JSONObject().put("text", t.text.ifBlank { " " }))
                    contents.put(JSONObject().put("role", t.role).put("parts", parts))
                }
                put("contents", contents)
                val cfg = JSONObject().put("temperature", 0.6)
                if (json) cfg.put("responseMimeType", "application/json")
                put("generationConfig", cfg)
            }
            val segments = buildSegments(body.toString(), inline)
            var conn: HttpURLConnection? = null
            try {
                val url = URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/" +
                        URLEncoder.encode(m, "UTF-8") + ":generateContent"
                )
                val total = segments.sumOf { it.length() }
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = if (inline.isEmpty()) 60000 else 180000
                    doOutput = true
                    setFixedLengthStreamingMode(total)
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                conn.outputStream.buffered(64 * 1024).use { os -> segments.forEach { it.writeTo(os) } }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code !in 200..299) throw classifyHttp(code, text)
                val root = runCatching { JSONObject(text) }.getOrNull()
                    ?: throw GeminiException(GeminiException.Kind.EMPTY, code, "bad json")
                val cands = root.optJSONArray("candidates")
                if (cands == null || cands.length() == 0) {
                    throw GeminiException(GeminiException.Kind.EMPTY, code, "no candidates: " + text.take(300))
                }
                val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                    ?: throw GeminiException(GeminiException.Kind.EMPTY, code, "no parts: " + text.take(300))
                val out = buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
                if (out.isBlank()) throw GeminiException(GeminiException.Kind.EMPTY, code, "blank text")
                out
            } catch (e: GeminiException) {
                throw e
            } catch (e: IOException) {
                // Timeout, "Software caused connection abort", UnknownHost, SSL waghera
                throw GeminiException(GeminiException.Kind.NETWORK, 0, e.javaClass.simpleName + ": " + e.message, e)
            } finally {
                conn?.disconnect()
            }
        }

    /** Request body ke tukde: saada JSON text ya file ka base64. */
    private sealed class Segment {
        abstract fun length(): Long
        abstract fun writeTo(os: java.io.OutputStream)

        class Text(val bytes: ByteArray) : Segment() {
            override fun length() = bytes.size.toLong()
            override fun writeTo(os: java.io.OutputStream) = os.write(bytes)
        }

        class FileB64(val file: java.io.File) : Segment() {
            override fun length() = base64Length(file.length())
            override fun writeTo(os: java.io.OutputStream) {
                // Base64 encoder stream ko close karna zaroori hai (padding likhne ke liye), par asli stream band nahi honi chahiye
                val guard = object : java.io.FilterOutputStream(os) {
                    override fun write(b: ByteArray, off: Int, len: Int) = os.write(b, off, len)
                    override fun close() { flush() }
                }
                java.util.Base64.getEncoder().wrap(guard).use { enc ->
                    file.inputStream().use { it.copyTo(enc, 48 * 1024) }
                }
            }
        }
    }

    private fun buildSegments(json: String, inline: List<InlineFile>): List<Segment> {
        if (inline.isEmpty()) return listOf(Segment.Text(json.toByteArray(Charsets.UTF_8)))
        val out = ArrayList<Segment>()
        var rest = json
        inline.forEachIndexed { i, f ->
            val token = PLACEHOLDER_PREFIX + i + PLACEHOLDER_SUFFIX
            val idx = rest.indexOf(token)
            if (idx < 0) throw GeminiException(GeminiException.Kind.BAD_REQUEST, 0, "placeholder missing")
            out += Segment.Text(rest.substring(0, idx).toByteArray(Charsets.UTF_8))
            val file = java.io.File(f.path)
            if (!file.exists()) throw FileGoneException(file.name)
            out += Segment.FileB64(file)
            rest = rest.substring(idx + token.length)
        }
        out += Segment.Text(rest.toByteArray(Charsets.UTF_8))
        return out
    }

    companion object {
        fun classifyHttp(code: Int, body: String): GeminiException {
            val err = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
            val msg = err?.optString("message").orEmpty()
            val status = err?.optString("status").orEmpty()
            val low = (msg + " " + status + " " + body.take(500)).lowercase()
            val kind = when {
                low.contains("api key not valid") || low.contains("api_key_invalid") ||
                    low.contains("api key expired") || code == 401 || code == 403 ||
                    status == "PERMISSION_DENIED" || status == "UNAUTHENTICATED" -> GeminiException.Kind.BAD_KEY
                low.contains("location is not supported") -> GeminiException.Kind.LOCATION
                code == 404 || status == "NOT_FOUND" -> GeminiException.Kind.MODEL_NOT_FOUND
                code == 429 && (low.contains("per day") || low.contains("perday") || low.contains("daily")) ->
                    GeminiException.Kind.QUOTA
                code == 429 || code == 500 || code == 502 || code == 503 || code == 504 ||
                    low.contains("overloaded") || low.contains("high demand") || low.contains("unavailable") ||
                    low.contains("try again later") -> GeminiException.Kind.BUSY
                code == 400 -> GeminiException.Kind.BAD_REQUEST
                else -> GeminiException.Kind.BUSY
            }
            return GeminiException(kind, code, "HTTP $code $status: $msg")
        }

        private const val TAG = "AIWorker"
        const val DEFAULT_PRIMARY = "gemini-flash-lite-latest"
        /** Primary fail ho to inhe kram se try karte hain. */
        val FALLBACK_MODELS = listOf("gemini-flash-lite-latest", "gemini-2.5-flash", "gemini-flash-latest")
        private val RETRY_DELAYS_MS = longArrayOf(1000, 3000, 6000)
        private val FALLBACK_DELAYS_MS = longArrayOf(1000)
        /** 429 / free limit: zyada der ruk kar (5s, 15s, 30s) dobara. */
        private val QUOTA_DELAYS_MS = longArrayOf(5000, 15000, 30000)
        private val QUOTA_FALLBACK_DELAYS_MS = longArrayOf(10000)
        private const val PLACEHOLDER_PREFIX = "@@AIW_INLINE_"
        private const val PLACEHOLDER_SUFFIX = "@@"

        /** n bytes ka base64 (padding ke saath) kitna lamba hoga. */
        fun base64Length(n: Long): Long = ((n + 2) / 3) * 4
    }
}

/** Gemini ki galti, saaf category ke saath. User ko [AiErrors.friendly] se aasaan bhasha mein dikhate hain. */
class GeminiException(
    val kind: Kind,
    val httpCode: Int,
    val detail: String,
    cause: Throwable? = null
) : IOException(detail, cause) {
    enum class Kind { BUSY, NETWORK, BAD_KEY, QUOTA, LOCATION, MODEL_NOT_FOUND, BAD_REQUEST, EMPTY }
}

/** Attachment ki file phone se mit gayi (cache saaf karne par). */
class FileGoneException(val fileName: String) : IllegalStateException("attachment file missing: $fileName")
