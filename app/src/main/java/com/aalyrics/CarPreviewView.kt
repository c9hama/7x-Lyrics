package com.aalyrics

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import androidx.car.app.SurfaceContainer
import com.aalyrics.car.CarLook
import com.aalyrics.car.LyricsRenderer
import com.aalyrics.car.ScreenControls
import com.aalyrics.source.NowPlayingTracker

/**
 * The car's lyrics screen, live, on the phone. It is drawn by the same code as in the car, so
 * what you see here (the song, the look, the lyrics size) is what the car shows.
 *
 * Two uses: on Home it is drawn at the phone's own scale and its buttons work (taps only;
 * dragging scrolls the page it sits in); in Settings [asCarOf] draws a whole car screen of that
 * width scaled down to fit, as a thumbnail to watch while changing how the car screen looks.
 *
 * The host calls [start] and [stop] so nothing is drawn while hidden, and [release] at the end.
 */
class CarPreviewView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs), TextureView.SurfaceTextureListener {

    /** The Video button: the car opens its own browser; the phone has better places for that. */
    var onVideo: (() -> Unit)? = null

    /** 0 draws at the phone's scale. Otherwise the width in dp of the car screen to imitate, e.g. 800. */
    var asCarOf = 0

    /** Whether taps reach the buttons and lyric lines drawn in it. */
    var interactive = true

    private val texture = TextureView(context)
    private var renderer: LyricsRenderer? = null
    private var surface: Surface? = null
    private var shown: SurfaceContainer? = null
    private var started = false
    private var karaoke = false
    private var latest: Pair<NowPlayingTracker.Source, LyricsEngine.Display>? = null

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            renderer?.onClick(e.x, e.y)
            return true
        }
    })

    init {
        setBackgroundResource(R.drawable.bg_preview)
        clipToOutline = true // rounded corners, taken from the background's shape
        contentDescription = context.getString(R.string.preview_description)
        texture.surfaceTextureListener = this
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** A car-screen thumbnail keeps the car's 2:1 shape whatever the phone's width. */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (asCarOf > 0) {
            val w = MeasureSpec.getSize(widthSpec)
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(w / 2, MeasureSpec.EXACTLY))
        } else super.onMeasure(widthSpec, heightSpec)
    }

    fun start() {
        started = true
        attach()
    }

    fun stop() {
        started = false
        detach()
    }

    fun release() {
        detach()
        renderer?.release()
        renderer = null
        surface?.release()
        surface = null
    }

    fun update(source: NowPlayingTracker.Source, display: LyricsEngine.Display) {
        latest = source to display
        renderer?.update(source, display)
        // The picture can't be read by a screen reader, so say what it shows.
        val track = display.track
        contentDescription = if (track == null) context.getString(R.string.preview_description)
        else context.getString(R.string.preview_song, track.title, track.artist, display.currentLine.orEmpty())
    }

    fun setKaraoke(on: Boolean) {
        karaoke = on
        renderer?.setKaraoke(on)
    }

    /** The scale to draw at: the phone's own, or the one that fits a car screen [asCarOf] dp wide. */
    private fun dpi() = if (asCarOf > 0) (160f * width / asCarOf).toInt().coerceAtLeast(40) else resources.displayMetrics.densityDpi

    private fun attach() {
        val s = surface ?: return
        if (!started || width <= 0 || height <= 0 || shown != null) return
        val dpi = dpi()
        val r = renderer ?: LyricsRenderer(context.createConfigurationContext(Configuration(resources.configuration).apply { densityDpi = dpi })).also {
            it.onControl = { control -> if (!ScreenControls.handle(control)) onVideo?.invoke() }
            it.onSeek = { ms -> NowPlayingTracker.state.value.controller?.transportControls?.seekTo(ms) }
            it.onSurfaceLost = {}
            it.setKaraoke(karaoke)
            renderer = it
        }
        // No car to ask here: under "Auto" the preview follows the phone's own day and night.
        r.setCarNight(CarLook.isNight(resources.configuration))
        val container = SurfaceContainer(s, width, height, dpi)
        shown = container
        r.onSurfaceAvailable(container)
        r.onVisibleAreaChanged(Rect(0, 0, width, height))
        latest?.let { (source, display) -> r.update(source, display) }
    }

    private fun detach() {
        val container = shown ?: return
        shown = null
        renderer?.onSurfaceDestroyed(container)
    }

    @Suppress("ClickableViewAccessibility") // taps act on what is drawn; the description covers screen readers
    override fun onTouchEvent(event: MotionEvent) =
        if (interactive) taps.onTouchEvent(event) || super.onTouchEvent(event) else super.onTouchEvent(event)

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture)
        attach()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        detach()
        attach()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        detach()
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
