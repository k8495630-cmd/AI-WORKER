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
        set(v) = prefs.edit().putBoolean("speak", v).apply()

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
        get() = prefs.getInt("max_steps", 25).coerceIn(5, 40)
        set(v) = prefs.edit().putInt("max_steps", v.coerceIn(5, 40)).apply()

    fun clear() {
        prefs.edit().clear().apply()
        _theme.value = "system"; _lang.value = "hi"
        _speakProgress.value = true; _voiceStop.value = false; _memory.value = false
    }

    companion object { const val DEFAULT_MODEL = com.aiworker.app.ai.GeminiClient.DEFAULT_PRIMARY }
}
