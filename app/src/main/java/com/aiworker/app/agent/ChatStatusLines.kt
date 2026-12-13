package com.aiworker.app.agent

/**
 * Agent ke live haal ko chat ki saaf Hindi line mein badalta hai
 * (आपका आदेश समझ रहा हूँ / वेबसाइट खोल रहा हूँ / फॉर्म पढ़ रहा हूँ / जानकारी निकाल रहा हूँ / काम पूरा हो गया / समस्या आई है).
 */
object ChatStatusLines {
    const val UNDERSTANDING = "आपका आदेश समझ रहा हूँ"
    const val OPENING = "वेबसाइट खोल रहा हूँ"
    const val READING = "पेज / फॉर्म पढ़ रहा हूँ"
    const val FILLING = "फॉर्म भर रहा हूँ"
    const val CLICKING = "बटन / लिंक दबा रहा हूँ"
    const val EXTRACTING = "जानकारी निकाल रहा हूँ"
    const val DONE = "काम पूरा हो गया ✅"
    const val PROBLEM = "समस्या आई है ⚠️"
    const val STOPPED = "काम रोक दिया गया ⏹"
    const val APPROVAL = "आपकी मंज़ूरी चाहिए ✋ (पैसे का काम)"
    const val NEED_USER = "आपकी ज़रूरत है 🙋"
    const val NETWORK = "इंटरनेट का इंतज़ार कर रहा हूँ 📶"
    const val WORKING = "काम कर रहा हूँ"

    fun phase(status: TaskStatus?, activity: String): String {
        when (status) {
            TaskStatus.COMPLETED -> return DONE
            TaskStatus.FAILED -> return PROBLEM
            TaskStatus.CANCELLED -> return STOPPED
            TaskStatus.PAUSED -> return PROBLEM
            TaskStatus.WAITING_APPROVAL -> return APPROVAL
            TaskStatus.WAITING_USER -> return NEED_USER
            TaskStatus.PAUSED_NETWORK -> return NETWORK
            TaskStatus.QUEUED, null -> return UNDERSTANDING
            TaskStatus.RUNNING -> {}
        }
        val a = activity.lowercase()
        return when {
            a.contains("website khol") || a.contains("google par search") || a.contains("page dobara khol") -> OPENING
            a.contains("data") || a.contains("nikaal") || a.contains("jawab ki jaanch") || a.contains("report") -> EXTRACTING
            a.contains("likh raha") || a.contains("chun raha") -> FILLING
            a.contains("click") -> CLICKING
            a.contains("page padh") || a.contains("scroll") || a.contains("pichhle page") -> READING
            a.contains("soch raha") || a.contains("shuru") || a.isBlank() -> UNDERSTANDING
            else -> WORKING
        }
    }

    /** Chat ki status line: pahunche hue saare phase, aakhri wala chal raha. */
    fun render(phases: List<String>, step: Int, maxSteps: Int, finished: Boolean): String {
        val sb = StringBuilder()
        phases.forEachIndexed { i, p ->
            val last = i == phases.lastIndex
            val prefix = when {
                !last -> "✓ "
                finished -> ""
                else -> "… "
            }
            sb.append(prefix).append(p).append('\n')
        }
        if (!finished && step > 0) sb.append("Step $step/$maxSteps")
        return sb.toString().trim()
    }
}
