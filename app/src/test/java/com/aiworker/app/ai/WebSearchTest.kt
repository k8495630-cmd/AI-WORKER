package com.aiworker.app.ai

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WebSearchTest {

    private val grounded = """
{"candidates":[{"content":{"parts":[{"text":"Aaj Jaipur mein 24 carat sona ₹78,500 per 10 gram hai."}],"role":"model"},
 "groundingMetadata":{
   "webSearchQueries":["gold rate jaipur today"],
   "searchEntryPoint":{"renderedContent":"<div class=\"chip\">gold rate jaipur</div>"},
   "groundingChunks":[
     {"web":{"uri":"https://vertexaisearch.cloud.google.com/a","title":"goodreturns.in"}},
     {"web":{"uri":"https://vertexaisearch.cloud.google.com/b","title":"bankbazaar.com"}},
     {"web":{"uri":"https://vertexaisearch.cloud.google.com/a","title":"goodreturns.in"}},
     {"retrievedContext":{"uri":"x"}}
   ],
   "groundingSupports":[{"segment":{"startIndex":0,"endIndex":20},"groundingChunkIndices":[0,1]}]
 }}]}
""".trimIndent()

    private class FakePoster(val code: Int, val body: String) : HttpPoster {
        var calls = 0; var lastUrl = ""; var lastBody = ""
        override fun post(url: String, apiKey: String, body: String): HttpResult {
            calls++; lastUrl = url; lastBody = body
            return HttpResult(code, this.body)
        }
    }

    private class FakeLlm(val reply: String = "normal jawab") : LlmClient {
        var calls = 0; var lastJson: Boolean? = null
        override suspend fun generate(system: String, turns: List<GeminiClient.Turn>, json: Boolean,
                                      onStatus: ((GeminiClient.Status) -> Unit)?): String {
            calls++; lastJson = json; return reply
        }
    }

    private val turns = listOf(
        GeminiClient.Turn("model", "skip me"),
        GeminiClient.Turn("user", "namaste"),
        GeminiClient.Turn("model", "Namaste!"),
        GeminiClient.Turn("user", "aaj sone ka bhav?")
    )

    @Test fun requestHasGoogleSearchToolAndAlternatingTurns() {
        val req = WebSearch.buildRequest("SYS", turns)
        val tools = req.getJSONArray("tools")
        assertEquals(1, tools.length())
        assertTrue(tools.getJSONObject(0).has("google_search"))
        assertEquals(0, tools.getJSONObject(0).getJSONObject("google_search").length())
        val contents = req.getJSONArray("contents")
        assertEquals(3, contents.length()) // pehla "model" turn hata diya
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals("aaj sone ka bhav?", contents.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals("SYS", req.getJSONObject("system_instruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        // google_search ke saath JSON response mode nahi
        assertFalse(req.getJSONObject("generationConfig").has("responseMimeType"))
    }

    @Test fun endpointUsesFreeFlashLiteModel() {
        assertEquals("gemini-2.5-flash-lite", WebSearch.MODEL)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-lite:generateContent", WebSearch.endpoint())
    }

    @Test fun parsesGroundingMetadata() {
        val g = WebSearch.parse(grounded)
        assertTrue(g.text.contains("78,500"))
        assertEquals(2, g.sources.size) // duplicate uri aur non-web chunk hata diye
        assertEquals("goodreturns.in", g.sources[0].title)
        assertEquals("https://vertexaisearch.cloud.google.com/b", g.sources[1].uri)
        assertTrue(g.searchEntryHtml.contains("chip"))
        assertEquals(listOf("gold rate jaipur today"), g.queries)
        assertTrue(g.grounded)
    }

    @Test fun parseWithoutMetadataIsUngrounded() {
        val g = WebSearch.parse("""{"candidates":[{"content":{"parts":[{"text":"hello"}]}}]}""")
        assertEquals("hello", g.text)
        assertTrue(g.sources.isEmpty())
        assertFalse(g.grounded)
    }

    @Test fun parseEmptyThrows() {
        try { WebSearch.parse("""{"candidates":[]}"""); fail() } catch (e: GeminiException) {
            assertEquals(GeminiException.Kind.EMPTY, e.kind)
        }
    }

    @Test fun sourcesJsonRoundTrip() {
        val a = WebAnswer("x", listOf(WebSource("A", "https://a.com"), WebSource("", "https://www.b.com/p")), "<b>s</b>", listOf("q1"))
        val back = WebSearch.fromJson(WebSearch.toJson(a))
        assertEquals(2, back.sources.size)
        assertEquals("A", back.sources[0].title)
        assertEquals("b.com", back.sources[1].title) // khaali title -> host
        assertEquals("<b>s</b>", back.searchEntryHtml)
        assertEquals(listOf("q1"), back.queries)
        assertTrue(WebSearch.fromJson("not json").sources.isEmpty())
    }

    @Test fun successUsesGroundedAnswerWithoutFallback() = runTest {
        val poster = FakePoster(200, grounded)
        val llm = FakeLlm()
        val ans = WebAnswerer(WebSearchClient("KEY", poster), llm).answer("SYS", turns)
        assertEquals(1, poster.calls)
        assertTrue(poster.lastUrl.contains("gemini-2.5-flash-lite"))
        assertTrue(JSONObject(poster.lastBody).has("tools"))
        assertEquals(0, llm.calls)
        assertFalse(ans.fellBack); assertFalse(ans.quotaHit)
        assertEquals(2, ans.sources.size)
    }

    @Test fun quota429FallsBackToPlainAnswerWithHinglishMessage() = runTest {
        val body = """{"error":{"code":429,"message":"Resource has been exhausted (e.g. check quota).","status":"RESOURCE_EXHAUSTED"}}"""
        val llm = FakeLlm("Sone ka bhav roz badalta hai.")
        val ans = WebAnswerer(WebSearchClient("KEY", FakePoster(429, body)), llm).answer("SYS", turns)
        assertEquals(1, llm.calls)
        assertEquals(false, llm.lastJson)
        assertTrue(ans.fellBack); assertTrue(ans.quotaHit)
        assertTrue(ans.text.contains(WebSearch.QUOTA_MSG_HI))
        assertTrue(ans.text.endsWith("Sone ka bhav roz badalta hai."))
        assertTrue(ans.sources.isEmpty())
    }

    @Test fun dailyQuotaAlsoCountsAsQuota() = runTest {
        val body = """{"error":{"code":429,"message":"Quota exceeded for metric: generate_content_free_tier_requests, limit: 500 per day","status":"RESOURCE_EXHAUSTED"}}"""
        val ans = WebAnswerer(WebSearchClient("KEY", FakePoster(429, body)), FakeLlm()).answer("SYS", turns)
        assertTrue(ans.quotaHit)
    }

    @Test fun otherErrorFallsBackSilently() = runTest {
        val body = """{"error":{"code":400,"message":"Search grounding is not supported.","status":"INVALID_ARGUMENT"}}"""
        val ans = WebAnswerer(WebSearchClient("KEY", FakePoster(400, body)), FakeLlm("ok")).answer("SYS", turns)
        assertTrue(ans.fellBack); assertFalse(ans.quotaHit)
        assertEquals("ok", ans.text)
    }

    @Test fun badKeyIsRethrown() = runTest {
        val body = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""
        try {
            WebAnswerer(WebSearchClient("KEY", FakePoster(400, body)), FakeLlm()).answer("SYS", turns)
            fail("should throw")
        } catch (e: GeminiException) {
            assertEquals(GeminiException.Kind.BAD_KEY, e.kind)
        }
    }

    @Test fun webDisabledGivesPlainAnswer() = runTest {
        val llm = FakeLlm("plain")
        val ans = WebAnswerer(null, llm).answer("SYS", turns)
        assertEquals("plain", ans.text); assertFalse(ans.quotaHit); assertEquals(1, llm.calls)
    }

    @Test fun routerWebModeParsed() {
        assertEquals(ChatDecision.Mode.WEB, ChatBrain.parse("""{"mode":"web","reply":"खोज रहा हूँ"}""").mode)
        assertTrue(ChatBrain(null, "auto", webEnabled = true).systemPrompt().contains("\"web\""))
        assertFalse(ChatBrain(null, "auto", webEnabled = false).systemPrompt().contains("\"web\":"))
    }
}
