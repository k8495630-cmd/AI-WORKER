package com.aiworker.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aiworker.app.ui.*
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.agent.VoiceCommands
import com.aiworker.app.util.Notifier
import com.aiworker.app.util.VoiceInput
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** v4: Chat home + drawer (chat history + tools). */
class MainActivity : ComponentActivity() {

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Notification se khula task (id), Compose isse padh kar task detail kholta hai. */
    private val openTaskRequest = mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val core = AiWorkerApp.instance
        core.browser.attachActivity(this)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        handleIntent(intent)

        setContent {
            val theme by core.settings.theme.collectAsState()
            val lang by core.settings.lang.collectAsState()
            AiWorkerTheme(theme) {
                AppRoot(lang, openTaskRequest.longValue) { openTaskRequest.longValue = -1L }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val id = i?.getLongExtra(Notifier.EXTRA_TASK_ID, -1L) ?: -1L
        if (id > 0) openTaskRequest.longValue = id
    }

    override fun onResume() {
        super.onResume()
        AiWorkerApp.instance.browser.attachActivity(this)
    }

    override fun onDestroy() {
        // WebView activity ko pakad kar na rakhe (memory leak se bachav); process zinda rahe to agent chalta rahe
        AiWorkerApp.instance.browser.detachActivity()
        AiWorkerApp.instance.speaker.stop()
        super.onDestroy()
    }
}

private const val R_CHAT = "chat"

/** Drawer ke tools — sirf wahi jo sach mein chalte hain. */
private data class DrawerTool(val route: String, val title: String, val icon: ImageVector)

private val DRAWER_TOOLS = listOf(
    DrawerTool("browser", "Browser", Icons.Filled.Language),
    DrawerTool("tasks", "AI एजेंट के काम (Tasks)", Icons.Filled.Dashboard),
    DrawerTool("agent", "एजेंट डैशबोर्ड", Icons.Filled.SmartToy),
    DrawerTool("forms", "फ़ॉर्म भरो", Icons.Filled.Description),
    DrawerTool("profile", "मेरी जानकारी", Icons.Filled.Badge),
    DrawerTool("reminders", "Reminders", Icons.Filled.Alarm),
    DrawerTool("instagram", "Instagram", Icons.Filled.PhotoCamera),
    DrawerTool("memory", "Memory", Icons.Filled.Psychology),
    DrawerTool("settings", "Settings", Icons.Filled.Settings)
)

/**
 * v4: Chat hi home hai. Baayein drawer mein chat history (nayi/khojo/pin/naam badlo/mitao) aur saare tools.
 * Browser ka ek hi WebView hamesha composition mein rehta hai (peeche), taaki AI agent chalta rahe.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(lang: String, openTaskId: Long, onTaskOpened: () -> Unit) {
    val core = AiWorkerApp.instance
    val ctx = LocalContext.current
    val vm: ChatViewModel = viewModel()
    var route by rememberSaveable { mutableStateOf(R_CHAT) }
    var taskId by rememberSaveable { mutableLongStateOf(-1L) }
    var liveVoice by rememberSaveable { mutableStateOf(false) }
    val canBack by core.browser.canGoBack.collectAsState()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val conversation by vm.conversation.collectAsState()

    LaunchedEffect(openTaskId) {
        if (openTaskId > 0) { taskId = openTaskId; route = "task"; onTaskOpened() }
    }

    val openTask: (Long) -> Unit = { id -> taskId = id; route = "task" }
    val openBrowser: () -> Unit = { route = "browser" }
    val go: (String) -> Unit = { r -> route = r; scope.launch { drawer.close() } }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) liveVoice = true
        else Toast.makeText(ctx, "Live बातचीत के लिए माइक की अनुमति चाहिए", Toast.LENGTH_LONG).show()
    }
    val openLive: () -> Unit = {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) liveVoice = true
        else micPerm.launch(Manifest.permission.RECORD_AUDIO)
    }

    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && route == "browser" && canBack) { core.browser.goBack() }
    BackHandler(enabled = !drawer.isOpen && route != R_CHAT && !(route == "browser" && canBack)) {
        route = if (route == "task") "tasks" else R_CHAT
    }

    VoiceStopListener(lang)

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = route != "browser" || drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(310.dp)) {
                ChatHistoryDrawer(
                    vm = vm,
                    currentRoute = route,
                    onNewChat = { vm.newChat(); go(R_CHAT) },
                    onOpenChat = { id -> vm.openConversation(id); go(R_CHAT) },
                    tools = { DRAWER_TOOLS.map { DrawerEntry(it.route, it.title, it.icon) } },
                    onOpenTool = go
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (route == R_CHAT) {
                    TopAppBar(
                        title = {
                            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                AppLogo(30.dp)
                                androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                                Text(conversation?.title ?: "AI WORKER", maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
                        },
                        actions = {
                            IconButton(onClick = openLive) { Icon(Icons.Filled.RecordVoiceOver, "Live बातचीत") }
                            IconButton(onClick = { vm.newChat() }) { Icon(Icons.Filled.AddComment, "नई चैट") }
                        }
                    )
                } else {
                    TopAppBar(
                        title = { Text(routeTitle(route)) },
                        navigationIcon = {
                            IconButton(onClick = { route = if (route == "task") "tasks" else R_CHAT }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
                        }
                    )
                }
            }
        ) { pad ->
            val showBrowser = route == "browser"
            Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
                if (showBrowser) BrowserToolbar(lang)
                Box(Modifier.weight(1f)) {
                    // Persistent WebView layer: hamesha yahin rehta hai, sirf Browser par dikhta hai
                    BrowserHost(Modifier.fillMaxSize())
                    if (!showBrowser) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            when (route) {
                                "forms" -> FormScreen(lang, initialTab = 0)
                                "profile" -> FormScreen(lang, initialTab = 1)
                                "reminders" -> TasksScreen(lang)
                                "instagram" -> InstagramScreen(lang)
                                "memory" -> MemoryScreen(lang, onOpenTask = openTask)
                                "tasks" -> AgentTasksScreen(lang, onOpenTask = openTask, onOpenReminders = { route = "reminders" })
                                "task" -> if (taskId > 0) TaskDetailScreen(
                                    taskId, lang,
                                    onBack = { route = "tasks" },
                                    onOpenTask = openTask,
                                    onOpenBrowser = openBrowser
                                ) else ChatScreen(vm, lang, openBrowser, openTask, { route = "settings" }, liveVoice)
                                "settings" -> SettingsScreen(lang, vm = vm, onClearChat = { vm.clearChat() }, onOpenMemory = { route = "memory" })
                                "agent" -> HomeScreen(
                                    lang,
                                    onOpenTool = { r -> route = r },
                                    onOpenTask = openTask,
                                    onOpenBrowser = openBrowser,
                                    onOpenSettings = { route = "settings" }
                                )
                                else -> ChatScreen(vm, lang, openBrowser, openTask, { route = "settings" }, liveVoice)
                            }
                        }
                    }
                }
            }
        }
    }

    if (liveVoice) LiveVoiceDialog(vm, onClose = { liveVoice = false })
}

private fun routeTitle(r: String): String = when (r) {
    "browser" -> "Browser"
    "forms" -> "फ़ॉर्म भरो"
    "profile" -> "मेरी जानकारी"
    "reminders" -> "Reminders"
    "instagram" -> "Instagram"
    "memory" -> "Memory"
    "tasks" -> "AI एजेंट के काम"
    "task" -> "Task की जानकारी"
    "agent" -> "एजेंट डैशबोर्ड"
    "settings" -> "Settings"
    else -> "AI WORKER"
}

/**
 * Settings mein "ruko/stop sunte raho" chalu ho aur task chal raha ho, to mic baar-baar sunta hai.
 * "ruko" / "stop" / "रुको" sunte hi task rok deta hai. Sirf jab app saamne khula ho.
 */
@Composable
private fun VoiceStopListener(lang: String) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val enabled by core.settings.voiceStopFlow.collectAsState()
    val live by core.engine.live.collectAsState()
    val running = live.status == TaskStatus.RUNNING
    val hasMic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    if (!enabled || !running || !hasMic) return
    val voice = remember { VoiceInput(ctx) }
    DisposableEffect(Unit) { onDispose { voice.stop() } }
    LaunchedEffect(Unit) {
        if (!voice.available) return@LaunchedEffect
        while (true) {
            val done = kotlinx.coroutines.CompletableDeferred<String>()
            voice.start(lang,
                onPartial = { if (VoiceCommands.isStop(it) && !done.isCompleted) done.complete(it) },
                onResult = { if (!done.isCompleted) done.complete(it) },
                onError = { if (!done.isCompleted) done.complete("") })
            val heard = done.await()
            voice.stop()
            if (VoiceCommands.isStop(heard)) {
                core.engine.stop()
                Toast.makeText(ctx, T.s(lang, "Task roka gaya", "Task stopped"), Toast.LENGTH_SHORT).show()
                break
            }
            delay(700)
        }
    }
}
