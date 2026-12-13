package com.aiworker.app.agent

import org.junit.Assert.*
import org.junit.Test

class PlannerParserTest {

    private fun ok(raw: String): PlannerDecision {
        val r = PlannerParser.parse(raw)
        assertTrue("expected success but was $r", r is PlannerParser.Result.Success)
        return (r as PlannerParser.Result.Success).decision
    }

    private fun bad(raw: String?) {
        assertTrue(PlannerParser.parse(raw) is PlannerParser.Result.Failure)
    }

    @Test fun parsesNestedClick() {
        val d = ok("""{"thought":"t","progress_hi":"click","action":{"type":"click","id":12}}""")
        assertEquals(ActionType.CLICK, d.action.type)
        assertEquals(12, d.action.elementId)
        assertEquals("click", d.progressHi)
    }

    @Test fun parsesCodeFenceAndStringId() {
        val d = ok("Here:\n```json\n{\"action\":{\"type\":\"type\",\"id\":\"#7\",\"text\":\"hello\",\"submit\":true}}\n```")
        assertEquals(ActionType.TYPE, d.action.type)
        assertEquals(7, d.action.elementId)
        assertEquals("hello", d.action.text)
        assertTrue(d.action.submit)
    }

    @Test fun parsesFlatActionAndAliases() {
        val d = ok("""{"type":"search","query":"jaipur weather"}""")
        assertEquals(ActionType.GOOGLE_SEARCH, d.action.type)
        assertEquals("jaipur weather", d.action.query)
        assertEquals(ActionType.FINISH, ok("""{"action":{"type":"done","answer":"42"}}""").action.type)
    }

    @Test fun openUrlNormalizesBareDomain() {
        val d = ok("""{"action":{"type":"open_url","url":"amazon.in"}}""")
        assertEquals("https://amazon.in", d.action.url)
    }

    @Test fun finishCarriesAnswerAndData() {
        val d = ok("""{"action":{"type":"finish","answer":"Price 999","data":{"a":1},"remember":"likes boAt"}}""")
        assertEquals("Price 999", d.action.answer)
        assertTrue(d.action.data.contains("\"a\""))
        assertEquals("likes boAt", d.action.remember)
    }

    @Test fun rejectsBadInput() {
        bad(null)
        bad("")
        bad("no json here")
        bad("{not valid json")
        bad("""{"action":{"type":"fly_to_moon"}}""")
        bad("""{"action":{"type":"click"}}""")          // id missing
        bad("""{"action":{"type":"type","id":3}}""")    // text missing
        bad("""{"action":{"type":"open_url","url":"not a url"}}""")
        bad("""{"action":{"type":"ask_user"}}""")
    }

    @Test fun scrollDirectionDefaultsToDown() {
        assertEquals("down", ok("""{"action":{"type":"scroll","direction":"sideways"}}""").action.direction)
        assertEquals("up", ok("""{"action":{"type":"scroll","direction":"UP"}}""").action.direction)
    }

    @Test fun signatureIdentifiesRepeats() {
        val a = PlannedAction(ActionType.CLICK, elementId = 3)
        val b = PlannedAction(ActionType.CLICK, elementId = 3)
        val c = PlannedAction(ActionType.CLICK, elementId = 4)
        assertEquals(a.signature(), b.signature())
        assertNotEquals(a.signature(), c.signature())
    }
}
