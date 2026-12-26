package com.aalyrics.lyrics

import java.text.Normalizer

/**
 * Loose comparison of song titles and artist names. The same song is listed under many
 * spellings ("Qeder", "Qadar - قەدەر", "Boçî hatî", "Bochi Hati"), so exact matching misses
 * entries that do have lyrics.
 */
object TitleMatch {
    private val MARKS = Regex("\\p{Mn}+")
    private val SEPARATORS = Regex("""\s+[-–—|｜/]\s+""")

    /** Lowercase letters and digits only: accents dropped, Arabic and Kurdish letter variants unified. */
    fun fold(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
        val out = StringBuilder(n.length)
        for (ch in n) {
            val c = when (ch) {
                'ك' -> 'ک'
                'ي', 'ى', 'ێ' -> 'ی'
                'ة', 'ە', 'ھ' -> 'ه'
                'ۆ' -> 'و'
                'ڵ' -> 'ل'
                'ڕ' -> 'ر'
                'ı' -> 'i'
                else -> ch
            }
            if (c.isLetterOrDigit()) out.append(c)
        }
        return out.toString()
    }

    private fun isLatin(folded: String) = folded.all { it in 'a'..'z' || it in '0'..'9' }

    /** True when [s] is written in Latin letters (after dropping accents). */
    fun isLatinText(s: String) = isLatin(fold(s))

    /** Consonant skeleton of Latin text, so transliterations agree ("Qadar" = "Qeder", "Boçî" = "Bochi"). */
    fun skeleton(folded: String): String {
        val s = folded.replace("ch", "c").replace("sh", "s").replace("kh", "x").replace("zh", "j")
        val out = StringBuilder()
        for (ch in s) {
            if (ch in "aeiou") continue
            if (out.isNotEmpty() && out.last() == ch) continue
            out.append(ch)
        }
        return out.toString()
    }

    /** The whole title plus each side of "Latin - کوردی" style titles, folded. */
    private fun parts(title: String): List<String> {
        val pieces = title.split(SEPARATORS).map(::fold).filter { it.length >= 3 }
        return (listOf(fold(title)) + pieces).filter { it.isNotEmpty() }.distinct()
    }

    /**
     * True when [a] and [b] name the same song. [loose] also accepts different Latin
     * transliterations; use it only together with another check (same artist and length).
     */
    fun sameTitle(a: String, b: String, loose: Boolean = true): Boolean {
        val pa = parts(a)
        val pb = parts(b)
        return pa.any { x -> pb.any { y -> same(x, y, loose) } }
    }

    private fun same(x: String, y: String, loose: Boolean): Boolean {
        if (x == y) return true
        val (short, long) = if (x.length <= y.length) x to y else y to x
        if (short.length >= 4 && long.contains(short)) return true
        if (!loose || !isLatin(x) || !isLatin(y)) return false
        val sx = skeleton(x)
        val sy = skeleton(y)
        if (sx.length < 3 || sy.length < 3) return false
        return sx == sy || sx == sy + sy || sy == sx + sx
    }

    /** Artist names agree, allowing spelling differences ("Zakaria Abdulla" / "Zakaria Abdullah"). */
    fun sameArtist(a: String, b: String): Boolean {
        val x = fold(a)
        val y = fold(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x.contains(y) || y.contains(x)) return true
        if (!isLatin(x) || !isLatin(y)) return false
        val sx = skeleton(x)
        val sy = skeleton(y)
        return sx.length >= 4 && sy.length >= 4 && (sx.contains(sy) || sy.contains(sx))
    }
}

/**
 * Rough line times for lyrics that have text but no timing, so the car can scroll them along
 * with the song: lines are spread over the song by their length, leaving room for an intro
 * and an outro. Good enough to read along, not to highlight the sung line.
 */
object EstimatedTiming {
    fun spread(text: String, durationMs: Long): List<LyricLine> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || durationMs <= 0) return emptyList()
        val start = (durationMs * 0.07).toLong().coerceIn(4_000L, 25_000L).coerceAtMost(durationMs / 3)
        val end = durationMs - (durationMs * 0.06).toLong().coerceIn(3_000L, 20_000L)
        val weights = lines.map { it.length + 12 }
        val total = weights.sum().toDouble()
        var acc = 0.0
        return lines.mapIndexed { i, line ->
            val at = start + ((end - start) * (acc / total)).toLong()
            acc += weights[i]
            LyricLine(at, line)
        }
    }
}
