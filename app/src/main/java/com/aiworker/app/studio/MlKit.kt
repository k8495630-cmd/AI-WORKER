package com.aiworker.app.studio

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Google Play Task ka intezaar coroutine mein. */
suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { if (cont.isActive) cont.resume(it) }
    addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

/**
 * Background hatana (ML Kit, phone par hi, internet nahi chahiye):
 *  1) Subject Segmentation (koi bhi cheez/vyakti) — Google Play services ka module, pehli baar download hota hai.
 *  2) Na mile to Selfie Segmentation (app ke andar, sirf insaan/portrait ke liye).
 */
object BackgroundRemover {
    enum class Engine(val labelHi: String) {
        SUBJECT("Subject segmentation (कोई भी चीज़)"),
        SELFIE("Selfie segmentation (सिर्फ़ इंसान/पोर्ट्रेट)")
    }

    data class Mask(val values: FloatArray, val width: Int, val height: Int, val engine: Engine)

    private const val WORK_SIDE = 1280

    suspend fun mask(src: Bitmap, preferSelfie: Boolean = false): Mask {
        val (w, h) = ImageMath.fitLongSide(src.width, src.height, WORK_SIDE)
        val small = if (w != src.width || h != src.height) Bitmap.createScaledBitmap(src, w, h, true) else src
        if (!preferSelfie) {
            runCatching { withTimeout(25_000) { subject(small) } }.getOrNull()?.let { return it }
        }
        return selfie(small)
    }

    private suspend fun subject(bmp: Bitmap): Mask? {
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
        try {
            val res = seg.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
            val fb = res.foregroundConfidenceMask ?: return null
            fb.rewind()
            val n = bmp.width * bmp.height
            if (fb.remaining() < n) return null
            val arr = FloatArray(n)
            fb.get(arr)
            return Mask(arr, bmp.width, bmp.height, Engine.SUBJECT)
        } finally {
            runCatching { seg.close() }
        }
    }

    private suspend fun selfie(bmp: Bitmap): Mask {
        val seg = Segmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        try {
            val m = seg.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
            val buf = m.buffer
            buf.rewind()
            val n = m.width * m.height
            val arr = FloatArray(n)
            for (i in 0 until n) arr[i] = buf.float
            return Mask(arr, m.width, m.height, Engine.SELFIE)
        } finally {
            runCatching { seg.close() }
        }
    }
}

/** OCR (ML Kit Text Recognition, phone par hi): English/Latin + Hindi/Devanagari. */
object OcrEngine {
    enum class Script(val labelHi: String) {
        AUTO("अपने आप (हिंदी + English)"),
        LATIN("English / Latin"),
        DEVANAGARI("हिंदी / मराठी / संस्कृत (देवनागरी)")
    }

    private fun hasDevanagari(s: String) = s.any { it in '\u0900'..'\u097F' }

    suspend fun recognize(bmp: Bitmap, script: Script = Script.AUTO): String {
        val img = InputImage.fromBitmap(bmp, 0)
        return when (script) {
            Script.LATIN -> latin(img)
            Script.DEVANAGARI -> devanagari(img)
            Script.AUTO -> {
                val d = runCatching { devanagari(img) }.getOrDefault("")
                if (hasDevanagari(d)) d else {
                    val l = runCatching { latin(img) }.getOrDefault("")
                    if (l.length >= d.length) l else d
                }
            }
        }.trim()
    }

    private suspend fun latin(img: InputImage): String {
        val c = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try { return c.process(img).awaitResult().text } finally { runCatching { c.close() } }
    }

    private suspend fun devanagari(img: InputImage): String {
        val c = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        try { return c.process(img).awaitResult().text } finally { runCatching { c.close() } }
    }
}
