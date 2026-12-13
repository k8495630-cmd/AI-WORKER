package com.aiworker.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App ka ek hi WebView (Browser tab aur AI agent dono yahi istemal karte hain).
 * Ye sirf tab tak kaam karta hai jab tak app ka process zinda hai.
 */
class BrowserController(private val app: Context) {

    private val wrapper = MutableContextWrapper(app)
    private var _webView: WebView? = null

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()
    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress.asStateFlow()
    private val _canBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canBack.asStateFlow()
    private val _canForward = MutableStateFlow(false)
    val canGoForward: StateFlow<Boolean> = _canForward.asStateFlow()

    @Volatile var lastDomChange: Long = 0L
        private set
    @Volatile var lastError: String = ""
        private set
    @Volatile var navCounter: Int = 0
        private set
    @Volatile private var pageDone: CompletableDeferred<Unit>? = null

    /** Main thread par hi bulayein. */
    val webView: WebView
        get() = _webView ?: create().also { _webView = it }

    val isCreated: Boolean get() = _webView != null

    fun attachActivity(ctx: Context) { wrapper.baseContext = ctx }
    fun detachActivity() { wrapper.baseContext = app }

    fun newPageWaiter(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { pageDone = it }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun create(): WebView = WebView(wrapper).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        // Sirf ek harmless method: page ka DOM badla (koi data ya control page ko nahi milta)
        addJavascriptInterface(Bridge(), "AiwBridge")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase() ?: return true
                // intent:, upi:, tel:, market: waghera apne aap nahi khulte (suraksha)
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                navCounter++
                lastError = ""
                _loading.value = true
                _url.value = url
                lastDomChange = System.currentTimeMillis()
                updateNav(view)
            }

            override fun onPageFinished(view: WebView, url: String) {
                _loading.value = false
                _url.value = url
                _title.value = view.title ?: ""
                lastDomChange = System.currentTimeMillis()
                updateNav(view)
                pageDone?.complete(Unit)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    lastError = "Page load nahi hua: ${error.description}"
                    _loading.value = false
                    pageDone?.complete(Unit)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                _url.value = url
                updateNav(view)
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { _progress.value = newProgress }
            override fun onReceivedTitle(view: WebView, title: String?) { _title.value = title ?: "" }
        }
        Log.i("AIWorker", "Browser WebView created")
    }

    private fun updateNav(v: WebView) {
        _canBack.value = v.canGoBack()
        _canForward.value = v.canGoForward()
    }

    /** User ke address bar se. */
    fun load(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://www.google.com/search?hl=hi&q=" + Uri.encode(t)
        }
        webView.loadUrl(url)
    }

    fun goBack() { if (webView.canGoBack()) webView.goBack() }
    fun goForward() { if (webView.canGoForward()) webView.goForward() }
    fun reload() = webView.reload()
    fun stopLoading() = webView.stopLoading()

    private inner class Bridge {
        @JavascriptInterface
        fun domChanged() { lastDomChange = System.currentTimeMillis() }
    }
}
