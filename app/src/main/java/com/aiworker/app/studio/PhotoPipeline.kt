package com.aiworker.app.studio

import android.graphics.Bitmap
import android.graphics.Color

enum class ResizeMode { NONE, PIXELS, PERCENT, LONG_SIDE }

/** Photo par saare badlaav (ek jagah), taaki preview aur asli export dono same tarah banein. Batch mein har photo par yahi. */
data class PhotoEdit(
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val crop: ImageMath.NRect = ImageMath.NRect.FULL,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val sharpen: Float = 0f,
    val scan: ImageOps.ScanMode? = null,
    val removeBg: Boolean = false,
    /** null = transparent (PNG/WebP), warna is rang ka background. */
    val bgColor: Int? = Color.WHITE,
    val resizeMode: ResizeMode = ResizeMode.NONE,
    val width: Int? = null,
    val height: Int? = null,
    val keepAspect: Boolean = true,
    val percent: Double = 100.0,
    val longSide: Int = 1920
) {
    val hasColorAdjust get() = brightness != 0f || contrast != 0f || saturation != 0f || sharpen != 0f
}

/** Output kaisa ho: format, quality, target size (bytes), DPI. */
data class OutputSettings(
    val format: ImgFormat? = null,
    val quality: Int = 90,
    val targetBytes: Long? = null,
    val dpi: Int? = null
)

object PhotoPipeline {

    /** Rotation/flip ke baad (crop se pehle) — crop screen yahi dikhati hai. */
    fun oriented(src: Bitmap, e: PhotoEdit, mask: BackgroundRemover.Mask?): Bitmap {
        var b = src
        if (e.removeBg && mask != null) b = ImageOps.applyMask(b, mask.values, mask.width, mask.height, e.bgColor)
        if (e.rotation != 0) b = ImageOps.rotate(b, e.rotation)
        if (e.flipH) b = ImageOps.flip(b, true)
        if (e.flipV) b = ImageOps.flip(b, false)
        return b
    }

    /** Pura badlaav. withResize = false preview ke liye (preview chhota hota hai). */
    fun apply(src: Bitmap, e: PhotoEdit, mask: BackgroundRemover.Mask?, withResize: Boolean): Bitmap {
        var b = oriented(src, e, mask)
        if (e.crop != ImageMath.NRect.FULL) b = ImageOps.crop(b, e.crop)
        if (e.hasColorAdjust) b = ImageOps.adjust(b, e.brightness, e.contrast, e.saturation, e.sharpen)
        e.scan?.let { b = ImageOps.scanCleanup(b, it) }
        if (withResize) {
            val (w, h) = targetSize(b.width, b.height, e)
            if (w != b.width || h != b.height) b = ImageOps.resize(b, w, h)
        }
        return b
    }

    fun targetSize(w: Int, h: Int, e: PhotoEdit): Pair<Int, Int> = when (e.resizeMode) {
        ResizeMode.NONE -> w to h
        ResizeMode.PIXELS -> ImageMath.resizeTo(w, h, e.width, e.height, e.keepAspect)
        ResizeMode.PERCENT -> ImageMath.scaleByPercent(w, h, e.percent)
        ResizeMode.LONG_SIDE -> ImageMath.fitLongSide(w, h, e.longSide, upscale = true)
    }

    /** Asli (full) photo par badlaav karke file likho. */
    fun export(full: Bitmap, e: PhotoEdit, mask: BackgroundRemover.Mask?, o: OutputSettings, srcFormat: ImgFormat,
               outFile: (ImgFormat) -> java.io.File): Pair<java.io.File, String> {
        val b = apply(full, e, mask, withResize = true)
        var fmt = o.format ?: srcFormat
        // Transparent background chahiye par JPG chuna: JPG mein transparency nahi hoti
        if (e.removeBg && e.bgColor == null && fmt == ImgFormat.JPG && o.format == null) fmt = ImgFormat.PNG
        return if (o.targetBytes != null) {
            val tf = if (fmt == ImgFormat.PNG) ImgFormat.JPG else fmt
            val t = ImageIO.writeToTarget(b, tf, o.targetBytes, outFile(tf), o.dpi)
            val note = if (t.result.reached) "" else " (लक्ष्य से छोटी नहीं हो पाई)"
            t.file to "${t.width}×${t.height} • quality ${t.result.quality} • ${fmtSize(t.file.length())}$note"
        } else {
            val f = ImageIO.write(b, fmt, o.quality, outFile(fmt), o.dpi)
            f to "${b.width}×${b.height} • ${fmt.label} • ${fmtSize(f.length())}"
        }
    }
}
