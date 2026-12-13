package com.aiworker.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.VoiceCommands
import com.aiworker.app.util.Languages
import com.aiworker.app.util.VoiceInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

private enum class VoicePhase { LISTENING, THINKING, SPEAKING, IDLE }

/** Live voice mode: sunna -> jawab -> bolna -> phir sunna. Tap = beech mein rokna, "ruko" = rukna. */
@Composable
fun LiveVoiceDialog(vm: ChatViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val speaker = core.speaker
    val sttLang by core.settings.sttLangFlow.collectAsState()
    val voice = remember { VoiceInput(ctx) }
    var state by remember { mutableStateOf(VoicePhase.IDLE) }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var session by remember { mutableIntStateOf(1) } // badalne par loop dobara shuru
    var listenDone by remember { mutableStateOf<CompletableDeferred<String>?>(null) }

    DisposableEffect(Unit) {
        onDispose { voice.stop(); speaker.stop(); if (vm.busy.value) vm.stop() }
    }

    LaunchedEffect(session) {
        if (session <= 0) return@LaunchedEffect
        if (!voice.available) {
            reply = "इस फ़ोन पर बोलकर बात करना उपलब्ध नहीं है (Google ऐप / Speech Services चाहिए)।"
            state = VoicePhase.IDLE
            return@LaunchedEffect
        }
        var emptyCount = 0
        while (true) {
            state = VoicePhase.LISTENING
            heard = ""
            val d = CompletableDeferred<String>()
            listenDone = d
            voice.start(sttLang,
                onPartial = { heard = it },
                onResult = { if (!d.isCompleted) d.complete(it) },
                onError = { if (!d.isCompleted) d.complete("") })
            val text = d.await().trim()
            voice.stop()
            listenDone = null
            if (text.isBlank()) {
                emptyCount++
                if (emptyCount >= 3) { state = VoicePhase.IDLE; reply = "कुछ सुनाई नहीं दिया। बोलने के लिए गोले को दबाइए।"; break }
                delay(300)
                continue
            }
            emptyCount = 0
            heard = text
            if (VoiceCommands.isStop(text)) { state = VoicePhase.IDLE; reply = "रुक गया। फिर बोलने के लिए गोले को दबाइए।"; break }
            state = VoicePhase.THINKING
            val r = vm.ask(text)
            reply = r
            if (r.isBlank()) { state = VoicePhase.IDLE; break }
            state = VoicePhase.SPEAKING
            speaker.speakAndWait(r, Languages.detectForSpeech(r, sttLang))
            if (!core.settings.liveAutoListen) { state = VoicePhase.IDLE; break }
            delay(250)
        }
    }

    fun onTap() {
        when (state) {
            VoicePhase.SPEAKING -> speaker.stop() // bolna beech mein band, loop phir sunne lagta hai
            VoicePhase.THINKING -> { vm.stop(); state = VoicePhase.IDLE; session = -session } // loop band
            VoicePhase.LISTENING -> { voice.stop(); listenDone?.complete("") }
            VoicePhase.IDLE -> session = if (session > 0) session + 1 else -session + 1
        }
    }

    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(1f, if (state == VoicePhase.IDLE) 1f else 1.12f,
        infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Live बातचीत", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "बंद करें") }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(170.dp).scale(scale).clip(CircleShape)
                        .background(
                            when (state) {
                                VoicePhase.LISTENING -> MaterialTheme.colorScheme.primary
                                VoicePhase.SPEAKING -> MaterialTheme.colorScheme.tertiary
                                VoicePhase.THINKING -> MaterialTheme.colorScheme.secondary
                                VoicePhase.IDLE -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .clickable { onTap() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        when (state) {
                            VoicePhase.LISTENING -> Icons.Filled.Mic
                            VoicePhase.SPEAKING -> Icons.Filled.GraphicEq
                            VoicePhase.THINKING -> Icons.Filled.HourglassTop
                            VoicePhase.IDLE -> Icons.Filled.MicNone
                        }, null, Modifier.size(72.dp),
                        tint = if (state == VoicePhase.IDLE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimary
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    when (state) {
                        VoicePhase.LISTENING -> "सुन रहा हूँ… बोलिए (\"रुको\" बोलें तो रुक जाऊँगा)"
                        VoicePhase.THINKING -> "AI सोच रहा है… (दबाएँ = रोकें)"
                        VoicePhase.SPEAKING -> "बोल रहा हूँ… (दबाएँ = बीच में रोकें)"
                        VoicePhase.IDLE -> "बोलने के लिए गोले को दबाइए"
                    },
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center
                )
                if (heard.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text("आप: $heard", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (reply.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(reply.take(600), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.weight(1f))
                Text("भाषा: " + (Languages.byCode(sttLang)?.native ?: sttLang) + " • Settings में बदलें",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
