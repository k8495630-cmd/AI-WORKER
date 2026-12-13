package com.aiworker.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Markdown ke saade blocks (Android par nirbhar nahi). */
sealed class MdBlock {
    data class Paragraph(val text: String) : MdBlock()
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Bullet(val text: String, val indent: Int) : MdBlock()
    data class Numbered(val number: String, val text: String, val indent: Int) : MdBlock()
    data class Table(val rows: List<List<String>>) : MdBlock()
    data class Code(val text: String) : MdBlock()
    object Spacer : MdBlock()
}

/** Inline hissa: saada / bold / italic / code / link. */
data class MdSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false,
                  val code: Boolean = false, val url: String? = null)

object MarkdownParser {
    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^(\\s*)[-*•]\\s+(.*)$")
    private val NUMBERED = Regex("^(\\s*)(\\d{1,3})[.)]\\s+(.*)$")
    private val TABLE_SEP = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

    fun blocks(src: String): List<MdBlock> {
        val out = ArrayList<MdBlock>()
        val lines = src.replace("\r\n", "\n").split('\n')
        var i = 0
        val para = StringBuilder()
        fun flush() { if (para.isNotEmpty()) { out += MdBlock.Paragraph(para.toString().trim()); para.clear() } }
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            when {
                t.startsWith("```") -> {
                    flush()
                    val sb = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) { sb.append(lines[i]).append('\n'); i++ }
                    out += MdBlock.Code(sb.toString().trimEnd())
                }
                t.startsWith("|") && t.count { it == '|' } >= 2 -> {
                    flush()
                    val rows = ArrayList<List<String>>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) {
                        val r = lines[i].trim()
                        if (!TABLE_SEP.matches(r)) {
                            rows += r.trim('|').split('|').map { it.trim() }
                        }
                        i++
                    }
                    i--
                    if (rows.isNotEmpty()) out += MdBlock.Table(rows)
                }
                t.isEmpty() -> { flush(); if (out.isNotEmpty() && out.last() !is MdBlock.Spacer) out += MdBlock.Spacer }
                HEADING.matches(t) -> { flush(); val m = HEADING.find(t)!!; out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2]) }
                BULLET.matches(line) && !t.startsWith("**") -> {
                    flush(); val m = BULLET.find(line)!!; out += MdBlock.Bullet(m.groupValues[2], m.groupValues[1].length / 2)
                }
                NUMBERED.matches(line) -> {
                    flush(); val m = NUMBERED.find(line)!!
                    out += MdBlock.Numbered(m.groupValues[2], m.groupValues[3], m.groupValues[1].length / 2)
                }
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
            }
            i++
        }
        flush()
        while (out.lastOrNull() is MdBlock.Spacer) out.removeAt(out.size - 1)
        return out
    }

    private val INLINE = Regex(
        "\\*\\*(.+?)\\*\\*|__(.+?)__|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|`([^`]+)`|(https?://[^\\s)\\]]+)|(?<![\\w*])\\*([^*\\s][^*]*?)\\*(?![\\w*])|(?<![\\w_])_([^_\\s][^_]*?)_(?![\\w_])"
    )

    fun inline(src: String): List<MdSpan> {
        val out = ArrayList<MdSpan>()
        var pos = 0
        for (m in INLINE.findAll(src)) {
            if (m.range.first > pos) out += MdSpan(src.substring(pos, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> MdSpan(g[1], bold = true)
                g[2].isNotEmpty() -> MdSpan(g[2], bold = true)
                g[3].isNotEmpty() -> MdSpan(g[3], url = g[4])
                g[5].isNotEmpty() -> MdSpan(g[5], code = true)
                g[6].isNotEmpty() -> MdSpan(g[6].trimEnd('.', ',', '!', '?', '।'), url = g[6].trimEnd('.', ',', '!', '?', '।'))
                g[7].isNotEmpty() -> MdSpan(g[7], italic = true)
                else -> MdSpan(g[8], italic = true)
            }
            // URL ke peeche ka viram chinh wapas jodo
            if (g[6].isNotEmpty()) {
                val tail = g[6].substring(g[6].trimEnd('.', ',', '!', '?', '।').length)
                if (tail.isNotEmpty()) out += MdSpan(tail)
            }
            pos = m.range.last + 1
        }
        if (pos < src.length) out += MdSpan(src.substring(pos))
        return out
    }
}

private fun annotated(spans: List<MdSpan>, linkColor: Color, codeBg: Color): AnnotatedString = buildAnnotatedString {
    spans.forEach { s ->
        val style = SpanStyle(
            fontWeight = if (s.bold) FontWeight.Bold else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            fontFamily = if (s.code) FontFamily.Monospace else null,
            background = if (s.code) codeBg else Color.Unspecified,
            color = if (s.url != null) linkColor else Color.Unspecified,
            textDecoration = if (s.url != null) TextDecoration.Underline else null
        )
        if (s.url != null) pushStringAnnotation("URL", s.url)
        withStyle(style) { append(s.text) }
        if (s.url != null) pop()
    }
}

/** Markdown (bold, list, link, table, code) dikhata hai. Link dabane par browser khulta hai. */
@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val blocks = remember(text) { MarkdownParser.blocks(text) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val base = MaterialTheme.typography.bodyLarge.copy(color = color)
    val open: (String) -> Unit = { url ->
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @Composable
    fun Rich(s: String, style: TextStyle, m: Modifier = Modifier) {
        val a = remember(s, linkColor) { annotated(MarkdownParser.inline(s), linkColor, codeBg) }
        ClickableText(a, modifier = m, style = style) { off ->
            a.getStringAnnotations("URL", off, off).firstOrNull()?.let { open(it.item) }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Paragraph -> Rich(b.text, base)
                is MdBlock.Heading -> Rich(b.text, (if (b.level <= 2) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleSmall).copy(color = color, fontWeight = FontWeight.Bold))
                is MdBlock.Bullet -> Row(Modifier.padding(start = (b.indent * 14).dp)) {
                    Text("•  ", style = base)
                    Rich(b.text, base, Modifier.weight(1f))
                }
                is MdBlock.Numbered -> Row(Modifier.padding(start = (b.indent * 14).dp)) {
                    Text("${b.number}.  ", style = base)
                    Rich(b.text, base, Modifier.weight(1f))
                }
                is MdBlock.Code -> Surface(color = codeBg, shape = RoundedCornerShape(8.dp)) {
                    Text(b.text, Modifier.padding(8.dp).horizontalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is MdBlock.Table -> {
                    val cols = b.rows.maxOf { it.size }
                    Surface(shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = Color.Transparent) {
                        Column(Modifier.horizontalScroll(rememberScrollState())) {
                            b.rows.forEachIndexed { ri, row ->
                                Row {
                                    for (ci in 0 until cols) {
                                        val cell = row.getOrNull(ci).orEmpty()
                                        Box(Modifier.widthIn(min = 72.dp, max = 220.dp).padding(horizontal = 8.dp, vertical = 5.dp)) {
                                            Rich(cell, MaterialTheme.typography.bodyMedium.copy(color = color,
                                                fontWeight = if (ri == 0) FontWeight.Bold else null))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                MdBlock.Spacer -> Spacer(Modifier.height(6.dp))
            }
        }
    }
}
