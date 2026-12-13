package com.aiworker.app.browser

import org.junit.Assert.*
import org.junit.Test

class SnapshotParserTest {
    @Test fun parsesElements() {
        val json = """
            {"url":"https://www.google.com/search?q=x","title":"x - Google","text":"results",
             "scrollY":10,"scrollHeight":2000,"viewportHeight":800,
             "elements":[
               {"id":1,"tag":"input","role":"searchbox","type":"search","name":"q","value":"x"},
               {"id":2,"tag":"a","role":"link","text":"Result one","href":"https://a.com","inViewport":false},
               {"id":3,"tag":"select","options":["A","B"],"inForm":true},
               {"id":4,"tag":"input","type":"checkbox","checked":true},
               {"id":0,"tag":"bad"},
               "junk"
             ]}
        """.trimIndent()
        val s = SnapshotParser.parse(json)
        assertEquals("https://www.google.com/search?q=x", s.url)
        assertEquals("x - Google", s.title)
        assertEquals(4, s.elements.size)
        assertEquals("searchbox", s.elements[0].role)
        assertFalse(s.elements[1].inViewport)
        assertEquals(listOf("A", "B"), s.elements[2].options)
        assertTrue(s.elements[2].inForm)
        assertEquals(true, s.elements[3].checked)
        assertNull(s.elements[0].checked)
        assertEquals(2000, s.scrollHeight)
        assertFalse(s.isBlank)
        assertTrue(s.elements[1].promptLine().contains("(scroll needed)"))
    }

    @Test fun brokenJsonGivesEmpty() {
        assertTrue(SnapshotParser.parse(null).isBlank)
        assertTrue(SnapshotParser.parse("").isBlank)
        assertTrue(SnapshotParser.parse("{oops").isBlank)
        assertEquals(0, SnapshotParser.parse("{}").elements.size)
    }

    @Test fun sensitiveValueHiddenInPrompt() {
        val e = ElementInfo(5, tag = "input", type = "password", value = "secret", sensitive = true)
        assertFalse(e.promptLine().contains("secret"))
        assertTrue(e.promptLine().contains("SENSITIVE"))
    }
}
