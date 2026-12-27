package com.aalyrics.car.legacy

import com.aalyrics.car.ScreenControls
import com.aalyrics.car.LyricsView
import com.aalyrics.car.CarLook
import android.content.res.Configuration
import android.graphics.Rect
import android.media.session.PlaybackState
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.aalyrics.R
import androidx.car.app.SurfaceContainer
import com.aalyrics.AppSettings
import com.aalyrics.CrashLog
import com.aalyrics.LyricsEngine
import com.aalyrics.car.CarKeepAliveService
import com.aalyrics.car.DemoMode
import com.aalyrics.car.LyricsRenderer
import com.aalyrics.source.NowPlayingTracker
import com.aalyrics.source.wantsToPlay
import com.google.android.apps.auto.sdk.CarActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlin.math.abs

/**
 * The legacy-SDK car screen: a plain SurfaceView handed to the same [LyricsRenderer] the
 * Car App Library version uses, so both look identical.
 */
class LegacyLyricsActivity : CarActivity() {
    private lateinit var renderer: LyricsRenderer
    private lateinit var lyricsView: SurfaceView
    private lateinit var videoLayer: LinearLayout
    private lateinit var videoContent: FrameLayout
    private var webView: WebView? = null
    private var fullscreenView: View? = null
    private var videoBarView: TextView? = null
    private var resumeMusicOnClose = false
    private var videoQuery = ""
    private var videoHost: String? = null // Invidious host in use; null = YouTube
    private var videoRequest = 0
    private val scope = MainScope() + CrashLog.handler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        CarKeepAliveService.start(this)
        NowPlayingTracker.ensureStarted(this)
        LyricsEngine.start(this)
        AppSettings.load(this)
        hideCarChrome()

        renderer = LyricsRenderer(this)
        renderer.onControl = ::handleControl
        renderer.onSeek = { NowPlayingTracker.state.value.controller?.transportControls?.seekTo(it) }
        // No host to ask for a fresh surface here; the SurfaceView recreates its own.
        renderer.onSurfaceLost = {}
        reportDayNight(resources.configuration)

        val view = SurfaceView(this)
        lyricsView = view
        // A SurfaceView normally sits behind the window, and the SDK paints its (hidden) app-bar
        // background over the top strip of that window. Draw above the window instead.
        view.setZOrderOnTop(true)
        // A SurfaceView defaults to 16-bit colour (32 shades of red and blue, 64 of green), which
        // turns a dark, smooth background into visible steps and tinted patches. Ask for 32-bit.
        view.holder.setFormat(android.graphics.PixelFormat.RGBX_8888)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    // Debug: where Android Auto put us (full screen or beside another app).
                    val loc = IntArray(2).also { lyricsView.getLocationOnScreen(it) }
                    val screen = resources.displayMetrics
                    android.util.Log.i("CarSurface", "lyrics ${width}x$height at ${loc[0]},${loc[1]} on ${screen.widthPixels}x${screen.heightPixels} dpi=${screen.densityDpi}")
                }
                val dpi = resources.displayMetrics.densityDpi
                renderer.onSurfaceAvailable(SurfaceContainer(holder.surface, width, height, dpi))
                renderer.onVisibleAreaChanged(Rect(0, 0, width, height))
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                renderer.onSurfaceDestroyed(SurfaceContainer(holder.surface, 0, 0, 0))
            }
        })
        // Taps go to buttons and lyric lines; a drag that starts on the lyrics scrolls them.
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downY = 0f
        var lastY = 0f
        var dragging = false
        var canDrag = false
        var velocity: VelocityTracker? = null
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.y
                    lastY = event.y
                    dragging = false
                    canDrag = renderer.isOverLyrics(event.x, event.y)
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain().apply { addMovement(event) }
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(event)
                    if (canDrag && !dragging && abs(event.y - downY) > slop) dragging = true
                    if (dragging) renderer.onScroll(0f, lastY - event.y)
                    lastY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    velocity?.addMovement(event)
                    if (dragging) {
                        velocity?.computeCurrentVelocity(1000)
                        renderer.onFling(0f, velocity?.yVelocity ?: 0f)
                    } else {
                        renderer.onClick(event.x, event.y)
                        v.performClick()
                    }
                    velocity?.recycle()
                    velocity = null
                }
                MotionEvent.ACTION_CANCEL -> {
                    velocity?.recycle()
                    velocity = null
                }
            }
            true
        }
        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        videoContent = FrameLayout(this)
        videoLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            addView(videoBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * resources.displayMetrics.density).toInt()))
            addView(videoContent, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        root.addView(videoLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        view.post(::floatIfAndroidAutoAllows)

        scope.launch {
            // Debug builds can show made-up songs instead (README screenshots); see DemoMode.
            val frames = DemoMode.wrap(this@LegacyLyricsActivity, combine(NowPlayingTracker.state, LyricsEngine.display, ::Pair))
            frames.collect { (source, display) ->
                try {
                    renderer.update(source, display)
                } catch (e: Exception) {
                    CrashLog.record("legacy renderer.update", e)
                }
            }
        }
        scope.launch { AppSettings.karaoke.collect(renderer::setKaraoke) }
    }

    /**
     * Android Auto's newer look draws the map across the whole screen and floats each app over it,
     * in a display of its own named after the app. There it shows the map through any see-through
     * part of the app's window, so the lyrics become a floating card with pill-like corners.
     * Everywhere else the window stays opaque, as before (see-through parts would come out black).
     */
    private fun floatIfAndroidAutoAllows() {
        val display = runCatching { lyricsView.display?.name }.getOrNull().orEmpty()
        val ownDisplay = display.startsWith(packageName)
        android.util.Log.i("CarSurface", "display \"$display\", floating card: $ownDisplay")
        if (!ownDisplay) return
        runCatching {
            // Our own surface, every view between it and the window, and the window itself.
            lyricsView.holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            var v: View? = lyricsView
            while (v != null) {
                v.background = null
                v = v.parent as? View
            }
            val window = c()
            window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            window.decorView.setBackgroundColor(Color.TRANSPARENT)
            renderer.canFloat = true
        }.onFailure { CrashLog.record("floating card", it) }
    }

    /**
     * Android Auto's own day/night state for the car screen, the one maps follow: by default the
     * car's light sensor or headlights, or whatever the driver fixed in Android Auto's settings.
     */
    private fun reportDayNight(config: Configuration) {
        val night = CarLook.isNight(config)
        android.util.Log.i("CarDayNight", "car reports ${if (night) "night" else "day"} (uiMode=0x${Integer.toHexString(config.uiMode)})")
        renderer.setCarNight(night)
        styleVideoBar(config)
    }

    /** The "Back to lyrics" bar follows the same look as the lyrics. */
    private fun styleVideoBar(config: Configuration = resources.configuration) {
        val bar = videoBarView ?: return
        val light = CarLook.isLight(this, config)
        bar.setTextColor(if (light) INK else Color.WHITE)
        bar.setBackgroundColor(if (light) Color.rgb(0xF4, 0xF6, 0xFA) else INK)
    }

    /**
     * The car's back button: leave a full-screen video, go back from a video to the results,
     * close the video, or close the timing/lyrics options. Otherwise it leaves the app as usual.
     */
    override fun onBackPressed() {
        val web = webView
        val did = when {
            fullscreenView != null -> { hideFullscreen(); "left full-screen video" }
            videoLayer.visibility == View.VISIBLE -> {
                val history = web?.copyBackForwardList()
                val previous = history?.takeIf { it.currentIndex > 0 }?.getItemAtIndex(history.currentIndex - 1)?.url
                // Before the results there is only our own loading page: nothing to go back to.
                if (web != null && previous != null && previous.startsWith("http")) { web.goBack(); "video: back a page" }
                else { closeVideo(); "closed the video" }
            }
            renderer.closeOverlay() -> "closed the options row"
            else -> { super.onBackPressed(); "left to Android Auto" }
        }
        android.util.Log.i("CarBack", "lyrics: $did")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reportDayNight(newConfig)
    }

    /** Full screen: hide the SDK's title bar and menu button (as Fermata does). */
    private fun hideCarChrome() {
        setIgnoreConfigChanges(-1)
        runCatching {
            val ui = carUiController
            ui.statusBarController.hideAppHeader()
            ui.statusBarController.setAppBarAlpha(0f)
            ui.menuController.hideMenuButton()
        }.onFailure { CrashLog.record("hide car chrome", it) }
    }

    override fun onStart() {
        super.onStart()
        hideCarChrome()
        reportDayNight(resources.configuration)
        LyricsView.setOnCar(true)
    }

    private fun handleControl(control: LyricsRenderer.Control) {
        // Everything but the video is the same wherever the lyrics screen is shown.
        if (!ScreenControls.handle(control)) openVideo()
    }

    // ---- Experimental: watch the song's video on the car screen ----------------------------

    /** Pauses the music and opens a YouTube search for the current song in a browser on the car screen. */
    private fun openVideo() {
        val track = LyricsEngine.display.value.track ?: return
        val state = NowPlayingTracker.state.value
        resumeMusicOnClose = state.playback.wantsToPlay || state.loading
        if (resumeMusicOnClose) {
            NowPlayingTracker.notePauseRequested()
            state.controller?.transportControls?.pause()
        }
        videoQuery = "${track.title} ${track.artist}".trim()
        val web = webView ?: createWebView().also { webView = it }
        web.onResume()
        web.loadDataWithBaseURL(null, LOADING_PAGE, "text/html", "utf-8", null)
        val request = ++videoRequest
        scope.launch {
            // Ad-free Invidious first; YouTube (with the ad skipper) if no server works.
            // Debug builds: `adb shell run-as com.aalyrics.view touch files/force_youtube` tests the fallback.
            val forceYouTube = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                java.io.File(filesDir, "force_youtube").exists()
            val host = if (forceYouTube) null else AdFreeVideo.findHost()
            if (request != videoRequest || videoLayer.visibility != View.VISIBLE) return@launch
            videoHost = host
            web.loadUrl(host?.let { AdFreeVideo.invidiousSearch(it, videoQuery) } ?: AdFreeVideo.youTubeSearch(videoQuery))
        }
        styleVideoBar() // the look may have been changed on the phone since the bar was made
        // The lyrics surface draws above the window; hide it so the browser shows.
        lyricsView.visibility = View.GONE
        videoLayer.visibility = View.VISIBLE
    }

    private fun closeVideo() {
        videoRequest++
        hideFullscreen()
        webView?.apply {
            loadUrl("about:blank") // stops the video and its sound
            onPause()
        }
        videoLayer.visibility = View.GONE
        lyricsView.visibility = View.VISIBLE
        // Pick the music back up if the video interrupted it.
        if (resumeMusicOnClose) NowPlayingTracker.state.value.controller?.transportControls?.play()
        resumeMusicOnClose = false
    }

    private fun createWebView(): WebView {
        val web = WebView(this)
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
        }
        web.webViewClient = object : WebViewClient() {
            // Keep YouTube pages inside the car browser instead of handing them to the phone's apps.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme
                return scheme != "http" && scheme != "https"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (AdFreeVideo.AD_HOSTS.none { host == it || host.endsWith(".$it") }) return null
                return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
            }

            // YouTube is a single-page app: inject on full loads and on in-page navigation.
            override fun onPageFinished(view: WebView, url: String?) = injectAdSkip(view, url)
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = injectAdSkip(view, url)

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fallBackToYouTube(view, request)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && response.statusCode >= 400) fallBackToYouTube(view, request)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                hideFullscreen()
                fullscreenView = view
                videoContent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            override fun onHideCustomView() = hideFullscreen()
        }
        videoContent.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return web
    }

    /** Slim bar above the browser: "✕ Back to lyrics" (48dp tap height). */
    private fun videoBar(): View {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = "✕   " + getString(R.string.video_close)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
            minHeight = (48 * d).toInt()
            setOnClickListener { closeVideo() }
            videoBarView = this
            styleVideoBar()
        }
    }

    private fun injectAdSkip(view: WebView, url: String?) {
        val host = url?.let { android.net.Uri.parse(it).host } ?: return
        if (host == "youtube.com" || host.endsWith(".youtube.com")) view.evaluateJavascript(AdFreeVideo.AD_SKIP_JS, null)
    }

    /** The Invidious server failed to load the page: forget it and use YouTube instead. */
    private fun fallBackToYouTube(view: WebView, request: WebResourceRequest) {
        val host = videoHost ?: return
        if (request.url.host != host) return
        AdFreeVideo.markBroken(host)
        videoHost = null
        view.loadUrl(AdFreeVideo.youTubeSearch(videoQuery))
    }

    private fun hideFullscreen() {
        fullscreenView?.let { videoContent.removeView(it) }
        fullscreenView = null
    }

    override fun onStop() {
        LyricsView.setOnCar(false)
        super.onStop()
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        scope.cancel()
        renderer.release()
        CarKeepAliveService.stop(this)
        super.onDestroy()
    }

    private companion object {
        val INK = Color.rgb(20, 33, 61) // 7X ink
        const val LOADING_PAGE = "<html><body style='margin:0;background:#000;color:#fff;font-family:sans-serif;" +
            "display:flex;align-items:center;justify-content:center;height:100vh'>Finding an ad-free source…</body></html>"
    }
}
