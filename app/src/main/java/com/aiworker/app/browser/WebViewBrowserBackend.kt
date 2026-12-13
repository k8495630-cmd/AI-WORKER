package com.aiworker.app.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/** [BrowserBackend] jo app ke andar wale WebView ko JavaScript bridge (agent.js) se chalata hai. */
class WebViewBrowserBackend(private val ctx: Context, private val controller: BrowserController) : BrowserBackend {

    override val name = "Android WebView"

    private val script: String by lazy {
        ctx.assets.open("agent.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    override fun currentUrl(): String = controller.url.value

    private suspend fun evalRaw(js: String, timeoutMs: Long = 10_000): String? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                controller.webView.evaluateJavascript(js) { r -> if (cont.isActive) cont.resume(r) }
            }
        }
    }

    /** evaluateJavascript JSON-encoded string lautata hai; usko asli string mein badlo. */
    private fun decode(r: String?): String? {
        if (r == null || r == "null" || r == "undefined") return null
        return runCatching { JSONArray("[$r]").getString(0) }.getOrNull()
    }

    private suspend fun call(fn: String): String? {
        val js = "(function(){try{" + script + "\n;return window.__aiw." + fn + ";}catch(e){return JSON.stringify({ok:false,msg:'JS error: '+e.message});}})()"
        return decode(evalRaw(js))
    }

    private fun resultOf(json: String?, fallback: String): BrowserResult {
        if (json == null) return BrowserResult(false, fallback, retryable = true)
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return BrowserResult(false, fallback, retryable = true)
        return BrowserResult(o.optBoolean("ok"), o.optString("msg"), o.optString("data"))
    }

    /** Page load + DOM shant hone tak ruko (max). */
    private suspend fun waitForStable(navBefore: Int, maxMs: Long = 15_000) {
        val start = System.currentTimeMillis()
        delay(350)
        // Navigation shuru hua ho to load poora hone do
        if (controller.navCounter != navBefore || controller.loading.value) {
            val w = controller.newPageWaiter()
            if (controller.loading.value) withTimeoutOrNull(maxMs) { w.await() }
        }
        // DOM 600ms tak na badle (max 4s)
        val domStart = System.currentTimeMillis()
        while (System.currentTimeMillis() - controller.lastDomChange < 600 &&
            System.currentTimeMillis() - domStart < 4000 &&
            System.currentTimeMillis() - start < maxMs
        ) delay(150)
    }

    override suspend fun openUrl(url: String): BrowserResult = withContext(Dispatchers.Main) {
        val low = url.lowercase()
        if (!low.startsWith("http://") && !low.startsWith("https://"))
            return@withContext BrowserResult(false, "Sirf http/https link khulte hain")
        val w = controller.newPageWaiter()
        val nav = controller.navCounter
        controller.webView.loadUrl(url)
        val done = withTimeoutOrNull(25_000) { w.await() }
        waitForStable(nav + 1, 6_000)
        val err = controller.lastError
        when {
            err.isNotBlank() -> BrowserResult(false, err, retryable = true)
            done == null -> BrowserResult(true, "Page abhi bhi load ho raha hai (dheema net): ${controller.title.value}")
            else -> BrowserResult(true, "Page khula: ${controller.title.value.take(80)}")
        }
    }

    override suspend fun snapshot(): PageSnapshot = withContext(Dispatchers.Main) {
        if (!controller.isCreated || controller.url.value.isBlank()) return@withContext PageSnapshot.EMPTY
        if (controller.loading.value) withTimeoutOrNull(8_000) { controller.newPageWaiter().await() }
        val snap = SnapshotParser.parse(call("snapshot()"))
        if (snap.url.isBlank()) snap.copy(url = controller.url.value, title = controller.title.value) else snap
    }

    private suspend fun act(fn: String, fallback: String): BrowserResult = withContext(Dispatchers.Main) {
        val nav = controller.navCounter
        val r = resultOf(call(fn), fallback)
        if (r.ok) waitForStable(nav)
        r
    }

    override suspend fun click(id: Int) = act("click($id)", "Click nahi ho paaya")

    override suspend fun type(id: Int, text: String, submit: Boolean) =
        act("type($id," + JSONObject.quote(text) + "," + submit + ")", "Likh nahi paaya")

    override suspend fun select(id: Int, value: String) =
        act("select($id," + JSONObject.quote(value) + ")", "Chun nahi paaya")

    override suspend fun scroll(direction: String) = act("scroll(" + JSONObject.quote(direction) + ")", "Scroll nahi hua")

    override suspend fun back(): BrowserResult = withContext(Dispatchers.Main) {
        val wv = controller.webView
        if (!wv.canGoBack()) return@withContext BrowserResult(false, "Peeche jaane ke liye koi page nahi")
        val nav = controller.navCounter
        wv.goBack()
        waitForStable(nav)
        BrowserResult(true, "Peeche gaya: ${controller.title.value.take(80)}")
    }

    override suspend fun extract(): BrowserResult = withContext(Dispatchers.Main) {
        resultOf(call("extract()"), "Data nahi nikal paaya")
    }

    override suspend fun screenshot(fileTag: String): BrowserResult {
        val bmp = withContext(Dispatchers.Main) {
            val wv = controller.webView
            val w = wv.width
            val h = wv.height
            if (w <= 0 || h <= 0) return@withContext null
            runCatching {
                val scale = if (w > 1080) 1080f / w else 1f
                val b = Bitmap.createBitmap((w * scale).toInt(), (h * scale).toInt(), Bitmap.Config.ARGB_8888)
                val c = Canvas(b)
                c.drawColor(Color.WHITE)
                c.scale(scale, scale)
                wv.draw(c)
                b
            }.getOrNull()
        } ?: return BrowserResult(false, "Screenshot nahi ban paaya (browser screen abhi taiyaar nahi). Browser tab ek baar kholiye.")
        return withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(ctx.filesDir, "screenshots").apply { mkdirs() }
                val f = File(dir, "$fileTag-${System.currentTimeMillis()}.jpg")
                FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                bmp.recycle()
                BrowserResult(true, "Screenshot save hua", f.absolutePath)
            }.getOrElse { BrowserResult(false, "Screenshot save nahi hua: ${it.message}") }
        }
    }
}
