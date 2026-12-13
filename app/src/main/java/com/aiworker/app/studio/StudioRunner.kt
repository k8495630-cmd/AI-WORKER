package com.aiworker.app.studio

import android.content.Context
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** Studio ke kaam ki Hindi galti (user ko seedha dikhti hai). */
class StudioException(val messageHi: String) : Exception(messageHi)

/** Bani hui file. kind: "image" | "pdf" | "text". */
data class StudioFile(val path: String, val name: String, val mime: String, val kind: String) {
    val file get() = File(path)
    val size get() = file.length()
}

/** Kaam ka natija: chat card ka title, chhota vivaran (markdown), files, aur nikla text (OCR/extract). */
data class StudioOutput(val title: String, val details: String, val files: List<StudioFile>, val text: String = "")

fun fmtSize(b: Long): String = when {
    b >= 1024 * 1024 -> "%.2f MB".format(b / (1024.0 * 1024.0))
    b >= 1024 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}

/**
 * Chat se aaye Studio hukm ko chalata hai (wahi functions jo Photo/PDF Studio screen use karti hai).
 * images/pdfs = app ke andar ki files. outDir = jahan nayi files banengi.
 */
object StudioRunner {

    private fun imageFile(f: File, name: String = f.name): StudioFile {
        val fmt = ImgFormat.from(f.extension) ?: ImgFormat.JPG
        return StudioFile(f.absolutePath, name, fmt.mime, "image")
    }

    private fun pdfFile(f: File): StudioFile = StudioFile(f.absolutePath, f.name, "application/pdf", "pdf")

    private fun base(f: File) = f.nameWithoutExtension.substringBefore("_2").ifBlank { "photo" }

    suspend fun run(
        ctx: Context,
        req: StudioRequest,
        images: List<File>,
        pdfs: List<File>,
        outDir: File,
        onProgress: (String) -> Unit
    ): StudioOutput = withContext(Dispatchers.Default) {
        req.checkInputs(images.size, pdfs.size)?.let { throw StudioException(it) }
        try {
            when (req.op) {
                StudioOp.IMG_COMPRESS, StudioOp.IMG_RESIZE, StudioOp.IMG_CONVERT, StudioOp.IMG_ROTATE,
                StudioOp.IMG_SCAN, StudioOp.IMG_ENHANCE, StudioOp.IMG_REMOVE_BG -> photos(ctx, req, images, outDir, onProgress)
                StudioOp.IMG_PASSPORT -> passport(ctx, req, images.first(), outDir, onProgress)
                StudioOp.IMG_OCR -> {
                    val sb = StringBuilder()
                    images.forEachIndexed { i, f ->
                        coroutineContext.ensureActive()
                        onProgress("फ़ोटो ${i + 1}/${images.size} से टेक्स्ट पढ़ रहा हूँ…")
                        val img = ImageIO.loadFile(f.absolutePath) ?: throw StudioException("फ़ोटो नहीं खुली: ${f.name}")
                        val t = OcrEngine.recognize(img.bitmap)
                        if (images.size > 1) sb.append("— ${f.name} —\n")
                        sb.append(t.ifBlank { "(कोई टेक्स्ट नहीं मिला)" }).append("\n\n")
                    }
                    val text = sb.toString().trim()
                    StudioOutput("फ़ोटो से टेक्स्ट (OCR) ✅", "ML Kit से फ़ोन पर ही पढ़ा गया (हिंदी + English)।", emptyList(), text)
                }
                StudioOp.IMAGES_TO_PDF -> {
                    onProgress("PDF बना रहा हूँ…")
                    val out = StudioFiles.newFile(ctx, "photos", "pdf", outDir)
                    PdfOps.imagesToPdf(ctx, images, out, 80, true) { i, n -> onProgress("पेज $i/$n जोड़ रहा हूँ…") }
                    StudioOutput("फ़ोटो से PDF बन गई ✅", "${images.size} पेज • ${fmtSize(out.length())} • A4", listOf(pdfFile(out)))
                }
                StudioOp.PDF_MERGE -> {
                    val opened = pdfs.map { openOrThrow(ctx, it) }
                    val pages = opened.flatMapIndexed { si, o -> PageOps.initial(si, o.pageCount) }
                    onProgress("${pdfs.size} PDF जोड़ रहा हूँ…")
                    val out = StudioFiles.newFile(ctx, "merged", "pdf", outDir)
                    PdfOps.build(ctx, opened.map { it.file }, pages, out) { i, n -> onProgress("पेज $i/$n…") }
                    StudioOutput("PDF जुड़ गईं ✅", "${pdfs.size} फ़ाइलें → 1 PDF • ${pages.size} पेज • ${fmtSize(out.length())}", listOf(pdfFile(out)))
                }
                StudioOp.PDF_SPLIT -> {
                    val o = openOrThrow(ctx, pdfs.first())
                    val groups = req.pages?.let { PageOps.splitSpec(it, o.pageCount) } ?: PageOps.splitEvery(o.pageCount, 1)
                    if (groups.isEmpty()) throw StudioException("पेज नंबर समझ नहीं आए (इस PDF में ${o.pageCount} पेज हैं)।")
                    val outs = groups.mapIndexed { gi, g ->
                        coroutineContext.ensureActive()
                        onProgress("हिस्सा ${gi + 1}/${groups.size} बना रहा हूँ…")
                        val label = if (g.size == 1) "p${g[0] + 1}" else "p${g.first() + 1}-${g.last() + 1}"
                        val out = StudioFiles.newFile(ctx, "${base(pdfs.first())}_$label", "pdf", outDir)
                        PdfOps.build(ctx, listOf(o.file), g.map { PageRef(0, it) }, out)
                        pdfFile(out)
                    }
                    StudioOutput("PDF अलग हो गई ✅", "${o.pageCount} पेज → ${outs.size} फ़ाइलें", outs)
                }
                StudioOp.PDF_DELETE_PAGES -> {
                    val o = openOrThrow(ctx, pdfs.first())
                    val del = req.pages?.let { PageOps.parseRanges(it, o.pageCount) }
                        ?: throw StudioException("कौन से पेज हटाने हैं? जैसे: \"पेज 2-3 हटाओ\" (इस PDF में ${o.pageCount} पेज हैं)।")
                    val keep = PageOps.delete(PageOps.initial(0, o.pageCount), del.toSet())
                    if (keep.isEmpty()) throw StudioException("सारे पेज नहीं हटा सकते।")
                    val out = StudioFiles.newFile(ctx, base(pdfs.first()) + "_edited", "pdf", outDir)
                    PdfOps.build(ctx, listOf(o.file), keep, out)
                    StudioOutput("पेज हटा दिए ✅", "${del.size} पेज हटाए • अब ${keep.size} पेज", listOf(pdfFile(out)))
                }
                StudioOp.PDF_ROTATE -> {
                    val o = openOrThrow(ctx, pdfs.first())
                    val idx = req.pages?.let { PageOps.parseRanges(it, o.pageCount) } ?: (0 until o.pageCount).toList()
                    val pages = PageOps.rotate(PageOps.initial(0, o.pageCount), idx.toSet(), req.degrees ?: 90)
                    val out = StudioFiles.newFile(ctx, base(pdfs.first()) + "_rotated", "pdf", outDir)
                    PdfOps.build(ctx, listOf(o.file), pages, out)
                    StudioOutput("PDF घुमा दी ✅", "${idx.size} पेज ${req.degrees ?: 90}° घुमाए", listOf(pdfFile(out)))
                }
                StudioOp.PDF_COMPRESS -> {
                    val src = pdfs.first()
                    val o = openOrThrow(ctx, src)
                    val levels = if (req.pdfQuality != null) listOf(req.pdfQuality)
                    else if (req.targetBytes != null) listOf(PdfQuality.HIGH, PdfQuality.MEDIUM, PdfQuality.LOW)
                    else listOf(PdfQuality.MEDIUM)
                    var out: File? = null
                    var used = levels.first()
                    for (q in levels) {
                        coroutineContext.ensureActive()
                        out?.delete()
                        val f = StudioFiles.newFile(ctx, base(src) + "_compressed", "pdf", outDir)
                        PdfOps.rasterize(ctx, o.file, f, q) { i, n -> onProgress("${q.name}: पेज $i/$n छोटा कर रहा हूँ…") }
                        out = f; used = q
                        if (req.targetBytes == null || f.length() <= req.targetBytes) break
                    }
                    val f = out!!
                    val before = src.length()
                    if (f.length() >= before) {
                        f.delete()
                        throw StudioException("ये PDF पहले से ही छोटी है (${fmtSize(before)}); और छोटी करने पर साइज़ नहीं घटा।")
                    }
                    val reached = req.targetBytes?.let { if (f.length() <= it) " • लक्ष्य पूरा" else " • लक्ष्य ${fmtSize(it)} तक नहीं पहुँची (सबसे छोटा Low)" } ?: ""
                    StudioOutput("PDF छोटी हो गई ✅",
                        "${fmtSize(before)} → **${fmtSize(f.length())}** (${used.label})$reached\n_पेज फ़ोटो बन जाते हैं, इसलिए टेक्स्ट select नहीं होगा।_",
                        listOf(pdfFile(f)))
                }
                StudioOp.PDF_TO_IMAGES -> {
                    val o = openOrThrow(ctx, pdfs.first())
                    val fmt = if (req.format == ImgFormat.PNG) ImgFormat.PNG else ImgFormat.JPG
                    val idx = req.pages?.let { PageOps.parseRanges(it, o.pageCount) }
                    val outs = PdfOps.toImages(ctx, o.file, base(pdfs.first()), fmt, 150, idx, { i, n -> onProgress("पेज $i/$n → ${fmt.label}") }, outDir)
                    StudioOutput("PDF से ${fmt.label} बन गईं ✅", "${outs.size} फ़ोटो • 150 dpi", outs.map { imageFile(it) })
                }
                StudioOp.PDF_EXTRACT_TEXT, StudioOp.PDF_OCR -> {
                    val o = openOrThrow(ctx, pdfs.first())
                    var text = if (req.op == StudioOp.PDF_EXTRACT_TEXT) { onProgress("PDF का टेक्स्ट निकाल रहा हूँ…"); PdfOps.extractText(ctx, o.file) } else ""
                    var how = "PDF के अंदर का टेक्स्ट"
                    if (text.isBlank()) {
                        how = "स्कैन PDF — OCR (ML Kit) से पढ़ा"
                        text = PdfOps.ocr(ctx, o.file, OcrEngine.Script.AUTO) { i, n -> onProgress("OCR: पेज $i/$n पढ़ रहा हूँ…") }
                    }
                    StudioOutput("PDF से टेक्स्ट ✅", "${o.pageCount} पेज • $how", emptyList(), text.ifBlank { "(कोई टेक्स्ट नहीं मिला)" })
                }
            }
        } catch (e: StudioException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw StudioException("फ़ाइल बहुत बड़ी है, फ़ोन की memory कम पड़ गई। छोटी फ़ाइल आज़माएँ।")
        } catch (e: Exception) {
            android.util.Log.w("AIWorker", "studio fail", e)
            throw StudioException("काम पूरा नहीं हो पाया: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun openOrThrow(ctx: Context, f: File): PdfOpen.Ok = when (val r = PdfOps.open(ctx, f, f.name)) {
        is PdfOpen.Ok -> r
        PdfOpen.NeedsPassword, PdfOpen.WrongPassword ->
            throw StudioException("\"${f.name}\" पासवर्ड से लॉक है। इसे PDF Studio में खोलें और वहाँ पासवर्ड डालें (पासवर्ड चैट में न लिखें)।")
        is PdfOpen.Error -> throw StudioException(r.messageHi)
    }

    private suspend fun photos(ctx: Context, req: StudioRequest, images: List<File>, outDir: File, onProgress: (String) -> Unit): StudioOutput {
        val outs = ArrayList<StudioFile>()
        val lines = ArrayList<String>()
        var engineNote = ""
        images.forEachIndexed { i, f ->
            coroutineContext.ensureActive()
            onProgress(if (images.size > 1) "फ़ोटो ${i + 1}/${images.size}…" else "फ़ोटो पर काम कर रहा हूँ…")
            val img = ImageIO.loadFile(f.absolutePath) ?: throw StudioException("फ़ोटो नहीं खुली: ${f.name}")
            var bmp = img.bitmap
            val srcFmt = ImgFormat.from(f.extension) ?: ImgFormat.JPG
            var fmt = req.format ?: srcFmt
            var suffix = ""
            when (req.op) {
                StudioOp.IMG_RESIZE -> {
                    val (w, h) = if (req.percent != null) ImageMath.scaleByPercent(bmp.width, bmp.height, req.percent)
                    else ImageMath.resizeTo(bmp.width, bmp.height, req.width, req.height, keepAspect = !(req.width != null && req.height != null))
                    if (req.percent == null && req.width == null && req.height == null) throw StudioException("नया साइज़ बताइए, जैसे \"1080x1080\" या \"50%\"।")
                    bmp = ImageOps.resize(bmp, w, h); suffix = "_${w}x$h"
                }
                StudioOp.IMG_ROTATE -> { bmp = ImageOps.rotate(bmp, req.degrees ?: 90); suffix = "_rotated" }
                StudioOp.IMG_SCAN -> { bmp = ImageOps.scanCleanup(bmp, ImageOps.ScanMode.DOCUMENT); suffix = "_scan" }
                StudioOp.IMG_ENHANCE -> { bmp = ImageOps.adjust(bmp, 8f, 15f, 12f, 35f); suffix = "_enhanced" }
                StudioOp.IMG_REMOVE_BG -> {
                    onProgress("बैकग्राउंड हटा रहा हूँ (फ़ोन पर ही)…")
                    val m = BackgroundRemover.mask(bmp)
                    engineNote = m.engine.labelHi
                    bmp = ImageOps.applyMask(bmp, m.values, m.width, m.height, if (req.whiteBackground) Color.WHITE else null)
                    if (!req.whiteBackground && req.format == null) fmt = ImgFormat.PNG
                    suffix = if (req.whiteBackground) "_whitebg" else "_nobg"
                }
                StudioOp.IMG_CONVERT -> { suffix = "" }
                else -> {}
            }
            val out = StudioFiles.newFile(ctx, base(f) + suffix, fmt.ext, outDir)
            if (req.op == StudioOp.IMG_COMPRESS && req.targetBytes != null) {
                val t = ImageIO.writeToTarget(bmp, if (fmt == ImgFormat.PNG) ImgFormat.JPG else fmt, req.targetBytes, out.let {
                    if (fmt == ImgFormat.PNG) File(it.parentFile, it.nameWithoutExtension + ".jpg") else it
                })
                val note = if (t.result.reached) "" else " (इससे छोटी नहीं हो पाई)"
                val pngNote = if (fmt == ImgFormat.PNG) " • PNG को JPG में बदला (PNG का साइज़ तय नहीं होता)" else ""
                lines += "${f.name}: ${fmtSize(f.length())} → **${fmtSize(t.file.length())}** • ${t.width}×${t.height} • quality ${t.result.quality}$note$pngNote"
                outs += imageFile(t.file)
            } else {
                val q = req.quality ?: if (req.op == StudioOp.IMG_COMPRESS) 60 else 90
                ImageIO.write(bmp, fmt, q, out)
                lines += "${f.name} → **${out.name}** • ${bmp.width}×${bmp.height} • ${fmtSize(out.length())}"
                outs += imageFile(out)
            }
        }
        val title = when (req.op) {
            StudioOp.IMG_COMPRESS -> "फ़ोटो छोटी हो गई ✅"
            StudioOp.IMG_RESIZE -> "फ़ोटो का साइज़ बदल गया ✅"
            StudioOp.IMG_CONVERT -> "फ़ॉर्मेट बदल गया ✅"
            StudioOp.IMG_ROTATE -> "फ़ोटो घुमा दी ✅"
            StudioOp.IMG_SCAN -> "डॉक्यूमेंट साफ़ हो गया ✅"
            StudioOp.IMG_ENHANCE -> "फ़ोटो बेहतर हो गई ✅"
            StudioOp.IMG_REMOVE_BG -> "बैकग्राउंड हट गया ✅"
            else -> "हो गया ✅"
        }
        val extra = if (engineNote.isNotEmpty()) "\n_तरीका: ${engineNote}_" else ""
        return StudioOutput(title, lines.joinToString("\n") { "- $it" } + extra, outs)
    }

    private suspend fun passport(ctx: Context, req: StudioRequest, f: File, outDir: File, onProgress: (String) -> Unit): StudioOutput {
        val img = ImageIO.loadFile(f.absolutePath) ?: throw StudioException("फ़ोटो नहीं खुली: ${f.name}")
        var bmp = img.bitmap
        val spec = PassportMath.INDIA_PASSPORT
        var note = ""
        if (req.whiteBackground) {
            onProgress("बैकग्राउंड सफ़ेद कर रहा हूँ…")
            runCatching {
                val m = BackgroundRemover.mask(bmp, preferSelfie = true)
                bmp = ImageOps.applyMask(bmp, m.values, m.width, m.height, Color.WHITE)
            }.onFailure { note = "\n_बैकग्राउंड नहीं बदल पाया, असली बैकग्राउंड रखा।_" }
        }
        onProgress("35×45 mm (300 dpi) बना रहा हूँ…")
        bmp = ImageOps.crop(bmp, ImageMath.centeredAspect(bmp.width, bmp.height, spec.widthMm, spec.heightMm))
        val photo = ImageOps.passport(bmp, spec, 300, border = false)
        val single = StudioFiles.newFile(ctx, "passport_35x45", "jpg", outDir)
        ImageIO.write(photo, ImgFormat.JPG, 95, single, 300)
        val layout = PassportMath.layout(spec, PassportMath.PAPER_4X6)
        val sheetBmp = ImageOps.passportSheet(photo, layout, layout.capacity)
        val sheet = StudioFiles.newFile(ctx, "passport_sheet_4x6", "jpg", outDir)
        ImageIO.write(sheetBmp, ImgFormat.JPG, 95, sheet, 300)
        return StudioOutput("पासपोर्ट फ़ोटो तैयार ✅",
            "- 1 फ़ोटो: 35×45 mm • ${photo.width}×${photo.height} px • 300 dpi\n- 4×6 inch शीट: ${layout.capacity} कॉपी (${layout.cols}×${layout.rows}), काटने की लाइनों के साथ\n" +
                "_चेहरा बीच में न हो तो Photo Studio → Passport में crop ठीक करें।_$note",
            listOf(imageFile(single), imageFile(sheet)))
    }
}
