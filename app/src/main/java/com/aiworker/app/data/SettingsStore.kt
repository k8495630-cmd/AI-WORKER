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

    fun clear() = prefs.edit().clear().apply()

    companion object { const val DEFAULT_MODEL = com.aiworker.app.ai.GeminiClient.DEFAULT_PRIMARY }
}
