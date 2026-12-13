package com.aiworker.app.attach

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeExtractorTest {

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            files.forEach { (name, content) ->
                z.putNextEntry(ZipEntry(name)); z.write(content.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    @Test fun docxParagraphsTabsAndEntities() {
        val doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
<w:p><w:r><w:t>नमस्ते</w:t></w:r><w:r><w:t xml:space="preserve"> दुनिया</w:t></w:r></w:p>
<w:p><w:r><w:t>Name:</w:t></w:r><w:r><w:tab/><w:t>Sanju &amp; Co &lt;Jaipur&gt;</w:t></w:r></w:p>
<w:tbl><w:tr><w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
</w:body></w:document>"""
        val bytes = zip("[Content_Types].xml" to "<Types/>", "word/document.xml" to doc)
        val text = OfficeExtractor.docxText(ByteArrayInputStream(bytes))
        val lines = text.lines()
        assertEquals("नमस्ते दुनिया", lines[0])
        assertEquals("Name:\tSanju & Co <Jaipur>", lines[1])
        assertTrue(text.contains("A1"))
        assertTrue(text.contains("B1"))
        assertFalse(text.contains("<w:"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun notADocxThrows() {
        OfficeExtractor.docxText(ByteArrayInputStream(zip("hello.txt" to "hi")))
    }

    @Test fun xlsxSharedStringsNumbersInlineAndSheetNames() {
        val shared = """<sst xmlns="x" count="3" uniqueCount="3"><si><t>Naam</t></si><si><t>Umar</t></si>""" +
            """<si><r><t>San</t></r><r><t>ju</t></r></si></sst>"""
        val sheet1 = """<worksheet><sheetData>
<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
<row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>25</v></c><c r="D2" t="inlineStr"><is><t>Jaipur</t></is></c></row>
<row r="3"/>
</sheetData></worksheet>"""
        val sheet2 = """<worksheet><sheetData><row r="1"><c r="A1" t="b"><v>1</v></c><c r="B1" t="str"><v>x &amp; y</v></c></row></sheetData></worksheet>"""
        val workbook = """<workbook xmlns:r="r"><sheets><sheet name="Logo" sheetId="1" r:id="rId1"/><sheet name="Doosri" sheetId="2" r:id="rId2"/></sheets></workbook>"""
        val rels = """<Relationships><Relationship Id="rId1" Type="t" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="t" Target="worksheets/sheet2.xml"/></Relationships>"""
        val bytes = zip(
            "xl/workbook.xml" to workbook, "xl/_rels/workbook.xml.rels" to rels, "xl/sharedStrings.xml" to shared,
            "xl/worksheets/sheet1.xml" to sheet1, "xl/worksheets/sheet2.xml" to sheet2
        )
        val text = OfficeExtractor.xlsxText(ByteArrayInputStream(bytes))
        val lines = text.lines()
        assertEquals("### Logo", lines[0])
        assertEquals("Naam\tUmar", lines[1])
        assertEquals("Sanju\t25\t\tJaipur", lines[2])
        assertTrue(text.contains("### Doosri"))
        assertTrue(text.contains("TRUE\tx & y"))
    }

    @Test fun xlsxWithoutWorkbookFallsBackToSheetFiles() {
        val bytes = zip("xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1"><v>7</v></c></row></sheetData></worksheet>""")
        val text = OfficeExtractor.xlsxText(ByteArrayInputStream(bytes))
        assertEquals("### Sheet1\n7", text)
    }

    @Test fun decodeNumericEntities() {
        assertEquals("A&B ₹", OfficeExtractor.decodeXml("A&amp;B &#8377;"))
        assertEquals("€", OfficeExtractor.decodeXml("&#x20AC;"))
    }
}
