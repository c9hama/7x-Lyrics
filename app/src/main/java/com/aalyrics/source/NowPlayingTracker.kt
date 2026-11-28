package com.aalyrics.source

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Follows the media session of whichever player app is currently playing. */
object NowPlayingTracker {
    /** Player buttons YouTube Music exposes as custom actions; their names carry the state. */
    enum class Toggle { LIKE, DISLIKE, SHUFFLE, REPEAT }

    fun action(playback: PlaybackState?, toggle: Toggle): PlaybackState.CustomAction? =
        playback?.customActions?.firstOrNull {
            val n = it.name.toString().lowercase()
            when (toggle) {
                Toggle.LIKE -> "like" in n && "dislike" !in n
                Toggle.DISLIKE -> "dislike" in n
                Toggle.SHUFFLE -> "shuffle" in n
                Toggle.REPEAT -> "repeat" in n
            }
        }

    private fun actionName(playback: PlaybackState?, toggle: Toggle) = action(playback, toggle)?.name?.toString()?.lowercase()
    private fun isUndo(name: String) = "undo" in name || "remove" in name || "unlike" in name

    /** True when the current song is liked, false when not, null when liking isn't offered. */
    fun isLiked(playback: PlaybackState?): Boolean? = actionName(playback, Toggle.LIKE)?.let(::isUndo)
    fun isDisliked(playback: PlaybackState?): Boolean? = actionName(playback, Toggle.DISLIKE)?.let(::isUndo)
    /** YouTube Music names the action after the current state: "Shuffle off" / "Shuffle on". */
    fun isShuffleOn(playback: PlaybackState?): Boolean? = actionName(playback, Toggle.SHUFFLE)?.let { "off" !in it }
    /** 0 off, 1 repeat all, 2 repeat one; null when not offered. */
    fun repeatMode(playback: PlaybackState?): Int? = actionName(playback, Toggle.REPEAT)?.let {
        when {
            "off" in it -> 0
            "one" in it || "1" in it -> 2
            else -> 1
        }
    }

    /** Taps the player's own button, so the change is saved in YouTube Music itself. */
    fun press(toggle: Toggle) {
        val controller = state.value.controller ?: return
        val action = action(controller.playbackState, toggle) ?: return
        controller.transportControls.sendCustomAction(action.action, action.extras)
    }

    data class Source(
        val listening: Boolean = false,
        val controller: MediaController? = null,
        val metadata: MediaMetadata? = null,
        val playback: PlaybackState? = null,
        val queue: List<QueueTrack> = emptyList(),
        /** The player is fetching the song (or waiting for internet), though it may report paused. */
        val loading: Boolean = false,
    )

    /** Picked first when several apps have a session. Add your player's package here. */
    private val PREFERRED_PACKAGES = listOf(
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "app.morphe.android.apps.youtube.music",
    )

    private val _state = MutableStateFlow(Source())
    val state: StateFlow<Source> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var ownPackage = ""
    private val watched = mutableMapOf<String, Pair<MediaController, MediaController.Callback>>()
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    // ---- Loading detection ----
    // YouTube Music reports PAUSED (not BUFFERING) while it fetches a song: right after a skip,
    // and for as long as the internet is down. So "paused straight after the song changed while
    // it was playing" counts as loading, until it plays, the user pauses, or a timeout passes.
    private var lastItemKey: String? = null
    private var wasPlaying = false
    private var loadingSince = 0L
    private var pauseRequestedAt = 0L
    private var skipRequestedAt = 0L
    private val loadingTimeout = Runnable { reselect() }
    private const val LOADING_TIMEOUT_MS = 30_000L
    private const val USER_ACTION_WINDOW_MS = 3_000L

    /** The user pressed pause in 7x Lyrics: a pause, not loading. */
    @MainThread
    fun notePauseRequested() {
        pauseRequestedAt = SystemClock.elapsedRealtime()
        loadingSince = 0L
        wasPlaying = false
        reselect()
    }

    /** The user pressed next/previous in 7x Lyrics: the next song is expected to load and play. */
    @MainThread
    fun noteSkipRequested() {
        skipRequestedAt = SystemClock.elapsedRealtime()
    }

    private fun computeLoading(c: MediaController?): Boolean {
        val pb = c?.playbackState
        val now = SystemClock.elapsedRealtime()
        val itemKey = c?.let { "${it.packageName}#${pb?.activeQueueItemId}#${it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)}" }
        val changed = itemKey != lastItemKey
        lastItemKey = itemKey
        val expectsPlay = wasPlaying || now - skipRequestedAt < USER_ACTION_WINDOW_MS
        val userPaused = now - pauseRequestedAt < USER_ACTION_WINDOW_MS
        var loading = when {
            pb == null || pb.state == PlaybackState.STATE_PLAYING -> false
            pb.isLoading -> true
            pb.state != PlaybackState.STATE_PAUSED || userPaused -> false
            loadingSince != 0L -> true
            else -> expectsPlay && (changed || !Connectivity.online.value)
        }
        if (loading && loadingSince == 0L) loadingSince = now
        main.removeCallbacks(loadingTimeout)
        if (loading && !pb.isLoading) {
            val left = LOADING_TIMEOUT_MS - (now - loadingSince)
            if (left <= 0) loading = false else main.postDelayed(loadingTimeout, left + 50)
        }
        if (!loading) loadingSince = 0L
        wasPlaying = pb?.state == PlaybackState.STATE_PLAYING || loading
        return loading
    }

    fun hasNotificationAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Returns false when notification access hasn't been granted yet. */
    @MainThread
    fun ensureStarted(context: Context): Boolean {
        if (manager != null) return true
        if (!hasNotificationAccess(context)) return false
        val app = context.applicationContext
        val m = app.getSystemService(MediaSessionManager::class.java)
        val component = ComponentName(app, MediaListenerService::class.java)
        ownPackage = app.packageName
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            manager = m
            watch(m.getActiveSessions(component))
        } catch (e: SecurityException) {
            manager = null
            return false
        }
        return true
    }

    @MainThread
    fun stop() {
        manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        manager = null
        watched.values.forEach { (c, cb) -> c.unregisterCallback(cb) }
        watched.clear()
        _state.value = Source()
    }

    private fun watch(controllers: List<MediaController>) {
        val current = controllers.filter { it.packageName != ownPackage }.associateBy { it.sessionToken.toString() }
        (watched.keys - current.keys).forEach { key -> watched.remove(key)?.let { (c, cb) -> c.unregisterCallback(cb) } }
        for ((key, c) in current) {
            if (key in watched) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = reselect()
                override fun onPlaybackStateChanged(state: PlaybackState?) = reselect()
                override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = reselect()
                override fun onSessionDestroyed() {
                    watched.remove(key)?.let { (c, cb) -> c.unregisterCallback(cb) }
                    reselect()
                }
            }
            c.registerCallback(cb, main)
            watched[key] = c to cb
        }
        reselect()
    }

    private fun reselect() {
        val all = watched.values.map { it.first }
        fun rank(c: MediaController) = PREFERRED_PACKAGES.indexOf(c.packageName).let { if (it < 0) Int.MAX_VALUE else it }
        val selectedPkg = _state.value.controller?.packageName
        val playing = all.filter { it.playbackState.wantsToPlay }
        val chosen = playing.minByOrNull(::rank)
            ?: all.firstOrNull { it.packageName == selectedPkg }
            ?: all.minByOrNull(::rank)
        _state.value = Source(
            listening = manager != null,
            controller = chosen,
            metadata = chosen?.metadata,
            playback = chosen?.playbackState,
            loading = computeLoading(chosen),
            queue = chosen?.queue.orEmpty().mapNotNull { item ->
                val d = item.description
                val title = d.title?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                QueueTrack(item.queueId, title, d.subtitle?.toString().orEmpty())
            },
        )
    }
}
