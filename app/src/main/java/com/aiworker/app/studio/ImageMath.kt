package com.aiworker.app.studio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Photo ka output format. */
enum class ImgFormat(val ext: String, val mime: String, val label: String, val lossy: Boolean) {
    JPG("jpg", "image/jpeg", "JPG", true),
    PNG("png", "image/png", "PNG", false),
    WEBP("webp", "image/webp", "WebP", true);

    companion object {
        fun from(s: String?): ImgFormat? = when (s?.trim()?.lowercase()?.removePrefix(".")) {
            "jpg", "jpeg" -> JPG
            "png" -> PNG
            "webp" -> WEBP
            else -> null
        }
    }
}

/**
 * Photo Studio ka saara hisaab (Android par nirbhar nahi, isliye unit test hota hai).
 */
object ImageMath {

    /** Lambi side ki seema: isse badi photo memory bachane ke liye chhoti karke kholte hain. */
    const val MAX_WORKING_SIDE = 4096

    /** Pixel size ko percent se badlo (kam se kam 1 px). */
    fun scaleByPercent(w: Int, h: Int, percent: Double): Pair<Int, Int> {
        val f = percent / 100.0
        return max(1, (w * f).roundToInt()) to max(1, (h * f).roundToInt())
    }

    /**
     * Nayi width/height. keepAspect = true par jo diya hai (width ya height) uske hisaab se doosra banta hai;
     * dono diye hon to dono ke andar fit karte hain.
     */
    fun resizeTo(w: Int, h: Int, targetW: Int?, targetH: Int?, keepAspect: Boolean): Pair<Int, Int> {
        require(w > 0 && h > 0)
        val tw = targetW?.takeIf { it > 0 }
        val th = targetH?.takeIf { it > 0 }
        if (tw == null && th == null) return w to h
        if (!keepAspect) return (tw ?: w) to (th ?: h)
        return when {
            tw != null && th != null -> {
                val f = min(tw.toDouble() / w, th.toDouble() / h)
                max(1, (w * f).roundToInt()) to max(1, (h * f).roundToInt())
            }
            tw != null -> tw to max(1, (h * tw.toDouble() / w).roundToInt())
            else -> max(1, (w * th!!.toDouble() / h).roundToInt()) to th
        }
    }

    /** Lambi side ko longSide tak laao (chhoti photo ko bada nahi karte jab upscale=false). */
    fun fitLongSide(w: Int, h: Int, longSide: Int, upscale: Boolean = false): Pair<Int, Int> {
        val cur = max(w, h)
        if (cur <= 0 || (!upscale && cur <= longSide)) return w to h
        val f = longSide.toDouble() / cur
        return max(1, (w * f).roundToInt()) to max(1, (h * f).roundToInt())
    }

    /** BitmapFactory inSampleSize (2 ki ghaat) taaki lambi side ~maxSide se kam na ho. */
    fun sampleSize(w: Int, h: Int, maxSide: Int = MAX_WORKING_SIDE): Int {
        var s = 1
        while (max(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }

    // ---------------- Target size (KB/MB) ----------------

    /** Ek koshish ka natija. */
    data class Attempt(val quality: Int, val scale: Double, val bytes: Long)

    /** Size targeting ka nateeja: kaunsi quality aur scale par file target ke andar aayi. */
    data class TargetResult(val quality: Int, val scale: Double, val bytes: Long, val reached: Boolean, val attempts: Int)

    /**
     * Target size (bytes) ke andar sabse achhi quality dhundho.
     * encode(quality, scale) = us quality aur scale (1.0 = asli size) par file kitne bytes ki bani.
     * Pehle quality par binary search (lossy format), phir bhi bada ho to photo chhoti (scale) karke dobara.
     * Lossless (PNG) mein quality ka asar nahi, sirf scale.
     */
    fun findForTarget(
        targetBytes: Long,
        lossy: Boolean,
        minQuality: Int = 10,
        maxQuality: Int = 95,
        minScale: Double = 0.05,
        maxAttempts: Int = 40,
        encode: (quality: Int, scale: Double) -> Long
    ): TargetResult {
        require(targetBytes > 0)
        var attempts = 0
        var scale = 1.0
        var best: Attempt? = null
        fun tryEnc(q: Int, s: Double): Long { attempts++; return encode(q, s) }

        while (attempts < maxAttempts) {
            if (lossy) {
                val top = tryEnc(maxQuality, scale)
                if (top <= targetBytes) return TargetResult(maxQuality, scale, top, true, attempts)
                var lo = minQuality
                var hi = maxQuality - 1
                var found: Attempt? = null
                var lowest: Attempt? = null
                while (lo <= hi && attempts < maxAttempts) {
                    val mid = (lo + hi) / 2
                    val b = tryEnc(mid, scale)
                    if (lowest == null || mid < lowest.quality) lowest = Attempt(mid, scale, b)
                    if (b <= targetBytes) { found = Attempt(mid, scale, b); lo = mid + 1 } else hi = mid - 1
                }
                if (found != null) return TargetResult(found.quality, found.scale, found.bytes, true, attempts)
                val low = lowest ?: Attempt(minQuality, scale, tryEnc(minQuality, scale))
                best = low
                // minQuality par bhi bada: size ke anupaat mein photo chhoti karo (thoda margin)
                val ratio = targetBytes.toDouble() / max(1L, low.bytes)
                val next = scale * min(0.9, sqrt(ratio) * 0.95)
                if (next < minScale) break
                scale = next
            } else {
                val b = tryEnc(100, scale)
                if (b <= targetBytes) return TargetResult(100, scale, b, true, attempts)
                best = Attempt(100, scale, b)
                val ratio = targetBytes.toDouble() / max(1L, b)
                val next = scale * min(0.9, sqrt(ratio) * 0.95)
                if (next < minScale) break
                scale = next
            }
        }
        val b = best ?: Attempt(minQuality, scale, 0)
        return TargetResult(b.quality, b.scale, b.bytes, false, attempts)
    }

    /** "200kb", "1.5 MB", "500" (KB maana) -> bytes. null = samajh nahi aaya. */
    fun parseSize(text: String): Long? {
        val m = Regex("""(\d+(?:[.,]\d+)?)\s*(kb|k|mb|m|केबी|एमबी)?""", RegexOption.IGNORE_CASE)
            .find(text.trim()) ?: return null
        val num = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (num <= 0) return null
        val unit = m.groupValues[2].lowercase()
        val bytes = when (unit) {
            "mb", "m", "एमबी" -> num * 1024 * 1024
            else -> num * 1024
        }
        return bytes.toLong()
    }

    // ---------------- Crop ----------------

    /** Normalized crop rect (0..1). */
    data class NRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
        fun clamped(minSize: Float = 0.02f): NRect {
            var l = left.coerceIn(0f, 1f - minSize)
            var t = top.coerceIn(0f, 1f - minSize)
            var r = right.coerceIn(l + minSize, 1f)
            var b = bottom.coerceIn(t + minSize, 1f)
            if (r - l < minSize) { r = min(1f, l + minSize); l = r - minSize }
            if (b - t < minSize) { b = min(1f, t + minSize); t = b - minSize }
            return NRect(l, t, r, b)
        }
        companion object { val FULL = NRect(0f, 0f, 1f, 1f) }
    }

    /**
     * Photo (w x h) ke beech mein sabse bada rect jiska aspect = aw:ah, normalized roop mein.
     */
    fun centeredAspect(w: Int, h: Int, aw: Double, ah: Double): NRect {
        val target = aw / ah
        val cur = w.toDouble() / h
        return if (cur > target) {
            val nw = (h * target) / w
            val l = ((1 - nw) / 2).toFloat()
            NRect(l, 0f, l + nw.toFloat(), 1f)
        } else {
            val nh = (w / target) / h
            val t = ((1 - nh) / 2).toFloat()
            NRect(0f, t, 1f, t + nh.toFloat())
        }
    }

    /** Normalized rect -> pixel rect [x, y, width, height] (photo ke andar). */
    fun toPixels(r: NRect, w: Int, h: Int): IntArray {
        val c = r.clamped()
        val x = (c.left * w).roundToInt().coerceIn(0, w - 1)
        val y = (c.top * h).roundToInt().coerceIn(0, h - 1)
        val cw = (c.width * w).roundToInt().coerceIn(1, w - x)
        val ch = (c.height * h).roundToInt().coerceIn(1, h - y)
        return intArrayOf(x, y, cw, ch)
    }

    /** Rect ko aspect par lock karke beech ko same rakho. */
    fun lockAspect(r: NRect, w: Int, h: Int, aw: Double, ah: Double): NRect {
        val target = aw / ah
        val cx = (r.left + r.right) / 2.0
        val cy = (r.top + r.bottom) / 2.0
        var pw: Double = r.width.toDouble() * w
        var ph: Double = pw / target
        if (ph > h) { ph = h.toDouble(); pw = ph * target }
        if (pw > w) { pw = w.toDouble(); ph = pw / target }
        val nw = pw / w
        val nh = ph / h
        val l = (cx - nw / 2).coerceIn(0.0, 1.0 - nw)
        val t = (cy - nh / 2).coerceIn(0.0, 1.0 - nh)
        return NRect(l.toFloat(), t.toFloat(), (l + nw).toFloat(), (t + nh).toFloat())
    }

    // ---------------- Rotation ----------------

    /** Kul rotation 0/90/180/270 mein. */
    fun normalizeDegrees(d: Int): Int = ((d % 360) + 360) % 360

    /** Rotation ke baad size (90/270 par width-height badal jaate hain). */
    fun rotatedSize(w: Int, h: Int, degrees: Int): Pair<Int, Int> =
        if (normalizeDegrees(degrees) % 180 == 0) w to h else h to w

    // ---------------- Threshold (scan cleanup) ----------------

    /** Grayscale value (0..255) ITU-R BT.601. */
    fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    /** Otsu ka threshold: histogram (256) se sabse achha kaala/safed bhed. */
    fun otsuThreshold(hist: IntArray): Int {
        require(hist.size == 256)
        val total = hist.sum().toLong()
        if (total == 0L) return 128
        var sum = 0.0
        for (i in 0 until 256) sum += i.toDouble() * hist[i]
        var sumB = 0.0
        var wB = 0L
        var maxVar = -1.0
        var thr = 128
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0L) continue
            val wF = total - wB
            if (wF == 0L) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > maxVar) { maxVar = between; thr = t }
        }
        return thr
    }

    /**
     * Adaptive threshold (scanned document ke liye: chhaya/shadow ke bawajood text saaf).
     * gray = w*h luma values; har pixel ko uske aas-paas (block) ke ausat se C kam ho to kaala.
     * @return 0 (kaala) / 255 (safed) values
     */
    fun adaptiveThreshold(gray: IntArray, w: Int, h: Int, block: Int = 31, c: Int = 12): IntArray {
        require(gray.size == w * h)
        val iw = w + 1
        val integral = LongArray(iw * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            for (x in 0 until w) {
                rowSum += gray[y * w + x]
                integral[(y + 1) * iw + (x + 1)] = integral[y * iw + (x + 1)] + rowSum
            }
        }
        val r = max(1, block / 2)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r); val y1 = min(h - 1, y + r)
            for (x in 0 until w) {
                val x0 = max(0, x - r); val x1 = min(w - 1, x + r)
                val count = (x1 - x0 + 1) * (y1 - y0 + 1)
                val s = integral[(y1 + 1) * iw + (x1 + 1)] - integral[y0 * iw + (x1 + 1)] -
                    integral[(y1 + 1) * iw + x0] + integral[y0 * iw + x0]
                val mean = s / count
                out[y * w + x] = if (gray[y * w + x] < mean - c) 0 else 255
            }
        }
        return out
    }

    // ---------------- Enhance ----------------

    /**
     * Brightness (-100..100), contrast (-100..100), saturation (-100..100) ke liye 4x5 color matrix (Android ColorMatrix format).
     */
    fun colorMatrix(brightness: Float, contrast: Float, saturation: Float): FloatArray {
        val c = 1f + contrast / 100f            // 0..2
        val b = brightness * 2.55f * 0.6f       // ~ -153..153 tak nahi, narm: -76..76
        val t = (1f - c) * 128f + b
        val s = 1f + saturation / 100f          // 0..2
        val lr = 0.299f; val lg = 0.587f; val lb = 0.114f
        val sr = (1 - s) * lr; val sg = (1 - s) * lg; val sb = (1 - s) * lb
        // saturation matrix * contrast + translate
        return floatArrayOf(
            (sr + s) * c, sg * c, sb * c, 0f, t,
            sr * c, (sg + s) * c, sb * c, 0f, t,
            sr * c, sg * c, (sb + s) * c, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )
    }

    /** Sharpen (unsharp 3x3): amount 0..1. ARGB pixels par, alpha same. */
    fun sharpen(px: IntArray, w: Int, h: Int, amount: Float): IntArray {
        if (amount <= 0f || w < 3 || h < 3) return px.copyOf()
        val out = px.copyOf()
        val k = amount * 1.0f
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val c = px[i]
                val n = px[i - w]; val s = px[i + w]; val e = px[i + 1]; val wv = px[i - 1]
                fun ch(sh: Int): Int {
                    val cv = (c shr sh) and 0xFF
                    val avg = (((n shr sh) and 0xFF) + ((s shr sh) and 0xFF) + ((e shr sh) and 0xFF) + ((wv shr sh) and 0xFF)) / 4f
                    return (cv + k * (cv - avg) * 1.5f).roundToInt().coerceIn(0, 255)
                }
                out[i] = (c and -0x1000000) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
        return out
    }
}

/**
 * Passport / ID photo ka hisaab: mm -> pixel (DPI par), aur ek sheet par kitni copies.
 */
object PassportMath {
    const val MM_PER_INCH = 25.4

    data class Spec(val name: String, val widthMm: Double, val heightMm: Double)

    val INDIA_PASSPORT = Spec("Passport (35×45 mm)", 35.0, 45.0)
    val SPECS = listOf(
        INDIA_PASSPORT,
        Spec("Stamp (25×35 mm)", 25.0, 35.0),
        Spec("US Visa (2×2 inch)", 50.8, 50.8),
        Spec("PAN / ID (25×30 mm)", 25.0, 30.0)
    )

    fun mmToPx(mm: Double, dpi: Int): Int = Math.round(mm / MM_PER_INCH * dpi).toInt()

    fun pxSize(spec: Spec, dpi: Int = 300): Pair<Int, Int> = mmToPx(spec.widthMm, dpi) to mmToPx(spec.heightMm, dpi)

    /** Print sheet (kagaz) ka size. */
    data class Paper(val name: String, val widthMm: Double, val heightMm: Double)

    val PAPER_4X6 = Paper("4×6 inch photo paper", 101.6, 152.4)
    val PAPER_A4 = Paper("A4", 210.0, 297.0)
    val PAPERS = listOf(PAPER_4X6, PAPER_A4)

    /** Sheet ka layout: kitne columns/rows, kahan se shuru, har copy ke beech gap (pixels). */
    data class Layout(
        val sheetW: Int, val sheetH: Int,
        val cols: Int, val rows: Int,
        val photoW: Int, val photoH: Int,
        val gap: Int, val startX: Int, val startY: Int
    ) {
        val capacity get() = cols * rows
        fun positionOf(index: Int): Pair<Int, Int> {
            val c = index % cols; val r = index / cols
            return (startX + c * (photoW + gap)) to (startY + r * (photoH + gap))
        }
    }

    /**
     * paper par spec size ki kitni photos aati hain. marginMm = kinare ka khaali hissa, gapMm = beech ka gap (kaatne ke liye).
     * Agar portrait mein kam aati hon to landscape (paper ghuma kar) try karte hain.
     */
    fun layout(spec: Spec, paper: Paper, dpi: Int = 300, marginMm: Double = 4.0, gapMm: Double = 2.0): Layout {
        val a = layoutFor(spec, paper.widthMm, paper.heightMm, dpi, marginMm, gapMm)
        val b = layoutFor(spec, paper.heightMm, paper.widthMm, dpi, marginMm, gapMm)
        return if (b.capacity > a.capacity) b else a
    }

    private fun layoutFor(spec: Spec, pwMm: Double, phMm: Double, dpi: Int, marginMm: Double, gapMm: Double): Layout {
        val sw = mmToPx(pwMm, dpi); val sh = mmToPx(phMm, dpi)
        val (pw, ph) = pxSize(spec, dpi)
        val m = mmToPx(marginMm, dpi); val g = mmToPx(gapMm, dpi)
        val cols = max(0, (sw - 2 * m + g) / (pw + g))
        val rows = max(0, (sh - 2 * m + g) / (ph + g))
        val usedW = if (cols > 0) cols * pw + (cols - 1) * g else 0
        val usedH = if (rows > 0) rows * ph + (rows - 1) * g else 0
        return Layout(sw, sh, cols, rows, pw, ph, g, (sw - usedW) / 2, (sh - usedH) / 2)
    }
}
