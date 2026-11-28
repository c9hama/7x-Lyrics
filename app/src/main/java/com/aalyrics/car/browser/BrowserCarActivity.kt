package com.aalyrics.car.browser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.aalyrics.CrashLog
import com.aalyrics.car.legacy.AdFreeVideo
import com.google.android.apps.auto.sdk.CarActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 7x Browser on the car screen: a full-screen web browser with ad blocking, a home page of
 * shortcuts and recent sites, and three ways to type: an on-screen keyboard, voice search
 * through the car's microphone, and a reply box on the phone.
 */
class BrowserCarActivity : CarActivity() {
    private val scope = MainScope() + CrashLog.handler
    private val density by lazy { resources.displayMetrics.density }
    private val prefs by lazy { getSharedPreferences("browser", Context.MODE_PRIVATE) }

    private lateinit var web: WebView
    private lateinit var address: TextView
    private lateinit var content: FrameLayout
    private lateinit var keyboardPanel: LinearLayout
    private lateinit var keyboardField: TextView
    private lateinit var status: TextView
    private var fullscreenView: View? = null
    private var recognizer: SpeechRecognizer? = null

    /** What the keyboard, voice and phone input type into. */
    private enum class Target { ADDRESS, PAGE }
    private var target = Target.ADDRESS
    private var typed = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        hideCarChrome()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(INK)
        }
        root.addView(toolbar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        web = createWebView()
        content.addView(web, match())
        keyboardPanel = keyboardPanel()
        content.addView(keyboardPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = rounded(Color.argb(225, 11, 20, 40), 14f)
            visibility = View.GONE
        }
        content.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)

        scope.launch { BrowserInput.typed.collect { deliverText(it, submit = true) } }
        showHome()
    }

    // ---- Toolbar --------------------------------------------------------------------------

    private fun toolbar(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(4), dp(6), dp(4))
        setBackgroundColor(INK)
        addView(toolButton("‹", "Back") { if (web.canGoBack()) web.goBack() else showHome() })
        addView(toolButton("›", "Forward") { if (web.canGoForward()) web.goForward() })
        addView(toolButton("↻", "Reload") { web.reload() })
        addView(toolButton("⌂", "Home") { showHome() })
        address = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(Color.rgb(34, 48, 90), 20f)
            setOnClickListener { openKeyboard(Target.ADDRESS) }
        }
        addView(address, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
        addView(toolButton("🎤", "Voice search") { startVoice() })
        addView(toolButton("📱", "Type on phone") { askOnPhone() })
    }

    private fun toolButton(label: String, description: String, onClick: () -> Unit): View = TextView(this).apply {
        text = label
        contentDescription = description
        textSize = if (label.length > 1) 20f else 26f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(50), dp(48))
    }

    // ---- Browser ----------------------------------------------------------------------------

    private fun createWebView(): WebView {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = true
            displayZoomControls = false
        }
        w.addJavascriptInterface(PageBridge(), "x7")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.scheme == "x7") {
                    handleHomeLink(url)
                    return true
                }
                return url.scheme != "http" && url.scheme != "https" // keep pages in the car browser
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (AdFreeVideo.AD_HOSTS.none { host == it || host.endsWith(".$it") }) return null
                return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
            }

            override fun onPageFinished(view: WebView, url: String?) {
                onPage(view, url)
                if (url != null && url.startsWith("http") && Uri.parse(url).host != HOME_HOST) remember(url, view.title)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onPage(view, url)
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                hideFullscreen()
                fullscreenView = view
                content.addView(view, match())
            }
            override fun onHideCustomView() = hideFullscreen()
        }
        return w
    }

    private fun onPage(view: WebView, url: String?) {
        val host = url?.let { Uri.parse(it).host }
        address.text = if (url == null || !url.startsWith("http") || host == HOME_HOST) "Search or type a website" else displayUrl(url)
        // Text boxes on pages open the car keyboard (the phone keyboard can't show here).
        view.evaluateJavascript(FOCUS_JS, null)
        if (host != null && (host == "youtube.com" || host.endsWith(".youtube.com"))) view.evaluateJavascript(AdFreeVideo.AD_SKIP_JS, null)
    }

    private fun hideFullscreen() {
        fullscreenView?.let { content.removeView(it) }
        fullscreenView = null
    }

    /** Opens what the user typed: a web address as-is, anything else as a Google search. */
    private fun go(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val looksLikeUrl = !text.contains(' ') && (text.contains("://") || Regex("^[\\w-]+(\\.[\\w-]+)+(/.*)?$").matches(text))
        val url = when {
            text.contains("://") -> text
            looksLikeUrl -> "https://$text"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8")
        }
        web.loadUrl(url)
    }

    private fun openYouTube() {
        status("Finding an ad-free source…")
        scope.launch {
            val host = AdFreeVideo.findHost()
            hideStatus()
            web.loadUrl(host?.let { "https://$it/" } ?: "https://m.youtube.com/")
        }
    }

    private fun handleHomeLink(url: Uri) {
        when (url.host) {
            "youtube" -> openYouTube()
            "search" -> openKeyboard(Target.ADDRESS)
            "voice" -> startVoice()
            "phone" -> askOnPhone()
        }
    }

    // ---- Home page and recent sites -----------------------------------------------------------

    private fun remember(url: String, title: String?) {
        val host = Uri.parse(url).host ?: return
        val list = recent().filter { Uri.parse(it.first).host != host }.toMutableList()
        list.add(0, url to (title?.takeIf { it.isNotBlank() } ?: host))
        val json = JSONArray()
        list.take(8).forEach { (u, t) -> json.put(JSONObject().put("u", u).put("t", t)) }
        prefs.edit().putString("recent", json.toString()).apply()
    }

    private fun recent(): List<Pair<String, String>> = runCatching {
        val a = JSONArray(prefs.getString("recent", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("u") to o.getString("t") } }
    }.getOrDefault(emptyList())

    private fun showHome() {
        hideFullscreen()
        closeKeyboard()
        fun esc(s: String) = TextUtils.htmlEncode(s)
        val recents = recent().joinToString("") { (u, t) ->
            "<a class='r' href='${esc(u)}'><b>${esc(t)}</b><span>${esc(Uri.parse(u).host ?: u)}</span></a>"
        }
        val html = """
<html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>
body{margin:0;background:#0B1428;color:#F4F6FA;font-family:sans-serif;padding:18px 22px}
h1{font-size:22px;margin:0 0 14px;color:#F5A524}
.g{display:flex;gap:12px;flex-wrap:wrap}
.t{flex:1;min-width:120px;background:#22305A;border-radius:16px;padding:16px;color:#fff;text-decoration:none;font-size:18px;font-weight:bold}
.t small{display:block;font-weight:normal;color:#9AA6BF;font-size:13px;margin-top:4px}
h2{font-size:15px;color:#9AA6BF;margin:20px 0 8px;font-weight:normal}
.r{display:block;background:#152040;border-radius:12px;padding:10px 14px;margin-bottom:8px;color:#fff;text-decoration:none}
.r b{display:block;font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.r span{color:#9AA6BF;font-size:12px}
</style></head><body>
<h1>7x Browser</h1>
<div class='g'>
<a class='t' href='x7://search'>⌨ Search<small>Car keyboard</small></a>
<a class='t' href='x7://voice'>🎤 Voice<small>Say a website or search</small></a>
<a class='t' href='x7://phone'>📱 Phone<small>Type on your phone</small></a>
</div>
<h2>Sites</h2>
<div class='g'>
<a class='t' href='x7://youtube'>▶ YouTube<small>Ad-free when possible</small></a>
<a class='t' href='https://www.google.com'>G Google<small>google.com</small></a>
<a class='t' href='https://en.m.wikipedia.org'>W Wikipedia<small>wikipedia.org</small></a>
</div>
${if (recents.isNotEmpty()) "<h2>Recent</h2>$recents" else ""}
</body></html>"""
        web.loadDataWithBaseURL("https://$HOME_HOST/", html, "text/html", "utf-8", null)
        address.text = "Search or type a website"
    }

    // ---- Typing: car keyboard ---------------------------------------------------------------

    private fun keyboardPanel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setBackgroundColor(Color.rgb(11, 20, 40))
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), 0)
        }
        keyboardField = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(14), 0, dp(14), 0)
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.rgb(34, 48, 90), 18f)
        }
        bar.addView(keyboardField, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(toolButton("✕", "Close keyboard") { closeKeyboard() })
        addView(bar)
        addView(CarKeyboard(context).apply {
            onKey = { k -> typeKey(k) }
            onBackspace = { backspace() }
            onDone = { submitTyped() }
        })
    }

    private fun openKeyboard(t: Target) {
        target = t
        typed = StringBuilder()
        refreshField()
        keyboardPanel.visibility = View.VISIBLE
    }

    private fun closeKeyboard() {
        keyboardPanel.visibility = View.GONE
    }

    private fun refreshField() {
        keyboardField.text = if (typed.isEmpty()) (if (target == Target.ADDRESS) "Search or type a website" else "Type on the page") else typed
        keyboardField.alpha = if (typed.isEmpty()) 0.6f else 1f
    }

    private fun typeKey(k: String) {
        typed.append(k)
        refreshField()
        if (target == Target.PAGE) web.evaluateJavascript("document.execCommand('insertText', false, ${JSONObject.quote(k)})", null)
    }

    private fun backspace() {
        if (typed.isNotEmpty()) typed.setLength(typed.length - 1)
        refreshField()
        if (target == Target.PAGE) web.evaluateJavascript("document.execCommand('delete')", null)
    }

    private fun submitTyped() {
        val text = typed.toString()
        closeKeyboard()
        if (target == Target.ADDRESS) go(text) else web.evaluateJavascript(SUBMIT_JS, null)
    }

    /** Voice and phone input: into the page's text box if one is being typed in, otherwise the address bar. */
    private fun deliverText(text: String, submit: Boolean) {
        if (target == Target.PAGE && keyboardPanel.visibility == View.VISIBLE) {
            web.evaluateJavascript("document.execCommand('insertText', false, ${JSONObject.quote(text)})", null)
            closeKeyboard()
            if (submit) web.evaluateJavascript(SUBMIT_JS, null)
        } else {
            closeKeyboard()
            go(text)
        }
    }

    /** Called from pages when a text box gets focus. */
    private inner class PageBridge {
        @JavascriptInterface
        fun fieldFocused() {
            // CarActivity has no runOnUiThread; JavaScript calls arrive on a background thread.
            web.post { if (keyboardPanel.visibility != View.VISIBLE || target != Target.PAGE) openKeyboard(Target.PAGE) }
        }
    }

    // ---- Typing: voice ------------------------------------------------------------------------

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            BrowserInput.askForMicrophone(this)
            status("Allow the microphone on your phone, then try again", autoHideMs = 4000)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status("Voice search isn't available on this phone", autoHideMs = 3000)
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(applicationContext).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = status("Listening…")
            override fun onResults(results: Bundle?) {
                hideStatus()
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!heard.isNullOrBlank()) deliverText(heard, submit = true)
            }
            override fun onError(error: Int) = status("Didn't catch that", autoHideMs = 2000)
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = status("…")
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        })
    }

    // ---- Typing: phone --------------------------------------------------------------------------

    private fun askOnPhone() {
        BrowserInput.askOnPhone(this)
        status("Type on your phone's notification", autoHideMs = 3500)
    }

    // ---- Helpers -------------------------------------------------------------------------------

    private val hideStatusRunnable = Runnable { hideStatus() }

    private fun status(text: String, autoHideMs: Long = 0) {
        status.text = text
        status.visibility = View.VISIBLE
        status.removeCallbacks(hideStatusRunnable)
        if (autoHideMs > 0) status.postDelayed(hideStatusRunnable, autoHideMs)
    }

    private fun hideStatus() {
        status.visibility = View.GONE
    }

    private fun displayUrl(url: String) = url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    private fun dp(v: Int) = (v * density).toInt()
    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    /** Full screen: hide the SDK's title bar and menu button, as 7x Lyrics does. */
    private fun hideCarChrome() {
        setIgnoreConfigChanges(-1)
        runCatching {
            val ui = carUiController
            ui.statusBarController.hideAppHeader()
            ui.statusBarController.setAppBarAlpha(0f)
            ui.menuController.hideMenuButton()
        }.onFailure { CrashLog.record("browser car chrome", it) }
    }

    override fun onStart() {
        super.onStart()
        hideCarChrome()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        web.destroy()
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        val INK = Color.rgb(20, 33, 61) // 7X ink
        const val HOME_HOST = "home.7xbrowser"

        /** Tells the app when a text box on the page gets focus. */
        const val FOCUS_JS = """
(function () {
  if (window.__x7Focus) return; window.__x7Focus = true;
  document.addEventListener('focusin', function (e) {
    var el = e.target;
    var typing = el && (el.isContentEditable || el.tagName === 'TEXTAREA' ||
      (el.tagName === 'INPUT' && /^(text|search|email|url|tel|password|number|)$/i.test(el.type || '')));
    if (typing && window.x7) window.x7.fieldFocused();
  }, true);
})();
"""

        /** "Go" in a page text box: submit its form, or press Enter for script-driven boxes. */
        const val SUBMIT_JS = """
(function () {
  var el = document.activeElement; if (!el) return;
  ['keydown','keypress','keyup'].forEach(function (t) {
    el.dispatchEvent(new KeyboardEvent(t, {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true}));
  });
  if (el.form) { if (el.form.requestSubmit) el.form.requestSubmit(); else el.form.submit(); }
})();
"""
    }
}
