package com.aiworker.app.attach

import org.json.JSONArray
import org.json.JSONObject

/** Attachment ka prakaar. Gemini ko kaise bhejna hai ye isi se tay hota hai. */
enum class AttachKind { IMAGE, PDF, DOCX, XLSX, VIDEO, AUDIO, TEXT, LOCATION, OTHER;

    /** true = file ke bytes Gemini ko inline_data mein jaate hain. */
    val inline: Boolean get() = this == IMAGE || this == PDF || this == VIDEO || this == AUDIO
}

/**
 * Chat mein judi ek file. path = app ki apni files/attachments/ wali copy (URI nahi).
 * text = Word/Excel/text file se nikla text ya location ka vivaran.
 */
data class Attachment(
    val kind: AttachKind,
    val name: String,
    val mime: String,
    val path: String = "",
    val size: Long = 0,
    val text: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.name).put("name", name).put("mime", mime)
        .put("path", path).put("size", size).put("text", text)

    /** Gemini ko jaane wala chhota text vivaran (inline file ke saath ya uski jagah). */
    fun describeForModel(includeText: Boolean = true): String = when (kind) {
        AttachKind.LOCATION -> "[User shared location] $text"
        AttachKind.DOCX, AttachKind.XLSX, AttachKind.TEXT ->
            if (includeText) "[Attached file \"$name\" ($mime) — extracted text below]\n${text.take(AttachmentRules.MAX_TEXT_CHARS)}\n[End of \"$name\"]"
            else "[Earlier attached file \"$name\"]"
        else -> "[Attached ${kind.name.lowercase()} \"$name\" ($mime)]"
    }

    companion object {
        fun listToJson(list: List<Attachment>): String =
            if (list.isEmpty()) "" else JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(s: String?): List<Attachment> {
            if (s.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
            val out = ArrayList<Attachment>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val kind = runCatching { AttachKind.valueOf(o.optString("kind")) }.getOrDefault(AttachKind.OTHER)
                out += Attachment(kind, o.optString("name"), o.optString("mime"), o.optString("path"),
                    o.optLong("size"), o.optString("text"))
            }
            return out
        }
    }
}
