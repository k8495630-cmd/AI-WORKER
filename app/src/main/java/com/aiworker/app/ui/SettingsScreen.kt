package com.aiworker.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.worker.TaskScheduler
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(lang: String, onClearChat: () -> Unit) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val scope = rememberCoroutineScope()
    val theme by core.settings.theme.collectAsState()
    var name by remember { mutableStateOf(core.settings.userName) }
    var key by remember { mutableStateOf(core.secure.apiKey) }
    var model by remember { mutableStateOf(core.settings.model) }
    var speak by remember { mutableStateOf(core.settings.speakReplies) }
    var savedMsg by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {

        Text(T.s(lang, "Profile", "Profile"), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(T.s(lang, "Aapka naam", "Your name")) })

        Text(T.s(lang, "Bhasha", "Language"), style = MaterialTheme.typography.titleMedium)
        Row {
            FilterChip(lang == "hi", { core.settings.setLang("hi") }, label = { Text("हिंदी / Hinglish") }, modifier = Modifier.padding(end = 8.dp))
            FilterChip(lang == "en", { core.settings.setLang("en") }, label = { Text("English") })
        }

        Text(T.s(lang, "Theme", "Theme"), style = MaterialTheme.typography.titleMedium)
        Row {
            listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").forEach { (k, l) ->
                FilterChip(theme == k, { core.settings.setTheme(k) }, label = { Text(l) }, modifier = Modifier.padding(end = 8.dp))
            }
        }

        Row {
            Text(T.s(lang, "Jawab bol kar sunao", "Speak replies"), Modifier.weight(1f))
            Switch(speak, { speak = it; core.settings.speakReplies = it })
        }

        HorizontalDivider()
        Text(T.s(lang, "AI dimaag (Google Gemini – free)", "AI brain (Google Gemini – free)"), style = MaterialTheme.typography.titleMedium)
        Text(T.s(lang,
            "1. 'Key banao' dabayein, Google account se login karein.\n2. 'Create API key' dabayein aur copy karein.\n3. Yahan paste karke Save karein.",
            "1. Tap 'Get key' and sign in with Google.\n2. Tap 'Create API key' and copy it.\n3. Paste here and Save."),
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey")))
        }) { Text(T.s(lang, "Key banao", "Get key")) }
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Gemini API key") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Model") })
        Button(onClick = {
            core.secure.apiKey = key
            core.settings.model = model
            core.settings.userName = name
            savedMsg = T.s(lang, "Save ho gaya ✔", "Saved ✔")
        }) { Text(T.s(lang, "Save karo", "Save")) }
        if (savedMsg.isNotEmpty()) Text(savedMsg)

        HorizontalDivider()
        Text(T.s(lang, "Realme phone ke liye zaroori", "Realme battery setup"), style = MaterialTheme.typography.titleMedium)
        Text(T.s(lang,
            "Reminders time pe aayein, iske liye: Settings → Battery → App battery management → AI Worker → " +
                "'Allow background activity' aur 'Allow auto launch' ON karein.",
            "For on-time reminders: Settings → Battery → App battery management → AI Worker → turn on " +
                "'Allow background activity' and 'Allow auto launch'."),
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        }) { Text(T.s(lang, "App settings kholo", "Open app settings")) }

        HorizontalDivider()
        Text(T.s(lang, "Privacy", "Privacy"), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onClearChat) { Text(T.s(lang, "Chat mitao", "Clear chat")) }
        Button(onClick = { confirmDelete = true }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
            Text(T.s(lang, "Saara data mitao", "Delete all data"))
        }
        Text("AI Worker v1.0", style = MaterialTheme.typography.labelSmall)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(T.s(lang, "Sab mita dein?", "Delete everything?")) },
            text = { Text(T.s(lang, "Chat, history, reminders, API key aur profile sab hat jayega.",
                "Chat, history, reminders, API key and profile will be removed.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        TaskScheduler.cancelAll(ctx)
                        core.db.chat().clear(); core.db.history().clear()
                        core.secure.clearAll()
                        key = ""; savedMsg = T.s(lang, "Sab mit gaya", "All deleted")
                    }
                }) { Text(T.s(lang, "Haan, mitao", "Yes, delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(T.s(lang, "Nahi", "No")) } }
        )
    }
}
