package com.aiworker.app.ai

import org.json.JSONObject

/**
 * AI dimaag: user ki baat samajh kar steps aur actions banata hai.
 * API key na ho to simple offline samajh (rule-based) se kaam chalata hai.
 */
class Agent(private val client: GeminiClient?) {

    private val system = """
        You are AI WORKER, a helpful personal assistant inside an Android app for an Indian user.
        Understand Hindi, English and Hinglish (Hindi written in Roman letters). Reply in the same
        language style the user used, short and friendly.
        Break the user's request into simple steps. When the request needs a phone action, add it
        to "actions". Supported action types only:
          {"type":"open_app","app":"<app name as shown on phone, e.g. Instagram, Chrome, YouTube>"}
          {"type":"open_url","url":"https://..."}
          {"type":"web_search","query":"..."}
          {"type":"reminder","title":"...","message":"...","delay_minutes":<number or 0>,
           "hour":<0-23 or null>,"minute":<0-59 or null>,"repeat":"ONCE|DAILY|WEEKLY"}
          {"type":"dial","number":"..."}
        Never invent personal information. Never ask for passwords or OTP. Never claim an action
        is done; the app asks the user before doing it. For things you cannot do (sending money,
        posting without approval, solving CAPTCHA), explain the safe manual way.
        Always answer ONLY with JSON: {"reply":"...","steps":["..."],"actions":[...]}
    """.trimIndent()

    suspend fun handle(
        history: List<GeminiClient.Turn>,
        message: String,
        onStatus: ((GeminiClient.Status) -> Unit)? = null
    ): AgentResult {
        if (client == null) return offline(message)
        val raw = client.generate(system, normalize(history + GeminiClient.Turn("user", message)), json = true, onStatus = onStatus)
        return parse(raw)
    }

    /** Gemini ko user/model baari-baari chahiye: same role wale turns jod do, shuru 'user' se. */
    private fun normalize(turns: List<GeminiClient.Turn>): List<GeminiClient.Turn> {
        val out = mutableListOf<GeminiClient.Turn>()
        for (t in turns) {
            if (out.isEmpty() && t.role != "user") continue
            if (out.isNotEmpty() && out.last().role == t.role) {
                out[out.size - 1] = GeminiClient.Turn(t.role, out.last().text + "\n" + t.text)
            } else out += t
        }
        return out
    }

    private fun parse(raw: String): AgentResult {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = runCatching { JSONObject(cleaned) }.getOrNull()
            ?: return AgentResult(raw.trim(), emptyList(), emptyList())
        val steps = mutableListOf<String>()
        obj.optJSONArray("steps")?.let { for (i in 0 until it.length()) steps += it.optString(i) }
        val actions = mutableListOf<AgentAction>()
        obj.optJSONArray("actions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                when (a.optString("type")) {
                    "open_app" -> a.optString("app").takeIf { it.isNotBlank() }?.let { actions += AgentAction.OpenApp(it) }
                    "open_url" -> a.optString("url").takeIf { it.startsWith("http") }?.let { actions += AgentAction.OpenUrl(it) }
                    "web_search" -> a.optString("query").takeIf { it.isNotBlank() }?.let { actions += AgentAction.WebSearch(it) }
                    "dial" -> a.optString("number").takeIf { it.isNotBlank() }?.let { actions += AgentAction.Dial(it) }
                    "reminder" -> actions += AgentAction.Reminder(
                        title = a.optString("title", "Reminder").ifBlank { "Reminder" },
                        message = a.optString("message", ""),
                        delayMinutes = a.optLong("delay_minutes", 0),
                        atHour = if (a.isNull("hour") || !a.has("hour")) null else a.optInt("hour"),
                        atMinute = if (a.isNull("minute") || !a.has("minute")) null else a.optInt("minute"),
                        repeat = a.optString("repeat", "ONCE").uppercase().let {
                            if (it in listOf("ONCE", "DAILY", "WEEKLY")) it else "ONCE"
                        }
                    )
                }
            }
        }
        return AgentResult(obj.optString("reply", ""), steps, actions)
    }

    /** Bina API key ke basic commands (v4 chat bhi isi ko istemal karta hai). */
    fun offlineResult(message: String): AgentResult = offline(message)

    /** Bina internet/API key ke basic commands. */
    private fun offline(message: String): AgentResult {
        val m = message.lowercase().trim()
        val openWords = listOf("kholo", "khol do", "open", "खोलो", "चालू करो", "chalu karo", "start")
        if (openWords.any { m.contains(it) }) {
            var name = m
            openWords.forEach { name = name.replace(it, "") }
            name = name.replace("app", "").replace("ko", "").replace("को", "").trim()
            if (name.isNotEmpty()) {
                return AgentResult(
                    "Theek hai, $name kholne ki koshish karta hoon.",
                    listOf("Phone mein '$name' app dhoondhna", "App kholna"),
                    listOf(AgentAction.OpenApp(name))
                )
            }
        }
        if (m.startsWith("search") || m.contains("dhoondo") || m.contains("खोजो")) {
            val q = m.replace("search", "").replace("dhoondo", "").replace("खोजो", "").trim()
            return AgentResult("Google pe search kar raha hoon.", listOf("Chrome mein search"), listOf(AgentAction.WebSearch(q)))
        }
        return AgentResult(
            "Abhi AI dimaag juda nahi hai. Settings mein free Gemini API key daaliye. " +
                "Tab tak main 'Instagram kholo' ya 'search mausam Jaipur' jaise commands samajh sakta hoon.",
            emptyList(), emptyList()
        )
    }
}
