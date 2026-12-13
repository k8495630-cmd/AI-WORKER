package com.aiworker.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.agent.VoiceCommands
import com.aiworker.app.util.VoiceInput
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ToolItem(val route: String, val hi: String, val en: String, val icon: ImageVector)

val TOOLS = listOf(
    ToolItem("chat", "Chat sahayak", "Chat assistant", Icons.Filled.Forum),
    ToolItem("forms", "Form bharo", "Fill forms", Icons.Filled.Description),
    ToolItem("profile", "Meri jankari", "My details", Icons.Filled.Badge),
    ToolItem("reminders", "Reminders", "Reminders", Icons.Filled.Alarm),
    ToolItem("instagram", "Instagram", "Instagram", Icons.Filled.PhotoCamera),
    ToolItem("memory", "Memory", "Memory", Icons.Filled.Psychology)
)

private val EXAMPLES = listOf(
    "Google par Jaipur ka aaj ka mausam dekho aur batao",
    "Amazon par 15000 ke andar sabse achha 5G phone dhoondo",
    "Aaj sone ka bhav (24 carat, Jaipur) kya hai?",
    "PM Kisan yojana ki agli kist kab aayegi, official site se dekho",
    "Flipkart par boAt earbuds ki keemat compare karo"
)

@Composable
fun HomeScreen(
    lang: String,
    onOpenTool: (String) -> Unit,
    onOpenTask: (Long) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val engine = core.engine
    val live by engine.live.collectAsState()
    val online by core.network.online.collectAsState()
    val tasks by core.db.agent().allTasks().collectAsState(initial = emptyList())
    var input by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    val voice = remember { VoiceInput(ctx) }
    val hasKey = remember(tasks.size, live.status) { core.secure.apiKey.isNotBlank() }
    val active = live.status?.isActive == true
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale("en", "IN")) }

    DisposableEffect(Unit) { onDispose { voice.stop() } }

    fun handleVoice(text: String) {
        listening = false
        partial = ""
        if (text.isBlank()) return
        if (VoiceCommands.isStop(text)) {
            engine.stop()
            Toast.makeText(ctx, T.s(lang, "Task roka gaya", "Task stopped"), Toast.LENGTH_SHORT).show()
            return
        }
        input = text
        if (core.settings.voiceAutoStart && !active) { engine.startTask(text); input = "" }
    }

    val dialogLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            handleVoice(res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty())
        } else listening = false
    }

    fun startListening() {
        if (voice.available) {
            listening = true
            voice.start(lang,
                onPartial = { partial = it },
                onResult = { handleVoice(it) },
                onError = { code ->
                    listening = false; partial = ""
                    if (code == -1) Toast.makeText(ctx, T.s(lang, "Mic shuru nahi hua", "Mic didn't start"), Toast.LENGTH_SHORT).show()
                })
        } else {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "hi") "hi-IN" else "en-IN")
            }
            runCatching { listening = true; dialogLauncher.launch(i) }.onFailure {
                listening = false
                Toast.makeText(ctx, T.s(lang, "Is phone par voice uplabdh nahi", "Voice not available on this phone"), Toast.LENGTH_LONG).show()
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening()
        else Toast.makeText(ctx, T.s(lang, "Mic ki anumati chahiye (Settings → Permissions)", "Microphone permission needed"), Toast.LENGTH_LONG).show()
    }

    fun onMic() {
        if (listening) { voice.stop(); listening = false; partial = ""; return }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListening()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun start() {
        val g = input.trim()
        if (g.isEmpty()) return
        if (!hasKey) {
            Toast.makeText(ctx, T.s(lang, "Pehle Settings mein Gemini API key daaliye", "Add your Gemini API key in Settings first"), Toast.LENGTH_LONG).show()
            onOpenSettings(); return
        }
        engine.startTask(g)
        input = ""
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogo(46.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI WORKER", style = MaterialTheme.typography.titleLarge)
                    Text(T.s(lang, "Autonomous AI Agent • v4.0", "Autonomous AI Agent • v4.0"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(if (online) "Online" else "Offline", if (online) Brand.Green else Brand.Red)
            }
        }
        if (!hasKey) item {
            GlassCard(onClick = onOpenSettings) {
                Text("🔑 " + T.s(lang, "Gemini API key nahi hai", "No Gemini API key"), style = MaterialTheme.typography.titleSmall)
                Text(T.s(lang, "Agent chalane ke liye Settings mein free key daaliye. Yahan dabaiye.",
                    "Add a free key in Settings to run the agent. Tap here."), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (live.status != null) item {
            LiveProgressCard(live, lang, onStop = { engine.stop() }, onOpenBrowser = onOpenBrowser, onOpenTask = onOpenTask)
        }
        item { PendingActionCard(live, lang, onOpenBrowser) }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MicButton(listening, onClick = { onMic() })
                Text(
                    when {
                        listening && partial.isNotBlank() -> "\"$partial\""
                        listening -> T.s(lang, "Sun raha hoon… boliye", "Listening… speak now")
                        active -> T.s(lang, "Boliye \"ruko\" task rokne ke liye", "Say \"stop\" to stop the task")
                        else -> T.s(lang, "Mic dabakar kaam boliye (Hindi/Hinglish)", "Tap the mic and say the task")
                    },
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                placeholder = { Text(T.s(lang, "Kaam likhiye… jaise \"Amazon par sasta phone dhoondo\"", "Describe the task…")) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { start() }),
                trailingIcon = {
                    IconButton(onClick = { start() }, enabled = input.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = T.s(lang, "Bhejo", "Send"))
                    }
                }
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton(T.s(lang, "Task shuru", "Start Task"), Modifier.weight(1f), Icons.Filled.PlayArrow,
                    enabled = input.isNotBlank()) { start() }
                StopButton(T.s(lang, "Task roko", "Stop Task"), active, Modifier.weight(1f)) { engine.stop() }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(EXAMPLES) { ex ->
                    AssistChip(onClick = { input = ex }, label = { Text(ex, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.widthIn(max = 260.dp))
                }
            }
        }
        item { SectionTitle(T.s(lang, "Tools", "Tools")) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TOOLS.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { t ->
                            Card(onClick = { onOpenTool(t.route) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(4.dp))
                                    Text(T.s(lang, t.hi, t.en), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle(T.s(lang, "Haal ke kaam", "Recent tasks")) }
        if (tasks.isEmpty()) item {
            Text(T.s(lang, "Abhi koi task nahi. Upar kaam likhiye ya boliye.", "No tasks yet."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(tasks.take(5), key = { it.id }) { t ->
            val st = TaskStatus.parse(t.status)
            GlassCard(onClick = { onOpenTask(t.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.goal, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.width(8.dp))
                    StatusPill(statusLabel(st, lang), statusColor(st))
                }
                Text("${fmt.format(Date(t.createdAt))} • ${t.stepCount} steps", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
