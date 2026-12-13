package com.aiworker.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.data.AgentTaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tasks dashboard: chal rahe / poore / fail, retry, stop, resume, history. */
@Composable
fun AgentTasksScreen(lang: String, onOpenTask: (Long) -> Unit, onOpenReminders: () -> Unit) {
    val core = AiWorkerApp.instance
    val engine = core.engine
    val tasks by core.db.agent().allTasks().collectAsState(initial = emptyList())
    val live by engine.live.collectAsState()
    var filter by rememberSaveableFilter()
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale("en", "IN")) }

    val running = tasks.filter { TaskStatus.parse(it.status).let { s -> s.isActive || s == TaskStatus.QUEUED } }
    val done = tasks.filter { TaskStatus.parse(it.status) == TaskStatus.COMPLETED }
    val failed = tasks.filter { TaskStatus.parse(it.status).let { s -> s == TaskStatus.FAILED || s == TaskStatus.CANCELLED } }
    val paused = tasks.filter { TaskStatus.parse(it.status) == TaskStatus.PAUSED }
    val shown = when (filter) { 1 -> running; 2 -> done; 3 -> failed; 4 -> paused; else -> tasks }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(T.s(lang, "Chal rahe", "Running"), running.size, Brand.Blue, Modifier.weight(1f))
                Stat(T.s(lang, "Poore", "Done"), done.size, Brand.Green, Modifier.weight(1f))
                Stat(T.s(lang, "Fail/Ruke", "Failed"), failed.size + paused.size, Brand.Red, Modifier.weight(1f))
            }
        }
        if (live.status?.isActive == true) item {
            LiveProgressCard(live, lang, onStop = { engine.stop() }, onOpenBrowser = {}, onOpenTask = onOpenTask)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val labels = listOf(T.s(lang, "Sab", "All"), T.s(lang, "Chal rahe", "Running"), T.s(lang, "Poore", "Completed"),
                    T.s(lang, "Fail", "Failed"), T.s(lang, "Ruke hue", "Paused"))
                items(labels.size) { i -> FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(labels[i]) }) }
            }
        }
        if (shown.isEmpty()) item {
            Text(T.s(lang, "Yahan koi task nahi.", "No tasks here."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(shown, key = { it.id }) { t -> TaskCard(t, lang, fmt, onOpenTask) }
        item {
            OutlinedButton(onClick = onOpenReminders, modifier = Modifier.fillMaxWidth()) {
                Text(T.s(lang, "⏰ Reminders / roz ke kaam", "⏰ Reminders / scheduled tasks"))
            }
        }
    }
}

@Composable
private fun rememberSaveableFilter() = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

@Composable
private fun Stat(label: String, n: Int, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(n.toString(), style = MaterialTheme.typography.headlineSmall, color = color)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun TaskCard(t: AgentTaskEntity, lang: String, fmt: SimpleDateFormat, onOpenTask: (Long) -> Unit) {
    val engine = AiWorkerApp.instance.engine
    val st = TaskStatus.parse(t.status)
    GlassCard(onClick = { onOpenTask(t.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.goal, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(8.dp))
            StatusPill(statusLabel(st, lang), statusColor(st))
        }
        Text("${fmt.format(Date(t.createdAt))} • ${t.stepCount} steps", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        val sub = when (st) {
            TaskStatus.COMPLETED -> t.resultText
            TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.PAUSED -> t.errorText.ifBlank { t.currentActivity }
            else -> t.currentActivity
        }
        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (st.isActive || st == TaskStatus.QUEUED) TextButton(onClick = { engine.stop() }) { Text(T.s(lang, "Roko", "Stop"), color = Brand.Red) }
            if (st.canResume) TextButton(onClick = { engine.resume(t.id) }) { Text(T.s(lang, "Resume", "Resume")) }
            if (st == TaskStatus.FAILED || st == TaskStatus.CANCELLED) TextButton(onClick = { engine.retry(t.id) }) { Text(T.s(lang, "Dobara chalao", "Retry")) }
        }
    }
}

/** Ek task ki poori jaankari + step log + screenshots. */
@Composable
fun TaskDetailScreen(taskId: Long, lang: String, onBack: () -> Unit, onOpenTask: (Long) -> Unit, onOpenBrowser: () -> Unit) {
    val core = AiWorkerApp.instance
    val engine = core.engine
    val dao = core.db.agent()
    val task by dao.taskFlow(taskId).collectAsState(initial = null)
    val steps by dao.stepsFlow(taskId).collectAsState(initial = emptyList())
    val live by engine.live.collectAsState()
    val scope = rememberCoroutineScope()
    var bigImage by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var memorySaved by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("hh:mm:ss a", Locale("en", "IN")) }
    val t = task ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(T.s(lang, "Task nahi mila", "Task not found")) }
        return
    }
    val st = TaskStatus.parse(t.status)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(T.s(lang, "Task #", "Task #") + t.id, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusPill(statusLabel(st, lang), statusColor(st))
                }
                Spacer(Modifier.height(6.dp))
                Text(t.goal, style = MaterialTheme.typography.bodyLarge)
                Text("${t.stepCount} steps • ${t.activeMillis / 1000}s", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (t.currentActivity.isNotBlank() && !st.isFinished) Text(t.currentActivity, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st.isActive || st == TaskStatus.QUEUED) StopButton(T.s(lang, "Roko", "Stop"), true, Modifier.weight(1f)) { engine.stop() }
                    if (st.canResume) GradientButton(T.s(lang, "Resume", "Resume"), Modifier.weight(1f), Icons.Filled.PlayArrow) { engine.resume(t.id) }
                    if (st.isFinished) GradientButton(
                        if (st == TaskStatus.COMPLETED) T.s(lang, "Dobara chalao", "Run again") else T.s(lang, "Retry", "Retry"),
                        Modifier.weight(1f), Icons.Filled.Replay
                    ) { engine.retry(t.id) { id -> onOpenTask(id) } }
                    if (!st.isActive) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, T.s(lang, "Mitao", "Delete")) }
                }
            }
        }
        if (live.taskId == t.id) item { PendingActionCard(live, lang, onOpenBrowser) }
        if (t.resultText.isNotBlank()) item {
            GlassCard {
                Text("📋 " + T.s(lang, "Final report", "Final report"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(t.resultText, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (t.errorText.isNotBlank() && st != TaskStatus.COMPLETED) item {
            GlassCard { Text("⚠️ " + t.errorText, color = MaterialTheme.colorScheme.error) }
        }
        if (t.memorySuggestion.isNotBlank() && st == TaskStatus.COMPLETED && !memorySaved) item {
            GlassCard {
                Text("🧠 " + T.s(lang, "Ye baat yaad rakhun?", "Remember this?"), style = MaterialTheme.typography.titleSmall)
                Text(t.memorySuggestion, style = MaterialTheme.typography.bodyMedium)
                if (!core.settings.memoryEnabled) Text(T.s(lang, "(Memory Settings mein band hai; 'Haan' se sirf ye ek baat save hogi aur memory chalu hogi.)",
                    "(Memory is off; 'Yes' saves only this and turns memory on.)"), style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            dao.insertPref(com.aiworker.app.data.MemoryPrefEntity(text = t.memorySuggestion))
                            core.settings.memoryEnabled = true
                            dao.updateTask(t.copy(memorySuggestion = ""))
                            memorySaved = true
                        }
                    }) { Text(T.s(lang, "Haan, yaad rakho", "Yes, remember")) }
                    TextButton(onClick = { scope.launch { dao.updateTask(t.copy(memorySuggestion = "")); memorySaved = true } }) {
                        Text(T.s(lang, "Nahi", "No"))
                    }
                }
            }
        }
        item { SectionTitle(T.s(lang, "Step log", "Step log")) }
        if (steps.isEmpty()) item { Text(T.s(lang, "Abhi koi step nahi.", "No steps yet."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(steps, key = { it.id }) { s ->
            GlassCard {
                StepRow(outcomeIcon(s.outcome), "${s.stepIndex}. ${s.description}",
                    "${fmt.format(Date(s.time))} • ${s.observation.take(300)}")
                if (s.screenshotPath.isNotBlank()) {
                    val bmp by produceState<android.graphics.Bitmap?>(null, s.screenshotPath) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                BitmapFactory.decodeFile(s.screenshotPath, BitmapFactory.Options().apply { inSampleSize = 4 })
                            }.getOrNull()
                        }
                    }
                    bmp?.let {
                        Image(it.asImageBitmap(), contentDescription = "Screenshot",
                            modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                                .clickable { bigImage = s.screenshotPath },
                            contentScale = ContentScale.Crop)
                    } ?: Text(T.s(lang, "Screenshot file nahi mili", "Screenshot file missing"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    bigImage?.let { path ->
        Dialog(onDismissRequest = { bigImage = null }) {
            val full by produceState<android.graphics.Bitmap?>(null, path) {
                value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() }
            }
            full?.let { Image(it.asImageBitmap(), "Screenshot", Modifier.fillMaxWidth().clickable { bigImage = null }, contentScale = ContentScale.Fit) }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(T.s(lang, "Task mitayein?", "Delete task?")) },
            text = { Text(T.s(lang, "Task, uske steps, screenshots aur saved result hat jayenge.", "Task, steps, screenshots and saved result will be removed.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        deleteTaskFully(t.id)
                        onBack()
                    }
                }) { Text(T.s(lang, "Haan, mitao", "Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(T.s(lang, "Nahi", "No")) } }
        )
    }
}

/** Task + steps + screenshot files + result hatao. */
suspend fun deleteTaskFully(taskId: Long) {
    val dao = AiWorkerApp.instance.db.agent()
    withContext(Dispatchers.IO) {
        dao.steps(taskId).forEach { s -> if (s.screenshotPath.isNotBlank()) runCatching { File(s.screenshotPath).delete() } }
    }
    dao.deleteSteps(taskId)
    dao.deleteResultsForTask(taskId)
    dao.deleteTask(taskId)
}
