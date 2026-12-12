package com.aiworker.app.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Jawab bol kar sunane ke liye (Text-to-Speech). */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    private var ready = false

    override fun onInit(status: Int) { ready = status == TextToSpeech.SUCCESS }

    fun speak(text: String, lang: String) {
        if (!ready) return
        tts.language = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
        tts.speak(text.take(3000), TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    fun stop() { if (ready) tts.stop() }
    fun shutdown() = tts.shutdown()
}
