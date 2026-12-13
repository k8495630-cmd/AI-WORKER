package com.aiworker.app.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * Browser chalane ka interface. Abhi [WebViewBrowserBackend] (app ke andar WebView) hai.
 * Baad mein Playwright / cloud browser backend isi interface ko implement karke jod sakte hain,
 * agent engine mein koi badlav nahi chahiye.
 */
interface BrowserBackend {
    val name: String
    suspend fun openUrl(url: String): BrowserResult
    suspend fun snapshot(): PageSnapshot
    suspend fun click(id: Int): BrowserResult
    suspend fun type(id: Int, text: String, submit: Boolean): BrowserResult
    suspend fun select(id: Int, value: String): BrowserResult
    suspend fun scroll(direction: String): BrowserResult
    suspend fun back(): BrowserResult
    suspend fun extract(): BrowserResult
    /** data = saved image ka path */
    suspend fun screenshot(fileTag: String): BrowserResult
    fun currentUrl(): String
}

data class BrowserResult(
    val ok: Boolean,
    val message: String,
    val data: String = "",
    val retryable: Boolean = false
)

/** Page par dikhne wala ek interactive element. id = snapshot ka number. */
data class ElementInfo(
    val id: Int,
    val tag: String = "",
    val role: String = "",
    val type: String = "",
    val text: String = "",
    val label: String = "",
    val placeholder: String = "",
    val name: String = "",
    val value: String = "",
    val href: String = "",
    val options: List<String> = emptyList(),
    val isSubmit: Boolean = false,
    val inForm: Boolean = false,
    val sensitive: Boolean = false,
    val inViewport: Boolean = true,
    val checked: Boolean? = null
) {
    /** Element ke saare dikhne wale shabd ek saath (safety jaanch ke liye). */
    fun allText(): String = listOf(text, label, placeholder, name, value.takeIf { isSubmit || role == "button" } ?: "")
        .filter { it.isNotBlank() }.joinToString(" ")

    fun promptLine(): String {
        val sb = StringBuilder("[").append(id).append("] ").append(role.ifBlank { tag })
        if (type.isNotBlank() && type != role) sb.append("(").append(type).append(")")
        if (text.isNotBlank()) sb.append(" \"").append(text.take(80)).append("\"")
        if (label.isNotBlank() && label != text) sb.append(" label=\"").append(label.take(60)).append("\"")
        if (placeholder.isNotBlank()) sb.append(" placeholder=\"").append(placeholder.take(50)).append("\"")
        if (name.isNotBlank() && text.isBlank() && label.isBlank()) sb.append(" name=\"").append(name.take(40)).append("\"")
        if (value.isNotBlank() && !sensitive && !isSubmit) sb.append(" value=\"").append(value.take(40)).append("\"")
        if (href.isNotBlank()) sb.append(" href=").append(href.take(80))
        if (options.isNotEmpty()) sb.append(" options=").append(options.take(15).joinToString("|") { it.take(30) })
        if (checked != null) sb.append(if (checked) " [checked]" else " [unchecked]")
        if (isSubmit) sb.append(" {submit}")
        if (sensitive) sb.append(" {SENSITIVE: user must fill}")
        if (!inViewport) sb.append(" (scroll needed)")
        return sb.toString()
    }
}

data class PageSnapshot(
    val url: String,
    val title: String,
    val text: String,
    val elements: List<ElementInfo>,
    val scrollY: Int = 0,
    val scrollHeight: Int = 0,
    val viewportHeight: Int = 0,
    val error: String = ""
) {
    val isBlank: Boolean get() = url.isBlank() || url == "about:blank"

    companion object {
        val EMPTY = PageSnapshot("about:blank", "", "", emptyList())
    }
}

/** agent.js ke snapshot JSON ko padhta hai. Kharab JSON par crash nahi karta. */
object SnapshotParser {
    fun parse(json: String?): PageSnapshot {
        if (json.isNullOrBlank()) return PageSnapshot.EMPTY
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return PageSnapshot.EMPTY
        val els = mutableListOf<ElementInfo>()
        val arr = o.optJSONArray("elements") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val id = e.optInt("id", -1)
            if (id <= 0) continue
            val opts = mutableListOf<String>()
            e.optJSONArray("options")?.let { a -> for (j in 0 until a.length()) opts += a.optString(j) }
            els += ElementInfo(
                id = id,
                tag = e.optString("tag"),
                role = e.optString("role"),
                type = e.optString("type"),
                text = e.optString("text"),
                label = e.optString("label"),
                placeholder = e.optString("placeholder"),
                name = e.optString("name"),
                value = e.optString("value"),
                href = e.optString("href"),
                options = opts,
                isSubmit = e.optBoolean("submit", false),
                inForm = e.optBoolean("inForm", false),
                sensitive = e.optBoolean("sensitive", false),
                inViewport = e.optBoolean("inViewport", true),
                checked = if (e.has("checked") && !e.isNull("checked")) e.optBoolean("checked") else null
            )
        }
        return PageSnapshot(
            url = o.optString("url"),
            title = o.optString("title"),
            text = o.optString("text"),
            elements = els,
            scrollY = o.optInt("scrollY", 0),
            scrollHeight = o.optInt("scrollHeight", 0),
            viewportHeight = o.optInt("viewportHeight", 0)
        )
    }
}
