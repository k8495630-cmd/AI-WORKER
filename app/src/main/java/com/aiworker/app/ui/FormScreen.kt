package com.aiworker.app.ui

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.data.ProfileFields
import com.aiworker.app.data.TaskHistoryEntity
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Form assistant: website andar hi khulti hai, AI Worker aapki saved profile se
 * khaali fields bharta hai. Submit, OTP aur CAPTCHA hamesha aap khud karte hain.
 */
@Composable
fun FormScreen(lang: String, initialTab: Int = 0) {
    val core = AiWorkerApp.instance
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text(T.s(lang, "Form bharo", "Fill form")) })
            Tab(tab == 1, { tab = 1 }, text = { Text(T.s(lang, "Meri jankari", "My details")) })
        }
        if (tab == 0) FormBrowser(lang) else ProfileEditor(lang, core)
    }
}

@Composable
private fun ProfileEditor(lang: String, core: AiWorkerApp) {
    val initial = remember { core.secure.getProfile() }
    val values = remember { mutableStateMapOf<String, String>().apply { putAll(initial) } }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(T.s(lang, "Ye jankari phone mein encrypted rehti hai. Password/OTP yahan kabhi na daalein. Jo khaana nahi chahiye use khaali chhod do.",
            "Saved encrypted on this phone. Never put passwords or OTPs here. Leave any box empty if you don't need it."), style = MaterialTheme.typography.bodySmall)
        ProfileFields.ALL.forEach { f ->
            OutlinedTextField(values[f.key] ?: "", { values[f.key] = it; saved = false },
                Modifier.fillMaxWidth(), label = { Text(f.label) }, singleLine = !f.multiline)
        }
        Button(onClick = { core.secure.saveProfile(values.toMap()); saved = true }) {
            Text(if (saved) T.s(lang, "Save ho gaya ✔", "Saved ✔") else T.s(lang, "Save karo", "Save"))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun FormBrowser(lang: String) {
    val core = AiWorkerApp.instance
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("https://sso.rajasthan.gov.in/register") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var report by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<List<String>>(emptyList()) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp)) {
            OutlinedTextField(url, { url = it }, Modifier.weight(1f), singleLine = true, label = { Text("URL") })
            Button(onClick = {
                val u = if (url.startsWith("http")) url else "https://$url"
                webView?.loadUrl(u)
            }, Modifier.padding(start = 6.dp)) { Text(T.s(lang, "Kholo", "Go")) }
        }
        Row(Modifier.padding(horizontal = 8.dp)) {
            Button(onClick = {
                val profile = core.secure.getProfile().filterValues { it.isNotBlank() }
                if (profile.isEmpty()) {
                    report = T.s(lang, "Pehle 'Meri jankari' mein details save karein.", "Save your details first.")
                    return@Button
                }
                val script = runCatching { buildFillScript(ctx, profile) }.getOrNull()
                if (script == null) { report = T.s(lang, "Form padh nahi paaye.", "Couldn't read the form."); return@Button }
                webView?.evaluateJavascript(script) { result ->
                    val r = runCatching {
                        val clean = JSONArray("[$result]").getString(0)
                        JSONObject(clean)
                    }.getOrNull()
                    if (r == null) {
                        report = T.s(lang, "Form padh nahi paaye. Page poora khulne do, phir dobara dabao.",
                            "Couldn't read the form. Let the page load fully, then try again.")
                        preview = emptyList()
                        return@evaluateJavascript
                    }
                    val filled = r.optJSONArray("filled") ?: JSONArray()
                    val empty = r.optJSONArray("empty") ?: JSONArray()
                    val filledCount = r.optInt("filledCount", filled.length())
                    val emptyCount = r.optInt("emptyCount", empty.length())
                    preview = (0 until filled.length()).map { "✔ " + filled.getString(it) }.distinct()
                    val miss = (0 until empty.length()).map { empty.getString(it) }
                    report = T.s(lang, "$filledCount khaane bhare, $emptyCount khaali.", "$filledCount boxes filled, $emptyCount empty.") +
                        (if (miss.isNotEmpty()) T.s(lang, "\nNaarangi (orange) khaane khud bharein: ",
                            "\nFill the orange boxes yourself: ") + miss.take(8).joinToString(", ") + (if (miss.size > 8) " …" else "") else "") +
                        T.s(lang, "\nZila/tehsil baad mein khulta ho to 'Auto-fill' dobara dabao.",
                            "\nIf district/tehsil loads later, tap Auto-fill again.")
                    scope.launch {
                        core.db.history().insert(TaskHistoryEntity(title = "Form auto-fill",
                            detail = "$filledCount bhare, $emptyCount khaali", status = "SUCCESS"))
                    }
                }
            }) { Text(T.s(lang, "Auto-fill karo", "Auto-fill")) }
        }
        report?.let {
            Card(Modifier.fillMaxWidth().padding(8.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                    preview.take(12).forEach { p -> Text(p, style = MaterialTheme.typography.bodySmall) }
                    Text(T.s(lang, "Sab check karke 'Submit' aap khud dabayein. OTP/CAPTCHA bhi aap hi bharein.",
                        "Review everything and press Submit yourself. OTP/CAPTCHA are yours to enter."),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadUrl(url)
                    webView = this
                }
            }
        )
    }
}

/**
 * assets/autofill.js + profile rules. Script naam/id/placeholder/label/aria-label (English + Hindi)
 * se khaane pehchaanta hai. Submit kabhi nahi karta; OTP/CAPTCHA/password ko chhoota bhi nahi.
 */
private fun buildFillScript(ctx: android.content.Context, profile: Map<String, String>): String {
    val rules = JSONArray()
    ProfileFields.ALL.forEach { f ->
        val v = profile[f.key]?.takeIf { it.isNotBlank() } ?: return@forEach
        rules.put(JSONObject().put("key", f.key).put("label", f.label).put("value", v)
            .put("kw", JSONArray(f.keywords)).put("avoid", f.avoid))
    }
    val js = ctx.assets.open("autofill.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    return js + "\n;window.__aiwFill(" + rules.toString() + ");"
}
