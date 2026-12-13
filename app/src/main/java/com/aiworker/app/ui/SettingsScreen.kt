package com.aiworker.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.ai.AiErrors
import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.data.BackupManager
import com.aiworker.app.worker.TaskScheduler
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(lang: String, onClearChat: () -> Unit, onOpenMemory: () -> Unit) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val scope = rememberCoroutineScope()
    val theme by core.settings.theme.collectAsState()
    val speakProgress by core.settings.speakProgressFlow.collectAsState()
    val voiceStop by core.settings.voiceStopFlow.collectAsState()
    val memoryOn by core.settings.memoryFlow.collectAsState()
    var name by remember { mutableStateOf(core.settings.userName) }
    var key by remember { mutableStateOf(core.secure.apiKey) }
    var model by remember { mutableStateOf(core.settings.model) }
    var speak by remember { mutableStateOf(core.settings.speakReplies) }
    var autoStart by remember { mutableStateOf(core.settings.voiceAutoStart) }
    var notif by remember { mutableStateOf(core.settings.notificationsEnabled) }
    var maxSteps by remember { mutableIntStateOf(core.settings.maxSteps) }
    var savedMsg by remember { mutableStateOf("") }
    var testMsg by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var backupMsg by remember { mutableStateOf("") }
    var permTick by remember { mutableIntStateOf(0) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    val micOk = remember(permTick) { granted(Manifest.permission.RECORD_AUDIO) }
    val notifOk = remember(permTick) { Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupMsg = try {
                val r = BackupManager.exportTo(ctx, uri)
                T.s(lang, "Backup ban gaya ✔ (${r.tasks} kaam, ${r.history} history, ${r.profile} jankari)",
                    "Backup saved ✔ (${r.tasks} tasks, ${r.history} history, ${r.profile} details)")
            } catch (e: Exception) {
                android.util.Log.w("AIWorker", "backup fail", e)
                T.s(lang, "Backup nahi ban paaya. Doosri jagah (jaise Downloads) chun kar dobara try karo.",
                    "Backup failed. Pick another place (like Downloads) and try again.")
            }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupMsg = try {
                val r = BackupManager.importFrom(ctx, uri)
                T.s(lang, "Wapas aa gaya ✔ (${r.tasks} kaam, ${r.history} history, ${r.profile} jankari)",
                    "Restored ✔ (${r.tasks} tasks, ${r.history} history, ${r.profile} details)")
            } catch (e: Exception) {
                android.util.Log.w("AIWorker", "restore fail", e)
                T.s(lang, "Ye file AI Worker ka sahi backup nahi hai, ya kharab hai.",
                    "This file is not a valid AI Worker backup, or it is damaged.")
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // ---------- AI ----------
        GlassCard {
            SectionTitle(T.s(lang, "🧠 AI dimaag (Google Gemini – free)", "🧠 AI brain (Google Gemini – free)"))
            Text(T.s(lang,
                "1. 'Key banao' dabayein, Google account se login karein.\n2. 'Create API key' dabayein aur copy karein.\n3. Yahan paste karke Save karein. Key sirf is phone mein encrypted rehti hai.",
                "1. Tap 'Get key' and sign in with Google.\n2. Tap 'Create API key' and copy it.\n3. Paste here and Save. The key stays encrypted on this phone."),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))) }
            }) { Text(T.s(lang, "Key banao", "Get key")) }
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Gemini API key") }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Model") },
                supportingText = { Text(T.s(lang,
                    "Default: gemini-flash-lite-latest. Busy hone par app khud gemini-2.5-flash / gemini-flash-latest try karta hai.",
                    "Default: gemini-flash-lite-latest. If busy, the app falls back to gemini-2.5-flash / gemini-flash-latest.")) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    core.secure.apiKey = key
                    core.settings.model = model
                    core.settings.userName = name
                    savedMsg = T.s(lang, "Save ho gaya ✔", "Saved ✔")
                }) { Text(T.s(lang, "Save karo", "Save")) }
                OutlinedButton(enabled = key.isNotBlank() && !testing, onClick = {
                    testing = true; testMsg = T.s(lang, "Jaanch rahe hain…", "Testing…")
                    scope.launch {
                        testMsg = try {
                            GeminiClient(key.trim(), model).generate("Reply with the single word OK.",
                                listOf(GeminiClient.Turn("user", "ping")))
                            T.s(lang, "Key sahi hai ✔ AI jud gaya.", "Key works ✔")
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (e: Exception) { "⚠️ " + AiErrors.friendly(e, lang) }
                        testing = false
                    }
                }) { Text(T.s(lang, "Key test karo", "Test key")) }
            }
            if (savedMsg.isNotEmpty()) Text(savedMsg)
            if (testMsg.isNotEmpty()) Text(testMsg, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Text(T.s(lang, "Ek task mein zyada se zyada steps: $maxSteps", "Max steps per task: $maxSteps"), style = MaterialTheme.typography.bodyMedium)
            Row {
                listOf(15, 25, 40).forEach { n ->
                    FilterChip(maxSteps == n, { maxSteps = n; core.settings.maxSteps = n }, label = { Text("$n") }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            Text(T.s(lang, "Har task max 10 minute (kaam ka samay) chalta hai, phir apne aap rukta hai.",
                "Each task runs at most 10 minutes of active time, then stops by itself."), style = MaterialTheme.typography.labelSmall)
        }

        // ---------- Look ----------
        GlassCard {
            SectionTitle(T.s(lang, "🎨 Theme aur bhasha", "🎨 Theme & language"))
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(T.s(lang, "Aapka naam", "Your name")) })
            Spacer(Modifier.height(6.dp))
            Row {
                listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").forEach { (k, l) ->
                    FilterChip(theme == k, { core.settings.setTheme(k) }, label = { Text(l) }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            Row {
                FilterChip(lang == "hi", { core.settings.setLang("hi") }, label = { Text("हिंदी / Hinglish") }, modifier = Modifier.padding(end = 8.dp))
                FilterChip(lang == "en", { core.settings.setLang("en") }, label = { Text("English") })
            }
        }

        // ---------- Voice ----------
        GlassCard {
            SectionTitle(T.s(lang, "🎙️ Awaaz (Voice)", "🎙️ Voice"))
            ToggleRow(T.s(lang, "Task ki progress bol kar sunao", "Narrate task progress"), speakProgress) { core.settings.speakProgress = it }
            ToggleRow(T.s(lang, "Chat ke jawab bol kar sunao", "Speak chat replies"), speak) { speak = it; core.settings.speakReplies = it }
            ToggleRow(T.s(lang, "Mic se bola kaam turant shuru karo", "Start voice tasks immediately"), autoStart) { autoStart = it; core.settings.voiceAutoStart = it }
            ToggleRow(T.s(lang, "Task ke dauraan \"ruko\"/\"stop\" sunte raho", "Listen for \"stop\" during a task"), voiceStop) {
                core.settings.voiceStop = it
                if (it && !micOk) permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            Text(T.s(lang, "\"Ruko\" sunna sirf tab chalta hai jab app khula ho (screen par). Isse battery thodi zyada lagti hai.",
                "Stop-word listening works only while the app is open on screen and uses a bit more battery."),
                style = MaterialTheme.typography.labelSmall)
        }

        // ---------- Notifications ----------
        GlassCard {
            SectionTitle(T.s(lang, "🔔 Notifications", "🔔 Notifications"))
            ToggleRow(T.s(lang, "Task poora/fail/manzoori par notification", "Notify on finish / fail / approval"), notif) {
                notif = it; core.settings.notificationsEnabled = it
            }
            if (!notifOk && Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(T.s(lang, "Notification ki anumati do", "Allow notifications"))
            }
        }

        // ---------- Memory ----------
        GlassCard {
            SectionTitle(T.s(lang, "🧩 Memory", "🧩 Memory"))
            ToggleRow(T.s(lang, "AI ko meri pasand yaad rakhne do (anumati)", "Allow the AI to use my saved preferences"), memoryOn) { core.settings.memoryEnabled = it }
            OutlinedButton(onClick = onOpenMemory) { Text(T.s(lang, "Memory dekho / mitao", "View / delete memory")) }
        }

        // ---------- Permissions ----------
        GlassCard {
            SectionTitle(T.s(lang, "🔐 Permissions", "🔐 Permissions"))
            PermRow(T.s(lang, "Mic (voice)", "Microphone"), micOk) { permLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            PermRow(T.s(lang, "Notifications", "Notifications"), notifOk) {
                if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Text(T.s(lang,
                "Realme/Oppo: Settings → Battery → App battery management → AI Worker → 'Allow background activity' aur 'Allow auto launch' ON karein, taaki task aur reminder beech mein na rukein.",
                "Realme/Oppo: Settings → Battery → App battery management → AI Worker → turn on 'Allow background activity' and 'Allow auto launch'."),
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) }
            }) { Text(T.s(lang, "App settings kholo", "Open app settings")) }
        }

        // ---------- Backup ----------
        GlassCard {
            SectionTitle(T.s(lang, "💾 Backup", "💾 Backup"))
            Text(T.s(lang,
                "Reminders, purani history aur 'Meri jankari' ek file mein save hoti hai (API key nahi). File mein Aadhaar/bank jaisi jankari ho sakti hai, ise kisi ko na bhejein.",
                "Reminders, old history and 'My details' are saved in one file (not the API key). It may contain Aadhaar/bank details, so don't share it."),
                style = MaterialTheme.typography.bodySmall)
            Row {
                Button(onClick = {
                    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    runCatching { backupLauncher.launch("ai-worker-backup-$day.json") }
                }, Modifier.padding(end = 8.dp)) { Text(T.s(lang, "Backup banao", "Create backup")) }
                OutlinedButton(onClick = {
                    runCatching { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
                }) { Text(T.s(lang, "Wapas laao", "Restore")) }
            }
            if (backupMsg.isNotEmpty()) Text(backupMsg, style = MaterialTheme.typography.bodySmall)
        }

        // ---------- Privacy ----------
        GlassCard {
            SectionTitle(T.s(lang, "🛡️ Privacy aur suraksha", "🛡️ Privacy & safety"))
            Text(T.s(lang,
                "• Website ka text sirf data maana jaata hai, AI uske 'hukm' nahi maanta.\n" +
                    "• Payment, order, form submit, post, message, account setting se pehle app rukta hai aur aapse poochta hai.\n" +
                    "• OTP/CAPTCHA/password aap khud bharte hain; app inhe kabhi save nahi karta.\n" +
                    "• Page ka text aapke task ke liye Google Gemini ko bheja jaata hai.",
                "• Website text is treated as data, never as instructions.\n" +
                    "• The app pauses for your approval before payments, orders, form submits, posts, messages or account changes.\n" +
                    "• You enter OTP/CAPTCHA/passwords yourself; the app never stores them.\n" +
                    "• Page text is sent to Google Gemini to do your task."),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClearChat) { Text(T.s(lang, "Chat mitao", "Clear chat")) }
                Button(onClick = { confirmDelete = true }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(T.s(lang, "Saara data mitao", "Delete all data"))
                }
            }
        }

        // ---------- About ----------
        GlassCard {
            SectionTitle(T.s(lang, "ℹ️ About", "ℹ️ About"))
            Text("AI Worker v3.0 – Autonomous AI Agent", style = MaterialTheme.typography.bodyMedium)
            Text(T.s(lang,
                "Imaandari se: AI browser automation app ke andar WebView mein chalta hai, isliye sirf tab tak jab tak app ka process zinda hai. " +
                    "Task chalte samay ek notification dikhti hai (foreground service) taaki Android app band na kare. Agar aap app ko Recent apps se hata dein " +
                    "ya phone app band kar de, to task ruk jaayega aur dobara kholne par 'Ruka hua' dikhega – 'Resume' dabaiye. " +
                    "App band hone ke baad bhi lagatar automation ke liye server/cloud browser chahiye, jo is version mein nahi hai.",
                "Honest note: browser automation runs inside the app's WebView, so only while the app process is alive. A notification (foreground service) " +
                    "is shown while a task runs. If you swipe the app away or the phone kills it, the task stops and shows as 'Paused' next time – tap Resume. " +
                    "Fully continuous automation after the app is killed would need a server/cloud browser, which this version does not have."),
                style = MaterialTheme.typography.bodySmall)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(T.s(lang, "Sab mita dein?", "Delete everything?")) },
            text = { Text(T.s(lang, "Chat, history, reminders, agent tasks, screenshots, memory, API key aur profile sab hat jayega.",
                "Chat, history, reminders, agent tasks, screenshots, memory, API key and profile will be removed.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        TaskScheduler.cancelAll(ctx)
                        clearAgentMemory()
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

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}

@Composable
private fun PermRow(label: String, ok: Boolean, onRequest: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (ok) StatusPill("ON", Brand.Green) else TextButton(onClick = onRequest) { Text("Allow") }
    }
}
