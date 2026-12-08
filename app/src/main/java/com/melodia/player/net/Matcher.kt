package com.melodia.player.net

import com.melodia.player.data.ImportItem
import com.melodia.player.data.MatchStatus
import com.melodia.player.data.SourceTrack
import com.melodia.player.data.Track
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pencocokan lagu Spotify/Deezer/teks -> YouTube Music secara akurat.
 * Skor = kemiripan judul (45%) + artis (25%) + durasi (30%) - penalti versi lain (live, cover, remix, dst).
 */
object Matcher {
    const val CONFIDENT = 0.78
    const val UNCERTAIN = 0.55

    private val marks = Regex("\\p{M}+")
    private val nonWord = Regex("[^\\p{L}\\p{N}]+")

    private val noise = setOf(
        "official", "video", "audio", "lyrics", "lyric", "hd", "hq", "mv", "music", "visualizer",
        "topic", "explicit", "full", "song", "version", "remastered", "remaster", "the", "a", "an",
    )

    private val bad = listOf(
        "live", "cover", "karaoke", "instrumental", "remix", "sped up", "speed up", "slowed",
        "reverb", "8d", "nightcore", "acoustic", "mashup", "tribute", "bass boosted", "reaction",
        "tutorial", "lesson", "lofi", "lo fi", "piano version", "slowed down", "extended", "mix",
    )

    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")

    fun tokens(s: String): List<String> =
        fold(s).replace("&", " and ").replace(nonWord, " ").trim().split(' ').filter { it.isNotEmpty() }

    private fun coreTitle(t: String): String {
        var s = t
        s = s.replace(Regex("[\\(\\[\\{][^\\)\\]\\}]*[\\)\\]\\}]"), " ")
        s = s.replace(
            Regex("\\s[-–—]\\s.*(remaster|version|edit|mix|from|live|mono|stereo|single|radio).*$", RegexOption.IGNORE_CASE),
            " ",
        )
        s = s.replace(Regex("\\b(feat|ft|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE), " ")
        return s
    }

    /** Judul tanpa embel-embel (kurung, feat., remaster). */
    fun cleanTitle(t: String): String = coreTitle(t).trim().ifEmpty { t }

    private fun coreTokens(t: String): List<String> = tokens(coreTitle(t)).filterNot { it in noise }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private fun sim(ta: List<String>, tb: List<String>): Double {
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val ja = ta.joinToString(" ")
        val jb = tb.joinToString(" ")
        if (ja == jb) return 1.0
        val setB = tb.toSet()
        val common = ta.toSet().count { it in setB }
        val dice = 2.0 * common / (ta.toSet().size + setB.size)
        val lev = 1.0 - levenshtein(ja, jb).toDouble() / max(ja.length, jb.length)
        return 0.6 * dice + 0.4 * lev
    }

    private fun titleScore(srcTitle: String, srcArtists: List<String>, cand: Track): Double {
        val ta = coreTokens(srcTitle)
        val tb = coreTokens(cand.title)
        var best = sim(ta, tb)
        // Judul video sering berbentuk "Artis - Judul": buang token artis lalu bandingkan lagi
        val artistTokens = srcArtists.flatMap { tokens(it) }.toSet()
        val stripped = tb.filterNot { it in artistTokens }
        if (stripped.isNotEmpty() && stripped.size != tb.size) best = max(best, sim(ta, stripped))
        return best
    }

    private fun artistScore(srcArtists: List<String>, cand: Track): Double {
        if (srcArtists.isEmpty()) return 0.5
        val ca = tokens(cand.artist).toSet()
        val ct = tokens(cand.title).toSet()
        var best = 0.0
        for (a in srcArtists) {
            val at = tokens(a)
            if (at.isEmpty()) continue
            val inA = at.count { it in ca }.toDouble() / at.size
            val inT = at.count { it in ct }.toDouble() / at.size * 0.8
            best = max(best, max(inA, inT))
        }
        return best
    }

    private fun durationScore(src: Long, cand: Long): Double {
        if (src <= 0 || cand <= 0) return 0.3
        val d = abs(src - cand)
        return when {
            d <= 2 -> 1.0
            d <= 5 -> 0.8
            d <= 10 -> 0.4
            d <= 20 -> 0.0
            d <= 45 -> -0.5
            else -> -1.0
        }
    }

    /** Penalti bila kandidat versi lain (live/remix/...) yang tidak diminta, atau versi biasa padahal diminta versi khusus. */
    private fun badPenalty(src: SourceTrack, cand: Track): Double {
        val srcText = " " + tokens(src.title + " " + src.artist).joinToString(" ") + " "
        val candText = " " + tokens(cand.title).joinToString(" ") + " "
        var p = 0.0
        for (w in bad) {
            val needle = " " + w + " "
            val inCand = candText.contains(needle)
            val inSrc = srcText.contains(needle)
            if (inCand && !inSrc) p += 0.25 else if (inSrc && !inCand) p += 0.2
        }
        return min(p, 0.6)
    }

    private fun scoreOne(title: String, artists: List<String>, src: SourceTrack, cand: Track): Double {
        val t = titleScore(title, artists, cand)
        val a = artistScore(artists, cand)
        val d = durationScore(src.durationSec, cand.durationSec)
        var s = 0.45 * t + 0.25 * a + 0.30 * d - badPenalty(src, cand)
        if (artists.isNotEmpty() && a < 0.5) s = min(s, 0.68) // artis tidak cocok -> tidak pernah "yakin"
        if (t < 0.5) s = min(s, 0.5)                          // judul beda jauh -> tolak
        return s
    }

    fun score(src: SourceTrack, cand: Track): Double {
        var s = scoreOne(src.title, src.artists(), src, cand)
        if (src.fuzzyOrder && src.artist.isNotBlank()) {
            // "Judul - Artis" terbalik
            s = max(s, scoreOne(src.artist, SourceTrack("", src.title).artists().ifEmpty { listOf(src.title) }, src, cand))
        }
        return s
    }

    fun status(score: Double) = when {
        score >= CONFIDENT -> MatchStatus.CONFIDENT
        score >= UNCERTAIN -> MatchStatus.UNCERTAIN
        else -> MatchStatus.NONE
    }

    /** Cari sekali lagi bila gagal (jaringan/limit). null = tetap gagal. */
    private fun safeSearch(query: String, filter: String): List<Track>? {
        for (attempt in 0..1) {
            try {
                return YtApi.search(query, filter)
            } catch (e: Exception) {
                if (attempt == 0) Thread.sleep(700)
            }
        }
        return null
    }

    /**
     * Cari kandidat terbaik. Blocking – panggil dari thread IO.
     * [stopAt]: berhenti mencari begitu skor sudah setinggi ini (tangga lagu tanpa durasi memakai nilai lebih rendah).
     */
    fun match(src: SourceTrack, stopAt: Double = 0.88): ImportItem {
        src.direct?.let { return ImportItem(src, it, 1.0, MatchStatus.EXACT) }

        val artists = src.artists()
        val a1 = artists.firstOrNull().orEmpty()
        val core = cleanTitle(src.title)

        val plans: List<Pair<String, String>> = buildList {
            add("${src.title} $a1".trim() to YtApi.SONGS)
            add("$a1 $core".trim() to YtApi.SONGS)
            add("${src.title} $a1".trim() to YtApi.VIDEOS) // versi khusus (remix/live) sering hanya ada sebagai video
            add("$core $a1 official audio".trim() to YtApi.VIDEOS)
            if (src.fuzzyOrder) add("${src.artist} ${src.title}".trim() to YtApi.SONGS)
        }

        var best: Track? = null
        var bestScore = -1.0
        var failures = 0
        val seen = HashSet<String>()
        for ((query, filter) in plans) {
            val results = safeSearch(query, filter)
            if (results == null) { failures++; continue }
            for (c in results) {
                if (!seen.add(c.id)) continue
                var s = score(src, c)
                if (filter == YtApi.SONGS) s += 0.03 // versi audio resmi YouTube Music lebih disukai
                if (s > bestScore) { bestScore = s; best = c }
            }
            if (bestScore >= stopAt) break
        }
        val st = status(bestScore)
        val failed = best == null && failures > 0
        return ImportItem(src, if (st == MatchStatus.NONE) null else best, bestScore.coerceIn(0.0, 1.0), st, failed)
    }
}
