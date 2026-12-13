package com.aiworker.app.attach

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

/** Mic se awaaz record (m4a / AAC). Main thread par istemal karein. */
class AudioRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    var file: File? = null
        private set
    var startedAt = 0L
        private set

    val isRecording: Boolean get() = rec != null

    fun start(): Boolean {
        stopQuietly()
        val f = AttachmentProcessor.newAudioFile(ctx)
        return try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(64000)
            r.setMaxDuration(28 * 60 * 1000) // 64 kbps par ~14 MB (Gemini inline seema)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            rec = r
            file = f
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            Log.w("AIWorker", "record start", e)
            f.delete()
            rec = null
            false
        }
    }

    /** @return recording file, ya null agar kuch nahi bana. */
    fun stop(): File? {
        val r = rec ?: return null
        rec = null
        return try {
            r.stop(); r.release(); file
        } catch (e: Exception) {
            Log.w("AIWorker", "record stop", e)
            runCatching { r.release() }
            file?.delete(); null
        }
    }

    fun cancel() { stop()?.delete(); file = null }

    private fun stopQuietly() { runCatching { rec?.stop() }; runCatching { rec?.release() }; rec = null }
}

/** Chhota sa audio player (ek samay par ek file). */
object AudioPlayer {
    private var player: MediaPlayer? = null
    var playingPath: String? = null
        private set

    fun toggle(path: String, onDone: () -> Unit): Boolean {
        if (playingPath == path) { stop(); return false }
        stop()
        return try {
            val p = MediaPlayer()
            p.setDataSource(path)
            p.setOnCompletionListener { stop(); onDone() }
            p.prepare()
            p.start()
            player = p
            playingPath = path
            true
        } catch (e: Exception) {
            Log.w("AIWorker", "play", e)
            stop(); false
        }
    }

    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playingPath = null
    }
}
