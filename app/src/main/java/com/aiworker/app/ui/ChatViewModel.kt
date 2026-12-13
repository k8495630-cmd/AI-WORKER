package com.aiworker.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.ai.Agent
import com.aiworker.app.ai.AgentAction
import com.aiworker.app.ai.AiErrors
import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.data.ChatMessageEntity
import com.aiworker.app.data.TaskHistoryEntity
import com.aiworker.app.util.ActionExecutor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val core = app as AiWorkerApp
    val messages: StateFlow<List<ChatMessageEntity>> =
        core.db.chat().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val busy = MutableStateFlow(false)
    val progress = MutableStateFlow("")
    /** Actions jo user ki "Haan" ka intezaar kar rahe hain */
    val pending = MutableStateFlow<List<AgentAction>>(emptyList())
    val lastReply = MutableStateFlow<String?>(null)
    private var job: Job? = null

    private fun client(): GeminiClient? {
        val key = core.secure.apiKey
        return if (key.isBlank()) null else GeminiClient(key, core.settings.model)
    }

    fun send(text: String) {
        val msg = text.trim()
        if (msg.isEmpty() || busy.value) return
        job = viewModelScope.launch {
            busy.value = true
            val lang = core.settings.lang.value
            progress.value = T.s(lang, "Soch raha hoon…", "Thinking…")
            core.db.chat().insert(ChatMessageEntity(text = msg, fromUser = true))
            try {
                val history = core.db.chat().last(12).reversed().dropLast(1).map {
                    GeminiClient.Turn(if (it.fromUser) "user" else "model", it.text)
                }
                val result = Agent(client()).handle(history, msg) { st ->
                    progress.value = AiErrors.status(st, lang)
                }
                val sb = StringBuilder(result.reply)
                if (result.steps.isNotEmpty()) {
                    sb.append("\n\nSteps:\n")
                    result.steps.forEachIndexed { i, s -> sb.append("${i + 1}. $s\n") }
                }
                val replyText = sb.toString().trim()
                core.db.chat().insert(ChatMessageEntity(text = replyText, fromUser = false))
                lastReply.value = result.reply
                pending.value = result.actions
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = "⚠️ " + AiErrors.friendly(e, lang)
                core.db.chat().insert(ChatMessageEntity(text = err, fromUser = false))
                core.db.history().insert(TaskHistoryEntity(title = msg.take(60), detail = err, status = "FAILED"))
            } finally {
                busy.value = false
                progress.value = ""
            }
        }
    }

    fun stop() {
        job?.cancel()
        busy.value = false
        progress.value = ""
        pending.value = emptyList()
        viewModelScope.launch {
            core.db.history().insert(TaskHistoryEntity(title = "Automation", detail = "User ne rok diya", status = "CANCELLED"))
        }
    }

    fun approve() {
        val actions = pending.value
        pending.value = emptyList()
        viewModelScope.launch {
            actions.forEachIndexed { i, a ->
                progress.value = "Step ${i + 1}/${actions.size}: ${a.describe()}"
                val (ok, info) = ActionExecutor.execute(getApplication(), a)
                core.db.chat().insert(ChatMessageEntity(text = (if (ok) "✅ " else "❌ ") + info, fromUser = false))
                core.db.history().insert(
                    TaskHistoryEntity(title = a.describe(), detail = info, status = if (ok) "SUCCESS" else "FAILED")
                )
            }
            progress.value = ""
        }
    }

    fun reject() {
        val actions = pending.value
        pending.value = emptyList()
        viewModelScope.launch {
            actions.forEach {
                core.db.history().insert(TaskHistoryEntity(title = it.describe(), detail = "User ne mana kiya", status = "CANCELLED"))
            }
            core.db.chat().insert(ChatMessageEntity(text = "Theek hai, kuch nahi kiya.", fromUser = false))
        }
    }

    fun clearChat() = viewModelScope.launch { core.db.chat().clear() }
}
