package com.melodia.player.net

import com.melodia.player.data.Track
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class LyricLine(val ms: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

/** Lirik dari LRCLIB (gratis, tanpa kunci). Hasil dipilih berdasarkan kecocokan durasi (maks. 5 detik). */
object LyricsApi {
    private val cache = ConcurrentHashMap<String, Lyrics>()
    private val stamp = Regex("^\\[(\\d+):(\\d+(?:\\.\\d+)?)](.*)$")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun JSONObject.text(k: String): String = if (isNull(k)) "" else optString(k)

    fun get(t: Track): Lyrics? {
        cache[t.id]?.let { return it }
        val title = Matcher.cleanTitle(t.title)
        val artist = t.artist.split(Regex("\\s*[,&]\\s*")).firstOrNull().orEmpty()
        val found = search("track_name=${enc(title)}&artist_name=${enc(artist)}", t)
            ?: search("q=${enc("$title $artist".trim())}", t)
        if (found != null) cache[t.id] = found
        return found
    }

    private fun search(query: String, t: Track): Lyrics? {
        val arr = JSONArray(Http.getString("https://lrclib.net/api/search?$query"))
        var best: Lyrics? = null
        var bestKey = Double.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val d = o.optDouble("duration", 0.0)
            val gap = if (t.durationSec > 0 && d > 0) abs(d - t.durationSec) else 0.0
            if (gap > 5) continue
            val synced = o.text("syncedLyrics")
            val plain = o.text("plainLyrics")
            val l = (if (synced.isNotBlank()) parseSynced(synced) else null)
                ?: plainLyrics(plain)
                ?: continue
            val key = gap + if (l.synced) 0.0 else 100.0 // sinkron lebih disukai, lalu durasi terdekat
            if (key < bestKey) { best = l; bestKey = key }
        }
        return best
    }

    private fun plainLyrics(text: String): Lyrics? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { LyricLine(0, it) }
        return if (lines.isEmpty()) null else Lyrics(lines, false)
    }

    private fun parseSynced(text: String): Lyrics? {
        val lines = text.lines().mapNotNull { raw ->
            val m = stamp.find(raw.trim()) ?: return@mapNotNull null
            val txt = m.groupValues[3].trim()
            if (txt.isEmpty()) return@mapNotNull null
            val sec = m.groupValues[1].toLong() * 60 + m.groupValues[2].toDouble()
            LyricLine((sec * 1000).toLong(), txt)
        }
        return if (lines.size >= 3) Lyrics(lines.sortedBy { it.ms }, true) else null
    }
}
