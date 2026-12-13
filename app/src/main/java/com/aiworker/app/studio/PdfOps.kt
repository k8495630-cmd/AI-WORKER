package com.aiworker.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/** PDF ke page par chipkaane wali cheez (text / signature / date) — ek transparent bitmap, dikhne wale page par rect. */
class PdfStamp(val pageIndex: Int, val bitmap: Bitmap, val rect: ImageMath.NRect, val label: String)

/** PDF kholne ka natija. */
sealed class PdfOpen {
    /** file = kaam karne layak copy (password wali PDF ki bina-lock copy). */
    data class Ok(val file: File, val pageCount: Int, val wasEncrypted: Boolean, val name: String) : PdfOpen()
    object NeedsPassword : PdfOpen()
    object WrongPassword : PdfOpen()
    data class Error(val messageHi: String) : PdfOpen()
}

/**
 * PDF Studio ke kaam. Jodna/todna/kram/ghumana/kaatna/stamp PdfBox se (asli text aur quality bachi rehti hai).
 * Preview, photo banana aur compress PdfRenderer se (pages photo ki tarah render hote hain).
 */
object PdfOps {
    @Volatile private var inited = false
    private val renderLock = Any()

    fun init(ctx: Context) {
        if (!inited) synchronized(this) {
            if (!inited) { PDFBoxResourceLoader.init(ctx.applicationContext); inited = true }
        }
    }

    private fun mem() = MemoryUsageSetting.setupMixed(48L * 1024 * 1024)

    /** PDF kholo (zaroorat ho to password se). Lock wali PDF ki bina-lock copy studio_work mein banti hai. */
    fun open(ctx: Context, src: File, displayName: String, password: String? = null): PdfOpen {
        init(ctx)
        val doc = try {
            PDDocument.load(src, password ?: "", mem())
        } catch (e: InvalidPasswordException) {
            return if (password.isNullOrEmpty()) PdfOpen.NeedsPassword else PdfOpen.WrongPassword
        } catch (e: OutOfMemoryError) {
            return PdfOpen.Error("PDF बहुत बड़ी है, फ़ोन की memory कम पड़ गई।")
        } catch (e: Exception) {
            return PdfOpen.Error("ये PDF नहीं खुली (फ़ाइल ख़राब या PDF नहीं है)।")
        }
        doc.use { d ->
            val count = d.numberOfPages
            if (count <= 0) return PdfOpen.Error("इस PDF में कोई पेज नहीं है।")
            if (!d.isEncrypted) return PdfOpen.Ok(src, count, false, displayName)
            return try {
                d.isAllSecurityToBeRemoved = true
                val out = StudioFiles.newFile(ctx, displayName.substringBeforeLast('.') + "_unlocked", "pdf", StudioFiles.workDir(ctx))
                d.save(out)
                PdfOpen.Ok(out, count, true, displayName)
            } catch (e: Exception) {
                PdfOpen.Error("लॉक वाली PDF खुली पर उसकी कॉपी नहीं बन पाई।")
            }
        }
    }

    fun pageCount(f: File): Int = synchronized(renderLock) {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd -> PdfRenderer(pfd).use { it.pageCount } }
    }

    /** Ek page ko photo banao. widthPx diya ho to us chaudai par, warna dpi par. Safed background. */
    fun render(f: File, index: Int, dpi: Int = 110, widthPx: Int? = null, maxSide: Int = 3000): Bitmap = synchronized(renderLock) {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                r.openPage(index).use { p ->
                    val (w, h) = if (widthPx != null) {
                        val ww = widthPx.coerceAtLeast(1)
                        ww to maxOf(1, Math.round(p.height.toFloat() * ww / p.width))
                    } else PdfMath.renderPx(p.width.toFloat(), p.height.toFloat(), dpi, maxSide)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }

    /** Page ka size points mein (dikhne wala, rotation ke baad). */
    fun pageSizePoints(f: File, index: Int): Pair<Int, Int> = synchronized(renderLock) {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r -> r.openPage(index).use { it.width to it.height } }
        }
    }

    /** Studio ke PageRef ke hisaab se preview (crop + rotation lagakar). */
    fun renderRef(sources: List<File>, ref: PageRef, widthPx: Int): Bitmap {
        var bmp = if (ref.isImage) {
            ImageIO.loadFile(ref.imagePath!!, maxOf(widthPx * 2, 400))?.bitmap
                ?: Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
        } else render(sources[ref.sourceIndex], ref.pageIndex, widthPx = widthPx)
        ref.crop?.let { bmp = ImageOps.crop(bmp, it) }
        if (ref.rotation != 0) bmp = ImageOps.rotate(bmp, ref.rotation)
        return bmp
    }

    /**
     * Pages ki list se nayi PDF banao (merge / split / reorder / delete / rotate / crop / photo pages / stamps).
     * Asli PDF pages vector hi rehte hain (text select hota rahega).
     */
    fun build(
        ctx: Context,
        sources: List<File>,
        pages: List<PageRef>,
        out: File,
        stamps: List<PdfStamp> = emptyList(),
        imageQuality: Int = 85,
        onProgress: ((Int, Int) -> Unit)? = null
    ): File {
        init(ctx)
        require(pages.isNotEmpty()) { "no pages" }
        val needed = pages.filter { !it.isImage }.map { it.sourceIndex }.toSet()
        val srcDocs = HashMap<Int, PDDocument>()
        val dest = PDDocument(mem())
        try {
            for (i in needed) srcDocs[i] = PDDocument.load(sources[i], mem())
            pages.forEachIndexed { idx, ref ->
                onProgress?.invoke(idx + 1, pages.size)
                val page: PDPage
                val totalRotation: Int
                if (ref.isImage) {
                    var bmp = ImageIO.loadFile(ref.imagePath!!, 2480)?.bitmap ?: throw IllegalStateException("image missing")
                    ref.crop?.let { bmp = ImageOps.crop(bmp, it) }
                    if (ref.rotation != 0) bmp = ImageOps.rotate(bmp, ref.rotation)
                    page = imagePage(dest, bmp, imageQuality, fitA4 = true)
                    totalRotation = 0
                } else {
                    val src = srcDocs[ref.sourceIndex]!!
                    val orig = src.getPage(ref.pageIndex)
                    val origRot = ImageMath.normalizeDegrees(orig.rotation)
                    page = dest.importPage(orig)
                    ref.crop?.let { c ->
                        val box = orig.cropBox
                        val u = PdfMath.visualToUnrotated(c.clamped(), origRot)
                        val r = PdfMath.toPdfRect(u, box.lowerLeftX, box.lowerLeftY, box.width, box.height)
                        val rect = PDRectangle(r[0], r[1], r[2], r[3])
                        page.cropBox = rect
                        page.mediaBox = rect
                    }
                    totalRotation = ImageMath.normalizeDegrees(origRot + ref.rotation)
                    page.rotation = totalRotation
                }
                stamps.filter { it.pageIndex == idx }.forEach { st -> drawStamp(dest, page, st, totalRotation) }
            }
            dest.save(out)
        } finally {
            runCatching { dest.close() }
            srcDocs.values.forEach { runCatching { it.close() } }
        }
        return out
    }

    private fun drawStamp(doc: PDDocument, page: PDPage, st: PdfStamp, rotation: Int) {
        val box = page.cropBox
        val u = PdfMath.visualToUnrotated(st.rect.clamped(0.005f), rotation)
        val r = PdfMath.toPdfRect(u, box.lowerLeftX, box.lowerLeftY, box.width, box.height)
        // Page ghooma hai to stamp ulta ghumakar lagao taaki dikhne mein seedha rahe
        val bmp = if (rotation == 0) st.bitmap else ImageOps.rotate(st.bitmap, 360 - rotation)
        val img = LosslessFactory.createFromImage(doc, bmp)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.drawImage(img, r[0], r[1], r[2], r[3])
        }
    }

    /** Photo se PDF page. fitA4 = A4 par (margin ke saath), warna photo ke size ka page (150 dpi maan kar). */
    private fun imagePage(doc: PDDocument, bmp: Bitmap, quality: Int, fitA4: Boolean): PDPage {
        val img = JPEGFactory.createFromImage(doc, bmp, quality.coerceIn(10, 100) / 100f)
        val page: PDPage
        val rect: FloatArray
        if (fitA4) {
            val landscape = bmp.width > bmp.height
            val pw = if (landscape) PdfMath.A4_H else PdfMath.A4_W
            val ph = if (landscape) PdfMath.A4_W else PdfMath.A4_H
            page = PDPage(PDRectangle(pw, ph))
            rect = PdfMath.fitImageOnPage(bmp.width, bmp.height, pw, ph, 18f)
        } else {
            val pw = bmp.width * 72f / 150f; val ph = bmp.height * 72f / 150f
            page = PDPage(PDRectangle(pw, ph))
            rect = floatArrayOf(0f, 0f, pw, ph)
        }
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, rect[0], rect[1], rect[2], rect[3]) }
        return page
    }

    /** Photos -> PDF. */
    fun imagesToPdf(ctx: Context, images: List<File>, out: File, quality: Int = 80, fitA4: Boolean = true,
                    onProgress: ((Int, Int) -> Unit)? = null): File {
        init(ctx)
        require(images.isNotEmpty())
        PDDocument(mem()).use { doc ->
            images.forEachIndexed { i, f ->
                onProgress?.invoke(i + 1, images.size)
                val bmp = ImageIO.loadFile(f.absolutePath, 2480)?.bitmap ?: throw IllegalStateException("फ़ोटो नहीं खुली: ${f.name}")
                imagePage(doc, bmp, quality, fitA4)
                bmp.recycle()
            }
            doc.save(out)
        }
        return out
    }

    /**
     * PDF ko chhota karo / quality level par export: har page ko dpi par render karke JPEG (quality) mein.
     * Dhyaan: nayi PDF mein text select nahi hota (pages photo ban jaate hain).
     */
    fun rasterize(ctx: Context, src: File, out: File, q: PdfQuality, onProgress: ((Int, Int) -> Unit)? = null): File {
        init(ctx)
        val n = pageCount(src)
        PDDocument(mem()).use { doc ->
            for (i in 0 until n) {
                onProgress?.invoke(i + 1, n)
                val (pw, ph) = pageSizePoints(src, i)
                val bmp = render(src, i, dpi = q.dpi, maxSide = 2600)
                val img = JPEGFactory.createFromImage(doc, bmp, q.jpegQuality / 100f)
                bmp.recycle()
                val page = PDPage(PDRectangle(pw.toFloat(), ph.toFloat()))
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, 0f, 0f, pw.toFloat(), ph.toFloat()) }
            }
            doc.save(out)
        }
        return out
    }

    /** PDF pages -> JPG/PNG files. indices null = saare. */
    fun toImages(ctx: Context, src: File, baseName: String, fmt: ImgFormat, dpi: Int, indices: List<Int>? = null,
                 onProgress: ((Int, Int) -> Unit)? = null, dir: File = StudioFiles.dir(ctx)): List<File> {
        val n = pageCount(src)
        val list = (indices ?: (0 until n).toList()).filter { it in 0 until n }
        val outs = ArrayList<File>()
        list.forEachIndexed { k, i ->
            onProgress?.invoke(k + 1, list.size)
            val bmp = render(src, i, dpi = dpi, maxSide = 4000)
            val f = StudioFiles.newFile(ctx, "${baseName}_page${i + 1}", fmt.ext, dir)
            ImageIO.write(bmp, fmt, 90, f, dpi)
            bmp.recycle()
            outs += f
        }
        return outs
    }

    /** PDF ka text (PdfBox). Har page ke aage "— Page N —". */
    fun extractText(ctx: Context, src: File, maxChars: Int = 400_000): String {
        init(ctx)
        PDDocument.load(src, mem()).use { doc ->
            val sb = StringBuilder()
            val stripper = PDFTextStripper()
            for (p in 1..doc.numberOfPages) {
                stripper.startPage = p
                stripper.endPage = p
                val t = stripper.getText(doc).trim()
                if (t.isNotEmpty()) sb.append("— Page $p —\n").append(t).append("\n\n")
                if (sb.length > maxChars) break
            }
            return sb.toString().trim().take(maxChars)
        }
    }

    /** Scan ki hui PDF ka OCR: har page render karke ML Kit. */
    suspend fun ocr(ctx: Context, src: File, script: OcrEngine.Script, onProgress: ((Int, Int) -> Unit)? = null): String {
        val n = pageCount(src)
        val sb = StringBuilder()
        for (i in 0 until n) {
            onProgress?.invoke(i + 1, n)
            val bmp = render(src, i, dpi = 200, maxSide = 2600)
            val t = OcrEngine.recognize(bmp, script)
            bmp.recycle()
            if (t.isNotBlank()) sb.append("— Page ${i + 1} —\n").append(t).append("\n\n")
        }
        return sb.toString().trim()
    }
}
