package com.aiworker.app.studio

import org.json.JSONObject

/** Chat se Studio ka kaam. */
enum class StudioOp(val key: String, val needsImages: Boolean, val needsPdfs: Boolean) {
    IMG_COMPRESS("compress_image", true, false),
    IMG_RESIZE("resize_image", true, false),
    IMG_CONVERT("convert_image", true, false),
    IMG_ROTATE("rotate_image", true, false),
    IMG_SCAN("scan_cleanup", true, false),
    IMG_REMOVE_BG("remove_background", true, false),
    IMG_PASSPORT("passport_photo", true, false),
    IMG_ENHANCE("enhance_image", true, false),
    IMG_OCR("ocr_image", true, false),
    IMAGES_TO_PDF("images_to_pdf", true, false),
    PDF_MERGE("merge_pdf", false, true),
    PDF_SPLIT("split_pdf", false, true),
    PDF_COMPRESS("compress_pdf", false, true),
    PDF_TO_IMAGES("pdf_to_images", false, true),
    PDF_ROTATE("rotate_pdf", false, true),
    PDF_DELETE_PAGES("delete_pdf_pages", false, true),
    PDF_EXTRACT_TEXT("extract_pdf_text", false, true),
    PDF_OCR("ocr_pdf", false, true);

    companion object {
        fun from(key: String?): StudioOp? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }
    }
}

/** Chat se aaya Studio ka hukm, saare vikalp ke saath (jo nahi diya wo null). */
data class StudioRequest(
    val op: StudioOp,
    val targetBytes: Long? = null,
    val quality: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val percent: Double? = null,
    val format: ImgFormat? = null,
    val degrees: Int? = null,
    val pages: String? = null,
    val pdfQuality: PdfQuality? = null,
    val whiteBackground: Boolean = false
) {
    /** Kya judi files is kaam ke liye kaafi hain? null = haan, warna Hindi sandesh. */
    fun checkInputs(images: Int, pdfs: Int): String? = when {
        op == StudioOp.PDF_MERGE && pdfs < 2 -> "PDF जोड़ने (merge) के लिए कम से कम 2 PDF जोड़ें।"
        op.needsPdfs && pdfs < 1 -> "इस काम के लिए PDF जोड़ें (+ → PDF)।"
        op.needsImages && images < 1 -> "इस काम के लिए फ़ोटो जोड़ें (+ → गैलरी या कैमरा)।"
        else -> null
    }

    companion object {
        /** Gemini ke JSON ("studio" object) se. Galat op par null. */
        fun fromJson(o: JSONObject?): StudioRequest? {
            if (o == null) return null
            val op = StudioOp.from(o.optString("op")) ?: return null
            fun optIntOrNull(k: String): Int? = if (o.has(k) && !o.isNull(k)) o.optInt(k, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE && it > 0 } else null
            fun optDoubleOrNull(k: String): Double? = if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { !it.isNaN() && it > 0 } else null
            val target = when {
                optDoubleOrNull("target_kb") != null -> (optDoubleOrNull("target_kb")!! * 1024).toLong()
                optDoubleOrNull("target_mb") != null -> (optDoubleOrNull("target_mb")!! * 1024 * 1024).toLong()
                else -> null
            }
            val bg = o.optString("background", "").lowercase()
            return StudioRequest(
                op = op,
                targetBytes = target,
                quality = optIntOrNull("quality")?.coerceIn(1, 100),
                width = optIntOrNull("width"),
                height = optIntOrNull("height"),
                percent = optDoubleOrNull("percent"),
                format = ImgFormat.from(o.optString("format", "")),
                degrees = if (o.has("degrees") && !o.isNull("degrees")) ImageMath.normalizeDegrees(o.optInt("degrees", 90)) else null,
                pages = o.optString("pages", "").trim().ifBlank { null },
                pdfQuality = if (o.has("level")) PdfQuality.from(o.optString("level")) else null,
                whiteBackground = bg == "white" || bg == "safed" || bg == "सफ़ेद"
            )
        }
    }
}

/**
 * Bina AI ke saaf-saaf pehchaan: jab sandesh mein Studio wala kaam saaf likha ho (aur sahi files judi hon),
 * to seedha Studio chalate hain (tez, offline, pakka). Shaq ho to null -> Gemini tay karta hai.
 */
object StudioIntentParser {

    private fun has(t: String, vararg words: String) = words.any { t.contains(it) }

    fun parse(message: String, images: Int, pdfs: Int): StudioRequest? {
        if (images == 0 && pdfs == 0) return null
        val t = message.lowercase().trim()
        if (t.isEmpty()) return null

        val sizeMatch = Regex("""(\d+(?:[.,]\d+)?)\s*(kb|mb|केबी|एमबी)\b""").find(t)
            ?: Regex("""(\d+(?:[.,]\d+)?)\s*(kb|mb|केबी|एमबी)""").find(t)
        val targetBytes = sizeMatch?.let { ImageMath.parseSize(it.value) }
        val wh = Regex("""(\d{2,5})\s*[x×*]\s*(\d{2,5})""").find(t)
        val pct = Regex("""(\d{1,3}(?:\.\d+)?)\s*(%|percent|प्रतिशत|pratishat)""").find(t)?.groupValues?.get(1)?.toDoubleOrNull()
        val deg = Regex("""(90|180|270)""").find(t)?.value?.toInt()
        val pagesText = Regex("""(\d+\s*(?:-|–|to|से)\s*\d+(?:\s*,\s*\d+(?:\s*(?:-|–|to|से)\s*\d+)?)*|\d+(?:\s*,\s*\d+)+)""").find(t)?.value
        val fmt = when {
            has(t, "png") -> ImgFormat.PNG
            has(t, "webp") -> ImgFormat.WEBP
            has(t, "jpg", "jpeg") -> ImgFormat.JPG
            else -> null
        }
        val compressWords = has(t, "compress", "कंप्रेस", "chhota", "chota", "छोटा", "छोटी", "size kam", "साइज़ कम", "साइज कम", "kam karo", "reduce")
        val rotateWords = has(t, "rotate", "घुमा", "ghuma")
        val convertWords = has(t, "convert", "बदल", "badal", "bana", "बना", " me ", " में", "mein", " to ")

        if (pdfs > 0) {
            if (pdfs >= 2 && has(t, "merge", "मर्ज", "जोड़", "जोड", "jod", "combine", "ek pdf", "एक pdf", "एक पीडीएफ")) return StudioRequest(StudioOp.PDF_MERGE)
            if (has(t, "split", "स्प्लिट", "अलग", "alag", "तोड़", "tod")) return StudioRequest(StudioOp.PDF_SPLIT, pages = pagesText)
            if (has(t, "delete page", "page delete", "remove page", "पेज हटा", "page hata", "पेज डिलीट", "page nikal", "पेज निकाल"))
                return pagesText?.let { StudioRequest(StudioOp.PDF_DELETE_PAGES, pages = it) }
            if (compressWords || targetBytes != null) {
                val level = when {
                    has(t, "low", "बहुत छोटा", "bahut chhota", "smallest", "max") -> PdfQuality.LOW
                    has(t, "high", "अच्छी quality", "achhi quality") -> PdfQuality.HIGH
                    else -> null
                }
                return StudioRequest(StudioOp.PDF_COMPRESS, pdfQuality = level, targetBytes = targetBytes)
            }
            if (fmt != null && fmt != ImgFormat.WEBP && (convertWords || has(t, "image", "photo", "फ़ोटो", "फोटो", "इमेज")))
                return StudioRequest(StudioOp.PDF_TO_IMAGES, format = fmt)
            if (has(t, "photo bana", "फ़ोटो बना", "फोटो बना", "images bana", "to image", "to images"))
                return StudioRequest(StudioOp.PDF_TO_IMAGES, format = ImgFormat.JPG)
            if (rotateWords) return StudioRequest(StudioOp.PDF_ROTATE, degrees = deg ?: 90, pages = pagesText)
            if (has(t, "ocr")) return StudioRequest(StudioOp.PDF_OCR)
            if (has(t, "extract text", "text nikal", "टेक्स्ट निकाल", "text extract", "copy text")) return StudioRequest(StudioOp.PDF_EXTRACT_TEXT)
            if (images == 0) return null
        }

        if (images > 0) {
            val mentionsPdf = has(t, "pdf", "पीडीएफ")
            if (mentionsPdf && pdfs == 0 && (convertWords || has(t, "make", "create"))) return StudioRequest(StudioOp.IMAGES_TO_PDF)
            if (has(t, "passport", "पासपोर्ट")) return StudioRequest(StudioOp.IMG_PASSPORT, whiteBackground = !has(t, "no white", "bina safed"))
            if (has(t, "background", "बैकग्राउंड", "बैकग्राउन्ड", "bg ") && has(t, "remove", "हटा", "hata", "white", "safed", "सफ़ेद", "सफेद", "transparent"))
                return StudioRequest(StudioOp.IMG_REMOVE_BG, whiteBackground = has(t, "white", "safed", "सफ़ेद", "सफेद"))
            if (targetBytes != null && !has(t, "pdf")) return StudioRequest(StudioOp.IMG_COMPRESS, targetBytes = targetBytes, format = fmt)
            if (has(t, "resize", "रीसाइज़", "रिसाइज", "pixel", "पिक्सल") || wh != null || (pct != null && !compressWords)) {
                return StudioRequest(
                    StudioOp.IMG_RESIZE,
                    width = wh?.groupValues?.get(1)?.toIntOrNull(),
                    height = wh?.groupValues?.get(2)?.toIntOrNull(),
                    percent = if (wh == null) pct else null,
                    format = fmt
                )
            }
            if (compressWords) return StudioRequest(StudioOp.IMG_COMPRESS, quality = pct?.toInt(), format = fmt)
            if (fmt != null && convertWords) return StudioRequest(StudioOp.IMG_CONVERT, format = fmt)
            if (rotateWords) return StudioRequest(StudioOp.IMG_ROTATE, degrees = deg ?: 90)
            if (has(t, "ocr")) return StudioRequest(StudioOp.IMG_OCR)
            if (has(t, "scan", "स्कैन", "black and white", "black & white", "ब्लैक एंड व्हाइट", "grayscale", "greyscale"))
                return StudioRequest(StudioOp.IMG_SCAN)
            if (has(t, "enhance", "एन्हांस", "brightness", "sharp", "शार्प")) return StudioRequest(StudioOp.IMG_ENHANCE)
        }
        return null
    }
}
