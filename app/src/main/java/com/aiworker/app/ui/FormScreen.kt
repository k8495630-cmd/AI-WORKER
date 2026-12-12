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
fun FormScreen(lang: String) {
    val core = AiWorkerApp.instance
    var tab by remember { mutableIntStateOf(0) }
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
        Text(T.s(lang, "Ye jankari phone mein encrypted rehti hai. Password/OTP yahan kabhi na daalein.",
            "Saved encrypted on this phone. Never put passwords or OTPs here."), style = MaterialTheme.typography.bodySmall)
        ProfileFields.ALL.forEach { f ->
            OutlinedTextField(values[f.key] ?: "", { values[f.key] = it; saved = false },
                Modifier.fillMaxWidth(), label = { Text(f.label) }, singleLine = f.key != "address")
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
                webView?.evaluateJavascript(buildFillScript(profile)) { result ->
                    val r = runCatching {
                        val clean = JSONArray("[$result]").getString(0)
                        JSONObject(clean)
                    }.getOrNull()
                    if (r == null) { report = "Form padh nahi paaye."; return@evaluateJavascript }
                    val filled = r.optJSONArray("filled") ?: JSONArray()
                    val missing = r.optJSONArray("missing") ?: JSONArray()
                    preview = (0 until filled.length()).map { "✔ " + filled.getString(it) }
                    val miss = (0 until missing.length()).map { missing.getString(it) }
                    report = T.s(lang, "${filled.length()} field bhare gaye.", "${filled.length()} fields filled.") +
                        if (miss.isNotEmpty()) T.s(lang, "\nKhaali/zaroori fields (khud bharein): ", "\nStill empty/required: ") +
                            miss.joinToString(", ") else ""
                    scope.launch {
                        core.db.history().insert(TaskHistoryEntity(title = "Form auto-fill",
                            detail = "${filled.length()} bhare, ${miss.size} baaki", status = "SUCCESS"))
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

/** JS jo page ke inputs pehchaan kar profile se bharta hai. Submit kabhi nahi karta. */
private fun buildFillScript(profile: Map<String, String>): String {
    val rules = JSONArray()
    ProfileFields.ALL.forEach { f ->
        val v = profile[f.key] ?: return@forEach
        rules.put(JSONObject().put("key", f.key).put("label", f.label).put("value", v)
            .put("kw", JSONArray(f.keywords)))
    }
    return """
        (function(){
          var rules = $rules;
          var filled = [], missing = [], used = {};
          function labelOf(el){
            var t = '';
            if (el.id) { var l = document.querySelector('label[for="'+el.id+'"]'); if (l) t += ' ' + l.innerText; }
            var p = el.closest('label'); if (p) t += ' ' + p.innerText;
            t += ' ' + (el.name||'') + ' ' + (el.id||'') + ' ' + (el.placeholder||'') + ' ' + (el.getAttribute('aria-label')||'');
            var prev = el.parentElement ? el.parentElement.innerText : '';
            if (prev && prev.length < 80) t += ' ' + prev;
            return t.toLowerCase();
          }
          function setVal(el, v){
            var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
            var d = Object.getOwnPropertyDescriptor(proto, 'value');
            if (d && d.set) d.set.call(el, v); else el.value = v;
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
          }
          var els = document.querySelectorAll('input, textarea, select');
          els.forEach(function(el){
            var type = (el.type||'').toLowerCase();
            if (['hidden','password','submit','button','checkbox','radio','file','image','reset'].indexOf(type) >= 0) return;
            var lab = labelOf(el);
            if (/otp|captcha|password|pin code of card|cvv/.test(lab) && !/pincode|pin code$/.test(lab)) return;
            if (el.value && el.value.trim() !== '') return;
            for (var i=0;i<rules.length;i++){
              var r = rules[i];
              if (used[r.key] && r.key !== 'address') continue;
              var hit = r.kw.some(function(k){ return lab.indexOf(k.toLowerCase()) >= 0; });
              if (r.key === 'fullName' && /father|mother|pita|mata|पिता|माता|user ?name|username/.test(lab)) hit = false;
              if (!hit) continue;
              if (el.tagName === 'SELECT') {
                var opt = Array.prototype.find.call(el.options, function(o){
                  return o.text.toLowerCase().indexOf(r.value.toLowerCase()) >= 0; });
                if (!opt) continue;
                el.value = opt.value; el.dispatchEvent(new Event('change', {bubbles:true}));
              } else { setVal(el, r.value); }
              used[r.key] = true; filled.push(r.label); return;
            }
          });
          els.forEach(function(el){
            if (el.required && (!el.value || el.value.trim()==='')) {
              var n = (el.getAttribute('aria-label') || el.placeholder || el.name || el.id || 'field');
              missing.push(n);
            }
          });
          return JSON.stringify({filled: filled, missing: missing.slice(0, 15)});
        })();
    """.trimIndent()
}
