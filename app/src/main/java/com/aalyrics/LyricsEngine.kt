package com.aalyrics

import android.content.Context
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import com.aalyrics.lyrics.EstimatedTiming
import com.aalyrics.lyrics.Found
import com.aalyrics.lyrics.InstrumentalBreaks
import com.aalyrics.lyrics.MissLog
import com.aalyrics.lyrics.LrcLibHttpException
import com.aalyrics.lyrics.LrcParser
import com.aalyrics.lyrics.Lyrics
import com.aalyrics.lyrics.LyricsRepository
import com.aalyrics.lyrics.SyncSettings
import com.aalyrics.source.NowPlayingTracker
import com.aalyrics.source.Upcoming
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext

/** Fetches lyrics for the current track and keeps track of which line is being sung. */
object LyricsEngine {
    /** Show each line slightly early so it's readable as it's sung. */
    const val LEAD_MS = 250L
    private const val RETRY_DELAY_MS = 15_000L
    private const val MAX_ATTEMPTS = 3
    private const val MAX_OFFSET_MS = 30_000L
    private const val INCOMPLETE_WAIT_MS = 2_000L

    /** How many upcoming queue songs to fetch ahead, for stretches without signal. */
    private const val PREFETCH_COUNT = 5
    /** Gap between prefetch requests; LRCLIB answers 503 to rapid bursts. */
    private const val PREFETCH_GAP_MS = 2_500L
    /** Let the playing song's own lookup go first after a track change. */
    private const val PREFETCH_START_DELAY_MS = 4_000L

    /** [music] is false for adverts and podcast episodes: they are shown, but no lyrics are looked up. */
    data class Track(val title: String, val artist: String, val durationMs: Long, val album: String = "", val music: Boolean = true)

    sealed interface Status {
        data object Idle : Status
        data object Loading : Status
        data class Failed(val message: String) : Status
        data class Ready(val lyrics: Lyrics) : Status
    }

    /**
     * [offsetMs] is the user's per-song timing adjustment: positive shows lyrics earlier,
     * negative later.
     */
    data class Display(
        val track: Track? = null,
        val status: Status = Status.Idle,
        val lineIndex: Int = -1,
        val offsetMs: Long = 0L,
        val warningDismissed: Boolean = false,
        /** The "all songs" timing setting, added on top of [offsetMs]. */
        val globalOffsetMs: Long = 0L,
        /** Where the lyrics came from ("YouTube Music", "LRCLIB", "Your sync"...), and that choice's id. */
        val source: String = "",
        val sourceId: String = "",
        /** Position among the known versions once "Other lyrics" was used (1-based), else 0. */
        val choice: Int = 0,
        val choices: Int = 0,
    ) {
        val totalOffsetMs: Long get() = offsetMs + globalOffsetMs
        /** Unsynced text spread over the song: fine to read along, not timed line by line. */
        val estimated: Boolean get() = synced?.estimated == true

        private val synced get() = (status as? Status.Ready)?.lyrics as? Lyrics.Synced
        private val lines get() = synced?.lines
        val currentLine: String? get() = lines?.getOrNull(lineIndex)?.text?.ifBlank { "♪" }
        val nextLine: String? get() = lines?.getOrNull(lineIndex + 1)?.text?.ifBlank { "♪" }
        val previousLine: String? get() = lines?.getOrNull(lineIndex - 1)?.text?.ifBlank { "♪" }

        /**
         * True when the playing recording's length differs noticeably from the one the lyrics
         * were timed for (e.g. a music-video cut with a longer intro), unless the user already
         * adjusted this song or dismissed the warning.
         */
        val timingMayBeOff: Boolean
            get() {
                if (estimated) return false
                val source = synced?.sourceDurationMs ?: return false
                val playing = track?.durationMs ?: return false
                if (warningDismissed || offsetMs != 0L || source <= 0 || playing <= 0) return false
                return kotlin.math.abs(playing - source) > LENGTH_MISMATCH_MS
            }
    }

    const val SYNC_STEP_MS = 250L
    private const val LENGTH_MISMATCH_MS = 2_000L
    private const val PREFETCH_TAG = "LyricsPrefetch"

    // Anything unexpected is logged instead of taking the whole app (and the car screen) down.
    private val scope = MainScope() + CrashLog.handler
    private val _display = MutableStateFlow(Display())
    val display: StateFlow<Display> = _display.asStateFlow()
    private var started = false
    private lateinit var settings: SyncSettings
    /** Shared with the tap-to-sync editor, which saves the user's own lyrics through it. */
    lateinit var repository: LyricsRepository
        private set
    lateinit var missing: MissLog
        private set
    /** Versions found for the current song by "Other lyrics" (looked up on first use). */
    private var alternatives: List<Found>? = null
    private var alternativesKey = ""
    private var cycling = false
    /** The playing song's lookup is running; prefetching waits so it never competes. */
    @Volatile private var foregroundLookup = false

    fun start(context: Context) {
        if (started) return
        started = true
        CrashLog.install(context)
        val repo = LyricsRepository(context.applicationContext)
        repository = repo
        settings = SyncSettings(context.applicationContext)
        missing = MissLog(context.applicationContext)
        AppSettings.load(context.applicationContext)
        scope.launch { AppSettings.globalOffsetMs.collect { g -> _display.update { it.copy(globalOffsetMs = g) } } }

        scope.launch {
            NowPlayingTracker.state
                .map { it.metadata?.toTrack() }
                // The length is part of it: it often arrives late, and it decides which version's timing fits.
                .distinctUntilChanged { a, b -> a?.title == b?.title && a?.artist == b?.artist && (a?.durationMs ?: 0L) / 1000 == (b?.durationMs ?: 0L) / 1000 }
                .collectLatest { track ->
                    if (track == null) {
                        _display.value = Display(globalOffsetMs = AppSettings.globalOffsetMs.value)
                        return@collectLatest
                    }
                    if (!track.music) {
                        _display.value = Display(track, Status.Ready(Lyrics.NotFound), globalOffsetMs = AppSettings.globalOffsetMs.value)
                        return@collectLatest
                    }
                    val changedAt = SystemClock.elapsedRealtime()
                    val key = SyncSettings.keyFor(track.title, track.artist)
                    val sameSong = _display.value.track?.let { it.title == track.title && it.artist == track.artist } == true
                    if (!sameSong) {
                        alternatives = null
                        _display.value = Display(
                            track, Status.Loading, offsetMs = settings.offsetMs(key), warningDismissed = settings.isWarningDismissed(key),
                            globalOffsetMs = AppSettings.globalOffsetMs.value,
                        )
                        // A complete song (artist and length known) needs only a moment to settle;
                        // the length often arrives a little after the title.
                        delay(if (track.artist.isNotBlank() && track.durationMs > 0) 120 else 400)
                        // YouTube Music can publish the title first and the artist and length a little later.
                        // Looking up half a song matches the wrong one, so give the rest a moment to arrive
                        // (a fuller update restarts this block).
                        if (track.artist.isBlank() || track.durationMs <= 0) delay(INCOMPLETE_WAIT_MS)
                    }
                    // Same song, new length: check the version again quietly, keeping what's on screen meanwhile.
                    val latest = NowPlayingTracker.state.value.metadata?.toTrack()
                        ?.takeIf { it.title == track.title && it.artist == track.artist } ?: track
                    repeat(MAX_ATTEMPTS) { attempt ->
                        foregroundLookup = true
                        var found: Found? = null
                        val status = try {
                            val startedAt = SystemClock.elapsedRealtime()
                            val requestsBefore = com.aalyrics.lyrics.LookupStats.requests.get()
                            found = repo.find(latest.title, latest.artist, latest.durationMs, latest.album, settings.pick(key))
                            val now = SystemClock.elapsedRealtime()
                            // For tools/bench.sh: how long the lookup took and how many requests it needed.
                            Log.d("LyricsPerf", "lookup ${now - startedAt} ms, ${com.aalyrics.lyrics.LookupStats.requests.get() - requestsBefore} requests, shown ${if (sameSong) -1 else now - changedAt} ms after the song changed")
                            Status.Ready(present(found.lyrics, latest))
                        } catch (e: Exception) {
                            Status.Failed(e.message ?: "Network error")
                        } finally {
                            foregroundLookup = false
                        }
                        _display.update {
                            when {
                                // A failed re-check must not wipe lyrics that are already showing.
                                status is Status.Failed && sameSong && it.status is Status.Ready -> it.copy(track = latest)
                                it.status == status -> it.copy(track = latest, source = found?.source.orEmpty(), sourceId = found?.id.orEmpty())
                                else -> it.copy(track = latest, status = status, lineIndex = -1, source = found?.source.orEmpty(), sourceId = found?.id.orEmpty())
                            }
                        }
                        found?.let { noteMissing(latest, it, countPlay = !sameSong && attempt == 0) }
                        if (status is Status.Ready || attempt == MAX_ATTEMPTS - 1) return@collectLatest
                        delay(RETRY_DELAY_MS)
                    }
                }
        }

        scope.launch { prefetchUpcoming(repo) }

        scope.launch {
            combine(
                NowPlayingTracker.state.map { it.playback },
                _display.map { it.status }.distinctUntilChanged(),
                _display.map { it.totalOffsetMs }.distinctUntilChanged(),
                ::Triple,
            ).collectLatest { (playback, status, offset) -> followLines(playback, status, offset) }
        }
    }

    /**
     * Keeps lyrics for the next few queued songs on the phone, so they still show where there's
     * no signal. Paced and backed off politely; restarts whenever the queue or song changes.
     */
    private suspend fun prefetchUpcoming(repo: LyricsRepository) {
        NowPlayingTracker.state
            .map { Upcoming.next(it.queue, it.playback?.activeQueueItemId ?: -1L, PREFETCH_COUNT) }
            .distinctUntilChanged()
            .collectLatest { upcoming ->
                if (upcoming.isEmpty()) return@collectLatest
                delay(PREFETCH_START_DELAY_MS)
                for (track in upcoming) {
                    var attempts = 0
                    while (true) {
                        while (foregroundLookup) delay(500)
                        val usedNetwork = try {
                            withContext(Dispatchers.IO) { repo.prefetch(track.title, track.artist) }
                        } catch (e: LrcLibHttpException) {
                            if (!e.isRateLimit || ++attempts > 2) break
                            Log.d(PREFETCH_TAG, "rate limited, waiting ${e.retryAfterSec ?: 30}s")
                            delay(((e.retryAfterSec ?: 30).coerceIn(2, 60)) * 1000L)
                            continue
                        } catch (e: IOException) {
                            Log.d(PREFETCH_TAG, "offline, stopping until the queue changes")
                            return@collectLatest
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Prefetching is a nice-to-have: never let it break the app.
                            CrashLog.record("prefetch", e)
                            return@collectLatest
                        }
                        if (usedNetwork) {
                            Log.d(PREFETCH_TAG, "fetched ahead: ${track.title} / ${track.artist}")
                            delay(PREFETCH_GAP_MS)
                        }
                        break
                    }
                }
            }
    }

    /** Shifts the current song's lyrics; positive shows them earlier. Saved for next time. */
    fun nudge(deltaMs: Long) = setOffset(_display.value.offsetMs + deltaMs)

    /**
     * Lyrics as they are shown: ♪ lines added at long instrumental gaps unless the source marks
     * its own breaks, and unsynced text spread over the song so the car can scroll it along.
     */
    private fun present(lyrics: Lyrics, track: Track): Lyrics = when (lyrics) {
        is Lyrics.Synced -> {
            val marksBreaks = lyrics.lines.size > 2 && lyrics.lines.subList(1, lyrics.lines.size - 1).any { it.text.isBlank() }
            if (marksBreaks || lyrics.estimated) lyrics else lyrics.copy(lines = InstrumentalBreaks.insert(lyrics.lines))
        }
        is Lyrics.Plain -> EstimatedTiming.spread(lyrics.text, track.durationMs).takeIf { it.isNotEmpty() }
            ?.let { Lyrics.Synced(it, track.durationMs, estimated = true) } ?: lyrics
        else -> lyrics
    }

    /** Keeps the phone's "songs without lyrics" list up to date for the song being played. */
    private suspend fun noteMissing(track: Track, found: Found, countPlay: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            when (found.lyrics) {
                is Lyrics.Synced, Lyrics.Instrumental -> missing.remove(track.title, track.artist)
                is Lyrics.Plain -> if (countPlay) missing.record(track.title, track.artist, hasText = true)
                Lyrics.NotFound -> if (countPlay && found.id != LyricsRepository.PICK_NONE) missing.record(track.title, track.artist, hasText = false)
            }
        }
    }

    /** Looks the current song's lyrics up again (e.g. after the user saved their own). */
    fun reload() {
        val track = _display.value.track ?: return
        if (!::repository.isInitialized) return
        val key = SyncSettings.keyFor(track.title, track.artist)
        alternatives = null
        scope.launch {
            var found: Found? = null
            val status = try {
                found = repository.find(track.title, track.artist, track.durationMs, track.album, settings.pick(key))
                Status.Ready(present(found.lyrics, track))
            } catch (e: Exception) {
                Status.Failed(e.message ?: "Network error")
            }
            _display.update { it.copy(status = status, lineIndex = -1, source = found?.source.orEmpty(), sourceId = found?.id.orEmpty(), choice = 0, choices = 0) }
            found?.let { noteMissing(track, it, countPlay = false) }
        }
    }

    /** The user saved their own lyrics for the current song: they win over any earlier pick. */
    fun useOwnLyrics() {
        val track = _display.value.track ?: return
        if (::settings.isInitialized) settings.setPick(SyncSettings.keyFor(track.title, track.artist), null)
        reload()
    }

    /**
     * "Other lyrics": switches the current song to the next known version (other recordings and
     * sources, then none), and remembers the choice for this song.
     */
    fun otherLyrics() {
        val track = _display.value.track ?: return
        if (!::repository.isInitialized || cycling) return
        val key = SyncSettings.keyFor(track.title, track.artist)
        cycling = true
        scope.launch {
            try {
                val list = alternatives?.takeIf { alternativesKey == key }
                    ?: repository.alternatives(track.title, track.artist, track.durationMs, track.album).also {
                        alternatives = it
                        alternativesKey = key
                    }
                if (_display.value.track?.let { SyncSettings.keyFor(it.title, it.artist) } != key) return@launch
                // Nothing else is known for this song: leave it as it is (and don't hide lyrics that may appear later).
                if (list.none { it.id != LyricsRepository.PICK_NONE }) {
                    _display.update { it.copy(choice = 0, choices = 0) }
                    return@launch
                }
                val index = (list.indexOfFirst { it.id == _display.value.sourceId } + 1).mod(list.size)
                val next = list[index]
                settings.setPick(key, next.id)
                _display.update {
                    it.copy(status = Status.Ready(present(next.lyrics, track)), lineIndex = -1, source = next.source, sourceId = next.id, choice = index + 1, choices = list.size)
                }
            } catch (e: Exception) {
                CrashLog.record("other lyrics", e)
            } finally {
                cycling = false
            }
        }
    }

    fun resetOffset() = setOffset(0L)

    fun dismissTimingWarning() {
        val track = _display.value.track ?: return
        if (!::settings.isInitialized) return
        settings.dismissWarning(SyncSettings.keyFor(track.title, track.artist))
        _display.update { it.copy(warningDismissed = true) }
    }

    private fun setOffset(offsetMs: Long) {
        val track = _display.value.track ?: return
        if (!::settings.isInitialized) return
        val clamped = offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        settings.setOffsetMs(SyncSettings.keyFor(track.title, track.artist), clamped)
        _display.update { it.copy(offsetMs = clamped) }
    }

    private suspend fun followLines(playback: PlaybackState?, status: Status, offsetMs: Long) {
        val lines = ((status as? Status.Ready)?.lyrics as? Lyrics.Synced)?.lines
        if (lines == null || playback == null) {
            setLine(-1)
            return
        }
        val speed = playback.playbackSpeed.takeIf { it > 0f } ?: 1f
        while (true) {
            val position = positionNow(playback) + LEAD_MS + offsetMs // per-song and all-songs adjustments together
            val index = LrcParser.indexAt(lines, position)
            setLine(index)
            if (playback.state != PlaybackState.STATE_PLAYING) return
            val next = lines.getOrNull(index + 1)?.timeMs ?: return
            delay(((next - position) / speed).toLong().coerceIn(30L, 1_000L))
        }
    }

    private fun setLine(index: Int) = _display.update { if (it.lineIndex == index) it else it.copy(lineIndex = index) }

    private fun positionNow(pb: PlaybackState): Long {
        if (pb.state != PlaybackState.STATE_PLAYING) return pb.position
        val elapsed = SystemClock.elapsedRealtime() - pb.lastPositionUpdateTime
        return pb.position + (elapsed * pb.playbackSpeed).toLong()
    }

    private val NOT_MUSIC_IDS = listOf("spotify:episode", "spotify:show", "spotify:ad")

    private fun MediaMetadata.toTrack(): Track? {
        val title = getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null
        val artist = getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        // Adverts (Spotify Free) and podcast episodes have no lyrics to find.
        val id = "${getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty()} ${getString(MediaMetadata.METADATA_KEY_MEDIA_URI).orEmpty()}".lowercase()
        val music = getLong(NowPlayingTracker.METADATA_KEY_ADVERTISEMENT) == 0L && NOT_MUSIC_IDS.none { it in id }
        return Track(title, artist, getLong(MediaMetadata.METADATA_KEY_DURATION), getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(), music)
    }
}
