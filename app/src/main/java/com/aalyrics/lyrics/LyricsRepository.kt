package com.aalyrics.lyrics

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.abs

sealed interface Lyrics {
    /**
     * [sourceDurationMs] is the length of the recording the timings were made for (0 if unknown).
     * [estimated]: the times are only a rough spread of unsynced text over the song.
     */
    data class Synced(val lines: List<LyricLine>, val sourceDurationMs: Long = 0L, val estimated: Boolean = false) : Lyrics
    data class Plain(val text: String) : Lyrics
    data object Instrumental : Lyrics
    data object NotFound : Lyrics
}

/** Lyrics plus where they came from. [id] names the choice, so a user's pick can be remembered. */
data class Found(val lyrics: Lyrics, val source: String, val id: String)

/**
 * Finds lyrics and caches them on disk. Order of preference:
 *  1. the version the user picked for this song ("Other lyrics"), or their own tap-synced lyrics,
 *  2. synced lyrics timed for the recording being played (same length within a few seconds),
 *     from YouTube Music first, then LRCLIB,
 *  3. synced lyrics for another version of the song, closest in length first (the timing warning
 *     then offers a nudge); synced lyrics always win over text without timing,
 *  4. text only, when nothing is synced: from LRCLIB, YouTube Music or Genius. The car scrolls it
 *     along roughly and the tap-to-sync editor starts from it.
 *
 * Both caches keep every candidate found for a song, not one pick: songs are fetched ahead from
 * the queue, which has no lengths, so the right version is chosen when the song actually plays.
 * Misses are cached for a few days.
 */
class LyricsRepository(
    context: Context,
    private val client: LrcLibClient = LrcLibClient(),
    private val youTube: YouTubeMusicLyrics = YouTubeMusicLyrics(),
    private val genius: GeniusLyrics = GeniusLyrics(),
    private val lyricsTranslate: LyricsTranslateLyrics = LyricsTranslateLyrics(),
) {
    private val dir = File(context.filesDir, "lyrics").apply { mkdirs() }
    private val userDir = File(context.filesDir, "user_lyrics").apply { mkdirs() }

    private sealed interface Cached {
        /** [searched]: a full, length-aware lookup was done (vs. a quick prefetch). */
        data class Hit(val candidates: List<LrcLibRecord>, val searched: Boolean) : Cached
        data object Miss : Cached
    }

    /** One set of synced lyrics; [diffMs] is how far its recording's length is from the playing one. */
    private data class Option(val lyrics: Lyrics.Synced, val source: String, val id: String, val diffMs: Long)

    private class Outcome(val options: List<Option> = emptyList(), val plain: String? = null, val instrumental: Boolean = false)

    suspend fun find(title: String, artist: String, durationMs: Long, album: String = "", pick: String? = null): Found =
        withContext(Dispatchers.IO) {
            val found = lookUp(title, artist, durationMs, album, pick)
            Log.d(TAG, "${found.source.ifEmpty { "none" }} ${found.lyrics::class.simpleName} ${found.id}")
            found
        }

    private fun lookUp(title: String, artist: String, durationMs: Long, album: String, pick: String?): Found {
        if (pick == PICK_NONE) return Found(Lyrics.NotFound, SOURCE_HIDDEN, PICK_NONE)
        if (pick != null && pick != PICK_USER) picked(title, artist, durationMs, pick)?.let { return it }
        userLyrics(title, artist)?.let { return Found(it, SOURCE_USER, PICK_USER) }

        var offline: IOException? = null
        // Both sources at once: LRCLIB's answer is ready (and cached) by the time YouTube Music's is.
        val lrcLib = java.util.concurrent.CompletableFuture.supplyAsync { runCatching { lrcLibOptions(title, artist, album, durationMs) } }
        val yt = try { youTubeOptions(title, artist, durationMs, tries = 3) } catch (e: IOException) { offline = e; Outcome() }
        exact(yt.options, durationMs)?.let { return it.found() }
        val ll = lrcLib.get().getOrElse { e ->
            if (e !is IOException) throw e
            offline = offline ?: e
            Outcome()
        }
        val options = yt.options + ll.options
        exact(options, durationMs)?.let { return it.found() }

        // No version of the right length (or the length isn't known yet): the closest one.
        val closest = if (durationMs > 0) options.filter { it.diffMs != UNKNOWN }.minByOrNull { it.diffMs } ?: options.firstOrNull() else options.firstOrNull()
        // Synced lyrics always beat text without timing, even from a version of another length:
        // the timing warning then offers a nudge, and "Other lyrics" the remaining versions.
        if (closest != null) return closest.found()
        if (ll.instrumental) return Found(Lyrics.Instrumental, SOURCE_LRCLIB, "instrumental")
        ll.plain?.let { return Found(Lyrics.Plain(it), SOURCE_LRCLIB, ID_TEXT) }
        yt.plain?.let { return Found(Lyrics.Plain(it), SOURCE_YOUTUBE, ID_TEXT) }
        if (offline != null) throw offline
        geniusText(title, artist)?.let { return Found(Lyrics.Plain(it), "Genius", ID_TEXT) }
        return Found(Lyrics.NotFound, "", "")
    }

    /**
     * Every distinct set of synced lyrics known for a song, closest version first, ending with
     * "show none". For the "Other lyrics" control when the automatic choice is wrong.
     */
    suspend fun alternatives(title: String, artist: String, durationMs: Long, album: String = ""): List<Found> =
        withContext(Dispatchers.IO) {
            val out = mutableListOf<Found>()
            userLyrics(title, artist)?.let { out += Found(it, SOURCE_USER, PICK_USER) }
            val yt = runCatching { youTubeOptions(title, artist, durationMs, tries = 5, all = true) }.getOrDefault(Outcome())
            val ll = runCatching { lrcLibOptions(title, artist, album, durationMs) }.getOrDefault(Outcome())
            val seen = HashSet<String>()
            for (o in (yt.options + ll.options).sortedBy { it.diffMs }) {
                if (out.size >= MAX_ALTERNATIVES) break
                if (seen.add(signature(o.lyrics))) out += o.found()
            }
            out += Found(Lyrics.NotFound, SOURCE_HIDDEN, PICK_NONE)
            out
        }

    private fun Option.found() = Found(lyrics, source, id)

    private fun exact(options: List<Option>, durationMs: Long): Option? =
        if (durationMs <= 0) null else options.filter { it.diffMs <= EXACT_DIFF_MS }.minByOrNull { it.diffMs / 1_500 }

    private fun diff(sourceMs: Long, playingMs: Long) = if (sourceMs > 0 && playingMs > 0) abs(sourceMs - playingMs) else UNKNOWN

    /** Two sets of lyrics are the same when they start with the same lines at the same times. */
    private fun signature(l: Lyrics.Synced) =
        "${l.lines.size}:" + l.lines.take(4).joinToString("|") { "${it.timeMs / 700}${TitleMatch.fold(it.text).take(10)}" }

    /** The lyrics the user chose with "Other lyrics", if they are still in the cache. */
    private fun picked(title: String, artist: String, durationMs: Long, pick: String): Found? = runCatching {
        when {
            pick.startsWith("yt:") -> {
                val id = pick.removePrefix("yt:")
                val cache = readYouTubeCache(youTubeFile(title, artist)) ?: return null
                val row = cache.rows.firstOrNull { it.videoId == id } ?: return null
                (cache.lyrics[id] as? YouTubeMusicLyrics.Result.Synced)?.let { Found(Lyrics.Synced(it.lines, row.durationMs), SOURCE_YOUTUBE, pick) }
            }
            pick.startsWith("ll:") -> lrcLibOptions(title, artist, "", durationMs).options.firstOrNull { it.id == pick }?.found()
            else -> null
        }
    }.getOrNull()

    // ---- User-synced lyrics ----------------------------------------------------------------

    /** Saves lyrics synced in the tap-to-sync editor; they take priority over every source. */
    fun saveUserLyrics(title: String, artist: String, lines: List<LyricLine>) {
        userFile(title, artist).writeText(toLrc(lines))
    }

    fun deleteUserLyrics(title: String, artist: String) = userFile(title, artist).delete()

    fun hasUserLyrics(title: String, artist: String) = userFile(title, artist).exists()

    /** The user's own synced lines for a song, for editing. */
    fun userLines(title: String, artist: String): List<LyricLine>? = userLyrics(title, artist)?.lines

    private fun userLyrics(title: String, artist: String): Lyrics.Synced? {
        val file = userFile(title, artist).takeIf { it.exists() } ?: return null
        return LrcParser.parse(file.readText()).takeIf { it.isNotEmpty() }?.let { Lyrics.Synced(it) }
    }

    private fun userFile(title: String, artist: String) = File(userDir, key(title, artist) + ".lrc")

    /** Unsynced text known for a song (from any source), to start the tap-to-sync editor with. */
    fun plainTextFor(title: String, artist: String): String? {
        val yt = readYouTubeCache(youTubeFile(title, artist))?.lyrics?.values.orEmpty()
        yt.firstNotNullOfOrNull { (it as? YouTubeMusicLyrics.Result.Plain)?.text }?.let { return it }
        readTextCache(geniusFile(title, artist))?.let { return it }
        readTextCache(lyricsTranslateFile(title, artist))?.let { return it }
        (readCache(cacheFile(title, artist)) as? Cached.Hit)?.candidates?.firstNotNullOfOrNull { it.plainLyrics }?.let { return it }
        // Lyrics timed for another version still have the right words.
        return yt.firstNotNullOfOrNull { r -> (r as? YouTubeMusicLyrics.Result.Synced)?.lines?.map { it.text }?.filter { it.isNotBlank() }?.joinToString("\n") }
    }

    // ---- Plain-text sources ------------------------------------------------------------------

    /** Cached text, or a fresh lookup; errors aren't cached, so they're retried later. */
    private fun geniusText(title: String, artist: String): String? {
        val file = geniusFile(title, artist)
        if (file.exists()) {
            readTextCache(file)?.let { return it }
            if (file.exists()) return null // a recent miss
        }
        val text = try {
            genius.find(title, artist)
        } catch (e: IOException) {
            Log.d(TAG, "Genius unavailable: ${e.message}")
            return null
        }
        file.writeText((text?.let { JSONObject().put("plain", it) } ?: JSONObject().put("none", true).put("at", System.currentTimeMillis())).toString())
        return text
    }

    /** Text from a `{"plain": …}` cache file; an expired `{"none": …}` miss is deleted. */
    private fun readTextCache(file: File): String? {
        if (!file.exists()) return null
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null.also { file.delete() }
        if (!o.has("plain") && System.currentTimeMillis() - o.optLong("at") >= MISS_TTL_MS) file.delete()
        return o.optString("plain").takeIf { o.has("plain") && it.isNotBlank() }
    }

    /** Text from a LyricsTranslate song link the user pasted in the editor (and caches it). */
    fun lyricsTranslateFromLink(title: String, artist: String, url: String): String? {
        val text = lyricsTranslate.fromUrl(url) ?: return null
        lyricsTranslateFile(title, artist).writeText(JSONObject().put("plain", text).toString())
        return text
    }

    private fun geniusFile(title: String, artist: String) = File(dir, key(title, artist) + ".gn.json")
    private fun lyricsTranslateFile(title: String, artist: String) = File(dir, key(title, artist) + ".lt.json")

    // ---- YouTube Music ---------------------------------------------------------------------

    /**
     * What's known from YouTube Music for a song: its entries ([rows]) and the lyrics of those
     * looked at so far ([lyrics]; a null value means that entry has none). [legacy] marks a file
     * from before version 0.0.9, which kept a single unverified pick.
     */
    private class YouTubeCache(
        val rows: List<YouTubeMusicLyrics.Row>,
        val lyrics: MutableMap<String, YouTubeMusicLyrics.Result?>,
        val at: Long,
        val legacy: Boolean,
    )

    /**
     * Synced lyrics from the song's YouTube Music entries, trying those closest in length first.
     * At most [tries] entries are fetched from the network per call; cached ones are free.
     * Stops at the first good match unless [all].
     */
    private fun youTubeOptions(title: String, artist: String, durationMs: Long, tries: Int, all: Boolean = false): Outcome {
        val file = youTubeFile(title, artist)
        var cache = readYouTubeCache(file)
        val now = System.currentTimeMillis()
        val expiredMiss = cache != null && cache.rows.isEmpty() && now - cache.at >= MISS_TTL_MS
        // An old single pick is replaced when it's for another length, or when every version is wanted.
        val wrongLegacy = cache != null && cache.legacy &&
            (all || durationMs > 0 && cache.rows.none { it.durationMs > 0 && abs(it.durationMs - durationMs) <= EXACT_DIFF_MS })
        if (cache == null || expiredMiss || wrongLegacy) {
            val rows = try {
                youTube.candidates(title, artist)
            } catch (e: IOException) {
                if (cache == null || expiredMiss) throw e
                null // offline: an old pick beats nothing
            }
            if (rows != null) {
                cache = YouTubeCache(rows, HashMap(), now, legacy = false)
                writeYouTubeCache(file, cache)
            }
        }
        val known = cache ?: return Outcome()
        val ordered = if (durationMs > 0) {
            known.rows.sortedBy { if (it.durationMs > 0) abs(it.durationMs - durationMs) else Long.MAX_VALUE / 2 }
        } else {
            known.rows
        }
        val options = ArrayList<Option>()
        var plain: String? = null
        var budget = tries
        var dirty = false
        var fetchedOnce = false
        val thorough = tries >= 3 // a played song; prefetching stays light
        for ((index, row) in ordered.withIndex()) {
            if (!known.lyrics.containsKey(row.videoId)) {
                // The budget limits how many entries are fetched, except that a played song keeps
                // going while it has found no synced lyrics at all.
                if (budget <= 0 && !(thorough && options.isEmpty())) continue
                // The first entry is tried alone (it usually has the lyrics). If it doesn't, the
                // next few are fetched at the same time instead of one after another.
                val batch = if (!fetchedOnce || !thorough) listOf(row)
                    else ordered.drop(index).filter { !known.lyrics.containsKey(it.videoId) }.take(PARALLEL_ROWS)
                fetchedOnce = true
                val results = batch
                    .map { r -> r to java.util.concurrent.CompletableFuture.supplyAsync { runCatching { youTube.lyricsOf(r) } } }
                    .map { (r, future) -> r to future.get() }
                for ((r, result) in results) {
                    if (result.isSuccess) {
                        known.lyrics[r.videoId] = result.getOrNull()
                        dirty = true
                        budget--
                    }
                }
                val failure = results.first { it.first == row }.second.exceptionOrNull()
                if (failure != null) {
                    if (failure !is IOException) throw failure
                    if (dirty) writeYouTubeCache(file, known)
                    if (options.isEmpty() && plain == null) throw failure
                    break
                }
            }
            when (val r = known.lyrics[row.videoId]) {
                is YouTubeMusicLyrics.Result.Synced ->
                    options += Option(Lyrics.Synced(r.lines, row.durationMs), SOURCE_YOUTUBE, "yt:${row.videoId}", diff(row.durationMs, durationMs))
                is YouTubeMusicLyrics.Result.Plain -> if (plain == null) plain = r.text
                null -> Unit
            }
            if (!all && options.isNotEmpty() && (durationMs <= 0 || options.any { it.diffMs <= EXACT_DIFF_MS })) break
        }
        if (dirty) writeYouTubeCache(file, known)
        return Outcome(options, plain)
    }

    private fun readYouTubeCache(file: File): YouTubeCache? {
        if (!file.exists()) return null
        return try {
            val o = JSONObject(file.readText())
            when {
                o.optInt("v") == 2 -> {
                    val rows = o.getJSONArray("rows").let { a ->
                        List(a.length()) { i -> a.getJSONArray(i).let { r -> YouTubeMusicLyrics.Row(r.getString(0), r.getString(1), r.getString(2), r.getLong(3)) } }
                    }
                    val lyrics = HashMap<String, YouTubeMusicLyrics.Result?>()
                    val stored = o.getJSONObject("lyr")
                    for (id in stored.keys()) {
                        val l = stored.getJSONObject(id)
                        lyrics[id] = when {
                            l.has("lines") -> YouTubeMusicLyrics.Result.Synced(readLines(l.getJSONArray("lines")), 0L)
                            l.has("plain") -> YouTubeMusicLyrics.Result.Plain(l.getString("plain"))
                            else -> null
                        }
                    }
                    YouTubeCache(rows, lyrics, o.optLong("at"), legacy = false)
                }
                // Files from before 0.0.9: one pick, a plain text, or a miss.
                o.has("lines") -> YouTubeCache(
                    listOf(YouTubeMusicLyrics.Row(LEGACY_ID, "", "", o.optLong("duration"))),
                    hashMapOf(LEGACY_ID to YouTubeMusicLyrics.Result.Synced(readLines(o.getJSONArray("lines")), 0L)), 0L, legacy = true,
                )
                o.has("plain") -> YouTubeCache(
                    listOf(YouTubeMusicLyrics.Row(LEGACY_ID, "", "", 0L)),
                    hashMapOf(LEGACY_ID to YouTubeMusicLyrics.Result.Plain(o.getString("plain"))), 0L, legacy = true,
                )
                else -> YouTubeCache(emptyList(), HashMap(), o.optLong("at"), legacy = false)
            }
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    private fun readLines(a: JSONArray) = List(a.length()) { LyricLine(a.getJSONArray(it).getLong(0), a.getJSONArray(it).getString(1)) }

    private fun writeYouTubeCache(file: File, cache: YouTubeCache) {
        val lyrics = JSONObject()
        for ((id, result) in cache.lyrics) {
            lyrics.put(id, when (result) {
                is YouTubeMusicLyrics.Result.Synced -> JSONObject().put("lines", JSONArray(result.lines.map { JSONArray().put(it.timeMs).put(it.text) }))
                is YouTubeMusicLyrics.Result.Plain -> JSONObject().put("plain", result.text)
                null -> JSONObject().put("none", true)
            })
        }
        val rows = JSONArray(cache.rows.map { JSONArray().put(it.videoId).put(it.title).put(it.artist).put(it.durationMs) })
        file.writeText(JSONObject().put("v", 2).put("at", cache.at).put("rows", rows).put("lyr", lyrics).toString())
    }

    /** True when YouTube Music hasn't been asked about this song yet, or a miss is old enough to retry. */
    private fun youTubeNeedsLookup(file: File): Boolean {
        val cache = readYouTubeCache(file) ?: return true
        return cache.rows.isEmpty() && System.currentTimeMillis() - cache.at >= MISS_TTL_MS
    }

    private fun youTubeFile(title: String, artist: String) = File(dir, key(title, artist) + ".yt.json")

    // ---- LRCLIB ----------------------------------------------------------------------------

    private fun lrcLibOptions(title: String, artist: String, album: String, durationMs: Long): Outcome {
        val wanted = TrackCleaner.variants(title, artist)
        val records = lrcLibRecords(title, artist, album, durationMs.takeIf { it > 0 }?.div(1000.0))
            .filter { plausible(it, wanted, durationMs) }
        val options = records.mapNotNull { r ->
            val lines = r.syncedLyrics?.let(LrcParser::parse)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val sourceMs = (r.durationSec * 1000).toLong()
            Option(Lyrics.Synced(lines, sourceMs), SOURCE_LRCLIB, "ll:${r.id}", diff(sourceMs, durationMs))
        }
        val plain = records.firstNotNullOfOrNull { it.plainLyrics }
        return Outcome(options, plain, instrumental = options.isEmpty() && plain == null && records.any { it.instrumental })
    }

    /**
     * LRCLIB's search is fuzzy and returns other songs too (same title by someone else). Keep a
     * record when its title is this song's and its artist doesn't clearly contradict: the same
     * artist, names in different scripts (can't be compared), or exactly the same length.
     */
    private fun plausible(r: LrcLibRecord, wanted: List<TrackCleaner.Query>, durationMs: Long): Boolean {
        val first = wanted.firstOrNull() ?: return true
        val sameLength = durationMs > 0 && abs((r.durationSec * 1000).toLong() - durationMs) <= 2_000L
        val sameArtist = first.artist.isBlank() || r.artistName.isBlank() || TitleMatch.sameArtist(r.artistName, first.artist)
        val title = TrackCleaner.cleanTitle(r.trackName)
        if (wanted.none { TitleMatch.sameTitle(title, it.title) }) {
            // A title in another script can't be compared; trust it only with a matching artist or length.
            val otherScript = TitleMatch.isLatinText(title) != TitleMatch.isLatinText(first.title)
            return otherScript && (sameLength || sameArtist && first.artist.isNotBlank())
        }
        return sameArtist || sameLength || TitleMatch.isLatinText(r.artistName) != TitleMatch.isLatinText(first.artist)
    }

    /** Every usable LRCLIB record for a song, from the cache or (when it has no match yet) the network. */
    private fun lrcLibRecords(title: String, artist: String, album: String, durationSec: Double?): List<LrcLibRecord> {
        val file = cacheFile(title, artist)
        val cached = readCache(file)
        if (cached is Cached.Miss) return emptyList()
        val known = (cached as? Cached.Hit)?.candidates.orEmpty()
        if (best(known, durationSec) != null) return known
        // Nothing cached matches this recording's length. If we already searched properly, that's all there is.
        if (cached is Cached.Hit && cached.searched) return known

        val fresh = try {
            lookup(title, artist, album, durationSec)
        } catch (e: IOException) {
            if (known.isNotEmpty()) return known // offline: the closest cached version beats nothing
            throw e
        }
        val all = (known + fresh).distinctBy { it.id }
        writeCache(file, all, searched = durationSec != null)
        return all
    }

    /** True when this song is already cached (hit or recent miss), so prefetching can skip it. */
    fun isCached(title: String, artist: String): Boolean =
        readCache(cacheFile(title, artist)) != null && !youTubeNeedsLookup(youTubeFile(title, artist))

    /**
     * Fetches a queued song's candidates ahead of time (length unknown). Returns true if the
     * network was used, so the caller can pace requests.
     */
    fun prefetch(title: String, artist: String): Boolean {
        val file = cacheFile(title, artist)
        var used = false
        if (youTubeNeedsLookup(youTubeFile(title, artist))) {
            // Two entries: when the first has no lyrics, its twin often does (other spelling or album).
            runCatching { youTubeOptions(title, artist, 0L, tries = 2) }
            used = true
        }
        if (readCache(file) == null) {
            writeCache(file, lookup(title, artist, "", durationSec = null), searched = false)
            used = true
        }
        return used
    }

    /**
     * Usable candidates for a song. With a known length it first asks for the exact recording,
     * then keeps trying query variants until one matches; without (prefetch) it stops at the
     * first variant that finds anything.
     */
    private fun lookup(title: String, artist: String, album: String, durationSec: Double?): List<LrcLibRecord> {
        val seen = LinkedHashMap<Long, LrcLibRecord>()
        val queries = TrackCleaner.queries(title, artist)
        val first = queries.firstOrNull()
        if (first != null && durationSec != null && album.isNotBlank() && first.artist.isNotBlank()) {
            client.get(first.title, first.artist, album, durationSec)?.takeIf(::usable)?.let { seen[it.id] = it }
            if (best(seen.values.toList(), durationSec)?.syncedLyrics != null) return seen.values.toList()
        }
        for (q in queries) {
            val found = client.search(trackName = q.title, artistName = q.artist).filter(::usable)
            found.forEach { seen.putIfAbsent(it.id, it) }
            if (best(found, durationSec) != null) return seen.values.toList()
        }
        first?.let {
            client.search(query = "${it.artist} ${it.title}".trim()).filter(::usable)
                .forEach { r -> seen.putIfAbsent(r.id, r) }
        }
        return seen.values.toList()
    }

    private fun usable(r: LrcLibRecord) = r.syncedLyrics != null || r.plainLyrics != null || r.instrumental

    /** Prefers synced over plain over instrumental, then the closest duration. */
    private fun best(candidates: List<LrcLibRecord>, durationSec: Double?): LrcLibRecord? =
        candidates
            .filter { durationSec == null || abs(it.durationSec - durationSec) <= EXACT_DIFF_MS / 1000.0 }
            .minWithOrNull(
                compareBy<LrcLibRecord>(
                    { if (it.syncedLyrics != null) 0 else if (it.plainLyrics != null) 1 else 2 },
                    { durationSec?.let { d -> abs(it.durationSec - d) } ?: 0.0 },
                )
            )

    private fun key(title: String, artist: String) = sha1("${title.lowercase()}|${artist.lowercase()}")

    private fun cacheFile(title: String, artist: String) = File(dir, key(title, artist) + ".json")

    private fun readCache(file: File): Cached? {
        if (!file.exists()) return null
        return try {
            val o = JSONObject(file.readText())
            when {
                o.optBoolean("notFound") ->
                    if (System.currentTimeMillis() - o.optLong("at") < MISS_TTL_MS) Cached.Miss else null
                o.has("candidates") -> {
                    val arr = o.getJSONArray("candidates")
                    Cached.Hit(List(arr.length()) { LrcLibRecord.fromJson(arr.getJSONObject(it)) }, o.optBoolean("searched"))
                }
                // Older cache files hold a single chosen record.
                else -> Cached.Hit(listOf(LrcLibRecord.fromJson(o)), searched = true)
            }
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    private fun writeCache(file: File, candidates: List<LrcLibRecord>, searched: Boolean) {
        val json = if (candidates.isEmpty()) {
            JSONObject().put("notFound", true).put("at", System.currentTimeMillis())
        } else {
            JSONObject().put("searched", searched).put("candidates", JSONArray(candidates.map { it.toJson() }))
        }
        file.writeText(json.toString())
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "LyricsSource"
        /** Lengths this close are the same recording. */
        private const val EXACT_DIFF_MS = 4_000L
        private const val UNKNOWN = Long.MAX_VALUE
        private const val MISS_TTL_MS = 3L * 24 * 60 * 60 * 1000
        private const val MAX_ALTERNATIVES = 8
        private const val PARALLEL_ROWS = 3
        private const val LEGACY_ID = "legacy"
        private const val ID_TEXT = "text"
        const val PICK_NONE = "none"
        const val PICK_USER = "user"
        const val SOURCE_USER = "Your sync"
        const val SOURCE_HIDDEN = "Hidden"
        const val SOURCE_YOUTUBE = "YouTube Music"
        const val SOURCE_LRCLIB = "LRCLIB"

        /** LRC text for [lines], as saved for user lyrics and uploaded to LRCLIB. */
        fun toLrc(lines: List<LyricLine>): String =
            lines.joinToString("\n") { "[%02d:%02d.%02d]%s".format(it.timeMs / 60_000, it.timeMs / 1000 % 60, it.timeMs / 10 % 100, it.text) }
    }
}
