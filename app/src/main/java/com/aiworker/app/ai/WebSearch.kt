package com.aiworker.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Web ka ek source (link chip). */
data class WebSource(val title: String, val uri: String)

/** Google Search grounding wala Gemini jawab. */
data class GroundedAnswer(
    val text: String,
    val sources: List<WebSource>,
    /** Google ka "Search suggestions" HTML (searchEntryPoint.renderedContent). Terms ke hisaab se dikhana zaroori. */
    val searchEntryHtml: String,
    val queries: List<String>
) {
    val grounded: Boolean get() = sources.isNotEmpty() || searchEntryHtml.isNotBlank() || queries.isNotEmpty()
}

/** User ko dikhne wala aakhri web jawab. fellBack = web search nahi chala, saada jawab diya. */
data class WebAnswer(
    val text: String,
    val sources: List<WebSource> = emptyList(),
    val searchEntryHtml: String = "",
    val queries: List<String> = emptyList(),
    val fellBack: Boolean = false,
    val quotaHit: Boolean = false
)

data class HttpResult(val code: Int, val body: String)

/** HTTP POST (tests mein nakli bhi de sakte hain). */
fun interface HttpPoster {
    fun post(url: String, apiKey: String, body: String): HttpResult
}

/**
 * v4.1: FREE web search = Gemini API "Grounding with Google Search".
 * REST: POST v1beta/models/gemini-2.5-flash-lite:generateContent  body {"contents":[...],"tools":[{"google_search":{}}]}
 * Jawab mein candidates[0].groundingMetadata { webSearchQueries, searchEntryPoint.renderedContent, groundingChunks[].web{uri,title} }.
 * User ka chuna chat model kuch bhi ho, web search hamesha [MODEL] se (free tier mein grounding).
 */
object WebSearch {
    const val MODEL = "gemini-2.5-flash-lite"
    const val QUOTA_MSG_HI = "Aaj ki free web search limit bhar gayi, normal jawab de raha hoon"
    const val MAX_SOURCES = 8

    fun endpoint(model: String = MODEL): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    /** Grounded request ka JSON. Note: google_search ke saath JSON response mode nahi lagate. */
    fun buildRequest(system: String, turns: List<GeminiClient.Turn>): JSONObject = JSONObject().apply {
        if (system.isNotBlank()) {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        }
        val contents = JSONArray()
        ChatBrain.normalize(turns).forEach { t ->
            contents.put(
                JSONObject().put("role", t.role)
                    .put("parts", JSONArray().put(JSONObject().put("text", t.text.ifBlank { " " })))
            )
        }
        put("contents", contents)
        put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        put("generationConfig", JSONObject().put("temperature", 0.4))
    }

    /** Gemini ka jawab padho: text + sources + search suggestions. */
    fun parse(body: String): GroundedAnswer {
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw GeminiException(GeminiException.Kind.EMPTY, 200, "bad json")
        val cand = root.optJSONArray("candidates")?.optJSONObject(0)
            ?: throw GeminiException(GeminiException.Kind.EMPTY, 200, "no candidates: " + body.take(300))
        val parts = cand.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            if (parts != null) for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                append(p.optString("text"))
            }
        }.trim()
        if (text.isBlank()) throw GeminiException(GeminiException.Kind.EMPTY, 200, "blank text")
        val gm = cand.optJSONObject("groundingMetadata")
        val sources = ArrayList<WebSource>()
        val seen = HashSet<String>()
        gm?.optJSONArray("groundingChunks")?.let { chunks ->
            for (i in 0 until chunks.length()) {
                val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                val uri = web.optString("uri").trim()
                if (!uri.startsWith("http") || !seen.add(uri)) continue
                val title = web.optString("title").trim().ifBlank { hostOf(uri) }
                sources += WebSource(title, uri)
                if (sources.size >= MAX_SOURCES) break
            }
        }
        val entry = gm?.optJSONObject("searchEntryPoint")?.optString("renderedContent").orEmpty()
        val queries = ArrayList<String>()
        gm?.optJSONArray("webSearchQueries")?.let { q ->
            for (i in 0 until q.length()) q.optString(i).trim().takeIf { it.isNotEmpty() }?.let { queries += it }
        }
        return GroundedAnswer(text, sources, entry, queries)
    }

    fun hostOf(uri: String): String =
        runCatching { URL(uri).host.removePrefix("www.") }.getOrNull()?.ifBlank { null } ?: uri.take(40)

    /** Chat message (kind="sources") mein rakhne ke liye. */
    fun toJson(a: WebAnswer): String = JSONObject().apply {
        put("sources", JSONArray().apply { a.sources.forEach { put(JSONObject().put("title", it.title).put("uri", it.uri)) } })
        put("entry", a.searchEntryHtml)
        put("queries", JSONArray(a.queries))
    }.toString()

    fun fromJson(s: String): WebAnswer {
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return WebAnswer("")
        val src = ArrayList<WebSource>()
        o.optJSONArray("sources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                val uri = x.optString("uri")
                if (uri.startsWith("http")) src += WebSource(x.optString("title").ifBlank { hostOf(uri) }, uri)
            }
        }
        val q = ArrayList<String>()
        o.optJSONArray("queries")?.let { arr -> for (i in 0 until arr.length()) q += arr.optString(i) }
        return WebAnswer("", src, o.optString("entry"), q)
    }

    /** Web jawab ke liye system prompt (saada text/Markdown, JSON nahi). */
    fun systemPrompt(langRule: String): String = """
You are AI WORKER, a helpful personal AI assistant inside an Android app for an Indian user.
$langRule
Use Google Search to answer with fresh, current, accurate information. Give the direct answer first
(numbers, dates, names), then a few short helpful lines. Mention the date/time the information is for when it matters.
You may use simple Markdown (**bold**, bullet lists, simple tables). Keep it short and clear.
Never invent facts; if search results disagree or are unclear, say so briefly.
Never ask for passwords, OTP, PIN, CVV or card numbers.
""".trimIndent()

    /** Default HTTP (HttpURLConnection). */
    val DefaultPoster = HttpPoster { url, apiKey, body ->
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 60000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            HttpResult(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } finally {
            conn?.disconnect()
        }
    }
}

/** Ek grounded call (gemini-2.5-flash-lite + google_search). */
class WebSearchClient(
    private val apiKey: String,
    private val poster: HttpPoster = WebSearch.DefaultPoster,
    private val model: String = WebSearch.MODEL
) {
    suspend fun search(system: String, turns: List<GeminiClient.Turn>): GroundedAnswer = withContext(Dispatchers.IO) {
        val body = WebSearch.buildRequest(system, turns).toString()
        val res = try {
            poster.post(WebSearch.endpoint(model), apiKey, body)
        } catch (e: IOException) {
            throw GeminiException(GeminiException.Kind.NETWORK, 0, e.javaClass.simpleName + ": " + e.message, e)
        }
        if (res.code !in 200..299) throw GeminiClient.classifyHttp(res.code, res.body)
        WebSearch.parse(res.body)
    }
}

/**
 * Web jawab + fallback:
 *  - web search chala -> jawab + sources
 *  - 429 / free limit -> "Aaj ki free web search limit bhar gayi…" + saada (ungrounded) jawab
 *  - koi aur gadbad (model/400/network) -> chupchaap saada jawab
 *  - galat API key / location -> error upar (saada jawab bhi nahi chalega)
 */
class WebAnswerer(private val web: WebSearchClient?, private val plain: LlmClient?) {

    suspend fun answer(
        system: String,
        turns: List<GeminiClient.Turn>,
        onStatus: ((GeminiClient.Status) -> Unit)? = null
    ): WebAnswer {
        var quota = false
        if (web != null) {
            try {
                val g = web.search(system, turns)
                return WebAnswer(g.text, g.sources, g.searchEntryHtml, g.queries)
            } catch (e: GeminiException) {
                when {
                    isQuota(e) -> quota = true
                    e.kind == GeminiException.Kind.BAD_KEY || e.kind == GeminiException.Kind.LOCATION -> throw e
                    else -> Unit
                }
            }
        }
        val c = plain ?: throw GeminiException(GeminiException.Kind.BAD_KEY, 0, "no client")
        val txt = c.generate(system, ChatBrain.normalize(turns), json = false, onStatus = onStatus).trim()
        val text = if (quota) "_${WebSearch.QUOTA_MSG_HI}_\n\n$txt" else txt
        return WebAnswer(text, fellBack = true, quotaHit = quota)
    }

    companion object {
        fun isQuota(e: GeminiException): Boolean = e.httpCode == 429 || e.kind == GeminiException.Kind.QUOTA
    }
}
