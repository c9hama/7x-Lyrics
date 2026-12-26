package com.aalyrics.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMatchTest {
    @Test
    fun `transliterations of the same Kurdish title match`() {
        assertTrue(TitleMatch.sameTitle("Qadar", "Qeder"))
        assertTrue(TitleMatch.sameTitle("Bochi Hati", "Bochî Hatî"))
        assertTrue(TitleMatch.sameTitle("Boçî hatî", "Boche Hati"))
        assertTrue(TitleMatch.sameTitle("Demawa", "Dêmewe Dêmewe"))
    }

    @Test
    fun `two-script titles match either side`() {
        assertTrue(TitleMatch.sameTitle("Qadar - قەدەر", "Qeder"))
        assertTrue(TitleMatch.sameTitle("Boche Hati - بۆچی هاتی", "بۆچی هاتی"))
        // Arabic and Kurdish keyboards write the same letters with different code points.
        assertTrue(TitleMatch.sameTitle("قەدەر", "قهدهر"))
    }

    @Test
    fun `different songs do not match`() {
        assertFalse(TitleMatch.sameTitle("Qeder", "Gullê"))
        assertFalse(TitleMatch.sameTitle("Paper Boats", "Other Song"))
        assertFalse(TitleMatch.sameTitle("Hiwa", "Hawar"))
    }

    @Test
    fun `strict matching ignores transliteration guesses`() {
        assertFalse(TitleMatch.sameTitle("Qadar", "Qeder", loose = false))
        assertTrue(TitleMatch.sameTitle("Dêmewe Dêmewe", "Demewe Demewe", loose = false))
        assertTrue(TitleMatch.sameTitle("Hiwa Magri", "Hiwa", loose = false))
    }

    @Test
    fun `artist spellings match`() {
        assertTrue(TitleMatch.sameArtist("Zakaria Abdullah", "Zakaria Abdulla"))
        assertTrue(TitleMatch.sameArtist("Müslüm Gürses", "Muslum Gurses"))
        assertFalse(TitleMatch.sameArtist("Zakaria Abdulla", "Ardalan Bakr"))
    }

    @Test
    fun `variants split tight artist-song titles and two-script titles`() {
        val tight = TrackCleaner.variants("Zakaria Abdullah-bochi hati", "Zakaria Abdullah")
        assertEquals("bochi hati", tight.first().title)
        val both = TrackCleaner.variants("Qadar - قەدەر", "Zakaria Abdulla").map { it.title }
        assertTrue("Qadar" in both && "قەدەر" in both)
    }

    @Test
    fun `matching keeps every spelling of the song and drops other songs`() {
        val rows = listOf(
            YouTubeMusicLyrics.Row("a", "Qeder", "Zakaria Abdulla", 380_000),
            YouTubeMusicLyrics.Row("b", "Qadar - قەدەر", "Zakaria Abdulla", 380_000),
            YouTubeMusicLyrics.Row("c", "Gullê", "Zakaria Abdulla", 338_000),
        )
        val wanted = TrackCleaner.variants("Qadar - قەدەر", "Zakaria Abdulla").map { it.title }.distinct()
        assertEquals(listOf("a", "b"), YouTubeMusicLyrics.matching(rows, wanted).map { it.videoId })
    }

    @Test
    fun `unsynced text is spread over the song in order`() {
        val lines = EstimatedTiming.spread("one\n\ntwo two two\nthree", 200_000)
        assertEquals(listOf("one", "two two two", "three"), lines.map { it.text })
        assertTrue(lines.first().timeMs in 4_000..25_000)
        assertTrue(lines.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs })
        assertTrue(lines.last().timeMs < 200_000)
        assertTrue(EstimatedTiming.spread("text", 0).isEmpty())
    }

    @Test
    fun `LRCLIB challenge is solved like LRCGET does`() {
        // A target of 00 0f ff... needs a hash starting with a zero byte then a small one.
        val target = "000fffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
        val nonce = LrcLibClient.solveChallenge("prefix", target)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("prefix$nonce".toByteArray())
        assertEquals(0, hash[0].toInt())
        assertTrue((hash[1].toInt() and 0xff) <= 0x0f)
        // No smaller number works.
        val targetBytes = ByteArray(32) { target.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        assertTrue((0 until nonce.toLong()).none { n ->
            LrcLibClient.meetsTarget(java.security.MessageDigest.getInstance("SHA-256").digest("prefix$n".toByteArray()), targetBytes)
        })
    }

    @Test
    fun `Genius page text keeps line breaks and drops headers and section labels`() {
        val html = """
            <div data-lyrics-container="true" class="x"><div data-exclude-from-selection="true" class="h"><button><span>1 Contributor</span></button><div>Qeder Lyrics</div></div>[Verse 1]<br/>First line &amp; more<br/><a href="/1"><span>Second line</span></a><br/></div>
            <div class="ad">ad</div>
            <div data-lyrics-container="true" class="x">[Chorus]<br>Third line</div>
        """.trimIndent()
        assertEquals("First line & more\nSecond line\nThird line", GeniusLyrics.parseLyrics(html))
    }
}
