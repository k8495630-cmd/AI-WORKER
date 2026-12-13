package com.aiworker.app.agent

import com.aiworker.app.ai.AiErrors
import com.aiworker.app.ai.LlmClient
import com.aiworker.app.browser.BrowserBackend
import com.aiworker.app.browser.BrowserResult
import com.aiworker.app.browser.PageSnapshot
import com.aiworker.app.data.AgentStepEntity
import com.aiworker.app.data.AgentTaskEntity
import com.aiworker.app.data.SavedResultEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

enum class AgentEvent { STARTED, NEEDS_APPROVAL, NEEDS_USER, NETWORK_PAUSED, COMPLETED, FAILED, PAUSED, CANCELLED }

interface AgentListener {
    fun onNarrate(text: String) {}
    fun onEvent(event: AgentEvent, task: AgentTaskEntity) {}

    companion object {
        val NONE = object : AgentListener {}
    }
}

/**
 * Agent ka dil: Planner -> SafetyGate -> ActionExecutor -> ResultAnalyzer -> (Verifier on finish).
 * Har step Room mein save hota hai. Hard limits: max steps, max active time, lagatar failures,
 * same action ka loop. Kabhi infinite loop nahi.
 */
class AgentRunner(
    private val repo: TaskRepository,
    private val browser: BrowserBackend,
    private val llmProvider: () -> LlmClient?,
    private val online: StateFlow<Boolean>,
    private val limitsProvider: () -> TaskLimits = { TaskLimits() },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val listener: AgentListener = AgentListener.NONE,
    private val memoryEnabled: () -> Boolean = { false }
) {
    private val _live = MutableStateFlow(LiveState())
    val live: StateFlow<LiveState> = _live.asStateFlow()

    @Volatile private var approval: CompletableDeferred<Boolean>? = null
    @Volatile private var reply: CompletableDeferred<String>? = null

    /** UI se: Haan/Nahi. @return false agar koi manzoori nahi maangi gayi thi. */
    fun respondApproval(ok: Boolean): Boolean = approval?.complete(ok) ?: false

    /** UI se: user ka jawab (ya "ho gaya"). */
    fun respondUser(text: String): Boolean = reply?.complete(text) ?: false

    fun publish(state: LiveState) { _live.value = state }

    private inner class Session(var task: AgentTaskEntity, val limits: TaskLimits) {
        val history = mutableListOf<StepSummary>()
        val log = mutableListOf<LiveStep>()
        var segStart = clock()
        var consecutiveFailures = task.consecutiveFailures
        var networkErrors = 0

        fun activeNow(): Long = task.activeMillis + (clock() - segStart).coerceAtLeast(0)

        fun pauseClock() {
            task = task.copy(activeMillis = activeNow())
            segStart = clock()
        }

        fun resumeClock() { segStart = clock() }

        suspend fun save(
            status: TaskStatus? = null,
            activity: String? = null,
            pendingJson: String? = null,
            pendingReason: String? = null,
            question: String? = null,
            handOff: Boolean = false,
            approvalAction: String? = null
        ) {
            pauseClock()
            task = task.copy(
                status = status?.name ?: task.status,
                currentActivity = activity ?: task.currentActivity,
                pendingJson = pendingJson ?: task.pendingJson,
                pendingReason = pendingReason ?: task.pendingReason,
                consecutiveFailures = consecutiveFailures,
                currentUrl = browser.currentUrl().ifBlank { task.currentUrl }
            )
            repo.updateTask(task)
            val st = TaskStatus.parse(task.status)
            _live.value = LiveState(
                taskId = task.id, goal = task.goal, status = st, step = task.stepCount, maxSteps = limits.maxSteps,
                activity = task.currentActivity, log = log.takeLast(30),
                approvalReason = if (st == TaskStatus.WAITING_APPROVAL) task.pendingReason else null,
                approvalAction = if (st == TaskStatus.WAITING_APPROVAL) approvalAction else null,
                question = if (st == TaskStatus.WAITING_USER) question else null,
                handOff = handOff,
                result = task.resultText.ifBlank { null },
                error = task.errorText.ifBlank { null }
            )
        }

        suspend fun record(action: PlannedAction?, desc: String, outcome: StepOutcome, obs: String, shot: String = "") {
            val idx = task.stepCount + 1
            repo.addStep(
                AgentStepEntity(
                    taskId = task.id, stepIndex = idx, actionType = action?.type?.wire ?: "info",
                    actionJson = action?.toJson() ?: "{}", description = desc.take(500), outcome = outcome.name,
                    observation = obs.take(4000), screenshotPath = shot, url = browser.currentUrl(), time = clock()
                )
            )
            history += StepSummary(idx, desc, outcome.name, obs)
            log += LiveStep(idx, desc.take(160), outcome)
            task = task.copy(stepCount = idx)
            save()
        }
    }

    suspend fun run(taskId: Long): TaskStatus {
        val initial = repo.getTask(taskId) ?: return TaskStatus.FAILED
        val limits = limitsProvider()
        val s = Session(initial.copy(pendingJson = "", pendingReason = "", errorText = ""), limits)
        repo.steps(taskId).forEach { st ->
            s.history += st.toSummary()
            s.log += LiveStep(st.stepIndex, st.description, runCatching { StepOutcome.valueOf(st.outcome) }.getOrDefault(StepOutcome.INFO))
        }

        SafetyGate.checkGoal(s.task.goal)?.let { b ->
            s.record(null, "Suraksha jaanch", StepOutcome.BLOCKED, b.reasonHi)
            return fail(s, b.reasonHi)
        }
        val llm = llmProvider() ?: return fail(s, "Gemini API key nahi mili. Settings mein free API key daalo, phir task dobara chalao.")

        val planner = Planner(llm, limits)
        val verifier = Verifier(llm)
        val executor = AgentActionExecutor(browser)
        val recent = ArrayDeque<String>()
        var verifierRejected = false
        var note: String? = if (s.history.isNotEmpty()) "The task was paused and is now resumed. Re-check the current page before acting." else null

        s.save(status = TaskStatus.RUNNING, activity = "Kaam shuru kar raha hoon…")
        listener.onEvent(AgentEvent.STARTED, s.task)
        if (s.history.isNotEmpty() && s.task.currentUrl.startsWith("http") && browser.currentUrl() != s.task.currentUrl) {
            s.save(activity = "Pichhla page dobara khol raha hoon…")
            runCatching { browser.openUrl(s.task.currentUrl) }
        }

        while (true) {
            currentCoroutineContext().ensureActive()

            // ---- Hard limits ----
            if (s.task.stepCount >= limits.maxSteps)
                return fail(s, "Step limit (${limits.maxSteps}) poori ho gayi, isliye kaam roka. ${lastFinding(s)}")
            if (s.activeNow() >= limits.maxActiveMillis)
                return fail(s, "Samay seema (${limits.maxActiveMillis / 60000} minute) poori ho gayi, isliye kaam roka. ${lastFinding(s)}")
            if (s.consecutiveFailures >= limits.maxConsecutiveFailures)
                return fail(s, "Lagatar ${s.consecutiveFailures} baar kaam nahi bana, isliye roka. ${lastFinding(s)}")

            // ---- Network ----
            if (!online.value) waitForNetwork(s)

            // ---- Page padho ----
            s.save(activity = "Page padh raha hoon…")
            val snap = try { browser.snapshot() } catch (e: CancellationException) { throw e } catch (e: Exception) { PageSnapshot.EMPTY }

            // ---- Planner ----
            s.save(activity = "Soch raha hoon… (step ${s.task.stepCount + 1}/${limits.maxSteps})")
            val decision = try {
                planner.next(
                    s.task.goal, s.history, snap,
                    if (memoryEnabled()) repo.memoryPrefs() else emptyList(),
                    note, s.task.stepCount
                ) { st ->
                    if (st.attempt > 1 || st.isFallback) _live.value = _live.value.copy(activity = AiErrors.status(st, "hi"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val d = ErrorHandler.classify(e)
                when (d.kind) {
                    ErrorHandler.Kind.FATAL -> {
                        s.record(null, "AI se jawab nahi mila", StepOutcome.FAILED, d.messageHi)
                        return fail(s, d.messageHi)
                    }
                    ErrorHandler.Kind.NETWORK -> {
                        s.networkErrors++
                        if (s.networkErrors >= limits.maxNetworkErrors) {
                            return pause(s, "Internet theek se nahi chal raha. Net theek hone par 'Resume' dabaiye.")
                        }
                        s.pauseClock()
                        s.save(status = TaskStatus.PAUSED_NETWORK, activity = d.messageHi)
                        listener.onEvent(AgentEvent.NETWORK_PAUSED, s.task)
                        delay(3000L * s.networkErrors)
                        if (!online.value) online.first { it }
                        s.resumeClock()
                        s.save(status = TaskStatus.RUNNING, activity = "Dobara koshish…")
                        continue
                    }
                    ErrorHandler.Kind.RETRYABLE -> {
                        s.consecutiveFailures++
                        s.record(null, "AI se dikkat", StepOutcome.FAILED, d.messageHi)
                        delay(1500)
                        continue
                    }
                }
            }
            s.networkErrors = 0
            note = null
            val action = decision.action
            listener.onNarrate(decision.progressHi)

            // ---- Loop pakdo ----
            val sig = action.signature()
            recent.addLast(sig)
            while (recent.size > limits.maxRepeats + 1) recent.removeFirst()
            val repeats = recent.reversed().takeWhile { it == sig }.size
            if (action.type != ActionType.FINISH && action.type != ActionType.ASK_USER) {
                if (repeats > limits.maxRepeats) {
                    s.record(action, action.describeHi(), StepOutcome.FAILED, "Same action repeated ${repeats} times.")
                    return fail(s, "AI ek hi kaam baar-baar kar raha tha (loop), isliye roka. ${lastFinding(s)}")
                }
                if (repeats == limits.maxRepeats) {
                    note = "WARNING: you have repeated the same action $repeats times. Do something different or finish."
                }
            }

            // ---- Element check ----
            val element = action.elementId?.let { id -> snap.elements.firstOrNull { it.id == id } }
            if (action.type.needsElement && element == null) {
                s.consecutiveFailures++
                s.record(action, action.describeHi(), StepOutcome.FAILED,
                    "Element #${action.elementId} is not on the current page. Use an id from the latest CURRENT PAGE.")
                continue
            }

            // ---- Suraksha ----
            when (val v = SafetyGate.evaluate(action, element, snap.url, s.task.goal)) {
                is SafetyVerdict.Block -> {
                    s.record(action, action.describeHi(), StepOutcome.BLOCKED, "BLOCKED by app safety: ${v.reasonHi}")
                    if (v.fatal) return fail(s, v.reasonHi)
                    note = "The app blocked your last action for safety (${v.reasonHi}). Choose a different, safe action."
                    continue
                }
                is SafetyVerdict.HandToUser -> {
                    val r = askUser(s, v.reasonHi, handOff = true)
                    s.record(action, "Aapne khud kiya: " + v.reasonHi.take(80), StepOutcome.USER,
                        "The user was asked to do this sensitive step themselves (OTP/CAPTCHA/password). User replied: \"${r.take(200)}\". " +
                            "Do NOT type into that field. Re-read the page and continue.")
                    continue
                }
                is SafetyVerdict.NeedsApproval -> {
                    val label = element?.allText()?.take(60)?.let { " \"$it\"" } ?: ""
                    val ok = requestApproval(s, action, v.reasonHi, action.describeHi() + label)
                    if (!ok) {
                        s.record(action, action.describeHi() + " (aapne mana kiya)", StepOutcome.DENIED,
                            "The USER DENIED this action. Do not try it again. Finish with an honest report or choose another safe way.")
                        continue
                    }
                }
                SafetyVerdict.Allow -> {}
            }

            // ---- Khaas actions ----
            if (action.type == ActionType.ASK_USER) {
                val ans = askUser(s, action.question, handOff = false)
                s.record(action, "Sawal: " + action.question.take(80), StepOutcome.USER, "User answered: \"${ans.take(500)}\"")
                continue
            }
            if (action.type == ActionType.FINISH) {
                s.save(activity = "Jawab ki jaanch kar raha hoon…")
                val vr = verifier.verify(s.task.goal, action.answer, s.history)
                if (!vr.ok && !verifierRejected && s.task.stepCount < limits.maxSteps - 2) {
                    verifierRejected = true
                    s.record(action, "Jaanch: jawab adhoora laga, dobara dekh raha hoon", StepOutcome.INFO, "VERIFIER: ${vr.reason}")
                    note = "VERIFIER said your final answer is not supported: ${vr.reason}. Fix it with more steps, or finish with an honest answer."
                    continue
                }
                return complete(s, action, vr)
            }

            // ---- Chalao (limited retries) ----
            s.save(activity = action.describeHi())
            val urlBefore = browser.currentUrl()
            var attempt = 0
            var result: BrowserResult
            while (true) {
                result = try {
                    executor.execute(action, "task${s.task.id}_step${s.task.stepCount + 1}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BrowserResult(false, "Browser error: ${e.message ?: e.javaClass.simpleName}", retryable = true)
                }
                if (result.ok || !result.retryable || attempt >= limits.maxActionRetries) break
                attempt++
                s.save(activity = "Dobara koshish ($attempt/${limits.maxActionRetries}): " + action.describeHi())
                delay(800)
            }
            val analysis = ResultAnalyzer.analyze(action, result, urlBefore, browser.currentUrl())
            if (analysis.ok) s.consecutiveFailures = 0 else s.consecutiveFailures++
            s.record(action, action.describeHi(), if (analysis.ok) StepOutcome.OK else StepOutcome.FAILED,
                analysis.observation, shot = if (action.type == ActionType.SCREENSHOT && result.ok) result.data else "")
        }
    }

    private suspend fun waitForNetwork(s: Session) {
        s.pauseClock()
        s.save(status = TaskStatus.PAUSED_NETWORK, activity = "Internet nahi hai. Wapas aate hi kaam aage badhega…")
        listener.onEvent(AgentEvent.NETWORK_PAUSED, s.task)
        online.first { it }
        s.resumeClock()
        s.save(status = TaskStatus.RUNNING, activity = "Internet wapas aa gaya, kaam jaari…")
    }

    private suspend fun requestApproval(s: Session, action: PlannedAction, reason: String, label: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        approval = d
        s.save(status = TaskStatus.WAITING_APPROVAL, activity = "Aapki manzoori ka intezaar…",
            pendingJson = action.toJson(), pendingReason = reason, approvalAction = label)
        listener.onEvent(AgentEvent.NEEDS_APPROVAL, s.task)
        val ok = try { d.await() } finally { approval = null }
        s.resumeClock()
        s.save(status = TaskStatus.RUNNING, activity = if (ok) "Manzoori mili: $label" else "Aapne mana kiya", pendingJson = "", pendingReason = "")
        return ok
    }

    private suspend fun askUser(s: Session, question: String, handOff: Boolean): String {
        val d = CompletableDeferred<String>()
        reply = d
        s.save(status = TaskStatus.WAITING_USER, activity = if (handOff) "Ye kaam aapko khud karna hai…" else "Aapke jawab ka intezaar…",
            pendingReason = question, question = question, handOff = handOff)
        listener.onEvent(AgentEvent.NEEDS_USER, s.task)
        val ans = try { d.await() } finally { reply = null }
        s.resumeClock()
        s.save(status = TaskStatus.RUNNING, activity = "Jawab mila, aage badh raha hoon…", pendingReason = "")
        return ans
    }

    private suspend fun complete(s: Session, action: PlannedAction, vr: Verifier.Result): TaskStatus {
        val note = when {
            !vr.checked -> "\n\n(Jaanch nahi ho paayi, jawab khud bhi dekh lein.)"
            !vr.ok -> "\n\n(Dhyan dein: AI jaanch ke hisaab se ye jawab poora pakka nahi hai.)"
            else -> ""
        }
        val report = action.answer + note
        s.task = s.task.copy(resultText = report, memorySuggestion = action.remember, errorText = "")
        s.record(action, "Kaam poora", StepOutcome.OK, "FINISHED")
        repo.saveResult(SavedResultEntity(taskId = s.task.id, title = s.task.goal.take(120), content = report, data = action.data, time = clock()))
        s.save(status = TaskStatus.COMPLETED, activity = "Kaam poora ho gaya ✅")
        listener.onEvent(AgentEvent.COMPLETED, s.task)
        listener.onNarrate("Kaam poora ho gaya. " + action.answer.take(300))
        return TaskStatus.COMPLETED
    }

    private suspend fun fail(s: Session, msgHi: String): TaskStatus {
        s.task = s.task.copy(errorText = msgHi)
        s.save(status = TaskStatus.FAILED, activity = "Kaam nahi ho paaya ❌", pendingJson = "", pendingReason = "")
        listener.onEvent(AgentEvent.FAILED, s.task)
        listener.onNarrate("Kaam nahi ho paaya. $msgHi")
        return TaskStatus.FAILED
    }

    private suspend fun pause(s: Session, msgHi: String): TaskStatus {
        s.task = s.task.copy(errorText = msgHi)
        s.save(status = TaskStatus.PAUSED, activity = "Ruka hua ⏸", pendingJson = "", pendingReason = "")
        listener.onEvent(AgentEvent.PAUSED, s.task)
        return TaskStatus.PAUSED
    }

    private fun lastFinding(s: Session): String {
        val last = s.history.lastOrNull { it.outcome == StepOutcome.OK.name } ?: return ""
        return "Aakhri safal step: ${last.action.take(100)}"
    }

    /** Stop dabane par (engine se): task ko CANCELLED likhta hai. */
    suspend fun markCancelled(taskId: Long, reasonHi: String = "Aapne task rok diya.") {
        approval?.cancel(); reply?.cancel()
        approval = null; reply = null
        val t = repo.getTask(taskId) ?: return
        if (TaskStatus.parse(t.status).isFinished) return
        val nt = t.copy(status = TaskStatus.CANCELLED.name, errorText = reasonHi, pendingJson = "", pendingReason = "",
            currentActivity = "Roka gaya ⏹")
        repo.updateTask(nt)
        _live.value = _live.value.copy(status = TaskStatus.CANCELLED, activity = "Roka gaya ⏹", approvalReason = null,
            approvalAction = null, question = null, error = reasonHi)
        listener.onEvent(AgentEvent.CANCELLED, nt)
    }
}
