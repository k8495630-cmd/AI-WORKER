package com.aiworker.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.LiveState
import com.aiworker.app.agent.TaskStatus

/** Live progress: goal, status, step x/N, AI abhi kya kar raha hai, pichhle steps, Stop. */
@Composable
fun LiveProgressCard(live: LiveState, lang: String, onStop: () -> Unit, onOpenBrowser: () -> Unit, onOpenTask: (Long) -> Unit) {
    val st = live.status ?: return
    GlassCard(Modifier.animateContentSize(), onClick = { live.taskId?.let(onOpenTask) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(T.s(lang, "Live kaam", "Live task"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill(statusLabel(st, lang), statusColor(st))
        }
        Spacer(Modifier.height(6.dp))
        Text(live.goal, style = MaterialTheme.typography.bodyLarge, maxLines = 3)
        Spacer(Modifier.height(10.dp))
        val frac = if (live.maxSteps > 0) live.step.toFloat() / live.maxSteps else 0f
        LinearProgressIndicator(progress = { frac.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = statusColor(st), trackColor = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (st == TaskStatus.RUNNING) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text("Step ${live.step}/${live.maxSteps} • " + live.activity, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 2)
        }
        if (live.log.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            live.log.takeLast(5).forEach { StepRow(outcomeIcon(it.outcome.name), "${it.index}. ${it.text}") }
        }
        live.result?.takeIf { st == TaskStatus.COMPLETED }?.let {
            Spacer(Modifier.height(8.dp))
            Text(T.s(lang, "Report:", "Report:"), style = MaterialTheme.typography.titleSmall)
            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 12)
        }
        live.error?.takeIf { st == TaskStatus.FAILED || st == TaskStatus.CANCELLED || st == TaskStatus.PAUSED }?.let {
            Spacer(Modifier.height(8.dp))
            Text("⚠️ $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (st.isActive) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StopButton(T.s(lang, "Roko", "Stop"), true, Modifier.weight(1f), onStop)
                OutlinedButton(onClick = onOpenBrowser, modifier = Modifier.weight(1f).height(50.dp)) {
                    Icon(Icons.Filled.Language, null); Spacer(Modifier.width(6.dp)); Text(T.s(lang, "Browser dekho", "View browser"))
                }
            }
        }
    }
}

/** Approval / user input card. Engine ko seedha jawab deta hai. */
@Composable
fun PendingActionCard(live: LiveState, lang: String, onOpenBrowser: () -> Unit) {
    val engine = AiWorkerApp.instance.engine
    AnimatedVisibility(visible = live.status == TaskStatus.WAITING_APPROVAL, enter = fadeIn(), exit = fadeOut()) {
        GlassCard {
            Text("✋ " + T.s(lang, "Aapki manzoori chahiye", "Your approval is needed"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(live.approvalReason.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            live.approvalAction?.let {
                Spacer(Modifier.height(4.dp))
                Text(T.s(lang, "Action: ", "Action: ") + it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(T.s(lang, "Pehle Browser tab mein page check kar lein.", "Check the page in the Browser tab first."),
                style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GradientButton(T.s(lang, "Haan, karo", "Approve"), Modifier.weight(1f), Icons.Filled.Check) { engine.approve(true) }
                OutlinedButton(onClick = { engine.approve(false) }, modifier = Modifier.weight(1f).height(50.dp)) {
                    Icon(Icons.Filled.Close, null); Spacer(Modifier.width(6.dp)); Text(T.s(lang, "Nahi", "Deny"))
                }
            }
            TextButton(onClick = onOpenBrowser) { Text(T.s(lang, "Browser mein dekho", "View in browser")) }
        }
    }
    AnimatedVisibility(visible = live.status == TaskStatus.WAITING_USER, enter = fadeIn(), exit = fadeOut()) {
        var answer by remember(live.question) { mutableStateOf("") }
        GlassCard {
            Text(if (live.handOff) "🔐 " + T.s(lang, "Ye aapko khud karna hai", "Please do this yourself")
                 else "🙋 " + T.s(lang, "AI aapse pooch raha hai", "The AI has a question"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(live.question.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            if (live.handOff) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenBrowser, modifier = Modifier.weight(1f).height(50.dp)) {
                        Text(T.s(lang, "Browser kholo", "Open browser"))
                    }
                    GradientButton(T.s(lang, "Ho gaya, aage badho", "Done, continue"), Modifier.weight(1f)) {
                        engine.answer("ho gaya (user ne khud bhar diya)")
                    }
                }
            } else {
                OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text(T.s(lang, "Jawab likhiye (password/OTP yahan na likhein)", "Type your answer (no passwords/OTP)")) })
                Spacer(Modifier.height(8.dp))
                GradientButton(T.s(lang, "Jawab bhejo", "Send answer"), Modifier.fillMaxWidth(), enabled = answer.isNotBlank()) {
                    engine.answer(answer); answer = ""
                }
            }
        }
    }
}
