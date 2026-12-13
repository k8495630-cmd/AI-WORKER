package com.aiworker.app.ui

import org.junit.Assert.*
import org.junit.Test

class MarkdownParserTest {
    @Test fun blocks() {
        val b = MarkdownParser.blocks("# Title\nPehli line\n\n- ek\n- do\n1. pehla\n| A | B |\n|---|---|\n| 1 | 2 |\n```\ncode\n```")
        assertEquals(MdBlock.Heading(1, "Title"), b[0])
        assertEquals(MdBlock.Paragraph("Pehli line"), b[1])
        assertEquals(MdBlock.Spacer, b[2])
        assertEquals(MdBlock.Bullet("ek", 0), b[3])
        assertEquals(MdBlock.Numbered("1", "pehla", 0), b[5])
        assertEquals(MdBlock.Table(listOf(listOf("A", "B"), listOf("1", "2"))), b[6])
        assertEquals(MdBlock.Code("code"), b[7])
    }

    @Test fun inlineBoldLinksAndUrls() {
        val s = MarkdownParser.inline("**जरूरी** देखें [साइट](https://pmkisan.gov.in) या https://x.com/a.")
        assertEquals(MdSpan("जरूरी", bold = true), s[0])
        assertEquals(MdSpan("साइट", url = "https://pmkisan.gov.in"), s[2])
        assertTrue(s.any { it.url == "https://x.com/a" })
        assertEquals(".", s.last().text)
    }
}
