package com.aiworker.app.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Phone mein installed TTS awaaz (Settings mein chunne ke liye). */
data class VoiceOption(val name: String, val localeTag: String, val label: String)

/**
 * Jawab aur task progress bol kar sunane ke liye (Text-to-Speech). App-level ek hi instance.
 * v4: awaaz chunna (installed voices), bhasha ke hisaab se locale, bolna khatam hone ka intezaar (live voice).
 */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    @Volatile private var ready = false
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking

    /** Settings mein chuni awaaz ka naam ("" = bhasha ke hisaab se default). */
    @Volatile var preferredVoice: String = ""

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { _speaking.value = true }
            override fun onDone(utteranceId: String?) { finish(utteranceId) }
            @Deprecated("old api") override fun onError(utteranceId: String?) { finish(utteranceId) }
            override fun onError(utteranceId: String?, errorCode: Int) { finish(utteranceId) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { finish(utteranceId) }
        })
    }

    private fun finish(id: String?) {
        _speaking.value = false
        id?.let { waiting.remove(it)?.complete(Unit) }
    }

    val isReady: Boolean get() = ready

    fun voices(): List<VoiceOption> {
        if (!ready) return emptyList()
        val list: Set<Voice> = runCatching { tts.voices }.getOrNull() ?: return emptyList()
        return list.filter { v -> v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
            .map { v ->
                val loc = v.locale
                VoiceOption(v.name, loc.toLanguageTag(),
                    loc.getDisplayName(Locale("en")) + " • " + v.name.substringAfterLast('#').take(30) +
                        if (v.isNetworkConnectionRequired) " (online)" else "")
            }
            .sortedWith(compareBy({ !it.localeTag.endsWith("IN") }, { it.label }))
    }

    private fun prepare(lang: String) {
        val pv = preferredVoice
        val chosen = if (pv.isNotBlank()) runCatching { tts.voices?.firstOrNull { it.name == pv } }.getOrNull() else null
        if (chosen != null) {
            tts.voice = chosen
        } else {
            val loc = Languages.locale(lang)
            val r = tts.setLanguage(loc)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.language = Locale("hi", "IN")
            }
        }
    }

    fun speak(text: String, lang: String) {
        if (!ready || text.isBlank()) return
        prepare(lang)
        tts.speak(clean(text).take(3900), TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    /** Bolo aur khatam hone tak ruko (live voice mode). */
    suspend fun speakAndWait(text: String, lang: String) {
        if (!ready || text.isBlank()) return
        prepare(lang)
        val id = "live_" + System.nanoTime()
        val d = CompletableDeferred<Unit>()
        waiting[id] = d
        val r = tts.speak(clean(text).take(3900), TextToSpeech.QUEUE_FLUSH, null, id)
        if (r != TextToSpeech.SUCCESS) { waiting.remove(id); return }
        try { d.await() } finally { waiting.remove(id) }
    }

    /** Emoji/markdown hata do taaki TTS ajeeb na bole. */
    private fun clean(t: String) = t
        .replace(Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)"), "$1")
        .replace(Regex("https?://\\S+"), " link ")
        .replace(Regex("[*#`|_>]"), " ")
        .replace(Regex("[\\p{So}\\p{Cn}✅❌⏹⏸✋🙋📶📸🤖]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun stop() {
        if (ready) tts.stop()
        _speaking.value = false
        waiting.values.forEach { it.complete(Unit) }
        waiting.clear()
    }

    fun shutdown() = tts.shutdown()
}
