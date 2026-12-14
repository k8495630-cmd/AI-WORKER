package com.aiworker.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Theme, bhasha, model jaisi normal settings. */
class SettingsStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(prefs.getString("theme", "system") ?: "system")
    val theme: StateFlow<String> = _theme
    fun setTheme(v: String) { prefs.edit().putString("theme", v).apply(); _theme.value = v }

    private val _lang = MutableStateFlow(prefs.getString("lang", "hi") ?: "hi")
    val lang: StateFlow<String> = _lang
    fun setLang(v: String) { prefs.edit().putString("lang", v).apply(); _lang.value = v }

    var model: String
        get() = prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = prefs.edit().putString("model", v.trim().ifEmpty { DEFAULT_MODEL }).apply()

    var speakReplies: Boolean
        get() = prefs.getBoolean("speak", false)
        set(v) { prefs.edit().putBoolean("speak", v).apply(); runCatching { _voiceReply.value = v } }

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(v) = prefs.edit().putString("user_name", v.trim()).apply()

    /** v3: AI agent progress bol kar sunaye */
    private val _speakProgress = MutableStateFlow(prefs.getBoolean("speak_progress", true))
    val speakProgressFlow: StateFlow<Boolean> = _speakProgress
    var speakProgress: Boolean
        get() = _speakProgress.value
        set(v) { prefs.edit().putBoolean("speak_progress", v).apply(); _speakProgress.value = v }

    /** Task ke dauraan "ruko"/"stop" sunte raho (mic) */
    private val _voiceStop = MutableStateFlow(prefs.getBoolean("voice_stop", false))
    val voiceStopFlow: StateFlow<Boolean> = _voiceStop
    var voiceStop: Boolean
        get() = _voiceStop.value
        set(v) { prefs.edit().putBoolean("voice_stop", v).apply(); _voiceStop.value = v }

    /** Mic se bola gaya kaam turant shuru ho */
    var voiceAutoStart: Boolean
        get() = prefs.getBoolean("voice_auto_start", true)
        set(v) = prefs.edit().putBoolean("voice_auto_start", v).apply()

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean("notifications", true)
        set(v) = prefs.edit().putBoolean("notifications", v).apply()

    /** Sirf user ki anumati par AI pasand yaad rakhe */
    private val _memory = MutableStateFlow(prefs.getBoolean("memory_enabled", false))
    val memoryFlow: StateFlow<Boolean> = _memory
    var memoryEnabled: Boolean
        get() = _memory.value
        set(v) { prefs.edit().putBoolean("memory_enabled", v).apply(); _memory.value = v }

    var maxSteps: Int
        get() = prefs.getInt("max_steps", 25).coerceIn(5, 150)
        set(v) = prefs.edit().putInt("max_steps", v.coerceIn(5, 150)).apply()

    // ---------------- v4 ----------------

    /** Jawab ki bhasha: "auto" = user jis bhasha mein likhe usi mein. Warna Languages ka code. */
    private val _replyLang = MutableStateFlow(prefs.getString("reply_lang", "auto") ?: "auto")
    val replyLangFlow: StateFlow<String> = _replyLang
    var replyLang: String
        get() = _replyLang.value
        set(v) { prefs.edit().putString("reply_lang", v).apply(); _replyLang.value = v }

    /** Bolkar likhne (mic) ki bhasha — 20 mein se ek code. */
    private val _sttLang = MutableStateFlow(prefs.getString("stt_lang", "hi") ?: "hi")
    val sttLangFlow: StateFlow<String> = _sttLang
    var sttLang: String
        get() = _sttLang.value
        set(v) { prefs.edit().putString("stt_lang", v).apply(); _sttLang.value = v }

    /** Chuni hui TTS awaaz ka naam ("" = default). */
    var ttsVoice: String
        get() = prefs.getString("tts_voice", "") ?: ""
        set(v) = prefs.edit().putString("tts_voice", v).apply()

    /** Chat ke jawab bolkar sunao (flow, chat screen ke button ke liye). */
    private val _voiceReply = MutableStateFlow(prefs.getBoolean("speak", false))
    val voiceReplyFlow: StateFlow<Boolean> = _voiceReply
    fun setVoiceReply(v: Boolean) { prefs.edit().putBoolean("speak", v).apply(); _voiceReply.value = v }

    /** Live voice mode: jawab bolne ke baad apne aap phir sunna. */
    var liveAutoListen: Boolean
        get() = prefs.getBoolean("live_auto_listen", true)
        set(v) = prefs.edit().putBoolean("live_auto_listen", v).apply()

    /** Chat se website/form wale kaam AI agent ko apne aap dena. */
    var chatAgentRouting: Boolean
        get() = prefs.getBoolean("chat_agent_routing", true)
        set(v) = prefs.edit().putBoolean("chat_agent_routing", v).apply()

    /** v4.1: FREE web search (Gemini + Google Search grounding). Default chalu. */
    private val _webSearch = MutableStateFlow(prefs.getBoolean("web_search", true))
    val webSearchFlow: StateFlow<Boolean> = _webSearch
    var webSearchEnabled: Boolean
        get() = _webSearch.value
        set(v) { prefs.edit().putBoolean("web_search", v).apply(); _webSearch.value = v }

    /** Aakhri khuli conversation. */
    var lastConversationId: Long
        get() = prefs.getLong("last_conversation", 0L)
        set(v) = prefs.edit().putLong("last_conversation", v).apply()

    fun clear() {
        prefs.edit().clear().apply()
        _theme.value = "system"; _lang.value = "hi"
        _speakProgress.value = true; _voiceStop.value = false; _memory.value = false
        _replyLang.value = "auto"; _sttLang.value = "hi"; _voiceReply.value = false
        _webSearch.value = true
    }

    companion object { const val DEFAULT_MODEL = com.aiworker.app.ai.GeminiClient.DEFAULT_PRIMARY }
}
