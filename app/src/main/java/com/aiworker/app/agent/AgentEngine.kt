package com.aiworker.app.agent

import android.content.Context
import android.util.Log
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.browser.BrowserBackend
import com.aiworker.app.data.AgentTaskEntity
import com.aiworker.app.util.NetworkMonitor
import com.aiworker.app.util.Notifier
import com.aiworker.app.worker.NetworkResumeWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-level agent engine: task queue (ek samay par ek task), stop, resume, retry,
 * approvals aur foreground service. Sirf tab chalta hai jab tak app ka process zinda hai.
 */
class AgentEngine(
    private val app: AiWorkerApp,
    browserProvider: () -> BrowserBackend,
    private val network: NetworkMonitor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo = RoomTaskRepository(app.db.agent())
    private val queue = Channel<Long>(Channel.UNLIMITED)
    private var currentJob: Job? = null
    @Volatile private var currentTaskId: Long? = null
    @Volatile private var stopRequested = false

    private val _narration = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val narration: SharedFlow<String> = _narration

    private val _busy = MutableStateFlow(false)
    /** true = koi task chal raha hai ya queue mein hai */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val listener = object : AgentListener {
        override fun onNarrate(text: String) { _narration.tryEmit(text) }
        override fun onEvent(event: AgentEvent, task: AgentTaskEntity) = handleEvent(event, task)
    }

    private val lazyBrowser by lazy(browserProvider)
    private val browserProxy: BrowserBackend = LazyBackend { lazyBrowser }

    val runner = AgentRunner(
        repo = repo,
        browser = browserProxy,
        llmProvider = {
            val key = app.secure.apiKey
            if (key.isBlank()) null else GeminiClient(key, app.settings.model)
        },
        online = network.online,
        // Loop/atkav se bachav ke liye seema, user khud badha sakta hai; samay steps ke saath badhta hai (har step ~30s)
        limitsProvider = {
            val steps = app.settings.maxSteps
            TaskLimits(maxSteps = steps, maxActiveMillis = maxOf(10 * 60_000L, steps * 30_000L))
        },
        listener = listener,
        memoryEnabled = { app.settings.memoryEnabled }
    )

    val live: StateFlow<LiveState> get() = runner.live

    init {
        scope.launch {
            for (id in queue) {
                val t = repo.getTask(id) ?: continue
                if (TaskStatus.parse(t.status) != TaskStatus.QUEUED) continue
                currentTaskId = id
                stopRequested = false
                val job = launch { runSafely(id) }
                currentJob = job
                job.join()
                currentJob = null
                currentTaskId = null
                updateBusy()
            }
        }
    }

    private suspend fun runSafely(id: Long) {
        try {
            AgentService.start(app)
            runner.run(id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runner.markCancelled(id, if (stopRequested) "Aapne task rok diya." else "Task beech mein ruk gaya.")
            }
        } catch (e: Exception) {
            Log.e("AIWorker", "agent crash", e)
            withContext(NonCancellable) {
                repo.getTask(id)?.let {
                    repo.updateTask(it.copy(status = TaskStatus.FAILED.name, errorText = "Andar ki galti: ${e.message ?: e.javaClass.simpleName}"))
                }
            }
        }
    }

    private suspend fun updateBusy() {
        val waiting = repo.tasksWithStatus(listOf(TaskStatus.QUEUED)).isNotEmpty()
        _busy.value = currentTaskId != null || waiting
        if (!_busy.value) AgentService.stop(app)
    }

    /** Naya task. @return task id */
    fun startTask(goal: String, onCreated: (Long) -> Unit = {}) {
        val g = goal.trim()
        if (g.isEmpty()) return
        scope.launch {
            val id = repo.createTask(g)
            _busy.value = true
            queue.send(id)
            onCreated(id)
        }
    }

    /** Chal rahe task ko turant rokta hai (approval/sawal ke intezaar mein bhi). */
    fun stop() {
        stopRequested = true
        val id = currentTaskId
        currentJob?.cancel()
        if (id == null) scope.launch { updateBusy() }
    }

    /** Queue mein pade task ko bhi hata do (stop all). */
    fun stopAll() {
        scope.launch {
            repo.tasksWithStatus(listOf(TaskStatus.QUEUED)).forEach { runner.markCancelled(it.id) }
            stop()
        }
    }

    fun resume(taskId: Long) {
        scope.launch {
            val t = repo.getTask(taskId) ?: return@launch
            val st = TaskStatus.parse(t.status)
            if (!st.canResume || currentTaskId == taskId) return@launch
            repo.updateTask(t.copy(status = TaskStatus.QUEUED.name, errorText = "", consecutiveFailures = 0))
            _busy.value = true
            queue.send(taskId)
        }
    }

    /** Fail/ruka task usi goal ke saath naya task bana kar dobara. */
    fun retry(taskId: Long, onCreated: (Long) -> Unit = {}) {
        scope.launch {
            val t = repo.getTask(taskId) ?: return@launch
            startTask(t.goal, onCreated)
        }
    }

    fun approve(ok: Boolean) { runner.respondApproval(ok) }
    fun answer(text: String) { runner.respondUser(text.ifBlank { "ho gaya" }) }

    fun isCurrent(taskId: Long) = currentTaskId == taskId

    /** App khulne par: process naya hai, to DB mein "chal raha" dikhne wale task asal mein ruk chuke hain. */
    fun restoreOnLaunch() {
        scope.launch {
            val stale = repo.tasksWithStatus(TaskStatus.entries.filter { TaskRecovery.needsRecovery(it) })
            stale.forEach {
                repo.updateTask(
                    it.copy(
                        status = TaskRecovery.recoverStatus(TaskStatus.parse(it.status)).name,
                        currentActivity = "Ruka hua: app band ho gaya tha. 'Resume' dabaiye.",
                        pendingJson = "", pendingReason = ""
                    )
                )
            }
            if (stale.isNotEmpty()) Log.i("AIWorker", "Restored ${stale.size} unfinished task(s) as PAUSED")
        }
    }

    private fun handleEvent(event: AgentEvent, task: AgentTaskEntity) {
        val ctx: Context = app
        val notify = app.settings.notificationsEnabled
        val id = (task.id % 100000).toInt() + 5000
        when (event) {
            AgentEvent.COMPLETED -> if (notify) Notifier.showTask(ctx, id, "✅ Kaam poora", task.resultText.take(300).ifBlank { task.goal }, task.id)
            AgentEvent.FAILED -> if (notify) Notifier.showTask(ctx, id, "❌ Kaam nahi hua", task.errorText.take(300), task.id)
            AgentEvent.NEEDS_APPROVAL -> if (notify) Notifier.showTask(ctx, id, "✋ Aapki manzoori chahiye", task.pendingReason.take(300), task.id)
            AgentEvent.NEEDS_USER -> if (notify) Notifier.showTask(ctx, id, "🙋 Aapki zaroorat hai", task.pendingReason.take(300), task.id)
            AgentEvent.NETWORK_PAUSED -> {
                NetworkResumeWorker.enqueue(ctx)
                if (notify) Notifier.showTask(ctx, id, "📶 Internet nahi hai", "Task ruka hai. Net aate hi aage badhega.", task.id)
            }
            AgentEvent.PAUSED -> if (notify) Notifier.showTask(ctx, id, "⏸ Task ruka", task.errorText.take(300), task.id)
            AgentEvent.STARTED, AgentEvent.CANCELLED -> Notifier.cancel(ctx, id)
        }
    }
}

/** Browser ko pehli zaroorat par hi banata hai (WebView main thread par). */
private class LazyBackend(private val get: () -> BrowserBackend) : BrowserBackend {
    override val name: String get() = get().name
    override suspend fun openUrl(url: String) = get().openUrl(url)
    override suspend fun snapshot() = get().snapshot()
    override suspend fun click(id: Int) = get().click(id)
    override suspend fun type(id: Int, text: String, submit: Boolean) = get().type(id, text, submit)
    override suspend fun select(id: Int, value: String) = get().select(id, value)
    override suspend fun scroll(direction: String) = get().scroll(direction)
    override suspend fun back() = get().back()
    override suspend fun extract() = get().extract()
    override suspend fun screenshot(fileTag: String) = get().screenshot(fileTag)
    override fun currentUrl() = get().currentUrl()
}
