package com.aiworker.app.studio

/**
 * PDF Studio mein ek page ki jagah: kis source PDF (sourceIndex) ka kaunsa page (pageIndex, 0 se),
 * kitna ghumaya (rotation, 0/90/180/270) aur kya kaata (crop, normalized), ya ek photo se bana naya page.
 */
data class PageRef(
    val sourceIndex: Int,
    val pageIndex: Int,
    val rotation: Int = 0,
    val crop: ImageMath.NRect? = null,
    /** Photo se joda gaya page (sourceIndex = -1). */
    val imagePath: String? = null,
    /** UI ke liye sthir id (reorder ke baad bhi same). */
    val uid: Long = nextUid()
) {
    val isImage get() = imagePath != null

    companion object {
        private var counter = 0L
        @Synchronized fun nextUid(): Long = ++counter
    }
}

/** Pages ki list par saare kaam: sab pure functions, nayi list lautate hain. */
object PageOps {

    fun initial(sourceIndex: Int, pageCount: Int): List<PageRef> = List(pageCount) { PageRef(sourceIndex, it) }

    /** from wale page ko to par le jao (dono 0 se). */
    fun move(pages: List<PageRef>, from: Int, to: Int): List<PageRef> {
        if (from !in pages.indices || to !in pages.indices || from == to) return pages
        val m = pages.toMutableList()
        val p = m.removeAt(from)
        m.add(to, p)
        return m
    }

    fun moveUp(pages: List<PageRef>, index: Int) = move(pages, index, index - 1)
    fun moveDown(pages: List<PageRef>, index: Int) = move(pages, index, index + 1)

    fun delete(pages: List<PageRef>, indices: Set<Int>): List<PageRef> = pages.filterIndexed { i, _ -> i !in indices }

    /** at position par naye pages daalo (at = pages.size matlab aakhir mein). */
    fun insert(pages: List<PageRef>, at: Int, newPages: List<PageRef>): List<PageRef> {
        val pos = at.coerceIn(0, pages.size)
        return pages.subList(0, pos) + newPages + pages.subList(pos, pages.size)
    }

    fun rotate(pages: List<PageRef>, indices: Set<Int>, degrees: Int): List<PageRef> = pages.mapIndexed { i, p ->
        if (i in indices) p.copy(rotation = ImageMath.normalizeDegrees(p.rotation + degrees)) else p
    }

    fun crop(pages: List<PageRef>, indices: Set<Int>, rect: ImageMath.NRect?): List<PageRef> = pages.mapIndexed { i, p ->
        if (i in indices) p.copy(crop = rect?.clamped()) else p
    }

    /** Ulta kram. */
    fun reverse(pages: List<PageRef>): List<PageRef> = pages.reversed()

    /** Naya kram: order[i] = purani list ka index jo nayi jagah i par aayega. Galat order par null. */
    fun reorder(pages: List<PageRef>, order: List<Int>): List<PageRef>? {
        if (order.size != pages.size || order.toSet() != pages.indices.toSet()) return null
        return order.map { pages[it] }
    }

    /**
     * "1-3, 5, 8-10" jaisa page range (1 se ginti) -> 0-based indices (kram same, dohraav hata kar).
     * "all"/"sab" = saare. Galat ya seema se bahar par null.
     */
    fun parseRanges(text: String, pageCount: Int): List<Int>? {
        val t = text.trim().lowercase()
        if (pageCount <= 0) return null
        if (t.isEmpty() || t == "all" || t == "sab" || t == "सब" || t == "सभी") return (0 until pageCount).toList()
        val out = LinkedHashSet<Int>()
        val norm = t.replace(Regex("""\s*(-|–|to|से)\s*"""), "-")
        for (part in norm.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }) {
            val m = Regex("""^(\d+)-(\d+|end|last)$""").find(part)
            if (m != null) {
                val a = m.groupValues[1].toInt()
                val b = when (m.groupValues[2]) { "end", "last" -> pageCount; else -> m.groupValues[2].toInt() }
                if (a < 1 || b < 1 || a > pageCount || b > pageCount) return null
                val range = if (a <= b) a..b else a downTo b
                for (p in range) out += p - 1
            } else {
                val n = part.toIntOrNull() ?: return null
                if (n < 1 || n > pageCount) return null
                out += n - 1
            }
        }
        return out.toList().ifEmpty { null }
    }

    /**
     * Split: groups (har group ek nayi PDF). mode:
     *  - every N pages
     *  - ranges list ("1-3", "4-6")
     */
    fun splitEvery(pageCount: Int, n: Int): List<List<Int>> {
        if (pageCount <= 0 || n <= 0) return emptyList()
        return (0 until pageCount).chunked(n)
    }

    fun splitByRanges(rangeTexts: List<String>, pageCount: Int): List<List<Int>>? {
        val groups = rangeTexts.map { parseRanges(it, pageCount) ?: return null }
        return groups.filter { it.isNotEmpty() }.ifEmpty { null }
    }

    /** "1-3;4-6" ya "1-3 | 4-6" jaisa text -> ranges. Ek hi range ho to bachi hui pages alag file mein. */
    fun splitSpec(text: String, pageCount: Int): List<List<Int>>? {
        val parts = text.split(';', '|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val groups = splitByRanges(parts, pageCount) ?: return null
        if (groups.size == 1) {
            val rest = (0 until pageCount).filter { it !in groups[0] }
            return if (rest.isEmpty()) groups else groups + listOf(rest)
        }
        return groups
    }
}

/** PDF export quality presets: render DPI + JPEG quality. */
enum class PdfQuality(val label: String, val dpi: Int, val jpegQuality: Int) {
    HIGH("High (150 dpi)", 150, 85),
    MEDIUM("Medium (110 dpi)", 110, 70),
    LOW("Low — सबसे छोटी (80 dpi)", 80, 50);

    companion object {
        fun from(s: String?): PdfQuality = when (s?.trim()?.lowercase()) {
            "high", "best", "ज़्यादा", "zyada" -> HIGH
            "low", "small", "smallest", "max", "कम", "kam" -> LOW
            else -> MEDIUM
        }
    }
}

/** PDF page size points mein (1 point = 1/72 inch). */
object PdfMath {
    const val A4_W = 595f
    const val A4_H = 842f

    /** Page (points) ko DPI par render karne ke pixels. */
    fun renderPx(pointsW: Float, pointsH: Float, dpi: Int, maxSide: Int = 3000): Pair<Int, Int> {
        var w = pointsW / 72f * dpi
        var h = pointsH / 72f * dpi
        val long = maxOf(w, h)
        if (long > maxSide) { val f = maxSide / long; w *= f; h *= f }
        return maxOf(1, Math.round(w)) to maxOf(1, Math.round(h))
    }

    /** Photo ko A4 page par fit (margin ke saath) — rect [x, y, w, h] points mein (PDF origin neeche-baayein). */
    fun fitImageOnPage(imgW: Int, imgH: Int, pageW: Float, pageH: Float, margin: Float): FloatArray {
        val aw = pageW - 2 * margin; val ah = pageH - 2 * margin
        val f = minOf(aw / imgW, ah / imgH)
        val w = imgW * f; val h = imgH * f
        return floatArrayOf((pageW - w) / 2, (pageH - h) / 2, w, h)
    }

    /**
     * Dikhne wale (rotation ke baad) page par normalized rect (0..1, upar-baayein se) ko
     * bina-ghumaye page ke normalized rect (x baayein se, y upar se) mein badlo.
     * rotation = page ka kul /Rotate (clockwise, 0/90/180/270).
     */
    fun visualToUnrotated(r: ImageMath.NRect, rotation: Int): ImageMath.NRect {
        fun map(u: Float, v: Float): Pair<Float, Float> = when (ImageMath.normalizeDegrees(rotation)) {
            90 -> v to (1f - u)
            180 -> (1f - u) to (1f - v)
            270 -> (1f - v) to u
            else -> u to v
        }
        val a = map(r.left, r.top)
        val b = map(r.right, r.bottom)
        return ImageMath.NRect(minOf(a.first, b.first), minOf(a.second, b.second), maxOf(a.first, b.first), maxOf(a.second, b.second))
    }

    /**
     * Unrotated normalized rect -> PDF user-space rect [x, y, w, h] (y neeche se), box = page ka crop box
     * (llx, lly, width, height).
     */
    fun toPdfRect(r: ImageMath.NRect, llx: Float, lly: Float, bw: Float, bh: Float): FloatArray {
        val x = llx + r.left * bw
        val w = r.width * bw
        val y = lly + (1f - r.bottom) * bh
        val h = r.height * bh
        return floatArrayOf(x, y, w, h)
    }
}
