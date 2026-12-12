package com.aiworker.app.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.util.Speaker

@Composable
fun ChatScreen(vm: ChatViewModel, lang: String, speaker: Speaker) {
    val ctx = LocalContext.current
    val messages by vm.messages.collectAsState()
    val busy by vm.busy.collectAsState()
    val progress by vm.progress.collectAsState()
    val pending by vm.pending.collectAsState()
    val lastReply by vm.lastReply.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    LaunchedEffect(lastReply) {
        val r = lastReply
        if (r != null && AiWorkerApp.instance.settings.speakReplies) speaker.speak(r, lang)
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) input = text
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text("🤖", style = MaterialTheme.typography.displayMedium)
                    Text("AI WORKER", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        T.s(lang, "Namaste! Boliye kya kaam karna hai.\nJaise: \"Instagram kholo\", \"Kal subah 7 baje yaad dilana\"",
                            "Hello! Tell me what to do.\nLike: \"Open Instagram\", \"Remind me at 7 am tomorrow\""),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), state = listState) {
                items(messages, key = { it.id }) { m ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (m.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            Text(
                                m.text, Modifier.padding(12.dp),
                                color = if (m.fromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        if (progress.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(progress, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.stop() }) {
                    Icon(Icons.Default.Stop, null); Text(T.s(lang, "Roko", "Stop"))
                }
            }
        }

        if (pending.isNotEmpty()) {
            Card(Modifier.fillMaxWidth().padding(8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(T.s(lang, "Ye kaam karne ki anumati dein?", "Allow these actions?"), style = MaterialTheme.typography.titleSmall)
                    pending.forEach { Text("• " + it.describe(), Modifier.padding(top = 4.dp)) }
                    Row(Modifier.padding(top = 8.dp)) {
                        Button(onClick = { vm.approve() }) { Text(T.s(lang, "Haan, karo", "Yes, do it")) }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.reject() }) { Text(T.s(lang, "Nahi", "No")) }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "hi") "hi-IN" else "en-IN")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, T.s(lang, "Boliye…", "Speak…"))
                }
                runCatching { voiceLauncher.launch(i) }.onFailure {
                    android.widget.Toast.makeText(ctx, "Voice recognition is phone pe uplabdh nahi hai", android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Icon(Icons.Default.Mic, contentDescription = "Voice") }
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(T.s(lang, "Hindi ya English mein likhiye…", "Type in Hindi or English…")) },
                maxLines = 4
            )
            IconButton(enabled = !busy && input.isNotBlank(), onClick = { vm.send(input); input = "" }) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}
