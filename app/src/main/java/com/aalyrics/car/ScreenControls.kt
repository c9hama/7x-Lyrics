package com.aalyrics.car

import com.aalyrics.LyricsEngine
import com.aalyrics.source.NowPlayingTracker
import com.aalyrics.source.wantsToPlay

/**
 * What the lyrics screen's buttons do, wherever that screen is shown (the car, or the miniature in
 * the phone app). Returns false for the ones only the host can do, such as opening a video.
 */
object ScreenControls {
    fun handle(control: LyricsRenderer.Control): Boolean {
        val state = NowPlayingTracker.state.value
        val controls = state.controller?.transportControls
        when (control) {
            LyricsRenderer.Control.PREVIOUS -> { NowPlayingTracker.noteSkipRequested(); controls?.skipToPrevious() }
            LyricsRenderer.Control.PLAY_PAUSE ->
                if (state.playback.wantsToPlay || state.loading) { NowPlayingTracker.notePauseRequested(); controls?.pause() } else controls?.play()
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
            // Handled inside the renderer itself (it shows or hides its own rows).
            LyricsRenderer.Control.ADJUST, LyricsRenderer.Control.DONE, LyricsRenderer.Control.OPTIONS, LyricsRenderer.Control.LOOK -> Unit
            LyricsRenderer.Control.VIDEO -> return false
        }
        return true
    }
}
