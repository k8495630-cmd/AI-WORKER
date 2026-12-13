package com.aiworker.app.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Jawab aur task progress bol kar sunane ke liye (Text-to-Speech). App-level ek hi instance. */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    @Volatile private var ready = false

    override fun onInit(status: Int) { ready = status == TextToSpeech.SUCCESS }

    fun speak(text: String, lang: String) {
        if (!ready || text.isBlank()) return
        tts.language = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
        tts.speak(clean(text).take(3000), TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    /** Emoji/symbol hata do taaki TTS ajeeb na bole. */
    private fun clean(t: String) = t.replace(Regex("[\\p{So}\\p{Cn}✅❌⏹⏸✋🙋📶📸🤖]"), " ").replace(Regex("\\s+"), " ").trim()

    fun stop() { if (ready) tts.stop() }
    fun shutdown() = tts.shutdown()
}
