package com.aalyrics.car

import android.content.Intent
import android.media.session.PlaybackState
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.aalyrics.AppSettings
import com.aalyrics.CrashLog
import com.aalyrics.LyricsEngine
import com.aalyrics.R
import com.aalyrics.source.NowPlayingTracker
import com.aalyrics.source.wantsToPlay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Registers as a navigation app, the only Android Auto app type allowed to
 * draw freely on the car screen, and draws the lyrics view instead of a map.
 */
class LyricsCarAppService : CarAppService() {
    // Personal sideload build: accept any Android Auto host.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = LyricsSession()
}

private class LyricsSession : Session() {
    private var renderer: LyricsRenderer? = null

    /** The host's day/night state (the car's, unless the driver fixed it in Android Auto). */
    override fun onCarConfigurationChanged(newConfiguration: android.content.res.Configuration) {
        renderer?.setCarNight(carContext.isDarkMode)
    }

    override fun onCreateScreen(intent: Intent): Screen {
        CrashLog.install(carContext)
        CarKeepAliveService.start(carContext)
        NowPlayingTracker.ensureStarted(carContext)
        LyricsEngine.start(carContext)
        AppSettings.load(carContext)

        val renderer = LyricsRenderer(carContext).also { this.renderer = it }
        renderer.setCarNight(carContext.isDarkMode)
        // Nav apps must handle "stop navigation"; there's nothing to stop here.
        carContext.getCarService(NavigationManager::class.java).setNavigationManagerCallback(
            object : NavigationManagerCallback {}
        )
        renderer.onControl = { control ->
            val controls = NowPlayingTracker.state.value.controller?.transportControls
            val playing = NowPlayingTracker.state.value.let { it.playback.wantsToPlay || it.loading }
            when (control) {
                LyricsRenderer.Control.PREVIOUS -> { NowPlayingTracker.noteSkipRequested(); controls?.skipToPrevious() }
                LyricsRenderer.Control.PLAY_PAUSE -> if (playing) { NowPlayingTracker.notePauseRequested(); controls?.pause() } else controls?.play()
                LyricsRenderer.Control.NEXT -> { NowPlayingTracker.noteSkipRequested(); controls?.skipToNext() }
                LyricsRenderer.Control.LIKE -> NowPlayingTracker.press(NowPlayingTracker.Toggle.LIKE)
                LyricsRenderer.Control.DISLIKE -> NowPlayingTracker.press(NowPlayingTracker.Toggle.DISLIKE)
                LyricsRenderer.Control.SHUFFLE -> NowPlayingTracker.press(NowPlayingTracker.Toggle.SHUFFLE)
                LyricsRenderer.Control.REPEAT -> NowPlayingTracker.press(NowPlayingTracker.Toggle.REPEAT)
                LyricsRenderer.Control.EARLIER -> LyricsEngine.nudge(LyricsEngine.SYNC_STEP_MS)
                LyricsRenderer.Control.LATER -> LyricsEngine.nudge(-LyricsEngine.SYNC_STEP_MS)
                LyricsRenderer.Control.RESET -> LyricsEngine.resetOffset()
                LyricsRenderer.Control.DISMISS -> LyricsEngine.dismissTimingWarning()
                LyricsRenderer.Control.OTHER_LYRICS -> LyricsEngine.otherLyrics()
                LyricsRenderer.Control.VIDEO ->
                    CarToast.makeText(carContext, R.string.video_needs_full_app, CarToast.LENGTH_LONG).show()
                // Handled inside the renderer (show/hide the sync controls).
                LyricsRenderer.Control.ADJUST, LyricsRenderer.Control.DONE, LyricsRenderer.Control.OPTIONS, LyricsRenderer.Control.LOOK -> Unit
            }
        }
        renderer.onSeek = { positionMs -> NowPlayingTracker.state.value.controller?.transportControls?.seekTo(positionMs) }
        renderer.onSurfaceLost = {
            val appManager = carContext.getCarService(AppManager::class.java)
            appManager.setSurfaceCallback(null)
            appManager.setSurfaceCallback(renderer)
        }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // Register on every start, not just once: when Android Auto revives the app on
                // connect, the first registration can fail because the host isn't ready yet.
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
                renderer.setCarNight(carContext.isDarkMode)
                LyricsView.setOpen(true)
                LyricsView.setOnCar(true)
            }

            override fun onStop(owner: LifecycleOwner) {
                LyricsView.setOpen(false)
                LyricsView.setOnCar(false)
            }
            override fun onDestroy(owner: LifecycleOwner) {
                renderer.release()
                CarKeepAliveService.stop(carContext)
            }
        })
        lifecycleScope.launch(CrashLog.handler) {
            combine(NowPlayingTracker.state, LyricsEngine.display, ::Pair).collect { (source, display) ->
                try {
                    renderer.update(source, display)
                } catch (e: Exception) {
                    CrashLog.record("renderer.update", e)
                }
            }
        }
        lifecycleScope.launch { AppSettings.karaoke.collect(renderer::setKaraoke) }
        return LyricsScreen(carContext, renderer)
    }
}
