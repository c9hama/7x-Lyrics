package com.aalyrics.lyrics

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LrcLibRecord(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val durationSec: Double,
    val instrumental: Boolean,
    val plainLyrics: String?,
    val syncedLyrics: String?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("trackName", trackName)
        .put("artistName", artistName)
        .put("duration", durationSec)
        .put("instrumental", instrumental)
        .put("plainLyrics", plainLyrics ?: JSONObject.NULL)
        .put("syncedLyrics", syncedLyrics ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = LrcLibRecord(
            id = o.optLong("id"),
            trackName = o.nullableString("trackName").orEmpty(),
            artistName = o.nullableString("artistName").orEmpty(),
            durationSec = o.optDouble("duration", 0.0),
            instrumental = o.optBoolean("instrumental"),
            plainLyrics = o.nullableString("plainLyrics"),
            syncedLyrics = o.nullableString("syncedLyrics"),
        )

        private fun JSONObject.nullableString(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    }
}

/** LRCLIB answered with an error; 429/503 mean "slow down", optionally with a Retry-After. */
class LrcLibHttpException(val code: Int, val retryAfterSec: Int?) : IOException("LRCLIB HTTP $code") {
    val isRateLimit get() = code == 429 || code == 503
}

/** Minimal blocking client for https://lrclib.net. Call from a background thread. */
class LrcLibClient(private val baseUrl: String = "https://lrclib.net") {

    fun search(trackName: String? = null, artistName: String? = null, query: String? = null): List<LrcLibRecord> {
        val params = buildList {
            query?.let { add("q" to it) }
            trackName?.let { add("track_name" to it) }
            artistName?.takeIf { it.isNotBlank() }?.let { add("artist_name" to it) }
        }
        val qs = params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        LookupStats.requests.incrementAndGet()
        val conn = URL("$baseUrl/api/search?$qs").openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (conn.responseCode != 200) {
                throw LrcLibHttpException(conn.responseCode, conn.getHeaderField("Retry-After")?.toIntOrNull())
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            // Mobile networks sometimes answer with a portal or truncated page instead of JSON;
            // treat that like a network failure rather than letting a JSONException escape.
            try {
                val arr = JSONArray(body)
                return List(arr.length()) { LrcLibRecord.fromJson(arr.getJSONObject(it)) }
            } catch (e: JSONException) {
                throw IOException("LRCLIB returned an unexpected response", e)
            }
        } finally {
            conn.disconnect()
        }
    }

    /** The record for this exact recording (title, artist, album and length), or null if LRCLIB has none. */
    fun get(trackName: String, artistName: String, albumName: String, durationSec: Double): LrcLibRecord? {
        val qs = listOf("track_name" to trackName, "artist_name" to artistName, "album_name" to albumName, "duration" to durationSec.toInt().toString())
            .joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        LookupStats.requests.incrementAndGet()
        val conn = URL("$baseUrl/api/get?$qs").openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode != 200) throw LrcLibHttpException(conn.responseCode, conn.getHeaderField("Retry-After")?.toIntOrNull())
            return try {
                LrcLibRecord.fromJson(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
            } catch (e: JSONException) {
                throw IOException("LRCLIB returned an unexpected response", e)
            }
        } finally {
            conn.disconnect()
        }
    }

    /** What [publish] needs; see https://lrclib.net/docs ("Publish a new lyrics"). */
    data class Upload(val trackName: String, val artistName: String, val albumName: String, val durationSec: Int, val plainLyrics: String, val syncedLyrics: String)

    /**
     * Publishes lyrics to LRCLIB's public database (anonymous). Each upload needs a one-time
     * token: ask for a challenge, then find a nonce whose SHA-256 with the prefix is below the
     * target (takes a few seconds to a minute of CPU). Throws IOException with LRCLIB's message
     * when it refuses.
     */
    fun publish(upload: Upload) {
        val challenge = JSONObject(post("/api/request-challenge", null, null))
        val prefix = challenge.getString("prefix")
        val nonce = solveChallenge(prefix, challenge.getString("target"))
        val body = JSONObject()
            .put("trackName", upload.trackName).put("artistName", upload.artistName).put("albumName", upload.albumName)
            .put("duration", upload.durationSec).put("plainLyrics", upload.plainLyrics).put("syncedLyrics", upload.syncedLyrics)
        post("/api/publish", body.toString(), "$prefix:$nonce")
    }

    private fun post(path: String, body: String?, token: String?): String {
        val conn = URL("$baseUrl$path").openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.requestMethod = "POST"
        conn.setRequestProperty("User-Agent", USER_AGENT)
        token?.let { conn.setRequestProperty("X-Publish-Token", it) }
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write((body ?: "").toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                throw IOException(message ?: "LRCLIB HTTP $code")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /**
         * LRCLIB's proof of work, as in LRCGET's challenge_solver.rs: the smallest number whose
         * SHA-256 of "prefix + number" is not above [targetHex], compared byte by byte.
         */
        fun solveChallenge(prefix: String, targetHex: String): String {
            val target = ByteArray(targetHex.length / 2) { targetHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var nonce = 0L
            while (true) {
                val hash = digest.digest("$prefix$nonce".toByteArray())
                if (meetsTarget(hash, target)) return nonce.toString()
                nonce++
            }
        }

        fun meetsTarget(hash: ByteArray, target: ByteArray): Boolean {
            if (hash.size != target.size) return false
            for (i in 0 until hash.size - 1) {
                val h = hash[i].toInt() and 0xff
                val t = target[i].toInt() and 0xff
                if (h > t) return false
                if (h < t) break
            }
            return true
        }

        const val USER_AGENT = "7xLyrics/0.0.10 (Android Auto lyrics app; https://github.com/c9hama/7x-Lyrics)"
    }
}
