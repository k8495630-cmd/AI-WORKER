package com.aiworker.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aiworker.app.ui.*
import com.aiworker.app.util.Speaker

class MainActivity : ComponentActivity() {

    private lateinit var speaker: Speaker

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        speaker = Speaker(this)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        val settings = AiWorkerApp.instance.settings
        setContent {
            val theme by settings.theme.collectAsState()
            val lang by settings.lang.collectAsState()
            AiWorkerTheme(theme) { AppRoot(lang, speaker) }
        }
    }

    override fun onDestroy() {
        speaker.shutdown()
        super.onDestroy()
    }
}

private data class NavItem(val hi: String, val en: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(lang: String, speaker: Speaker) {
    val vm: ChatViewModel = viewModel()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val items = listOf(
        NavItem("Chat", "Chat", Icons.Filled.Chat),
        NavItem("Kaam", "Tasks", Icons.Filled.Dashboard),
        NavItem("Instagram", "Instagram", Icons.Filled.PhotoCamera),
        NavItem("Form", "Forms", Icons.Filled.Description),
        NavItem("Settings", "Settings", Icons.Filled.Settings)
    )
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(title = { Text("AI WORKER") })
        },
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, it ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(it.icon, contentDescription = null) },
                        label = { Text(T.s(lang, it.hi, it.en)) }
                    )
                }
            }
        }
    ) { pad ->
        androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> ChatScreen(vm, lang, speaker)
                1 -> TasksScreen(lang)
                2 -> InstagramScreen(lang)
                3 -> FormScreen(lang)
                else -> SettingsScreen(lang, onClearChat = { vm.clearChat() })
            }
        }
    }
}
