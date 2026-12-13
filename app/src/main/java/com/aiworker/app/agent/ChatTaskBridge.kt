package com.aiworker.app.agent

import com.aiworker.app.AiWorkerApp
import com.aiworker.app.data.ChatMessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat se shuru hue agent task ko chat se jodta hai: live status line (ek hi sandesh, jagah par update)
 * aur kaam khatam hone par final report chat mein. App-level (screen ghoomne/band hone par bhi chalta hai,
 * jab tak app ka process zinda hai).
 */
class ChatTaskBridge(private val app: AiWorkerApp, private val scope: CoroutineScope) {

    private data class Binding(val conversationId: Long, val messageId: Long, val phases: MutableList<String>)

    private val bindings = ConcurrentHashMap<Long, Binding>()

    init {
        scope.launch {
            app.engine.live.collect { live -> onLive(live) }
        }
    }

    fun isBound(taskId: Long?) = taskId != null && bindings.containsKey(taskId)

    fun conversationOf(taskId: Long?): Long? = taskId?.let { bindings[it]?.conversationId }

    /** Chat se naya agent task. */
    fun startTask(goal: String, conversationId: Long) {
        app.engine.startTask(goal) { taskId ->
            scope.launch {
                val first = ChatStatusLines.UNDERSTANDING
                val msgId = app.db.chat().insert(
                    ChatMessageEntity(
                        text = ChatStatusLines.render(listOf(first), 0, 0, false), fromUser = false,
                        conversationId = conversationId, kind = "status", taskId = taskId
                    )
                )
                bindings[taskId] = Binding(conversationId, msgId, mutableListOf(first))
                // Agar task itni jaldi khatam ho gaya ki live update chhoot gaya
                onLive(app.engine.live.value)
            }
        }
    }

    private suspend fun onLive(live: LiveState) {
        val id = live.taskId ?: return
        val finished = live.status?.isFinished == true || live.status == TaskStatus.PAUSED
        // Khatam hone par binding turant hatao, taaki report do baar na jaaye
        val b = (if (finished) bindings.remove(id) else bindings[id]) ?: return
        val phase = ChatStatusLines.phase(live.status, live.activity)
        val changed = b.phases.lastOrNull() != phase
        if (changed) b.phases += phase
        val msg = app.db.chat().byId(b.messageId) ?: return
        val text = ChatStatusLines.render(b.phases.takeLast(8), live.step, live.maxSteps, finished)
        if (msg.text != text) app.db.chat().update(msg.copy(text = text))
        if (finished) {
            val report = when (live.status) {
                TaskStatus.COMPLETED -> "**काम पूरा हो गया ✅**\n\n" + (live.result ?: "")
                TaskStatus.CANCELLED -> "**काम रोक दिया गया ⏹**" + (live.error?.let { "\n\n$it" } ?: "")
                else -> "**समस्या आई है ⚠️**\n\n" + (live.error ?: "काम पूरा नहीं हो पाया।") +
                    "\n\nTasks में जाकर 'Resume' या 'Retry' दबा सकते हैं।"
            }
            app.db.chat().insert(
                ChatMessageEntity(text = report.trim(), fromUser = false, conversationId = b.conversationId,
                    kind = "report", taskId = id)
            )
            app.db.conversations().touch(b.conversationId)
        }
    }
}
