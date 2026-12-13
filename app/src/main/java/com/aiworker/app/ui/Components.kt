package com.aiworker.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aiworker.app.agent.StepOutcome
import com.aiworker.app.agent.TaskStatus

@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val m = modifier.fillMaxWidth()
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) {
        Card(onClick = onClick, modifier = m, shape = shape, colors = colors, border = border) {
            Column(Modifier.padding(16.dp), content = content)
        }
    } else {
        Card(modifier = m, shape = shape, colors = colors, border = border) {
            Column(Modifier.padding(16.dp), content = content)
        }
    }
}

/** Gradient wala bada button. */
@Composable
fun GradientButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Brand.gradient else androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.surfaceVariant))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
fun AppLogo(size: Dp = 48.dp) {
    // v4: naya logo (neeli-baingani chamakti orb)
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.aiworker.app.R.drawable.ai_worker_logo),
        contentDescription = "AI Worker",
        modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4))
    )
}

/** Bada mic button, sunte waqt dhadakta (pulse) hai. */
@Composable
fun MicButton(listening: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "mic")
    val pulse by t.animateFloat(
        initialValue = 1f, targetValue = 1.25f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse"
    )
    Box(modifier.size(132.dp), contentAlignment = Alignment.Center) {
        if (listening) {
            Box(Modifier.size(110.dp).scale(pulse).alpha(0.35f).clip(CircleShape).background(Brand.gradient))
        }
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(Brand.gradient).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(if (listening) Icons.Filled.Stop else Icons.Filled.Mic, contentDescription = "Mic", tint = Color.White, modifier = Modifier.size(44.dp))
        }
    }
}

fun statusColor(s: TaskStatus?): Color = when (s) {
    TaskStatus.RUNNING -> Brand.Blue
    TaskStatus.WAITING_APPROVAL, TaskStatus.WAITING_USER -> Brand.Amber
    TaskStatus.PAUSED, TaskStatus.PAUSED_NETWORK, TaskStatus.QUEUED -> Brand.Purple
    TaskStatus.COMPLETED -> Brand.Green
    TaskStatus.FAILED -> Brand.Red
    TaskStatus.CANCELLED -> Color(0xFF8A93B2)
    null -> Color(0xFF8A93B2)
}

fun statusLabel(s: TaskStatus?, lang: String): String = when (s) {
    TaskStatus.QUEUED -> T.s(lang, "Line mein", "Queued")
    TaskStatus.RUNNING -> T.s(lang, "Chal raha hai", "Running")
    TaskStatus.WAITING_APPROVAL -> T.s(lang, "Manzoori chahiye", "Needs approval")
    TaskStatus.WAITING_USER -> T.s(lang, "Aapki zaroorat", "Needs you")
    TaskStatus.PAUSED -> T.s(lang, "Ruka hua", "Paused")
    TaskStatus.PAUSED_NETWORK -> T.s(lang, "Internet ka intezaar", "Waiting for internet")
    TaskStatus.COMPLETED -> T.s(lang, "Poora", "Completed")
    TaskStatus.FAILED -> T.s(lang, "Fail", "Failed")
    TaskStatus.CANCELLED -> T.s(lang, "Roka gaya", "Stopped")
    null -> "-"
}

fun outcomeIcon(o: String): String = when (o) {
    StepOutcome.OK.name -> "✅"
    StepOutcome.FAILED.name -> "❌"
    StepOutcome.BLOCKED.name -> "⛔"
    StepOutcome.DENIED.name -> "🚫"
    StepOutcome.USER.name -> "🙋"
    else -> "ℹ️"
}

@Composable
fun StepRow(icon: String, text: String, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(icon, modifier = Modifier.width(26.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun StopButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, if (enabled) Brand.Red else MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Brand.Red)
    ) {
        Icon(Icons.Filled.Stop, null)
        Spacer(Modifier.width(6.dp))
        Text(text)
    }
}
