package com.aiworker.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.ai.AgentAction
import com.aiworker.app.ai.AiErrors
import com.aiworker.app.ai.ChatActionPolicy
import com.aiworker.app.ai.ChatBrain
import com.aiworker.app.ai.ChatDecision
import com.aiworker.app.ai.FileGoneException
import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.ai.WebAnswerer
import com.aiworker.app.ai.WebSearch
import com.aiworker.app.ai.WebSearchClient
import com.aiworker.app.attach.AttachKind
import com.aiworker.app.attach.AttachResult
import com.aiworker.app.attach.Attachment
import com.aiworker.app.attach.AttachmentProcessor
import com.aiworker.app.attach.AttachmentRules
import com.aiworker.app.data.ChatMessageEntity
import com.aiworker.app.data.ConversationEntity
import com.aiworker.app.data.TaskHistoryEntity
import com.aiworker.app.util.ActionExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** Naya jawab (id taaki same text dobara aaye to bhi TTS chale). */
data class ChatReply(val id: Long, val text: String)

/**
 * v4 chat: kai conversations, attachments (Gemini multimodal), Gemini ka faisla
 * (chat / agent task / phone actions), sirf paise wale kaam par manzoori.
 */
const val KIND_SOURCES = "sources"

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val core = app as AiWorkerApp
    private val chatDao get() = core.db.chat()
    private val convDao get() = core.db.conversations()

    /** 0 = nayi chat (pehla sandesh bhejne par banti hai). */
    val conversationId = MutableStateFlow(core.settings.lastConversationId)

    val messages: StateFlow<List<ChatMessageEntity>> = conversationId
        .flatMapLatest { id -> if (id <= 0) flowOf(emptyList()) else core.db.chat().forConversation(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val conversation: StateFlow<ConversationEntity?> = conversationId
        .flatMapLatest { id -> if (id <= 0) flowOf(null) else core.db.conversations().flow(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val searchQuery = MutableStateFlow("")
    val conversations: StateFlow<List<ConversationEntity>> = searchQuery
        .flatMapLatest { q -> if (q.isBlank()) core.db.conversations().all() else core.db.conversations().search(q.trim()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Bhejne se pehle judi files (chips). */
    val attachments = MutableStateFlow<List<Attachment>>(emptyList())
    val attaching = MutableStateFlow(false)

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Chhote Hindi sandesh (Toast). */
    val notices: SharedFlow<String> = _notices

    val busy = MutableStateFlow(false)
    val progress = MutableStateFlow("")
    /** Paise wale actions jo user ki "Haan" ka intezaar kar rahe hain */
    val pending = MutableStateFlow<List<AgentAction>>(emptyList())
    private var pendingConversation = 0L
    val lastReply = MutableStateFlow<ChatReply?>(null)
    /** v4.1: composer ka 🌐 button — har sawal par web search (jab tak band na karo). */
    val forceWeb = MutableStateFlow(false)
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val id = conversationId.value
            if (id > 0 && convDao.byId(id) == null) setConversation(0)
        }
    }

    private fun client(): GeminiClient? {
        val key = core.secure.apiKey
        return if (key.isBlank()) null else GeminiClient(key, core.settings.model)
    }

    fun notice(text: String) { _notices.tryEmit(text) }

    private fun setConversation(id: Long) {
        conversationId.value = id
        core.settings.lastConversationId = id
    }

    // ---------------- Conversations ----------------

    fun newChat() {
        if (busy.value) stop()
        setConversation(0)
        pending.value = emptyList()
    }

    fun openConversation(id: Long) {
        if (id == conversationId.value) return
        if (busy.value) stop()
        pending.value = emptyList()
        setConversation(id)
    }

    fun rename(id: Long, title: String) {
        val t = title.trim().take(80)
        if (t.isEmpty()) return
        viewModelScope.launch { convDao.rename(id, t) }
    }

    fun togglePin(c: ConversationEntity) = viewModelScope.launch { convDao.setPinned(c.id, !c.pinned) }

    fun deleteConversation(id: Long) = viewModelScope.launch {
        val paths = chatDao.attachmentJsonIn(id).flatMap { Attachment.listFromJson(it) }.map { it.path }
        chatDao.deleteConversation(id)
        convDao.delete(id)
        AttachmentProcessor.deletePaths(paths)
        if (conversationId.value == id) setConversation(0)
    }

    fun deleteAllConversations() = viewModelScope.launch {
        if (busy.value) stop()
        chatDao.clear()
        convDao.clear()
        AttachmentProcessor.deleteUnreferenced(getApplication(), attachments.value.map { it.path }.toSet())
        setConversation(0)
    }

    /** Purana naam (Settings) — saari chat mitao. */
    fun clearChat() = deleteAllConversations()

    private suspend fun ensureConversation(firstText: String, atts: List<Attachment>): Long {
        val cur = conversationId.value
        if (cur > 0 && convDao.byId(cur) != null) return cur
        val title = firstText.lines().firstOrNull { it.isNotBlank() }?.trim()?.take(40)
            ?: atts.firstOrNull()?.name?.take(40) ?: "नई चैट"
        val id = convDao.insert(ConversationEntity(title = title))
        setConversation(id)
        return id
    }

    // ---------------- Attachments ----------------

    private fun addAttachment(a: Attachment): Boolean {
        val cur = attachments.value
        val next = cur + a
        AttachmentRules.checkTotal(next)?.let {
            notice(it)
            AttachmentProcessor.deletePaths(listOf(a.path))
            return false
        }
        attachments.value = next
        return true
    }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            attaching.value = true
            try {
                for (u in uris) {
                    when (val r = AttachmentProcessor.fromUri(getApplication(), u)) {
                        is AttachResult.Ok -> if (!addAttachment(r.attachment)) break
                        is AttachResult.Error -> notice(r.messageHi)
                    }
                }
            } finally {
                attaching.value = false
            }
        }
    }

    fun addRecording(file: File) {
        when (val r = AttachmentProcessor.fromRecording(file)) {
            is AttachResult.Ok -> addAttachment(r.attachment)
            is AttachResult.Error -> { file.delete(); notice(r.messageHi) }
        }
    }

    fun addLocation(lat: Double, lng: Double, accuracy: Float?) {
        val text = AttachmentRules.locationText(lat, lng, accuracy)
        addAttachment(Attachment(AttachKind.LOCATION, "मेरी लोकेशन", "text/plain", text = text))
    }

    fun removeAttachment(a: Attachment) {
        attachments.value = attachments.value - a
        AttachmentProcessor.deletePaths(listOf(a.path))
    }

    // ---------------- Bhejna ----------------

    /** Purane sandesh ko Gemini turn mein (purani files sirf naam/text se, inline nahi). */
    private fun historyTurn(m: ChatMessageEntity): GeminiClient.Turn {
        val atts = Attachment.listFromJson(m.attachments)
        val extra = atts.joinToString("\n") {
            when (it.kind) {
                AttachKind.DOCX, AttachKind.XLSX, AttachKind.TEXT ->
                    "[Earlier attached file \"${it.name}\" — start of its text]\n${it.text.take(3000)}"
                else -> it.describeForModel()
            }
        }
        val text = listOf(m.text, extra).filter { it.isNotBlank() }.joinToString("\n")
        return GeminiClient.Turn(if (m.fromUser) "user" else "model", text)
    }

    fun toggleForceWeb() { forceWeb.value = !forceWeb.value }

    private fun currentTurn(text: String, atts: List<Attachment>): GeminiClient.Turn {
        val files = atts.filter { it.kind.inline && it.path.isNotBlank() }.map { GeminiClient.InlineFile(it.mime, it.path) }
        val desc = atts.joinToString("\n") { it.describeForModel() }
        val body = listOf(text, desc).filter { it.isNotBlank() }.joinToString("\n\n")
        return GeminiClient.Turn("user", body, files)
    }

    /**
     * Sandesh bhejo. onDone = jawab ka text (Live voice mode isi ka intezaar karta hai).
     */
    fun send(text: String, onDone: ((String) -> Unit)? = null) {
        val msg = text.trim()
        val atts = attachments.value
        if (msg.isEmpty() && atts.isEmpty()) { onDone?.invoke(""); return }
        if (busy.value || attaching.value) {
            if (attaching.value) notice("फ़ाइल तैयार हो रही है, एक पल रुकिए…")
            onDone?.invoke(""); return
        }
        AttachmentRules.checkTotal(atts)?.let { notice(it); onDone?.invoke(""); return }
        var answered = false
        fun answer(t: String) { if (!answered) { answered = true; onDone?.invoke(t) } }
        busy.value = true
        val lang = core.settings.lang.value
        progress.value = "AI सोच रहा है..."
        job = viewModelScope.launch {
            try {
                val cid = ensureConversation(msg, atts)
                attachments.value = emptyList()
                chatDao.insert(
                    ChatMessageEntity(text = msg, fromUser = true, conversationId = cid, attachments = Attachment.listToJson(atts))
                )
                convDao.touch(cid)
                val history = chatDao.lastIn(cid, 31).reversed().dropLast(1)
                    .filter { it.kind != KIND_SOURCES }.map { historyTurn(it) }
                val webOn = core.settings.webSearchEnabled && core.secure.apiKey.isNotBlank()
                val brain = ChatBrain(client(), core.settings.replyLang, webOn)
                val turn = currentTurn(msg, atts)
                val onStatus: (GeminiClient.Status) -> Unit = { st ->
                    progress.value = if (st.attempt <= 1 && !st.isFallback) "AI सोच रहा है..." else AiErrors.status(st, lang)
                }
                val reply = if (webOn && forceWeb.value) {
                    answerWithWeb(brain, history, turn, cid, webOn)
                } else {
                    val decision = brain.decide(history, turn, onStatus)
                    if (decision.mode == ChatDecision.Mode.WEB) answerWithWeb(brain, history, turn, cid, webOn)
                    else handle(decision, cid, msg)
                }
                lastReply.value = ChatReply(System.nanoTime(), reply)
                answer(reply)
            } catch (e: CancellationException) {
                answer("")
                throw e
            } catch (e: FileGoneException) {
                val err = "⚠️ फ़ाइल \"${e.fileName}\" फ़ोन से हट गई है (शायद स्टोरेज साफ़ हुआ)। फ़ाइल दोबारा जोड़कर भेजें।"
                insertModel(conversationId.value, err)
                answer(err)
            } catch (e: Exception) {
                val err = "⚠️ " + AiErrors.friendly(e, lang)
                insertModel(conversationId.value, err)
                core.db.history().insert(TaskHistoryEntity(title = msg.take(60).ifBlank { "Chat" }, detail = err, status = "FAILED"))
                answer(err)
            } finally {
                busy.value = false
                progress.value = ""
            }
        }
    }

    /** Live voice: bolo -> jawab ka text. */
    suspend fun ask(text: String): String {
        val d = CompletableDeferred<String>()
        send(text) { d.complete(it) }
        return d.await()
    }

    private suspend fun insertModel(cid: Long, text: String, kind: String = "text") {
        if (cid <= 0) return
        chatDao.insert(ChatMessageEntity(text = text, fromUser = false, conversationId = cid, kind = kind))
        convDao.touch(cid)
    }

    /** Gemini ke faisle par amal. @return jawab ka text */
    private suspend fun handle(d: ChatDecision, cid: Long, userText: String): String = when (d.mode) {
        ChatDecision.Mode.TASK -> handleTask(d, cid, userText)
        ChatDecision.Mode.ACTIONS -> handleActions(d, cid)
        ChatDecision.Mode.CHAT, ChatDecision.Mode.WEB -> { insertModel(cid, d.reply); d.reply }
    }

    /**
     * v4.1: FREE web search. User ka model kuch bhi ho, grounded call gemini-2.5-flash-lite par.
     * 429 par Hinglish sandesh + saada jawab. Sources alag "sources" message mein (chips).
     */
    private suspend fun answerWithWeb(
        brain: ChatBrain, history: List<GeminiClient.Turn>, turn: GeminiClient.Turn, cid: Long, webOn: Boolean
    ): String {
        progress.value = if (webOn) "🌐 वेब पर खोज रहा हूँ…" else "AI सोच रहा है..."
        val key = core.secure.apiKey
        val web = if (webOn && key.isNotBlank()) WebSearchClient(key) else null
        val lang = core.settings.lang.value
        val ans = WebAnswerer(web, client()).answer(WebSearch.systemPrompt(brain.langRule()), history + turn) { st ->
            progress.value = if (st.attempt <= 1 && !st.isFallback) "AI सोच रहा है..." else AiErrors.status(st, lang)
        }
        if (ans.quotaHit) notice(WebSearch.QUOTA_MSG_HI)
        insertModel(cid, ans.text)
        if (ans.sources.isNotEmpty() || ans.searchEntryHtml.isNotBlank()) {
            insertModel(cid, WebSearch.toJson(ans), kind = KIND_SOURCES)
        }
        return ans.text
    }

    private suspend fun handleTask(d: ChatDecision, cid: Long, userText: String): String {
        if (core.secure.apiKey.isNotBlank() && core.settings.chatAgentRouting) {
            val goal = d.taskGoal.ifBlank { userText }
            insertModel(cid, d.reply)
            core.chatBridge.startTask(goal, cid)
            core.db.history().insert(TaskHistoryEntity(title = goal.take(60), detail = "Chat se AI agent ko diya", status = "PENDING"))
            return d.reply
        }
        val r = d.reply + "\n\n_(वेबसाइट वाला काम अपने आप चलाने के लिए Settings → चैट history में 'वेबसाइट वाले काम चैट से AI एजेंट को दो' चालू करें।)_"
        insertModel(cid, r)
        return r
    }

    private suspend fun handleActions(d: ChatDecision, cid: Long): String {
        insertModel(cid, d.reply)
        val (direct, needApproval) = ChatActionPolicy.split(d.actions)
        for (a in direct) {
            val (ok, info) = ActionExecutor.execute(getApplication(), a)
            insertModel(cid, (if (ok) "✅ " else "❌ ") + info, kind = "status")
            core.db.history().insert(TaskHistoryEntity(title = a.describe(), detail = info, status = if (ok) "SUCCESS" else "FAILED"))
        }
        if (needApproval.isNotEmpty()) {
            pendingConversation = cid
            pending.value = needApproval
        }
        return d.reply
    }

    fun stop() {
        job?.cancel()
        busy.value = false
        progress.value = ""
        viewModelScope.launch {
            core.db.history().insert(TaskHistoryEntity(title = "Chat", detail = "User ne rok diya", status = "CANCELLED"))
        }
    }

    /** Paise wale action ki aakhri manzoori. */
    fun approve() {
        val actions = pending.value
        val cid = pendingConversation
        pending.value = emptyList()
        viewModelScope.launch {
            actions.forEach { a ->
                val (ok, info) = ActionExecutor.execute(getApplication(), a)
                insertModel(cid, (if (ok) "✅ " else "❌ ") + info, kind = "status")
                core.db.history().insert(TaskHistoryEntity(title = a.describe(), detail = info, status = if (ok) "SUCCESS" else "FAILED"))
            }
        }
    }

    fun reject() {
        val actions = pending.value
        val cid = pendingConversation
        pending.value = emptyList()
        viewModelScope.launch {
            actions.forEach {
                core.db.history().insert(TaskHistoryEntity(title = it.describe(), detail = "User ne mana kiya", status = "CANCELLED"))
            }
            insertModel(cid, "ठीक है, कुछ नहीं किया।", kind = "status")
        }
    }
}
