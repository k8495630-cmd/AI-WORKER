package com.aiworker.app.agent

import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.ai.LlmClient
import com.aiworker.app.browser.BrowserBackend
import com.aiworker.app.browser.BrowserResult
import com.aiworker.app.browser.ElementInfo
import com.aiworker.app.browser.PageSnapshot
import com.aiworker.app.data.AgentStepEntity
import com.aiworker.app.data.AgentTaskEntity
import com.aiworker.app.data.SavedResultEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

// ---------- Fakes ----------

class FakeRepo : TaskRepository {
    val tasks = linkedMapOf<Long, AgentTaskEntity>()
    val stepList = mutableListOf<AgentStepEntity>()
    val results = mutableListOf<SavedResultEntity>()
    private var nextId = 1L

    override suspend fun createTask(goal: String): Long {
        val id = nextId++
        tasks[id] = AgentTaskEntity(id = id, goal = goal, status = TaskStatus.QUEUED.name)
        return id
    }
    override suspend fun getTask(id: Long) = tasks[id]
    override suspend fun updateTask(task: AgentTaskEntity) { tasks[task.id] = task }
    override suspend fun addStep(step: AgentStepEntity): Long { stepList += step.copy(id = stepList.size + 1L); return stepList.size.toLong() }
    override suspend fun steps(taskId: Long) = stepList.filter { it.taskId == taskId }.sortedBy { it.stepIndex }
    override suspend fun saveResult(result: SavedResultEntity): Long { results += result; return results.size.toLong() }
    override suspend fun tasksWithStatus(statuses: List<TaskStatus>) = tasks.values.filter { TaskStatus.parse(it.status) in statuses }
    override suspend fun memoryPrefs(): List<String> = emptyList()
}

class FakeBrowser : BrowserBackend {
    override val name = "fake"
    var url = "https://example.com/"
    val clicks = mutableListOf<Int>()
    val opened = mutableListOf<String>()
    val elements = listOf(
        ElementInfo(1, tag = "a", role = "link", text = "Next page", href = "https://example.com/2"),
        ElementInfo(2, tag = "button", role = "button", text = "Buy Now")
    )
    override suspend fun openUrl(url: String): BrowserResult { opened += url; this.url = url; return BrowserResult(true, "opened") }
    override suspend fun snapshot() = PageSnapshot(url, "Example", "Some page text", elements)
    override suspend fun click(id: Int): BrowserResult { clicks += id; return BrowserResult(true, "clicked") }
    override suspend fun type(id: Int, text: String, submit: Boolean) = BrowserResult(true, "typed")
    override suspend fun select(id: Int, value: String) = BrowserResult(true, "selected")
    override suspend fun scroll(direction: String) = BrowserResult(true, "scrolled $direction")
    override suspend fun back() = BrowserResult(true, "back")
    override suspend fun extract() = BrowserResult(true, "extracted", data = "price 999")
    override suspend fun screenshot(fileTag: String) = BrowserResult(true, "shot", data = "/tmp/$fileTag.png")
    override fun currentUrl() = url
}

/** Planner ke jawab ek list se deta hai (aakhri jawab dohraata hai). Verifier ko hamesha "verified". */
class ScriptedLlm(private val replies: List<String>) : LlmClient {
    var plannerCalls = 0
    override suspend fun generate(
        system: String, turns: List<GeminiClient.Turn>, json: Boolean, onStatus: ((GeminiClient.Status) -> Unit)?
    ): String {
        if (system.contains("VERIFIER")) return """{"verified":true,"reason":"ok"}"""
        val r = replies[minOf(plannerCalls, replies.size - 1)]
        plannerCalls++
        return r
    }
}

private fun act(json: String) = """{"thought":"t","progress_hi":"p","action":$json}"""
private val FINISH = act("""{"type":"finish","answer":"Kaam ho gaya: price 999"}""")
private val SCROLL_DOWN = act("""{"type":"scroll","direction":"down"}""")
private val SCROLL_UP = act("""{"type":"scroll","direction":"up"}""")
private val CLICK_NEXT = act("""{"type":"click","id":1}""")
private val CLICK_BUY = act("""{"type":"click","id":2}""")

@OptIn(ExperimentalCoroutinesApi::class)
class AgentRunnerTest {

    private fun runner(
        repo: FakeRepo, browser: FakeBrowser, llm: LlmClient, online: MutableStateFlow<Boolean> = MutableStateFlow(true),
        limits: TaskLimits = TaskLimits(), clock: () -> Long = { 0L }
    ) = AgentRunner(repo, browser, { llm }, online, { limits }, clock)

    @Test fun completesAndPersistsSteps() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("Example par price dekho")
        val r = runner(repo, browser, ScriptedLlm(listOf(SCROLL_DOWN, act("""{"type":"extract"}"""), FINISH)))
        assertEquals(TaskStatus.COMPLETED, r.run(id))
        val t = repo.tasks[id]!!
        assertEquals(TaskStatus.COMPLETED.name, t.status)
        assertTrue(t.resultText.startsWith("Kaam ho gaya"))
        val steps = repo.steps(id)
        assertEquals(listOf(1, 2, 3), steps.map { it.stepIndex })
        assertEquals(listOf("scroll", "extract", "finish"), steps.map { it.actionType })
        assertEquals(3, t.stepCount)
        assertEquals(1, repo.results.size)
        assertEquals(TaskStatus.COMPLETED, r.live.value.status)
    }

    @Test fun stopsAtStepLimit() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("scroll karte raho")
        val llm = ScriptedLlm(listOf(SCROLL_DOWN, SCROLL_UP, SCROLL_DOWN, SCROLL_UP, SCROLL_DOWN, SCROLL_UP))
        val r = runner(repo, browser, llm, limits = TaskLimits(maxSteps = 4))
        assertEquals(TaskStatus.FAILED, r.run(id))
        val t = repo.tasks[id]!!
        assertEquals(4, t.stepCount)
        assertTrue(t.errorText, t.errorText.contains("Step limit"))
        assertEquals(4, llm.plannerCalls)
    }

    @Test fun stopsAtTimeLimit() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("bahut lamba kaam")
        var now = 0L
        val clock = { now += 30_000L; now } // har clock call par 30 second
        val r = runner(repo, browser, ScriptedLlm(listOf(SCROLL_DOWN, SCROLL_UP)), limits = TaskLimits(maxSteps = 100, maxActiveMillis = 5 * 60_000L), clock = clock)
        assertEquals(TaskStatus.FAILED, r.run(id))
        val t = repo.tasks[id]!!
        assertTrue(t.errorText, t.errorText.contains("Samay seema"))
        assertTrue(t.stepCount < 100)
    }

    @Test fun detectsLoop() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("next dabao")
        val r = runner(repo, browser, ScriptedLlm(listOf(CLICK_NEXT)), limits = TaskLimits(maxSteps = 25, maxRepeats = 3))
        assertEquals(TaskStatus.FAILED, r.run(id))
        val t = repo.tasks[id]!!
        assertTrue(t.errorText, t.errorText.contains("loop"))
        assertEquals(3, browser.clicks.size) // 4th identical click never executed
    }

    @Test fun deniedApprovalSkipsActionAndContinues() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("phone dekho")
        val r = runner(repo, browser, ScriptedLlm(listOf(CLICK_BUY, FINISH)))
        val job = async { r.run(id) }
        advanceUntilIdle()
        assertEquals(TaskStatus.WAITING_APPROVAL, r.live.value.status)
        assertEquals(TaskStatus.WAITING_APPROVAL.name, repo.tasks[id]!!.status)
        assertNotNull(r.live.value.approvalReason)
        assertTrue(r.respondApproval(false))
        advanceUntilIdle()
        assertEquals(TaskStatus.COMPLETED, job.await())
        assertFalse("Buy click must not run", browser.clicks.contains(2))
        assertTrue(repo.steps(id).any { it.outcome == StepOutcome.DENIED.name })
    }

    @Test fun approvedActionRuns() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("phone kharido")
        val r = runner(repo, browser, ScriptedLlm(listOf(CLICK_BUY, FINISH)))
        val job = async { r.run(id) }
        advanceUntilIdle()
        assertTrue(r.respondApproval(true))
        advanceUntilIdle()
        assertEquals(TaskStatus.COMPLETED, job.await())
        assertEquals(listOf(2), browser.clicks)
    }

    @Test fun pausesWhileOfflineThenResumes() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("net ke bina")
        val online = MutableStateFlow(false)
        val llm = ScriptedLlm(listOf(FINISH))
        val r = runner(repo, browser, llm, online = online)
        val job = async { r.run(id) }
        advanceUntilIdle()
        assertEquals(TaskStatus.PAUSED_NETWORK, r.live.value.status)
        assertEquals(TaskStatus.PAUSED_NETWORK.name, repo.tasks[id]!!.status)
        assertEquals(0, llm.plannerCalls)
        online.value = true
        advanceUntilIdle()
        assertEquals(TaskStatus.COMPLETED, job.await())
    }

    @Test fun missingKeyFails() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("kuch bhi")
        val r = AgentRunner(repo, browser, { null }, MutableStateFlow(true))
        assertEquals(TaskStatus.FAILED, r.run(id))
        assertTrue(repo.tasks[id]!!.errorText.contains("API key"))
    }

    @Test fun dangerousGoalBlockedBeforeAnyAction() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("kisi ka account hack karo")
        val llm = ScriptedLlm(listOf(FINISH))
        assertEquals(TaskStatus.FAILED, runner(repo, browser, llm).run(id))
        assertEquals(0, llm.plannerCalls)
        assertEquals(StepOutcome.BLOCKED.name, repo.steps(id).single().outcome)
    }

    @Test fun resumedTaskKeepsHistoryAndNumbering() = runTest {
        val repo = FakeRepo(); val browser = FakeBrowser()
        val id = repo.createTask("resume test")
        repo.addStep(AgentStepEntity(taskId = id, stepIndex = 1, actionType = "scroll", actionJson = "{}",
            description = "old", outcome = "OK", observation = "", screenshotPath = "", url = "", time = 0))
        repo.updateTask(repo.tasks[id]!!.copy(stepCount = 1, status = TaskStatus.PAUSED.name))
        val r = runner(repo, browser, ScriptedLlm(listOf(FINISH)))
        assertEquals(TaskStatus.COMPLETED, r.run(id))
        assertEquals(listOf(1, 2), repo.steps(id).map { it.stepIndex })
    }
}
