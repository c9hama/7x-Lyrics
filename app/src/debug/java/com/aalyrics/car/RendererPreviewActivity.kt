package com.aalyrics.car

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.car.app.SurfaceContainer
import com.aalyrics.AppSettings
import com.aalyrics.LyricsEngine
import com.aalyrics.source.NowPlayingTracker
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug builds only. Draws the car screen into a surface of any size and density, with the demo
 * songs (see [DemoMode]), so layouts can be checked on a phone or emulator without a car:
 *
 *   adb shell am start -n com.aalyrics.view/com.aalyrics.car.RendererPreviewActivity --ei w 800 --ei h 400 --ei dpi 160
 *   ... --ei tapx 500 --ei tapy 350     taps the car screen at that point
 *   ... --ez shot true                  saves the picture to files/preview.png (adb exec-out run-as ... cat)
 */
class RendererPreviewActivity : ComponentActivity() {
    private lateinit var renderer: LyricsRenderer
    private lateinit var view: SurfaceView
    private var w = 800
    private var h = 400
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Usable while the phone is locked: it only shows the demo songs.
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        w = intent.getIntExtra("w", 800)
        h = intent.getIntExtra("h", 400)
        val dpi = intent.getIntExtra("dpi", 160)
        // The renderer sizes things by density, so give it the car's, not this screen's.
        val car = createConfigurationContext(Configuration(resources.configuration).apply { densityDpi = dpi })
        NowPlayingTracker.ensureStarted(this)
        LyricsEngine.start(this)
        AppSettings.load(this)
        renderer = LyricsRenderer(car)
        // With the demo flag off this shows the real song, so the lyrics controls act for real.
        renderer.onControl = { control ->
            Log.i(TAG, "control $control")
            when (control) {
                LyricsRenderer.Control.OTHER_LYRICS -> LyricsEngine.otherLyrics()
                LyricsRenderer.Control.EARLIER -> LyricsEngine.nudge(LyricsEngine.SYNC_STEP_MS)
                LyricsRenderer.Control.LATER -> LyricsEngine.nudge(-LyricsEngine.SYNC_STEP_MS)
                LyricsRenderer.Control.RESET -> LyricsEngine.resetOffset()
                else -> Unit
            }
        }
        renderer.onSeek = { Log.i(TAG, "seek $it") }
        renderer.onSurfaceLost = {}

        view = SurfaceView(this)
        view.holder.setFixedSize(w, h)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                renderer.onSurfaceAvailable(SurfaceContainer(holder.surface, w, h, dpi))
                renderer.onVisibleAreaChanged(Rect(0, 0, w, h))
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                renderer.onSurfaceDestroyed(SurfaceContainer(holder.surface, 0, 0, 0))
            }
        })
        setContentView(view)

        scope.launch {
            DemoMode.wrap(this@RendererPreviewActivity, combine(NowPlayingTracker.state, LyricsEngine.display, ::Pair))
                .collect { (source, display) -> renderer.update(source, display) }
        }
        scope.launch { AppSettings.karaoke.collect(renderer::setKaraoke) }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.hasExtra("tapx")) renderer.onClick(intent.getIntExtra("tapx", 0).toFloat(), intent.getIntExtra("tapy", 0).toFloat())
        if (intent.getBooleanExtra("shot", false)) view.postDelayed(::save, 900)
    }

    private fun save() {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        PixelCopy.request(view, bitmap, { result ->
            if (result == PixelCopy.SUCCESS) File(filesDir, "preview.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Log.i(TAG, "shot ${if (result == PixelCopy.SUCCESS) "saved" else "failed $result"}")
        }, Handler(Looper.getMainLooper()))
    }

    override fun onDestroy() {
        scope.cancel()
        renderer.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "RendererPreview"
    }
}
