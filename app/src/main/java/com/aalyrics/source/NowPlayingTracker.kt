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
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.annotation.MainThread
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Follows the media session of whichever player app is currently playing. */
object NowPlayingTracker {
    /** The music app behind a session. Each names its extra buttons, and reports their state, its own way. */
    enum class Player(val label: String) {
        YOUTUBE_MUSIC("YouTube Music"), SPOTIFY("Spotify"), OTHER("");

        companion object {
            fun of(packageName: String?): Player = when {
                packageName == null -> OTHER
                packageName == SPOTIFY_PACKAGE -> SPOTIFY
                packageName.endsWith("youtube.music") -> YOUTUBE_MUSIC
                else -> OTHER
            }
        }
    }

    /** Extra player buttons, offered by the player as custom actions. */
    enum class Toggle { LIKE, DISLIKE, SHUFFLE, REPEAT }

    /** What those buttons show now; null where the player doesn't offer one. Repeat: 0 off, 1 all, 2 one. */
    data class Toggles(val liked: Boolean? = null, val disliked: Boolean? = null, val shuffleOn: Boolean? = null, val repeatMode: Int? = null)

    fun action(playback: PlaybackState?, toggle: Toggle, player: Player = Player.YOUTUBE_MUSIC): PlaybackState.CustomAction? =
        playback?.customActions?.firstOrNull {
            val n = it.name.toString().lowercase()
            when (toggle) {
                // Spotify's like is "Add to collection" / "Remove from collection"; it has no dislike.
                Toggle.LIKE -> if (player == Player.SPOTIFY) "collection" in n else "like" in n && "dislike" !in n
                Toggle.DISLIKE -> "dislike" in n
                Toggle.SHUFFLE -> "shuffle" in n
                Toggle.REPEAT -> "repeat" in n
            }
        }

    private fun isUndo(name: String) = "undo" in name || "remove" in name || "unlike" in name

    /**
     * YouTube Music names shuffle and repeat after their current state ("Shuffle off", "Repeat one").
     * Other players name them after what a press does ("Start repeating all tracks") or not after
     * the state at all ("Toggle shuffle"), so for those the state is read from the session itself
     * ([compat]); only when that isn't available is repeat guessed from the name.
     */
    fun togglesOf(playback: PlaybackState?, player: Player = Player.YOUTUBE_MUSIC, compat: MediaControllerCompat? = null): Toggles {
        fun name(toggle: Toggle) = action(playback, toggle, player)?.name?.toString()?.lowercase()
        val liked = name(Toggle.LIKE)?.let(::isUndo)
        val disliked = name(Toggle.DISLIKE)?.let(::isUndo)
        if (player == Player.YOUTUBE_MUSIC) {
            return Toggles(
                liked, disliked,
                shuffleOn = name(Toggle.SHUFFLE)?.let { "off" !in it },
                repeatMode = name(Toggle.REPEAT)?.let { if ("off" in it) 0 else if ("one" in it || "1" in it) 2 else 1 },
            )
        }
        val shuffleMode = runCatching { compat?.shuffleMode }.getOrNull()
        val repeat = runCatching { compat?.repeatMode }.getOrNull()
        return Toggles(
            liked, disliked,
            shuffleOn = name(Toggle.SHUFFLE)?.let { shuffleMode != null && shuffleMode > PlaybackStateCompat.SHUFFLE_MODE_NONE },
            repeatMode = name(Toggle.REPEAT)?.let {
                when (repeat) {
                    PlaybackStateCompat.REPEAT_MODE_NONE -> 0
                    PlaybackStateCompat.REPEAT_MODE_ONE -> 2
                    PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> 1
                    // Spotify: "Start repeating all tracks" (now off), "Start repeating one track" (now all), "Toggle repeat" (now one).
                    else -> if ("one" in it) 1 else if ("all" in it) 0 else 2
                }
            },
        )
    }

    /** Taps the player's own button, so the change is saved in the player itself. */
    fun press(toggle: Toggle) {
        val source = state.value
        val controller = source.controller ?: return
        val action = action(controller.playbackState, toggle, source.player) ?: return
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
        val player: Player = Player.YOUTUBE_MUSIC,
        /** Read the YouTube Music way unless given (the demo songs rely on that). */
        val toggles: Toggles = togglesOf(playback),
    )

    /** Picked first when several apps have a session. Add your player's package here. */
    private val PREFERRED_PACKAGES = listOf(
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "app.morphe.android.apps.youtube.music",
        SPOTIFY_PACKAGE,
    )
    private const val SPOTIFY_PACKAGE = "com.spotify.music"

    private val _state = MutableStateFlow(Source())
    val state: StateFlow<Source> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var ownPackage = ""
    private val watched = mutableMapOf<String, Pair<MediaController, MediaController.Callback>>()
    /** Support-library view of the same sessions: the only way to read shuffle and repeat state. */
    private val compat = mutableMapOf<String, Pair<MediaControllerCompat, MediaControllerCompat.Callback>>()
    private var appContext: Context? = null
    private var lastLoggedItem: String? = null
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
        appContext = app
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
        compat.values.forEach { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
        compat.clear()
        _state.value = Source()
    }

    private fun watch(controllers: List<MediaController>) {
        val current = controllers.filter { it.packageName != ownPackage }.associateBy { it.sessionToken.toString() }
        (watched.keys - current.keys).forEach { key ->
            watched.remove(key)?.let { (c, cb) -> c.unregisterCallback(cb) }
            compat.remove(key)?.let { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
        }
        for ((key, c) in current) {
            if (key in watched) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = reselect()
                override fun onPlaybackStateChanged(state: PlaybackState?) = reselect()
                override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = reselect()
                override fun onSessionDestroyed() {
                    watched.remove(key)?.let { (c, cb) -> c.unregisterCallback(cb) }
                    compat.remove(key)?.let { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
                    reselect()
                }
            }
            c.registerCallback(cb, main)
            watched[key] = c to cb
        }
        reselect()
    }

    /** The support-library controller for [c]'s session, made on first use (not needed for YouTube Music). */
    private fun compatFor(c: MediaController): MediaControllerCompat? {
        val key = c.sessionToken.toString()
        compat[key]?.let { return it.first }
        val context = appContext ?: return null
        return runCatching {
            val controller = MediaControllerCompat(context, MediaSessionCompat.Token.fromToken(c.sessionToken))
            val callback = object : MediaControllerCompat.Callback() {
                override fun onSessionReady() = reselect()
                override fun onShuffleModeChanged(shuffleMode: Int) = reselect()
                override fun onRepeatModeChanged(repeatMode: Int) = reselect()
            }
            controller.registerCallback(callback, main)
            compat[key] = controller to callback
            controller
        }.getOrNull()
    }

    private fun reselect() {
        val all = watched.values.map { it.first }
        fun rank(c: MediaController) = PREFERRED_PACKAGES.indexOf(c.packageName).let { if (it < 0) Int.MAX_VALUE else it }
        val selectedPkg = _state.value.controller?.packageName
        val playing = all.filter { it.playbackState.wantsToPlay }
        val chosen = playing.minByOrNull(::rank)
            ?: all.firstOrNull { it.packageName == selectedPkg }
            ?: all.minByOrNull(::rank)
        val player = Player.of(chosen?.packageName)
        logItem(chosen)
        _state.value = Source(
            listening = manager != null,
            controller = chosen,
            metadata = chosen?.metadata,
            playback = chosen?.playbackState,
            player = player,
            toggles = togglesOf(chosen?.playbackState, player, chosen?.takeIf { player != Player.YOUTUBE_MUSIC }?.let(::compatFor)),
            loading = computeLoading(chosen),
            queue = chosen?.queue.orEmpty().mapNotNull { item ->
                val d = item.description
                val title = d.title?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                QueueTrack(item.queueId, title, d.subtitle?.toString().orEmpty())
            },
        )
    }

    /** Once per song: which fields the player filled in (no titles), to see how a new player behaves. */
    private fun logItem(c: MediaController?) {
        val m = c?.metadata ?: return
        val item = "${c.packageName}#${m.getString(MediaMetadata.METADATA_KEY_TITLE)}#${m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) != null}"
        if (item == lastLoggedItem) return
        lastLoggedItem = item
        fun bitmap(key: String) = m.getBitmap(key)?.let { "${it.width}x${it.height}" } ?: "-"
        fun scheme(key: String) = m.getString(key)?.substringBefore(':') ?: "-"
        val id = m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.split(':')?.take(2)?.joinToString(":") ?: "-"
        Log.d(
            "NowPlaying",
            "${c.packageName}: album art ${bitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)}, art ${bitmap(MediaMetadata.METADATA_KEY_ART)}, " +
                "icon ${bitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)}, art uris ${scheme(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)}/" +
                "${scheme(MediaMetadata.METADATA_KEY_ART_URI)}/${scheme(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)}, media id $id, " +
                "advert ${m.getLong(METADATA_KEY_ADVERTISEMENT)}, custom actions ${c.playbackState?.customActions?.map { it.name }}, queue ${c.queue?.size ?: 0}",
        )
    }

    const val METADATA_KEY_ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"
}
