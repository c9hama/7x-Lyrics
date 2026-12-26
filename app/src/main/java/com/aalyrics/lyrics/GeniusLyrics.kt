package com.aalyrics.lyrics

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Plain-text lyrics from genius.com, used when no source has synced lyrics. It has text for
 * songs the synced databases lack (including some Kurdish artists); the car scrolls it along
 * roughly, and it pre-fills the tap-to-sync editor.
 * Unofficial (search endpoint plus the song's public page). Blocking; call off the main thread.
 */
class GeniusLyrics {
    fun find(title: String, artist: String): String? {
        val variants = TrackCleaner.variants(title, artist)
        val first = variants.firstOrNull() ?: return null
        if (first.artist.isBlank()) return null
        val wanted = variants.map { it.title }.distinct()
        val body = get("$BASE/api/search/multi?q=" + URLEncoder.encode("${first.title} ${first.artist}", "UTF-8")) ?: return null
        val sections = runCatching { JSONObject(body).getJSONObject("response").getJSONArray("sections") }.getOrNull() ?: return null
        for (i in 0 until sections.length()) {
            val section = sections.getJSONObject(i)
            if (section.optString("type") != "song") continue
            val hits = section.optJSONArray("hits") ?: continue
            android.util.Log.d("LyricsSource", "Genius: ${hits.length()} song results")
            for (j in 0 until hits.length()) {
                val song = hits.getJSONObject(j).optJSONObject("result") ?: continue
                val songArtist = song.optJSONObject("primary_artist")?.optString("name").orEmpty()
                // Strict on the title (no transliteration guessing) and the artist must agree.
                if (!TitleMatch.sameArtist(songArtist, first.artist)) continue
                if (wanted.none { TitleMatch.sameTitle(song.optString("title"), it, loose = false) }) continue
                val url = song.optString("url").takeIf { it.startsWith("https://genius.com/") } ?: continue
                return get(url)?.let(::parseLyrics)
            }
        }
        return null
    }

    private fun get(url: String): String? {
        LookupStats.requests.incrementAndGet()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        try {
            return when (conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("Genius HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val BASE = "https://genius.com"
        private const val USER_AGENT = "Mozilla/5.0 7xLyrics (Android Auto lyrics app; https://github.com/c9hama/7x-Lyrics)"
        private val CONTAINER = Regex("""<div[^>]*data-lyrics-container="true"[^>]*>""")
        private val EXCLUDED = Regex("""<div[^>]*data-exclude-from-selection="true"[^>]*>""")
        private val SECTION_LABEL = Regex("""^\[[^\]]*]$""")

        /** Text of every lyrics block on a song page: line breaks kept, section labels like "[Chorus]" dropped. */
        fun parseLyrics(html: String): String? {
            val text = StringBuilder()
            for (m in CONTAINER.findAll(html)) {
                var block = html.substring(m.range.last + 1, divEnd(html, m.range.last + 1))
                // The header (contributors, translations) sits inside the block but isn't lyrics.
                while (true) {
                    val ex = EXCLUDED.find(block) ?: break
                    block = block.removeRange(ex.range.first, (divEnd(block, ex.range.last + 1) + "</div>".length).coerceAtMost(block.length))
                }
                text.append(block.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")).append('\n')
            }
            val lines = unescape(text.toString()).lines().map { it.trim() }.filter { it.isNotEmpty() && !SECTION_LABEL.matches(it) }
            return lines.joinToString("\n").takeIf { lines.size >= 2 }
        }

        /** Index of the `</div>` that closes a div whose content starts at [from]. */
        private fun divEnd(html: String, from: Int): Int {
            var depth = 1
            var i = from
            while (true) {
                val open = html.indexOf("<div", i)
                val close = html.indexOf("</div>", i)
                if (close < 0) return html.length
                if (open in 0 until close) {
                    depth++
                    i = open + 4
                } else {
                    if (--depth == 0) return close
                    i = close + 6
                }
            }
        }

        private fun unescape(s: String): String = s
            .replace(Regex("&#x([0-9a-fA-F]+);")) { String(Character.toChars(it.groupValues[1].toInt(16))) }
            .replace(Regex("&#(\\d+);")) { String(Character.toChars(it.groupValues[1].toInt())) }
            .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
}
