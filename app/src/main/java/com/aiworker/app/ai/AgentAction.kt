package com.aiworker.app.ai

/** AI jo kaam karna chahta hai. Har action user ke "Haan" ke baad hi chalta hai. */
sealed class AgentAction {
    data class OpenApp(val appName: String) : AgentAction()
    data class OpenUrl(val url: String) : AgentAction()
    data class WebSearch(val query: String) : AgentAction()
    data class Reminder(
        val title: String,
        val message: String,
        val delayMinutes: Long,
        val atHour: Int?,
        val atMinute: Int?,
        val repeat: String // ONCE, DAILY, WEEKLY
    ) : AgentAction()
    data class Dial(val number: String) : AgentAction()

    fun describe(): String = when (this) {
        is OpenApp -> "App kholna: $appName"
        is OpenUrl -> "Link kholna: $url"
        is WebSearch -> "Google search: $query"
        is Reminder -> {
            val whenTxt = if (atHour != null) "%02d:%02d".format(atHour, atMinute ?: 0) else "$delayMinutes minute baad"
            val rep = when (repeat) { "DAILY" -> ", roz"; "WEEKLY" -> ", har hafte"; else -> "" }
            "Reminder: $title ($whenTxt$rep)"
        }
        is Dial -> "Dialer kholna: $number (call aap khud karenge)"
    }
}

data class AgentResult(val reply: String, val steps: List<String>, val actions: List<AgentAction>)
