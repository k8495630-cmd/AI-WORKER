package com.aiworker.app.agent

import org.json.JSONObject

/** Agent jo ek-ek karke action le sakta hai. wire = Gemini JSON mein naam. */
enum class ActionType(val wire: String) {
    OPEN_URL("open_url"),
    GOOGLE_SEARCH("google_search"),
    READ_PAGE("read_page"),
    CLICK("click"),
    TYPE("type"),
    SELECT("select"),
    SCROLL("scroll"),
    BACK("back"),
    EXTRACT("extract"),
    SCREENSHOT("screenshot"),
    ASK_USER("ask_user"),
    FINISH("finish");

    val needsElement: Boolean get() = this == CLICK || this == TYPE || this == SELECT

    companion object {
        fun from(s: String?): ActionType? {
            val k = s?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_') ?: return null
            return entries.firstOrNull { it.wire == k } ?: when (k) {
                "search", "web_search" -> GOOGLE_SEARCH
                "navigate", "goto", "open" -> OPEN_URL
                "read", "observe", "wait" -> READ_PAGE
                "input", "fill" -> TYPE
                "done", "answer", "complete" -> FINISH
                "ask" -> ASK_USER
                else -> null
            }
        }
    }
}

/** Planner ka chuna hua ek action. */
data class PlannedAction(
    val type: ActionType,
    val elementId: Int? = null,
    val text: String = "",
    val url: String = "",
    val query: String = "",
    val value: String = "",
    val direction: String = "down",
    val question: String = "",
    val answer: String = "",
    val data: String = "",
    val remember: String = "",
    val submit: Boolean = false,
    val sensitive: Boolean = false
) {
    /** Loop pakadne ke liye: same action baar-baar. */
    fun signature(): String = when (type) {
        ActionType.CLICK -> "click#$elementId"
        ActionType.TYPE -> "type#$elementId=$text"
        ActionType.SELECT -> "select#$elementId=$value"
        ActionType.OPEN_URL -> "open:$url"
        ActionType.GOOGLE_SEARCH -> "search:${query.lowercase()}"
        ActionType.SCROLL -> "scroll:$direction"
        else -> type.wire
    }

    fun describeHi(): String = when (type) {
        ActionType.OPEN_URL -> "Website khol raha hoon: ${url.take(80)}"
        ActionType.GOOGLE_SEARCH -> "Google par search: $query"
        ActionType.READ_PAGE -> "Page padh raha hoon"
        ActionType.CLICK -> "Element #$elementId par click"
        ActionType.TYPE -> "Element #$elementId mein likh raha hoon: \"${text.take(40)}\"" + if (submit) " (Enter)" else ""
        ActionType.SELECT -> "Element #$elementId mein chun raha hoon: $value"
        ActionType.SCROLL -> "Page scroll: " + when (direction) { "up" -> "upar"; "top" -> "sabse upar"; "bottom" -> "sabse neeche"; else -> "neeche" }
        ActionType.BACK -> "Pichhle page par ja raha hoon"
        ActionType.EXTRACT -> "Page se data (table/price) nikaal raha hoon"
        ActionType.SCREENSHOT -> "Screenshot le raha hoon"
        ActionType.ASK_USER -> "Aapse pooch raha hoon: ${question.take(80)}"
        ActionType.FINISH -> "Kaam poora, report bana raha hoon"
    }

    fun toJson(): String = JSONObject().apply {
        put("type", type.wire)
        elementId?.let { put("id", it) }
        if (text.isNotEmpty()) put("text", text)
        if (url.isNotEmpty()) put("url", url)
        if (query.isNotEmpty()) put("query", query)
        if (value.isNotEmpty()) put("value", value)
        if (type == ActionType.SCROLL) put("direction", direction)
        if (question.isNotEmpty()) put("question", question)
        if (answer.isNotEmpty()) put("answer", answer)
        if (data.isNotEmpty()) put("data", data)
        if (remember.isNotEmpty()) put("remember", remember)
        if (submit) put("submit", true)
        if (sensitive) put("sensitive", true)
    }.toString()
}

data class PlannerDecision(val thought: String, val progressHi: String, val action: PlannedAction)

enum class TaskStatus {
    QUEUED, RUNNING, WAITING_APPROVAL, WAITING_USER, PAUSED, PAUSED_NETWORK, COMPLETED, FAILED, CANCELLED;

    /** Abhi chal raha (ya user/network ka intezaar). */
    val isActive: Boolean get() = this == RUNNING || this == WAITING_APPROVAL || this == WAITING_USER || this == PAUSED_NETWORK
    val isFinished: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    val canResume: Boolean get() = this == PAUSED || this == PAUSED_NETWORK

    companion object {
        fun parse(s: String?): TaskStatus = entries.firstOrNull { it.name == s } ?: PAUSED
    }
}

/** Hard limits: koi task hamesha nahi chalega. */
data class TaskLimits(
    val maxSteps: Int = 25,
    val maxActiveMillis: Long = 10 * 60_000L,
    val maxConsecutiveFailures: Int = 3,
    val maxRepeats: Int = 3,
    val maxActionRetries: Int = 2,
    val maxNetworkErrors: Int = 4
)

/** Prompt mein jaane wala pichhle step ka saar. */
data class StepSummary(val index: Int, val action: String, val outcome: String, val observation: String) {
    fun line(): String = "Step $index: $action -> $outcome. ${observation.take(400)}"
}

enum class StepOutcome { OK, FAILED, BLOCKED, DENIED, USER, INFO }

data class LiveStep(val index: Int, val text: String, val outcome: StepOutcome)

/** UI ke liye live haal. */
data class LiveState(
    val taskId: Long? = null,
    val goal: String = "",
    val status: TaskStatus? = null,
    val step: Int = 0,
    val maxSteps: Int = 25,
    val activity: String = "",
    val log: List<LiveStep> = emptyList(),
    val approvalReason: String? = null,
    val approvalAction: String? = null,
    val question: String? = null,
    val handOff: Boolean = false,
    val result: String? = null,
    val error: String? = null
)
