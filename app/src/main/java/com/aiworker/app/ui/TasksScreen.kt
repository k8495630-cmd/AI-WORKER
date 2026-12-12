package com.aiworker.app.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.worker.TaskScheduler
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Automation dashboard: naya scheduled kaam, chalu kaam, aur history. */
@Composable
fun TasksScreen(lang: String) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val scope = rememberCoroutineScope()
    val tasks by core.db.schedule().all().collectAsState(initial = emptyList())
    val history by core.db.history().all().collectAsState(initial = emptyList())
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale("en", "IN")) }

    var title by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("ONCE") }
    var hour by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf((Calendar.getInstance().get(Calendar.MINUTE) + 5) % 60) }

    val ok = history.count { it.status == "SUCCESS" }
    val failed = history.count { it.status == "FAILED" }

    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(T.s(lang, "Chalu kaam", "Active"), tasks.count { it.active }.toString(), Modifier.weight(1f))
                StatCard(T.s(lang, "Safal", "Done"), ok.toString(), Modifier.weight(1f))
                StatCard(T.s(lang, "Fail", "Failed"), failed.toString(), Modifier.weight(1f))
            }
        }
        item {
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text(T.s(lang, "Naya reminder / roz ka kaam", "New reminder / daily task"), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                        label = { Text(T.s(lang, "Kya yaad dilana hai?", "What to remind?")) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m }, hour, minute, false).show()
                        }) { Text(T.s(lang, "Samay: ", "Time: ") + "%02d:%02d".format(hour, minute)) }
                    }
                    Row {
                        listOf("ONCE" to T.s(lang, "Ek baar", "Once"), "DAILY" to T.s(lang, "Roz", "Daily"),
                            "WEEKLY" to T.s(lang, "Har hafte", "Weekly")).forEach { (k, l) ->
                            FilterChip(selected = repeat == k, onClick = { repeat = k }, label = { Text(l) },
                                modifier = Modifier.padding(end = 6.dp))
                        }
                    }
                    Button(enabled = title.isNotBlank(), onClick = {
                        val t = title
                        scope.launch {
                            TaskScheduler.schedule(ctx, t, t, TaskScheduler.nextRunAt(0, hour, minute), repeat)
                        }
                        title = ""
                    }) { Text(T.s(lang, "Set karo", "Schedule")) }
                }
            }
        }
        item { Text(T.s(lang, "Scheduled kaam", "Scheduled tasks"), style = MaterialTheme.typography.titleMedium) }
        if (tasks.isEmpty()) item { Text(T.s(lang, "Abhi koi kaam set nahi hai.", "No tasks yet.")) }
        items(tasks, key = { "t" + it.id }) { t ->
            Card {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.bodyLarge)
                        Text(fmt.format(Date(t.firstRunAt)) + " • " + t.repeat + if (!t.active) " • done" else "",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { scope.launch { TaskScheduler.cancel(ctx, t) } }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            }
        }
        item { Text(T.s(lang, "Task history", "Task history"), style = MaterialTheme.typography.titleMedium) }
        if (history.isEmpty()) item { Text(T.s(lang, "History khaali hai.", "No history yet.")) }
        items(history.take(100), key = { "h" + it.id }) { h ->
            val icon = when (h.status) { "SUCCESS" -> "✅"; "FAILED" -> "❌"; "CANCELLED" -> "⏹"; else -> "⏳" }
            ListItem(
                headlineContent = { Text("$icon ${h.title}") },
                supportingContent = { Text(h.detail + " • " + fmt.format(Date(h.time))) }
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}
