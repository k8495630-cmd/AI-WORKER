package com.aiworker.app.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus

/** App ka ek hi WebView, hamesha composition mein rehta hai (agent background tab mein bhi chal sake). */
@Composable
fun BrowserHost(modifier: Modifier = Modifier) {
    val controller = AiWorkerApp.instance.browser
    AndroidView(
        modifier = modifier,
        factory = {
            val wv = controller.webView
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            wv
        }
    )
}

/** Browser tab ka upar wala hissa: address bar, back/forward/reload, loading, AI automation status. */
@Composable
fun BrowserToolbar(lang: String) {
    val core = AiWorkerApp.instance
    val c = core.browser
    val url by c.url.collectAsState()
    val loading by c.loading.collectAsState()
    val progress by c.progress.collectAsState()
    val canBack by c.canGoBack.collectAsState()
    val canFwd by c.canGoForward.collectAsState()
    val live by core.engine.live.collectAsState()
    var text by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(url) { if (!editing) text = url }

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { c.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            IconButton(onClick = { c.goForward() }, enabled = canFwd) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward") }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; editing = true },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text(T.s(lang, "Website ya search…", "URL or search…")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { c.load(text); editing = false; focus.clearFocus() }),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            if (loading) IconButton(onClick = { c.stopLoading() }) { Icon(Icons.Filled.Close, "Stop loading") }
            else IconButton(onClick = { if (url.isBlank()) c.load("https://www.google.com") else c.reload() }) { Icon(Icons.Filled.Refresh, "Reload") }
            IconButton(onClick = { c.load("https://www.google.com") }) { Icon(Icons.Filled.Home, "Home") }
        }
        if (loading) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(3.dp))
        else Spacer(Modifier.height(3.dp))

        val st = live.status
        if (st != null && st.isActive) {
            Row(
                Modifier.fillMaxWidth().background(Brand.gradientSoft).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (st == TaskStatus.RUNNING) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                Column(Modifier.weight(1f)) {
                    Text("🤖 " + T.s(lang, "AI chala raha hai", "AI is driving") + " • Step ${live.step}/${live.maxSteps}",
                        style = MaterialTheme.typography.labelMedium)
                    Text(live.activity, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                TextButton(onClick = { core.engine.stop() }) { Text(T.s(lang, "Roko", "Stop"), color = Brand.Red) }
            }
            if (st == TaskStatus.WAITING_USER || st == TaskStatus.WAITING_APPROVAL) {
                Box(Modifier.padding(8.dp)) { PendingActionCard(live, lang, onOpenBrowser = {}) }
            }
        } else if (url.isBlank()) {
            Text(
                T.s(lang, "Yahan AI websites chalata hai. Aap khud bhi browse kar sakte hain. OTP/CAPTCHA/password hamesha aap khud bharein.",
                    "The AI drives websites here. You can browse too. Always enter OTP/CAPTCHA/passwords yourself."),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
