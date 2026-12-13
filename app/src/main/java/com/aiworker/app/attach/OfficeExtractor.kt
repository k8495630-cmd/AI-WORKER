package com.aiworker.app.attach

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Word (.docx) aur Excel (.xlsx) se saada text nikaalta hai. Dono asal mein ZIP + XML hain.
 * Android par nirbhar nahi (unit test hota hai). Sirf padhta hai, kuch chalata nahi.
 */
object OfficeExtractor {
    private const val MAX_ENTRY_BYTES = 30L * 1024 * 1024

    /** ZIP ki zaroori XML files padho (naam -> text). */
    private fun readEntries(input: InputStream, want: (String) -> Boolean): Map<String, String> {
        val out = HashMap<String, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory && want(e.name)) {
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = zip.read(chunk)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_ENTRY_BYTES) break
                        buf.write(chunk, 0, n)
                    }
                    out[e.name] = buf.toString("UTF-8")
                }
                zip.closeEntry()
            }
        }
        return out
    }

    fun decodeXml(s: String): String {
        if (!s.contains('&')) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val end = s.indexOf(';', i)
                if (end > i && end - i <= 10) {
                    val ent = s.substring(i + 1, end)
                    val rep = when {
                        ent == "amp" -> "&"
                        ent == "lt" -> "<"
                        ent == "gt" -> ">"
                        ent == "quot" -> "\""
                        ent == "apos" -> "'"
                        ent.startsWith("#x") -> ent.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                        ent.startsWith("#") -> ent.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                        else -> null
                    }
                    if (rep != null) { sb.append(rep); i = end + 1; continue }
                }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private val TAG = Regex("<(/?)([a-zA-Z0-9:_]+)([^>]*?)(/?)>")

    /** document.xml ka text: <w:t> jodo, </w:p> = nayi line, <w:tab/> = tab, <w:br/> = nayi line. */
    fun docxXmlToText(xml: String): String {
        val sb = StringBuilder()
        var pos = 0
        var inText = false
        for (m in TAG.findAll(xml)) {
            if (inText && m.range.first > pos) sb.append(decodeXml(xml.substring(pos, m.range.first)))
            pos = m.range.last + 1
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2]
            val selfClose = m.groupValues[4] == "/"
            when (name) {
                "w:t" -> inText = !closing && !selfClose
                "w:tab" -> if (!closing) sb.append('\t')
                "w:br", "w:cr" -> if (!closing) sb.append('\n')
                "w:p" -> if (closing) sb.append('\n')
                "w:tc" -> if (closing) sb.append('\t')
                "w:tr" -> if (closing) sb.append('\n')
            }
        }
        return sb.toString().lines().joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }

    fun docxText(input: InputStream): String {
        val files = readEntries(input) { it == "word/document.xml" }
        val xml = files["word/document.xml"] ?: throw IllegalArgumentException("not a docx")
        return docxXmlToText(xml)
    }

    private val SI = Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
    private val T_TAG = Regex("<t(?:\\s[^>]*)?>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<row\\b[^>]*?(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val V_TAG = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
    private val ATTR_T = Regex("\\bt=\"([^\"]*)\"")
    private val ATTR_R = Regex("\\br=\"([A-Z]+)[0-9]+\"")
    private val SHEET = Regex("<sheet\\b[^>]*?/>")
    private val NAME_ATTR = Regex("\\bname=\"([^\"]*)\"")
    private val RID_ATTR = Regex("\\br:id=\"([^\"]*)\"")
    private val REL = Regex("<Relationship\\b[^>]*?/>")
    private val ID_ATTR = Regex("\\bId=\"([^\"]*)\"")
    private val TARGET_ATTR = Regex("\\bTarget=\"([^\"]*)\"")

    fun sharedStrings(xml: String): List<String> =
        SI.findAll(xml).map { si -> T_TAG.findAll(si.groupValues[1]).joinToString("") { decodeXml(it.groupValues[1]) } }.toList()

    private fun colIndex(letters: String): Int {
        var n = 0
        for (ch in letters) n = n * 26 + (ch - 'A' + 1)
        return n - 1
    }

    /** Ek sheet XML ko tab-se-alag lines mein. */
    fun sheetXmlToText(xml: String, shared: List<String>): String {
        val lines = ArrayList<String>()
        for (row in ROW.findAll(xml)) {
            val body = row.groupValues[1]
            if (body.isBlank()) continue
            val cells = ArrayList<Pair<Int, String>>()
            var auto = 0
            for (c in CELL.findAll(body)) {
                val attrs = c.groupValues[1]
                val inner = c.groupValues[2]
                val col = ATTR_R.find(attrs)?.groupValues?.get(1)?.let { colIndex(it) } ?: auto
                auto = col + 1
                val type = ATTR_T.find(attrs)?.groupValues?.get(1) ?: ""
                val v = V_TAG.find(inner)?.groupValues?.get(1)?.let { decodeXml(it) } ?: ""
                val text = when (type) {
                    "s" -> v.trim().toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                    "inlineStr" -> T_TAG.findAll(inner).joinToString("") { decodeXml(it.groupValues[1]) }
                    "b" -> if (v == "1") "TRUE" else "FALSE"
                    else -> v
                }
                if (text.isNotEmpty()) cells += col to text
            }
            if (cells.isEmpty()) continue
            val maxCol = cells.maxOf { it.first }.coerceAtMost(200)
            val arr = Array(maxCol + 1) { "" }
            cells.forEach { (i, t) -> if (i in arr.indices) arr[i] = t.replace('\t', ' ').replace('\n', ' ') }
            lines += arr.joinToString("\t").trimEnd()
        }
        return lines.joinToString("\n")
    }

    fun xlsxText(input: InputStream): String {
        val files = readEntries(input) {
            it == "xl/sharedStrings.xml" || it == "xl/workbook.xml" || it == "xl/_rels/workbook.xml.rels" ||
                (it.startsWith("xl/worksheets/") && it.endsWith(".xml") && !it.contains("_rels"))
        }
        val sheets = files.keys.filter { it.startsWith("xl/worksheets/") }
        if (sheets.isEmpty()) throw IllegalArgumentException("not an xlsx")
        val shared = files["xl/sharedStrings.xml"]?.let { sharedStrings(it) } ?: emptyList()

        // Sheet ka naam aur kram workbook.xml + rels se
        val ordered = ArrayList<Pair<String, String>>() // naam -> file
        val rels = HashMap<String, String>()
        files["xl/_rels/workbook.xml.rels"]?.let { r ->
            REL.findAll(r).forEach { m ->
                val id = ID_ATTR.find(m.value)?.groupValues?.get(1)
                val target = TARGET_ATTR.find(m.value)?.groupValues?.get(1)
                if (id != null && target != null) {
                    val t = target.removePrefix("/")
                    rels[id] = if (t.startsWith("xl/")) t else "xl/" + t
                }
            }
        }
        files["xl/workbook.xml"]?.let { wb ->
            SHEET.findAll(wb).forEach { m ->
                val name = NAME_ATTR.find(m.value)?.groupValues?.get(1)?.let { decodeXml(it) } ?: return@forEach
                val file = RID_ATTR.find(m.value)?.groupValues?.get(1)?.let { rels[it] }
                if (file != null && file in files) ordered += name to file
            }
        }
        if (ordered.isEmpty()) {
            sheets.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
                .forEachIndexed { i, f -> ordered += "Sheet${i + 1}" to f }
        }
        return ordered.joinToString("\n\n") { (name, file) ->
            "### $name\n" + sheetXmlToText(files[file] ?: "", shared)
        }.trim()
    }
}
