package com.aiworker.app.ai

import com.aiworker.app.agent.ChatStatusLines
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.util.Languages
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ChatBrainTest {

    @Test fun parsesChatTaskAndActions() {
        val chat = ChatBrain.parse("""{"mode":"chat","reply":"**नमस्ते**"}""")
        assertEquals(ChatDecision.Mode.CHAT, chat.mode); assertEquals("**नमस्ते**", chat.reply)

        val task = ChatBrain.parse("""```json
{"mode":"task","reply":"शुरू कर रहा हूँ","task_goal":"Amazon पर 15000 तक का 5G फ़ोन ढूँढो"}
```""")
        assertEquals(ChatDecision.Mode.TASK, task.mode)
        assertTrue(task.taskGoal.contains("Amazon"))

        val act = ChatBrain.parse("""{"mode":"actions","reply":"खोल रहा हूँ","actions":[{"type":"open_app","app":"Instagram"},{"type":"reminder","title":"Paani","hour":7,"minute":0,"repeat":"daily"}]}""")
        assertEquals(ChatDecision.Mode.ACTIONS, act.mode)
        assertEquals(2, act.actions.size)
        assertEquals("DAILY", (act.actions[1] as AgentAction.Reminder).repeat)
    }

    @Test fun badModesFallBackSafely() {
        assertEquals(ChatDecision.Mode.CHAT, ChatBrain.parse("""{"mode":"task","reply":"x","task_goal":""}""").mode)
        assertEquals(ChatDecision.Mode.CHAT, ChatBrain.parse("""{"mode":"actions","reply":"x","actions":[]}""").mode)
        val plain = ChatBrain.parse("sirf saada text")
        assertEquals(ChatDecision.Mode.CHAT, plain.mode); assertEquals("sirf saada text", plain.reply)
        val wrapped = ChatBrain.parse("Here: {\"mode\":\"chat\",\"reply\":\"ok\"} done")
        assertEquals("ok", wrapped.reply)
    }

    @Test fun normalizeMergesRolesAndKeepsFiles() {
        val f = GeminiClient.InlineFile("image/jpeg", "/x.jpg")
        val out = ChatBrain.normalize(listOf(
            GeminiClient.Turn("model", "skip"),
            GeminiClient.Turn("user", "a"),
            GeminiClient.Turn("user", "b", listOf(f)),
            GeminiClient.Turn("model", "c")
        ))
        assertEquals(2, out.size)
        assertEquals("a\nb", out[0].text)
        assertEquals(listOf(f), out[0].files)
    }

    @Test fun systemPromptLanguageRule() {
        assertTrue(ChatBrain(null, "auto").systemPrompt().contains("Detect the language"))
        assertTrue(ChatBrain(null, "ta").systemPrompt().contains("Always reply in Tamil"))
    }

    @Test fun offlineWithoutKeyUnderstandsOpenCommand() = runTest {
        val d = ChatBrain(null).decide(emptyList(), GeminiClient.Turn("user", "Instagram kholo"))
        assertEquals(ChatDecision.Mode.ACTIONS, d.mode)
        assertTrue(d.actions.first() is AgentAction.OpenApp)
    }

    @Test fun chatActionPolicyOnlyMoneyNeedsApproval() {
        assertFalse(ChatActionPolicy.needsApproval(AgentAction.OpenApp("PhonePe")))
        assertFalse(ChatActionPolicy.needsApproval(AgentAction.OpenUrl("https://sso.rajasthan.gov.in/signin")))
        assertFalse(ChatActionPolicy.needsApproval(AgentAction.WebSearch("gold rate")))
        assertFalse(ChatActionPolicy.needsApproval(AgentAction.Dial("100")))
        assertTrue(ChatActionPolicy.needsApproval(AgentAction.OpenUrl("https://shop.com/checkout")))
        assertTrue(ChatActionPolicy.needsApproval(AgentAction.OpenUrl("https://razorpay.com/pay/abc")))
    }

    @Test fun statusLines() {
        assertEquals(ChatStatusLines.UNDERSTANDING, ChatStatusLines.phase(TaskStatus.RUNNING, "Soch raha hoon… (step 1/25)"))
        assertEquals(ChatStatusLines.OPENING, ChatStatusLines.phase(TaskStatus.RUNNING, "Website khol raha hoon: https://x"))
        assertEquals(ChatStatusLines.READING, ChatStatusLines.phase(TaskStatus.RUNNING, "Page padh raha hoon…"))
        assertEquals(ChatStatusLines.EXTRACTING, ChatStatusLines.phase(TaskStatus.RUNNING, "Page se data (table/price) nikaal raha hoon"))
        assertEquals(ChatStatusLines.FILLING, ChatStatusLines.phase(TaskStatus.RUNNING, "Element #3 mein likh raha hoon: \"x\""))
        assertEquals(ChatStatusLines.DONE, ChatStatusLines.phase(TaskStatus.COMPLETED, ""))
        assertEquals(ChatStatusLines.PROBLEM, ChatStatusLines.phase(TaskStatus.FAILED, ""))
        assertEquals(ChatStatusLines.APPROVAL, ChatStatusLines.phase(TaskStatus.WAITING_APPROVAL, ""))
        val r = ChatStatusLines.render(listOf("a", "b"), 3, 25, false)
        assertEquals("✓ a\n… b\nStep 3/25", r)
        assertEquals("✓ a\nb", ChatStatusLines.render(listOf("a", "b"), 3, 25, true))
    }

    @Test fun base64LengthMatchesJava() {
        for (n in listOf(0, 1, 2, 3, 4, 5, 100, 1000)) {
            assertEquals(java.util.Base64.getEncoder().encodeToString(ByteArray(n)).length.toLong(), GeminiClient.base64Length(n.toLong()))
        }
    }

    @Test fun languagesAndSpeechDetection() {
        assertEquals(20, Languages.ALL.size)
        assertEquals("ta-IN", Languages.sttTag("ta"))
        assertEquals("en-IN", Languages.sttTag("en"))
        assertEquals("hi", Languages.detectForSpeech("नमस्ते, कैसे हो?", "en"))
        assertEquals("mr", Languages.detectForSpeech("नमस्कार", "mr"))
        assertEquals("ta", Languages.detectForSpeech("வணக்கம்", "hi"))
        assertEquals("gu", Languages.detectForSpeech("કેમ છો", "hi"))
        assertEquals("en", Languages.detectForSpeech("Hello there", "hi"))
        assertEquals("ja", Languages.detectForSpeech("こんにちは", "hi"))
        assertEquals("ur", Languages.detectForSpeech("السلام علیکم", "hi"))
    }

    @Test fun rateLimitIsFriendlyAndRetryable() {
        val q = GeminiException(GeminiException.Kind.QUOTA, 429, "per day")
        assertEquals(AiErrors.RATE_LIMIT_HI, AiErrors.friendly(q, "hi"))
        assertEquals(AiErrors.RATE_LIMIT_HI, AiErrors.friendly(GeminiException(GeminiException.Kind.BUSY, 429, "x"), "hi"))
        assertTrue(AiErrors.status(GeminiClient.Status(2, "m", false, rateLimited = true), "hi").startsWith(AiErrors.RATE_LIMIT_HI))
        assertEquals(com.aiworker.app.agent.ErrorHandler.Kind.RETRYABLE, com.aiworker.app.agent.ErrorHandler.classify(q).kind)
    }
}
