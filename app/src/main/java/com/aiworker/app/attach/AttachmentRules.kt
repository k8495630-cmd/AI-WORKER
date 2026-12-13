package com.aiworker.app.attach

/**
 * Attachment ke niyam (size, prakaar). Android par nirbhar nahi, isliye unit test ho sakta hai.
 *
 * App khud koi limit/paywall nahi lagata. Sirf ek takneeki seema: Gemini inline_data ki poori request
 * 20 MB tak ho sakti hai, aur base64 se size ~33% badhta hai, isliye ek message mein asli files ka kul size 14 MB tak.
 * Zyada files alag-alag messages mein bhej sakte hain.
 */
object AttachmentRules {
    const val MB = 1024L * 1024L
    const val MAX_TOTAL_INLINE_BYTES = 14 * MB
    const val MAX_VIDEO_BYTES = 14 * MB
    const val MAX_AUDIO_BYTES = 14 * MB
    const val MAX_PDF_BYTES = 14 * MB
    /** Badi photo bhi downscale ke baad chhoti ho jaati hai; asli file 40 MB tak le sakte hain. */
    const val MAX_IMAGE_SOURCE_BYTES = 40 * MB
    const val MAX_DOC_SOURCE_BYTES = 25 * MB
    const val MAX_TEXT_SOURCE_BYTES = 5 * MB
    /** App ki taraf se files ki ginti par koi rok nahi (sirf Gemini ki 20 MB request seema). */
    const val MAX_COUNT = Int.MAX_VALUE
    /** Bahut lambi file ka text: Gemini ke context (~1M token) ke andar rehne ke liye. */
    const val MAX_TEXT_CHARS = 500_000
    const val IMAGE_MAX_SIDE = 1600

    private val TEXT_EXT = setOf(
        "txt", "csv", "tsv", "md", "json", "xml", "html", "htm", "log", "kt", "java", "py", "js", "ts",
        "css", "yaml", "yml", "ini", "srt", "vcf", "sql", "sh", "gradle", "kts", "properties"
    )

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase()

    /** mime + naam se prakaar. */
    fun kindFor(mime: String?, name: String): AttachKind {
        val m = (mime ?: "").lowercase()
        val e = ext(name)
        return when {
            m.startsWith("image/") || e in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp") -> AttachKind.IMAGE
            m == "application/pdf" || e == "pdf" -> AttachKind.PDF
            m == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" || e == "docx" -> AttachKind.DOCX
            m == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" || e == "xlsx" -> AttachKind.XLSX
            m.startsWith("video/") || e in setOf("mp4", "3gp", "mkv", "webm", "mov") -> AttachKind.VIDEO
            m.startsWith("audio/") || e in setOf("m4a", "mp3", "wav", "aac", "ogg", "opus", "amr", "flac") -> AttachKind.AUDIO
            m.startsWith("text/") || e in TEXT_EXT || m == "application/json" || m == "application/xml" -> AttachKind.TEXT
            else -> AttachKind.OTHER
        }
    }

    /** Gemini ko bhejne layak mime. */
    fun geminiMime(kind: AttachKind, mime: String?, name: String): String {
        val m = (mime ?: "").lowercase()
        return when (kind) {
            AttachKind.IMAGE -> "image/jpeg" // hum har photo ko JPEG mein badal dete hain
            AttachKind.PDF -> "application/pdf"
            AttachKind.VIDEO -> when {
                m.startsWith("video/") -> m
                ext(name) == "3gp" -> "video/3gpp"
                ext(name) == "webm" -> "video/webm"
                ext(name) == "mov" -> "video/quicktime"
                else -> "video/mp4"
            }
            AttachKind.AUDIO -> when (ext(name)) {
                "m4a", "aac" -> "audio/aac"
                "mp3" -> "audio/mp3"
                "wav" -> "audio/wav"
                "ogg", "opus" -> "audio/ogg"
                "flac" -> "audio/flac"
                else -> if (m.startsWith("audio/")) m else "audio/aac"
            }
            else -> if (m.isNotBlank()) m else "application/octet-stream"
        }
    }

    /** Ek file jodne se pehle jaanch. null = theek, warna Hindi sandesh. */
    fun checkSingle(kind: AttachKind, sourceBytes: Long, name: String): String? {
        val mb = "%.1f".format(sourceBytes / MB.toDouble())
        return when (kind) {
            AttachKind.VIDEO -> if (sourceBytes > MAX_VIDEO_BYTES)
                "वीडियो \"$name\" बहुत बड़ा है ($mb MB)। 14 MB से छोटा वीडियो भेजें, या वीडियो छोटा/कट करके भेजें।" else null
            AttachKind.AUDIO -> if (sourceBytes > MAX_AUDIO_BYTES)
                "ऑडियो \"$name\" बहुत बड़ा है ($mb MB)। 14 MB से छोटा ऑडियो भेजें।" else null
            AttachKind.PDF -> if (sourceBytes > MAX_PDF_BYTES)
                "PDF \"$name\" बहुत बड़ी है ($mb MB)। 14 MB से छोटी PDF भेजें।" else null
            AttachKind.IMAGE -> if (sourceBytes > MAX_IMAGE_SOURCE_BYTES)
                "फ़ोटो \"$name\" बहुत बड़ी है ($mb MB)।" else null
            AttachKind.DOCX, AttachKind.XLSX -> if (sourceBytes > MAX_DOC_SOURCE_BYTES)
                "फ़ाइल \"$name\" बहुत बड़ी है ($mb MB)। 25 MB से छोटी फ़ाइल भेजें।" else null
            AttachKind.TEXT -> if (sourceBytes > MAX_TEXT_SOURCE_BYTES)
                "टेक्स्ट फ़ाइल \"$name\" बहुत बड़ी है ($mb MB)। 5 MB से छोटी फ़ाइल भेजें।" else null
            AttachKind.OTHER -> "\"$name\" इस तरह की फ़ाइल AI नहीं पढ़ सकता। फ़ोटो, PDF, Word (.docx), Excel (.xlsx), वीडियो, ऑडियो या टेक्स्ट फ़ाइल भेजें।"
            AttachKind.LOCATION -> null
        }
    }

    /** Bhejne se pehle poori list ki jaanch. null = theek. */
    fun checkTotal(list: List<Attachment>): String? {
        val inline = list.filter { it.kind.inline }.sumOf { it.size }
        if (inline > MAX_TOTAL_INLINE_BYTES) {
            val mb = "%.1f".format(inline / MB.toDouble())
            return "सारी फ़ाइलें मिलाकर बहुत बड़ी हैं ($mb MB)। कुल 14 MB तक भेज सकते हैं, कुछ फ़ाइलें हटाइए।"
        }
        return null
    }

    /** Badi photo ko kitna chhota karein: lambi side <= maxSide. */
    fun scaledSize(w: Int, h: Int, maxSide: Int = IMAGE_MAX_SIDE): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return w to h
        val longSide = maxOf(w, h)
        if (longSide <= maxSide) return w to h
        val f = maxSide.toDouble() / longSide
        return maxOf(1, Math.round(w * f).toInt()) to maxOf(1, Math.round(h * f).toInt())
    }

    /** BitmapFactory ke liye inSampleSize (2 ki ghaat), taaki memory kam lage. */
    fun sampleSize(w: Int, h: Int, maxSide: Int = IMAGE_MAX_SIDE): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }

    fun locationText(lat: Double, lng: Double, accuracyM: Float?): String {
        val la = "%.6f".format(java.util.Locale.US, lat)
        val lo = "%.6f".format(java.util.Locale.US, lng)
        val acc = accuracyM?.let { " (accuracy ~${it.toInt()} m)" } ?: ""
        return "Latitude $la, Longitude $lo$acc. Map: https://maps.google.com/?q=$la,$lo"
    }
}
