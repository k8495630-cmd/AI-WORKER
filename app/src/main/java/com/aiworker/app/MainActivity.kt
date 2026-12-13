package com.aiworker.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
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

/**
 * v3: neeche 4 tab (Home / Browser / Tasks / Settings). Browser ka ek hi WebView hamesha
 * composition mein rehta hai (doosre tab ke peeche), taaki AI agent tab badalne par bhi chalta rahe.
 */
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

private data class NavItem(val hi: String, val en: String, val icon: ImageVector)

private const val TAB_HOME = 0
private const val TAB_BROWSER = 1
private const val TAB_TASKS = 2
private const val TAB_SETTINGS = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(lang: String, openTaskId: Long, onTaskOpened: () -> Unit) {
    val core = AiWorkerApp.instance
    val vm: ChatViewModel = viewModel()
    var tab by rememberSaveable { mutableIntStateOf(TAB_HOME) }
    /** Tab ke upar khula sub-screen: chat, forms, profile, reminders, instagram, memory, task */
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var taskId by rememberSaveable { mutableLongStateOf(-1L) }
    val canBack by core.browser.canGoBack.collectAsState()

    LaunchedEffect(openTaskId) {
        if (openTaskId > 0) { taskId = openTaskId; route = "task"; onTaskOpened() }
    }

    val openTask: (Long) -> Unit = { id -> taskId = id; route = "task" }
    val openBrowser: () -> Unit = { route = null; tab = TAB_BROWSER }
    val openTool: (String) -> Unit = { r -> route = r }

    BackHandler(enabled = route != null) { route = null }
    BackHandler(enabled = route == null && tab == TAB_BROWSER && canBack) { core.browser.goBack() }
    BackHandler(enabled = route == null && tab != TAB_HOME && !(tab == TAB_BROWSER && canBack)) { tab = TAB_HOME }

    val items = listOf(
        NavItem("Home", "Home", Icons.Filled.Home),
        NavItem("Browser", "Browser", Icons.Filled.Language),
        NavItem("Kaam", "Tasks", Icons.Filled.Dashboard),
        NavItem("Settings", "Settings", Icons.Filled.Settings)
    )
    val showBrowser = route == null && tab == TAB_BROWSER

    VoiceStopListener(lang)

    Scaffold(
        topBar = {
            val r = route
            if (r != null) {
                TopAppBar(
                    title = { Text(routeTitle(r, lang)) },
                    navigationIcon = {
                        IconButton(onClick = { route = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                )
            } else if (tab != TAB_BROWSER) {
                CenterAlignedTopAppBar(title = { Text("AI WORKER") })
            }
        },
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, it ->
                    NavigationBarItem(
                        selected = route == null && tab == i,
                        onClick = { route = null; tab = i },
                        icon = { Icon(it.icon, contentDescription = null) },
                        label = { Text(T.s(lang, it.hi, it.en)) }
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (showBrowser) BrowserToolbar(lang)
            Box(Modifier.weight(1f)) {
                // Persistent WebView layer: hamesha yahin rehta hai, sirf Browser tab par dikhta hai
                BrowserHost(Modifier.fillMaxSize())
                if (!showBrowser) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        val r = route
                        when {
                            r == "chat" -> ChatScreen(vm, lang, core.speaker)
                            r == "forms" -> FormScreen(lang, initialTab = 0)
                            r == "profile" -> FormScreen(lang, initialTab = 1)
                            r == "reminders" -> TasksScreen(lang)
                            r == "instagram" -> InstagramScreen(lang)
                            r == "memory" -> MemoryScreen(lang, onOpenTask = openTask)
                            r == "task" && taskId > 0 -> TaskDetailScreen(
                                taskId, lang,
                                onBack = { route = null },
                                onOpenTask = openTask,
                                onOpenBrowser = openBrowser
                            )
                            tab == TAB_TASKS -> AgentTasksScreen(lang, onOpenTask = openTask, onOpenReminders = { route = "reminders" })
                            tab == TAB_SETTINGS -> SettingsScreen(lang, onClearChat = { vm.clearChat() }, onOpenMemory = { route = "memory" })
                            else -> HomeScreen(
                                lang,
                                onOpenTool = openTool,
                                onOpenTask = openTask,
                                onOpenBrowser = openBrowser,
                                onOpenSettings = { route = null; tab = TAB_SETTINGS }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun routeTitle(r: String, lang: String): String = when (r) {
    "chat" -> T.s(lang, "Chat sahayak", "Chat assistant")
    "forms" -> T.s(lang, "Form bharo", "Fill forms")
    "profile" -> T.s(lang, "Meri jankari", "My details")
    "reminders" -> "Reminders"
    "instagram" -> "Instagram"
    "memory" -> "Memory"
    "task" -> T.s(lang, "Task ki jankari", "Task details")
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
