package com.aalyrics.car.legacy

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Experimental: where the car browser looks videos up.
 *
 * First choice is an Invidious server (an open-source, ad-free front end for YouTube), picked
 * from the public list by uptime and checked to both search and serve a playable video. When
 * none answers in time, [youTubeSearch] is used instead and [AD_SKIP_JS] skips the ads there.
 */
object AdFreeVideo {
    private const val TAG = "AdFreeVideo"
    private const val INSTANCES_URL = "https://api.invidious.io/instances.json?sort_by=health"
    private const val USER_AGENT = "7xLyrics (personal Android Auto lyrics app; 7xdevs.com)"
    private const val TIMEOUT_MS = 4_000
    private const val PICK_BUDGET_MS = 7_000L
    private const val CACHE_MS = 30 * 60 * 1000L

    /** Used when the public list can't be fetched. */
    private val FALLBACK = listOf("inv.nadeko.net", "yewtu.be", "invidious.nerdvpn.de", "invidious.privacyredirect.com")

    private var cached: String? = null
    private var cachedAt = 0L

    fun youTubeSearch(query: String) = "https://m.youtube.com/results?search_query=${enc(query)}"
    fun invidiousSearch(host: String, query: String) = "https://$host/search?q=${enc(query)}"

    /** A working Invidious host, or null to use YouTube. Network; call off the main thread. */
    suspend fun findHost(): String? = withContext(Dispatchers.IO) {
        cached?.takeIf { SystemClock.elapsedRealtime() - cachedAt < CACHE_MS }?.let { return@withContext it }
        val host = withTimeoutOrNull(PICK_BUDGET_MS) {
            val candidates = (runCatching { listHosts() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: FALLBACK).take(8)
            coroutineScope {
                // Check all at once; take the best-ranked one that works.
                candidates.map { h -> async { h.takeIf { works(it) } } }.awaitAll().firstOrNull { it != null }
            }
        }
        Log.i(TAG, "ad-free host: ${host ?: "none, using YouTube"}")
        if (host != null) {
            cached = host
            cachedAt = SystemClock.elapsedRealtime()
        }
        host
    }

    /** Forget the host after it failed to load in the browser. */
    fun markBroken(host: String) {
        if (cached == host) cached = null
    }

    private fun listHosts(): List<String> {
        val list = JSONArray(get(INSTANCES_URL))
        return (0 until list.length()).mapNotNull { i ->
            val entry = list.optJSONArray(i) ?: return@mapNotNull null
            val info = entry.optJSONObject(1) ?: return@mapNotNull null
            // Any public HTTPS server: many switch their API off but their web pages work fine.
            entry.optString(0).takeIf { info.optString("type") == "https" && it.isNotBlank() }
        }
    }

    /**
     * Checks the same web pages the car browser will open: the search page must list videos and
     * a video page must carry a playable stream (many servers are blocked by YouTube).
     */
    private fun works(host: String): Boolean = runCatching {
        val search = get("https://$host/search?q=${enc("music")}")
        val id = Regex("href=\"/watch\\?v=([A-Za-z0-9_-]{11})").find(search)?.groupValues?.get(1) ?: return false
        val watch = get("https://$host/watch?v=$id")
        "<video" in watch && "latest_version?id=" in watch
    }.getOrDefault(false)

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode} from $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Hosts whose requests are ad/tracking only; the car browser answers them with nothing. */
    val AD_HOSTS = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com", "adservice.google.com")

    /**
     * Runs inside YouTube pages: while an ad plays it is muted and jumped to its end, "Skip"
     * buttons are pressed, and promoted cards are removed. Idempotent; safe to inject repeatedly.
     */
    const val AD_SKIP_JS = """
(function () {
  if (window.__x7AdSkip) return;
  window.__x7AdSkip = true;
  var muted = false;
  var resumeUntil = 0;
  setInterval(function () {
    var player = document.querySelector('.html5-video-player, #movie_player');
    var video = document.querySelector('video');
    var ad = (player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'))) ||
      !!document.querySelector('.ytp-ad-player-overlay, .ytp-ad-player-overlay-layout, .ytp-ad-preview-container, .ytp-ad-text, .ytp-ad-badge, .ytp-ad-duration-remaining');
    if (ad && video) {
      if (!video.muted) { video.muted = true; muted = true; }
      if (isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.1) video.currentTime = video.duration;
      resumeUntil = Date.now() + 4000;
    } else if (video) {
      if (muted) { video.muted = false; muted = false; }
      // Skipping leaves the player paused after the break; start the real video.
      if (Date.now() < resumeUntil && video.paused) video.play().catch(function () {});
    }
    document.querySelectorAll('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .ytm-skip-ad-button, button[class*="skip-ad"], button[class*="ad-skip"]').forEach(function (b) { b.click(); });
    document.querySelectorAll('ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ytm-companion-ad-renderer, ad-slot-renderer, ytm-ad-slot-renderer, .ytp-ad-overlay-container').forEach(function (e) { e.remove(); });
  }, 250);
})();
"""
}
