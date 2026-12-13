package com.aiworker.app.attach

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** Jodne layak file ka natija: ya attachment, ya Hindi galti. */
sealed class AttachResult {
    data class Ok(val attachment: Attachment) : AttachResult()
    data class Error(val messageHi: String) : AttachResult()
}

/**
 * Gallery/file/camera/recording se aayi file ki app ke andar copy banata hai (files/attachments/),
 * photo ko ~1600px tak chhota karta hai, Word/Excel/text se text nikaalta hai.
 * Chat history mein yahi copy dikhti hai; URI kabhi Gemini ko text ke roop mein nahi jaata.
 */
object AttachmentProcessor {
    private const val TAG = "AIWorker"

    fun dir(ctx: Context): File = File(ctx.filesDir, "attachments").apply { mkdirs() }

    /** Camera ke liye khaali file (FileProvider se TakePicture ko di jaati hai). */
    fun newCameraFile(ctx: Context): File = File(dir(ctx), "camera_${System.currentTimeMillis()}.jpg")

    fun newAudioFile(ctx: Context): File = File(dir(ctx), "voice_${System.currentTimeMillis()}.m4a")

    private data class Meta(val name: String, val size: Long, val mime: String?)

    private fun meta(ctx: Context, uri: Uri): Meta {
        var name: String? = null
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        if (uri.scheme == "file") {
            val f = File(uri.path ?: "")
            if (name == null) name = f.name
            if (size < 0) size = f.length()
        }
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        return Meta(name ?: ("file_" + System.currentTimeMillis()), size, mime)
    }

    suspend fun fromUri(ctx: Context, uri: Uri): AttachResult = withContext(Dispatchers.IO) {
        try {
            val m = meta(ctx, uri)
            val kind = AttachmentRules.kindFor(m.mime, m.name)
            if (m.size >= 0) AttachmentRules.checkSingle(kind, m.size, m.name)?.let { return@withContext AttachResult.Error(it) }
            if (kind == AttachKind.OTHER) return@withContext AttachResult.Error(AttachmentRules.checkSingle(kind, 0, m.name)!!)
            when (kind) {
                AttachKind.IMAGE -> image(ctx, uri, m.name)
                AttachKind.DOCX, AttachKind.XLSX -> office(ctx, uri, m, kind)
                AttachKind.TEXT -> text(ctx, uri, m)
                else -> copyBinary(ctx, uri, m, kind)
            }
        } catch (e: OutOfMemoryError) {
            AttachResult.Error("फ़ाइल बहुत बड़ी है, फ़ोन की memory कम पड़ गई। छोटी फ़ाइल भेजें।")
        } catch (e: SecurityException) {
            Log.w(TAG, "attach perm", e)
            AttachResult.Error("इस फ़ाइल को खोलने की अनुमति नहीं मिली। फ़ाइल दोबारा चुनें।")
        } catch (e: Exception) {
            Log.w(TAG, "attach fail", e)
            AttachResult.Error("फ़ाइल नहीं पढ़ पाया। दूसरी फ़ाइल आज़माएँ।")
        }
    }

    /** Recording ki file ko attachment banao. */
    fun fromRecording(file: File): AttachResult {
        if (!file.exists() || file.length() < 500) return AttachResult.Error("रिकॉर्डिंग बहुत छोटी है या नहीं बनी। दोबारा रिकॉर्ड करें।")
        AttachmentRules.checkSingle(AttachKind.AUDIO, file.length(), file.name)?.let { return AttachResult.Error(it) }
        return AttachResult.Ok(Attachment(AttachKind.AUDIO, file.name, "audio/aac", file.absolutePath, file.length()))
    }

    private fun copyBinary(ctx: Context, uri: Uri, m: Meta, kind: AttachKind): AttachResult {
        val ext = AttachmentRules.ext(m.name).ifBlank { if (kind == AttachKind.PDF) "pdf" else "bin" }
        val out = File(dir(ctx), "${kind.name.lowercase()}_${UUID.randomUUID()}.$ext")
        val limit = when (kind) {
            AttachKind.VIDEO -> AttachmentRules.MAX_VIDEO_BYTES
            AttachKind.AUDIO -> AttachmentRules.MAX_AUDIO_BYTES
            else -> AttachmentRules.MAX_PDF_BYTES
        }
        val copied = copyLimited(ctx, uri, out, limit)
        if (copied < 0) {
            out.delete()
            return AttachResult.Error(AttachmentRules.checkSingle(kind, limit + 1, m.name) ?: "फ़ाइल बहुत बड़ी है।")
        }
        return AttachResult.Ok(Attachment(kind, m.name, AttachmentRules.geminiMime(kind, m.mime, m.name), out.absolutePath, copied))
    }

    /** @return copy hue bytes, ya -1 agar limit se badi. */
    private fun copyLimited(ctx: Context, uri: Uri, out: File, limit: Long): Long {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        var total = 0L
        input.use { ins ->
            FileOutputStream(out).use { os ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > limit) return -1
                    os.write(buf, 0, n)
                }
            }
        }
        return total
    }

    private fun office(ctx: Context, uri: Uri, m: Meta, kind: AttachKind): AttachResult {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        val text = try {
            input.use { if (kind == AttachKind.DOCX) OfficeExtractor.docxText(it) else OfficeExtractor.xlsxText(it) }
        } catch (e: Exception) {
            Log.w(TAG, "office extract", e)
            return AttachResult.Error(
                if (kind == AttachKind.DOCX) "Word फ़ाइल \"${m.name}\" नहीं पढ़ पाया। ये .docx होनी चाहिए (पुरानी .doc नहीं)।"
                else "Excel फ़ाइल \"${m.name}\" नहीं पढ़ पाया। ये .xlsx होनी चाहिए (पुरानी .xls नहीं)।"
            )
        }
        if (text.isBlank()) return AttachResult.Error("\"${m.name}\" में कोई पढ़ने लायक टेक्स्ट नहीं मिला।")
        val mime = if (kind == AttachKind.DOCX) "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        else "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        return AttachResult.Ok(Attachment(kind, m.name, mime, "", m.size.coerceAtLeast(0), text.take(AttachmentRules.MAX_TEXT_CHARS)))
    }

    private fun text(ctx: Context, uri: Uri, m: Meta): AttachResult {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        val bytes = input.use { ins ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = ins.read(chunk)
                if (n <= 0) break
                total += n
                if (total > AttachmentRules.MAX_TEXT_SOURCE_BYTES) return AttachResult.Error(
                    AttachmentRules.checkSingle(AttachKind.TEXT, total, m.name) ?: "फ़ाइल बहुत बड़ी है।")
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        }
        val t = String(bytes, Charsets.UTF_8)
        if (t.isBlank()) return AttachResult.Error("\"${m.name}\" खाली है।")
        return AttachResult.Ok(Attachment(AttachKind.TEXT, m.name, m.mime ?: "text/plain", "", bytes.size.toLong(),
            t.take(AttachmentRules.MAX_TEXT_CHARS)))
    }

    /** Photo: EXIF ke hisaab se seedhi karo, lambi side 1600px, JPEG 85%. */
    private fun image(ctx: Context, uri: Uri, name: String): AttachResult {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return AttachResult.Error("फ़ोटो \"$name\" नहीं खुली। दूसरी फ़ोटो चुनें।")
        val opts = BitmapFactory.Options().apply { inSampleSize = AttachmentRules.sampleSize(bounds.outWidth, bounds.outHeight) }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return AttachResult.Error("फ़ोटो \"$name\" नहीं खुली।")
        val (tw, th) = AttachmentRules.scaledSize(bmp.width, bmp.height)
        if (tw != bmp.width || th != bmp.height) {
            val s = Bitmap.createScaledBitmap(bmp, tw, th, true)
            if (s !== bmp) bmp.recycle()
            bmp = s
        }
        val rotation = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrNull()
        val deg = when (rotation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (deg != 0f) {
            val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            if (r !== bmp) bmp.recycle()
            bmp = r
        }
        val out = File(dir(ctx), "image_${UUID.randomUUID()}.jpg")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
        val base = name.substringBeforeLast('.').ifBlank { "photo" }
        return AttachResult.Ok(Attachment(AttachKind.IMAGE, "$base.jpg", "image/jpeg", out.absolutePath, out.length()))
    }

    /** Chhota thumbnail (chat bubble/chip ke liye). */
    fun thumbnail(path: String, maxSide: Int = 320): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, b)
        if (b.outWidth <= 0) return null
        val o = BitmapFactory.Options().apply { inSampleSize = AttachmentRules.sampleSize(b.outWidth, b.outHeight, maxSide) }
        BitmapFactory.decodeFile(path, o)
    }.getOrNull()

    /** In paths ke alawa saari attachment files mitao. @return bytes jo khaali hue */
    fun deleteUnreferenced(ctx: Context, keep: Set<String>): Long {
        var freed = 0L
        dir(ctx).listFiles()?.forEach { f ->
            if (f.absolutePath !in keep) { freed += f.length(); f.delete() }
        }
        return freed
    }

    fun deletePaths(paths: Collection<String>) {
        paths.forEach { p -> if (p.isNotBlank()) runCatching { File(p).delete() } }
    }

    fun dirSize(ctx: Context): Long = dir(ctx).listFiles()?.sumOf { it.length() } ?: 0L
}
