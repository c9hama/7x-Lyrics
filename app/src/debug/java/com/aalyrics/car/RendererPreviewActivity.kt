package com.aalyrics.car

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Debug
import android.os.Process
import android.os.SystemClock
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
 *   ... --ei bench 60                   measures 60 seconds of drawing into files/bench.txt (see tools/bench.sh)
 *   ... --ei drift 1                    composes the moving background at full (1), half (2) or quarter (4) resolution
 *   ... --ei grain 0                    turns off the fine grain that hides colour steps in the background
 *   ... --ei depth 16                   draws in 16-bit colour, as the car screen did up to 0.0.9
 */
class RendererPreviewActivity : ComponentActivity() {
    private lateinit var renderer: LyricsRenderer
    private lateinit var view: SurfaceView
    private var w = 800
    private var h = 400
    private val scope = MainScope()
    private val createdAt = SystemClock.elapsedRealtime()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // --es moving on|off|unset: the moving-background setting, to check the still background.
        intent.getStringExtra("moving")?.let {
            getSharedPreferences("lyrics_view", MODE_PRIVATE).edit().apply {
                if (it == "unset") remove("moving_background") else putBoolean("moving_background", it == "on")
            }.apply()
        }
        // --es cover on|off|unset: the cover as the right third (a look being tried).
        intent.getStringExtra("cover")?.let {
            getSharedPreferences("lyrics_view", MODE_PRIVATE).edit().apply {
                if (it == "unset") remove("cover_side") else putBoolean("cover_side", it == "on")
            }.apply()
        }
        // --es floating on|off|unset: the Floating card setting.
        intent.getStringExtra("floating")?.let {
            getSharedPreferences("lyrics_view", MODE_PRIVATE).edit().apply {
                if (it == "unset") remove("floating_card") else putBoolean("floating_card", it == "on")
            }.apply()
        }
        // --es theme auto|light|dark sets the car screen's look, as the phone app's chooser does
        // (which needs an unlocked phone). With --ez only true nothing else is shown.
        intent.getStringExtra("theme")?.let {
            getSharedPreferences("lyrics_view", MODE_PRIVATE).edit().putString("theme", it).apply()
            if (intent.getBooleanExtra("only", false)) { finish(); return }
        }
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
        // Same colour depth as the car screen (32-bit); "depth 16" gives a SurfaceView's old default.
        view.holder.setFormat(if (intent.getIntExtra("depth", 32) == 16) android.graphics.PixelFormat.RGB_565 else android.graphics.PixelFormat.RGBX_8888)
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
        intent.getIntExtra("drift", 0).takeIf { it > 0 }?.let { renderer.driftDownscale = it }
        if (intent.hasExtra("grain")) renderer.grain = intent.getIntExtra("grain", 1) != 0
        val benchSeconds = intent.getIntExtra("bench", 0)
        if (benchSeconds > 0) startBench(benchSeconds) else scope.launch { AppSettings.karaoke.collect(renderer::setKaraoke) }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Day/night: --ez night false reports a daytime car; the look itself follows the app's setting.
        if (intent.hasExtra("night")) renderer.setCarNight(intent.getBooleanExtra("night", true))
        if (intent.hasExtra("tapx")) renderer.onClick(intent.getIntExtra("tapx", 0).toFloat(), intent.getIntExtra("tapy", 0).toFloat())
        if (intent.getBooleanExtra("shot", false)) view.postDelayed(::save, 900)
    }

    /** Times every frame for [seconds] with the karaoke highlight on (the heaviest setting), then writes a summary. */
    private fun startBench(seconds: Int) {
        renderer.setKaraoke(true)
        FramePerf.reset()
        FramePerf.enabled = true
        val cpuBefore = Process.getElapsedCpuTime()
        val startedAt = SystemClock.elapsedRealtime()
        view.postDelayed({
            FramePerf.enabled = false
            val wall = SystemClock.elapsedRealtime() - startedAt
            val n = FramePerf.frames
            val out = StringBuilder()
            out.append("size=${w}x$h frames=$n fps=${"%.1f".format(n * 1000f / wall)} full_frames=${if (n > 0) FramePerf.fullFrames * 100 / n else 0}%\n")
            out.append("first_frame_ms=${FramePerf.firstFrameAtMs - createdAt} cpu_pct=${"%.1f".format((Process.getElapsedCpuTime() - cpuBefore) * 100f / wall)} pss_mb=${Debug.getPss() / 1024}\n")
            out.append("asked_for_next_frame=${FramePerf.animFrames} (background ${FramePerf.backdropAnim}, controls ${FramePerf.footerAnim}) data_updates=${FramePerf.updates}\n")
            out.append("background_resolution=1/${renderer.driftDownscale}\n")
            val composed = FramePerf.compositions.get()
            out.append("composition_started_by: timer=${FramePerf.kickTimer} missing=${FramePerf.kickMissing} fade=${FramePerf.kickFade}\n")
            out.append("background_compositions=$composed avg_ms=${"%.2f".format(if (composed > 0) FramePerf.compositionNanos.get() / 1e6 / composed else 0.0)}\n")
            for (slot in FramePerf.NAMES.indices) {
                val v = FramePerf.samples[slot].copyOf(n).also { it.sort() }
                val avg = if (n > 0) v.average() / 1e6 else 0.0
                val p95 = if (n > 0) v[(n * 95 / 100).coerceAtMost(n - 1)] / 1e6 else 0.0
                out.append("${FramePerf.NAMES[slot]}: avg=${"%.2f".format(avg)} p95=${"%.2f".format(p95)}\n")
            }
            File(filesDir, "bench.txt").writeText(out.toString())
            Log.i(TAG, "bench done")
        }, seconds * 1000L)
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
        if (::renderer.isInitialized) renderer.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "RendererPreview"
    }
}
