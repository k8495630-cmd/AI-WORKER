package com.aiworker.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.data.MemoryPrefEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Memory: task history, saved results, pasand (sirf anumati se). Sab dekh aur mita sakte hain. */
@Composable
fun MemoryScreen(lang: String, onOpenTask: (Long) -> Unit) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val dao = core.db.agent()
    val scope = rememberCoroutineScope()
    val memoryOn by core.settings.memoryFlow.collectAsState()
    val prefs by dao.prefs().collectAsState(initial = emptyList())
    val results by dao.results().collectAsState(initial = emptyList())
    val tasks by dao.allTasks().collectAsState(initial = emptyList())
    var section by remember { mutableIntStateOf(0) }
    var newPref by remember { mutableStateOf("") }
    var confirmAll by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale("en", "IN")) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(T.s(lang, "AI ko meri pasand yaad rakhne do", "Let the AI remember my preferences"), style = MaterialTheme.typography.titleSmall)
                        Text(T.s(lang, "Chalu ho to neeche ki pasand har task mein AI ko bheji jaati hain. Band = kuch nahi bheja jaata.",
                            "When on, the preferences below are sent to the AI with each task. Off = nothing is sent."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(memoryOn, { core.settings.memoryEnabled = it })
                }
            }
        }
        item {
            TabRow(selectedTabIndex = section) {
                Tab(section == 0, { section = 0 }, text = { Text(T.s(lang, "Pasand", "Prefs")) })
                Tab(section == 1, { section = 1 }, text = { Text(T.s(lang, "Natije", "Results")) })
                Tab(section == 2, { section = 2 }, text = { Text(T.s(lang, "History", "History")) })
            }
        }
        when (section) {
            0 -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(newPref, { newPref = it }, Modifier.weight(1f),
                            placeholder = { Text(T.s(lang, "Jaise: Main Jaipur mein rehta hoon", "e.g. I live in Jaipur")) }, singleLine = true)
                        TextButton(enabled = newPref.isNotBlank(), onClick = {
                            val p = newPref.trim(); newPref = ""
                            scope.launch { dao.insertPref(MemoryPrefEntity(text = p)) }
                        }) { Text(T.s(lang, "Jodo", "Add")) }
                    }
                    Text(T.s(lang, "Password, OTP, Aadhaar, bank number yahan kabhi na likhein.", "Never add passwords, OTPs, Aadhaar or bank numbers."),
                        style = MaterialTheme.typography.labelSmall)
                }
                if (prefs.isEmpty()) item { Text(T.s(lang, "Koi pasand save nahi.", "No preferences saved."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(prefs, key = { "p" + it.id }) { p ->
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.text, Modifier.weight(1f))
                            IconButton(onClick = { scope.launch { dao.deletePref(p.id) } }) { Icon(Icons.Filled.Delete, T.s(lang, "Mitao", "Delete")) }
                        }
                    }
                }
            }
            1 -> {
                if (results.isEmpty()) item { Text(T.s(lang, "Koi saved natija nahi.", "No saved results."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(results, key = { "r" + it.id }) { r ->
                    var open by remember { mutableStateOf(false) }
                    GlassCard(onClick = { open = !open }) {
                        Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(fmt.format(Date(r.time)), style = MaterialTheme.typography.labelSmall)
                        Text(r.content, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) 100 else 3, overflow = TextOverflow.Ellipsis)
                        Row {
                            IconButton(onClick = {
                                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("result", r.content))
                                Toast.makeText(ctx, T.s(lang, "Copy ho gaya", "Copied"), Toast.LENGTH_SHORT).show()
                            }) { Icon(Icons.Filled.ContentCopy, "Copy") }
                            IconButton(onClick = { onOpenTask(r.taskId) }) { Icon(Icons.Filled.Replay, T.s(lang, "Task dekho", "Open task")) }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { scope.launch { dao.deleteResult(r.id) } }) { Icon(Icons.Filled.Delete, T.s(lang, "Mitao", "Delete")) }
                        }
                    }
                }
            }
            else -> {
                if (tasks.isEmpty()) item { Text(T.s(lang, "History khaali hai.", "History is empty."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(tasks, key = { "t" + it.id }) { t ->
                    val st = TaskStatus.parse(t.status)
                    GlassCard(onClick = { onOpenTask(t.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.goal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(fmt.format(Date(t.createdAt)) + " • " + statusLabel(st, lang), style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick = { core.engine.retry(t.id) }, enabled = st.isFinished) {
                                Icon(Icons.Filled.Replay, T.s(lang, "Dobara chalao", "Rerun"))
                            }
                            IconButton(onClick = { scope.launch { deleteTaskFully(t.id) } }, enabled = !st.isActive) {
                                Icon(Icons.Filled.Delete, T.s(lang, "Mitao", "Delete"))
                            }
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { confirmAll = true }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text(T.s(lang, "Saari memory mitao", "Delete all memory"))
            }
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(T.s(lang, "Saari memory mita dein?", "Delete all memory?")) },
            text = { Text(T.s(lang, "Saare agent tasks, steps, screenshots, saved natije aur pasand hat jayenge.",
                "All agent tasks, steps, screenshots, saved results and preferences will be removed.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    scope.launch { clearAgentMemory() }
                }) { Text(T.s(lang, "Haan, mitao", "Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(T.s(lang, "Nahi", "No")) } }
        )
    }
}

/** Agent ka saara data (chal raha task pehle roka jaata hai). */
suspend fun clearAgentMemory() {
    val core = AiWorkerApp.instance
    core.engine.stopAll()
    val dao = core.db.agent()
    dao.clearSteps(); dao.clearResults(); dao.clearPrefs(); dao.clearTasks()
    withContext(Dispatchers.IO) { File(core.filesDir, "screenshots").deleteRecursively() }
}
