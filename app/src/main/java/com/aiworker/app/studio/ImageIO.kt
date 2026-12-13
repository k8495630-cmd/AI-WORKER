package com.aiworker.app.studio

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Studio ki files: app ke andar files/studio/ (FileProvider "studio" path). */
object StudioFiles {
    fun dir(ctx: Context): File = File(ctx.filesDir, "studio").apply { mkdirs() }

    /** Kaam ke beech ki files (PDF ki decrypted copy waghera). */
    fun workDir(ctx: Context): File = File(ctx.cacheDir, "studio_work").apply { mkdirs() }

    fun safeName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_").trim().ifBlank { "file" }.take(80)

    /** Naya file naam: base_yyyyMMdd_HHmmss(_n).ext */
    fun newFile(ctx: Context, base: String, ext: String, dir: File = dir(ctx)): File {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val b = safeName(base.substringBeforeLast('.').ifBlank { "file" })
        var f = File(dir, "${b}_$stamp.$ext")
        var n = 1
        while (f.exists()) { f = File(dir, "${b}_${stamp}_$n.$ext"); n++ }
        return f
    }

    fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    fun displayName(ctx: Context, uri: Uri): String {
        var name: String? = null
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) }
            }
        }
        if (name == null && uri.scheme == "file") name = File(uri.path ?: "").name
        return name ?: "file_${System.currentTimeMillis()}"
    }

    fun sizeOf(ctx: Context, uri: Uri): Long {
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.SIZE); if (i >= 0 && !c.isNull(i)) size = c.getLong(i) }
            }
        }
        if (size < 0 && uri.scheme == "file") size = File(uri.path ?: "").length()
        return size
    }

    fun copyUri(ctx: Context, uri: Uri, dest: File): File {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        input.use { ins -> FileOutputStream(dest).use { ins.copyTo(it, 64 * 1024) } }
        return dest
    }

    /** Share sheet: ek ya kai files. */
    fun share(ctx: Context, files: List<File>, mime: String) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { uriFor(ctx, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        val clip = ClipData.newUri(ctx.contentResolver, files[0].name, uris[0])
        for (i in 1 until uris.size) clip.addItem(ClipData.Item(uris[i]))
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun open(ctx: Context, f: File, mime: String) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(ctx, f), mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(Intent.createChooser(i, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Android 9 ya purane par public folder mein likhne ke liye WRITE_EXTERNAL_STORAGE chahiye. */
    val needsLegacyWritePermission: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /** Photo ko Gallery mein (Pictures/AI Worker). @return gallery URI ya null */
    fun saveToGallery(ctx: Context, f: File, mime: String): Uri? =
        saveToPublic(ctx, f, mime, isImage = true)

    /** PDF/kuch bhi Downloads/AI Worker mein. */
    fun saveToDownloads(ctx: Context, f: File, mime: String): Uri? =
        saveToPublic(ctx, f, mime, isImage = false)

    private fun saveToPublic(ctx: Context, f: File, mime: String, isImage: Boolean): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val collection = if (isImage) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH,
                    (if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + "/AI Worker")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { os -> f.inputStream().use { it.copyTo(os, 64 * 1024) } }
                    ?: throw IllegalStateException("no output")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val base = Environment.getExternalStoragePublicDirectory(
                if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS)
            val dir = File(base, "AI Worker").apply { mkdirs() }
            var out = File(dir, f.name)
            var n = 1
            while (out.exists()) { out = File(dir, f.nameWithoutExtension + "_$n." + f.extension); n++ }
            f.inputStream().use { ins -> FileOutputStream(out).use { ins.copyTo(it, 64 * 1024) } }
            MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), arrayOf(mime), null)
            Uri.fromFile(out)
        }
    }.getOrNull()
}

/** Khuli hui photo + uski jaankari. */
data class LoadedImage(
    val bitmap: Bitmap,
    val name: String,
    val sourceBytes: Long,
    val originalWidth: Int,
    val originalHeight: Int
) {
    /** Memory bachane ke liye kholte waqt chhoti ki gayi? */
    val downscaled get() = maxOf(originalWidth, originalHeight) > maxOf(bitmap.width, bitmap.height) + 2
}

object ImageIO {

    private fun exifDegrees(open: () -> InputStream?): Int = runCatching {
        open()?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun decode(open: () -> InputStream?, maxSide: Int): Triple<Bitmap, Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = ImageMath.sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val (tw, th) = ImageMath.fitLongSide(bmp.width, bmp.height, maxSide)
        if (tw != bmp.width || th != bmp.height) bmp = Bitmap.createScaledBitmap(bmp, tw, th, true)
        if (!bmp.isMutable || bmp.config != Bitmap.Config.ARGB_8888) bmp = bmp.copy(Bitmap.Config.ARGB_8888, true)
        val deg = exifDegrees(open)
        if (deg != 0) bmp = ImageOps.rotate(bmp, deg)
        val (ow, oh) = ImageMath.rotatedSize(bounds.outWidth, bounds.outHeight, deg)
        return Triple(bmp, ow, oh)
    }

    fun load(ctx: Context, uri: Uri, maxSide: Int = ImageMath.MAX_WORKING_SIDE): LoadedImage? {
        val (bmp, ow, oh) = decode({ ctx.contentResolver.openInputStream(uri) }, maxSide) ?: return null
        return LoadedImage(bmp, StudioFiles.displayName(ctx, uri), StudioFiles.sizeOf(ctx, uri), ow, oh)
    }

    fun loadFile(path: String, maxSide: Int = ImageMath.MAX_WORKING_SIDE): LoadedImage? {
        val f = File(path)
        val (bmp, ow, oh) = decode({ if (f.exists()) f.inputStream() else null }, maxSide) ?: return null
        return LoadedImage(bmp, f.name, f.length(), ow, oh)
    }

    @Suppress("DEPRECATION")
    private fun compressFormat(fmt: ImgFormat): Bitmap.CompressFormat = when (fmt) {
        ImgFormat.JPG -> Bitmap.CompressFormat.JPEG
        ImgFormat.PNG -> Bitmap.CompressFormat.PNG
        ImgFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }

    /** JPEG mein transparency nahi hoti: safed par rakh do (warna kaala aata hai). */
    private fun forFormat(bmp: Bitmap, fmt: ImgFormat): Bitmap =
        if (fmt == ImgFormat.JPG && bmp.hasAlpha()) ImageOps.onBackground(bmp, android.graphics.Color.WHITE) else bmp

    fun encode(bmp: Bitmap, fmt: ImgFormat, quality: Int, os: OutputStream) {
        forFormat(bmp, fmt).compress(compressFormat(fmt), if (fmt == ImgFormat.PNG) 100 else quality.coerceIn(1, 100), os)
    }

    fun encodedSize(bmp: Bitmap, fmt: ImgFormat, quality: Int): Long {
        val bos = ByteArrayOutputStream(64 * 1024)
        encode(bmp, fmt, quality, bos)
        return bos.size().toLong()
    }

    /** File mein likho. dpi diya ho to EXIF X/Y resolution bhi (print size ke liye). */
    fun write(bmp: Bitmap, fmt: ImgFormat, quality: Int, out: File, dpi: Int? = null): File {
        FileOutputStream(out).use { encode(bmp, fmt, quality, it) }
        if (dpi != null && dpi > 0) setDpi(out, dpi)
        return out
    }

    fun setDpi(f: File, dpi: Int) {
        runCatching {
            val exif = ExifInterface(f.absolutePath)
            exif.setAttribute(ExifInterface.TAG_X_RESOLUTION, "$dpi/1")
            exif.setAttribute(ExifInterface.TAG_Y_RESOLUTION, "$dpi/1")
            exif.setAttribute(ExifInterface.TAG_RESOLUTION_UNIT, ExifInterface.RESOLUTION_UNIT_INCHES.toString())
            exif.saveAttributes()
        }
    }

    data class TargetOutput(val file: File, val result: ImageMath.TargetResult, val width: Int, val height: Int)

    /**
     * Target size (bytes) tak compress karke file likho. Quality pehle, zaroorat ho to pixel size bhi kam.
     */
    fun writeToTarget(bmp: Bitmap, fmt: ImgFormat, targetBytes: Long, out: File, dpi: Int? = null): TargetOutput {
        val cache = HashMap<Double, Bitmap>()
        fun scaled(s: Double): Bitmap = if (s >= 0.999) bmp else cache.getOrPut(s) {
            val w = maxOf(1, Math.round(bmp.width * s).toInt()); val h = maxOf(1, Math.round(bmp.height * s).toInt())
            Bitmap.createScaledBitmap(bmp, w, h, true)
        }
        val r = ImageMath.findForTarget(targetBytes, fmt.lossy) { q, s -> encodedSize(scaled(s), fmt, q) }
        val finalBmp = scaled(r.scale)
        write(finalBmp, fmt, r.quality, out, dpi)
        val w = finalBmp.width; val h = finalBmp.height
        cache.values.forEach { if (it !== finalBmp) it.recycle() }
        return TargetOutput(out, r.copy(bytes = out.length()), w, h)
    }
}

object ImageOps {

    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ImageMath.normalizeDegrees(degrees)
        if (d == 0) return src
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(d.toFloat()) }, true)
    }

    fun flip(src: Bitmap, horizontal: Boolean): Bitmap {
        val m = Matrix().apply { if (horizontal) preScale(-1f, 1f) else preScale(1f, -1f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun crop(src: Bitmap, r: ImageMath.NRect): Bitmap {
        val p = ImageMath.toPixels(r, src.width, src.height)
        if (p[0] == 0 && p[1] == 0 && p[2] == src.width && p[3] == src.height) return src
        return Bitmap.createBitmap(src, p[0], p[1], p[2], p[3])
    }

    /** Achhi quality resize: bahut chhota karna ho to kadam-kadam (aadha-aadha) karke. */
    fun resize(src: Bitmap, w: Int, h: Int): Bitmap {
        if (w == src.width && h == src.height) return src
        var cur = src
        while (cur.width / 2 >= w && cur.height / 2 >= h) {
            cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        }
        return Bitmap.createScaledBitmap(cur, w, h, true)
    }

    /** Transparent hisse ko rang par (JPEG ya safed background ke liye). */
    fun onBackground(src: Bitmap, color: Int): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(color)
        c.drawBitmap(src, 0f, 0f, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Brightness / contrast / saturation (-100..100) aur sharpen (0..100). */
    fun adjust(src: Bitmap, brightness: Float, contrast: Float, saturation: Float, sharpen: Float): Bitmap {
        var out = src
        if (brightness != 0f || contrast != 0f || saturation != 0f) {
            out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(
                    android.graphics.ColorMatrix(ImageMath.colorMatrix(brightness, contrast, saturation)))
            }
            android.graphics.Canvas(out).drawBitmap(src, 0f, 0f, paint)
        }
        if (sharpen > 0f) {
            val w = out.width; val h = out.height
            val px = IntArray(w * h)
            out.getPixels(px, 0, w, 0, 0, w, h)
            val sp = ImageMath.sharpen(px, w, h, sharpen / 100f)
            val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            res.setPixels(sp, 0, w, 0, 0, w, h)
            out = res
        }
        return out
    }

    enum class ScanMode(val label: String) {
        GRAY("Grayscale"),
        BW("Black & White (Otsu)"),
        DOCUMENT("Document (shadow हटाओ)")
    }

    /** Scanned document saaf karna. */
    fun scanCleanup(src: Bitmap, mode: ScanMode): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h) { ImageMath.luma(px[it]) }
        val outPx = when (mode) {
            ScanMode.GRAY -> {
                // halka contrast stretch (1% - 99%)
                val hist = IntArray(256); gray.forEach { hist[it]++ }
                var lo = 0; var hi = 255; var acc = 0; val cut = gray.size / 100
                for (i in 0 until 256) { acc += hist[i]; if (acc > cut) { lo = i; break } }
                acc = 0
                for (i in 255 downTo 0) { acc += hist[i]; if (acc > cut) { hi = i; break } }
                val range = maxOf(1, hi - lo)
                IntArray(w * h) { val v = ((gray[it] - lo) * 255 / range).coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
            }
            ScanMode.BW -> {
                val hist = IntArray(256); gray.forEach { hist[it]++ }
                val t = ImageMath.otsuThreshold(hist)
                IntArray(w * h) { if (gray[it] > t) -1 else (0xFF shl 24) }
            }
            ScanMode.DOCUMENT -> {
                val block = (maxOf(w, h) / 40).coerceIn(15, 101) or 1
                val bw = ImageMath.adaptiveThreshold(gray, w, h, block, 10)
                IntArray(w * h) { if (bw[it] == 255) -1 else (0xFF shl 24) }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPx, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Mask (0..1 confidence, mw x mh) se background hatao. bgColor = null -> transparent, warna us rang par.
     */
    fun applyMask(src: Bitmap, mask: FloatArray, mw: Int, mh: Int, bgColor: Int?): Bitmap {
        val mpx = IntArray(mw * mh) { i ->
            val a = ((mask[i] - 0.35f) / 0.35f).coerceIn(0f, 1f)
            ((a * 255).toInt() shl 24) or 0xFFFFFF
        }
        val small = Bitmap.createBitmap(mpx, mw, mh, Bitmap.Config.ARGB_8888)
        val maskBmp = if (mw == src.width && mh == src.height) small else Bitmap.createScaledBitmap(small, src.width, src.height, true)
        val cut = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(cut)
        c.drawBitmap(src, 0f, 0f, null)
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        c.drawBitmap(maskBmp, 0f, 0f, p)
        return if (bgColor == null) cut else onBackground(cut, bgColor)
    }

    /** Passport photo: crop ki hui photo ko spec ke exact pixels par. */
    fun passport(src: Bitmap, spec: PassportMath.Spec, dpi: Int, border: Boolean): Bitmap {
        val (pw, ph) = PassportMath.pxSize(spec, dpi)
        val scaled = resize(src, pw, ph)
        if (!border) return scaled
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true)
        val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE; color = android.graphics.Color.rgb(200, 200, 200); strokeWidth = 2f
        }
        c.drawRect(1f, 1f, pw - 1f, ph - 1f, p)
        return out
    }

    /** Print sheet: ek photo ki kai copies, kaatne ki halki lines ke saath. */
    fun passportSheet(photo: Bitmap, layout: PassportMath.Layout, copies: Int): Bitmap {
        val sheet = Bitmap.createBitmap(layout.sheetW, layout.sheetH, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        c.drawColor(android.graphics.Color.WHITE)
        val n = copies.coerceIn(1, maxOf(1, layout.capacity))
        val img = if (photo.width == layout.photoW && photo.height == layout.photoH) photo
        else Bitmap.createScaledBitmap(photo, layout.photoW, layout.photoH, true)
        val line = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE; color = android.graphics.Color.rgb(170, 170, 170); strokeWidth = 1.5f
        }
        for (i in 0 until n) {
            val (x, y) = layout.positionOf(i)
            c.drawBitmap(img, x.toFloat(), y.toFloat(), null)
            c.drawRect(x - 1f, y - 1f, x + layout.photoW + 1f, y + layout.photoH + 1f, line)
        }
        return sheet
    }

    /** Text ko transparent bitmap mein (Hindi/Devanagari bhi sahi dikhta hai). PDF stamp ke liye. */
    fun textBitmap(text: String, textSizePx: Float, color: Int, bold: Boolean = false): Bitmap {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = textSizePx
            typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        val lines = text.lines().ifEmpty { listOf(" ") }
        val fm = paint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val w = maxOf(1, lines.maxOf { paint.measureText(it) }.toInt() + 8)
        val h = maxOf(1, (lineH * lines.size).toInt() + 8)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        lines.forEachIndexed { i, l -> c.drawText(l, 4f, 4f - fm.ascent + i * lineH, paint) }
        return bmp
    }
}
