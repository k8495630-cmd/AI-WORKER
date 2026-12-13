package com.aiworker.app.agent

import org.json.JSONObject

/**
 * Gemini ke JSON jawab ko [PlannerDecision] mein badalta hai.
 * Code fence, aage-peeche text, string id ("12"), flat ya nested "action" sab sambhalta hai.
 * Galat/adhoora action -> [Result.Failure] (agent dobara poochta hai, crash nahi).
 */
object PlannerParser {

    sealed class Result {
        data class Success(val decision: PlannerDecision) : Result()
        data class Failure(val reason: String) : Result()
    }

    fun parse(raw: String?): Result {
        if (raw.isNullOrBlank()) return Result.Failure("empty response")
        val json = extractJson(raw) ?: return Result.Failure("no JSON object found")
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return Result.Failure("invalid JSON")
        val actionObj = root.optJSONObject("action") ?: root
        val typeStr = actionObj.optString("type").ifBlank { actionObj.optString("action") }.ifBlank { root.optString("type") }
        val type = ActionType.from(typeStr) ?: return Result.Failure("unknown action type '$typeStr'")

        val id = readId(actionObj) ?: readId(root)
        val text = str(actionObj, "text", "input", "content")
        val url = str(actionObj, "url", "link")
        val query = str(actionObj, "query", "q", "search")
        val value = str(actionObj, "value", "option")
        val direction = str(actionObj, "direction").lowercase().ifBlank { "down" }
        val question = str(actionObj, "question", "message")
        val answer = str(actionObj, "answer", "report", "final_answer", "result").ifBlank { root.optString("answer") }
        val data = anyToText(actionObj, "data")
        val remember = str(actionObj, "remember")
        val submit = actionObj.optBoolean("submit", false) || actionObj.optBoolean("press_enter", false)
        val sensitive = actionObj.optBoolean("sensitive", false) || root.optBoolean("sensitive", false)

        if (type.needsElement && id == null) return Result.Failure("${type.wire} needs element id")
        val action = when (type) {
            ActionType.OPEN_URL -> {
                val u = normalizeUrl(url) ?: return Result.Failure("open_url needs a valid url")
                PlannedAction(type, url = u, sensitive = sensitive)
            }
            ActionType.GOOGLE_SEARCH -> {
                val q = query.ifBlank { text }
                if (q.isBlank()) return Result.Failure("google_search needs query")
                PlannedAction(type, query = q.take(300))
            }
            ActionType.TYPE -> {
                if (text.isEmpty() && value.isEmpty()) return Result.Failure("type needs text")
                PlannedAction(type, elementId = id, text = text.ifEmpty { value }.take(2000), submit = submit, sensitive = sensitive)
            }
            ActionType.SELECT -> {
                val v = value.ifBlank { text }
                if (v.isBlank()) return Result.Failure("select needs value")
                PlannedAction(type, elementId = id, value = v, sensitive = sensitive)
            }
            ActionType.CLICK -> PlannedAction(type, elementId = id, sensitive = sensitive)
            ActionType.SCROLL -> PlannedAction(type, direction = if (direction in listOf("up", "down", "top", "bottom")) direction else "down")
            ActionType.ASK_USER -> {
                val q = question.ifBlank { text }
                if (q.isBlank()) return Result.Failure("ask_user needs question")
                PlannedAction(type, question = q.take(500))
            }
            ActionType.FINISH -> {
                val a = answer.ifBlank { text }.ifBlank { root.optString("thought") }
                if (a.isBlank()) return Result.Failure("finish needs answer")
                PlannedAction(type, answer = a.take(4000), data = data.take(4000), remember = remember.take(300))
            }
            else -> PlannedAction(type)
        }
        val thought = root.optString("thought").ifBlank { actionObj.optString("reason") }
        val progress = root.optString("progress_hi").ifBlank { root.optString("progress") }.ifBlank { action.describeHi() }
        return Result.Success(PlannerDecision(thought.take(500), progress.take(160), action))
    }

    /** Pehla '{' se aakhri '}' tak (code fence ya extra text hata kar). */
    fun extractJson(raw: String): String? {
        val s = raw.trim().removePrefix("```json").removePrefix("```JSON").removePrefix("```").removeSuffix("```").trim()
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return s.substring(start, end + 1)
    }

    fun normalizeUrl(u: String): String? {
        val t = u.trim()
        if (t.isBlank() || t.contains(' ')) return null
        val low = t.lowercase()
        return when {
            low.startsWith("https://") || low.startsWith("http://") -> t
            low.contains(":") && !low.startsWith("www.") && !Regex("^[a-z0-9.-]+:\\d+").containsMatchIn(low) -> t // javascript:, intent: -> safety gate block karega
            low.contains('.') -> "https://$t"
            else -> null
        }
    }

    private fun readId(o: JSONObject): Int? {
        for (k in listOf("id", "element_id", "elementId", "element")) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k)
            val n = when (v) {
                is Number -> v.toInt()
                is String -> v.trim().removePrefix("#").removePrefix("[").removeSuffix("]").toIntOrNull()
                else -> null
            }
            if (n != null && n > 0) return n
        }
        return null
    }

    private fun str(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (o.has(k) && !o.isNull(k)) {
                val v = o.opt(k)
                if (v is String && v.isNotBlank()) return v.trim()
                if (v is Number || v is Boolean) return v.toString()
            }
        }
        return ""
    }

    private fun anyToText(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        return when (val v = o.opt(key)) {
            is String -> v
            else -> v.toString()
        }
    }
}
