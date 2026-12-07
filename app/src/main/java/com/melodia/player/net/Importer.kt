package com.melodia.player.net

import com.melodia.player.data.SourceTrack
import org.json.JSONObject
import java.io.IOException

/** Hasil mentah baca sumber (sebelum dicocokkan ke YouTube). */
data class RawList(val name: String, val origin: String, val tracks: List<SourceTrack>, val notice: String? = null)

object Importer {

    private val spotifyRegex =
        Regex("(?:open\\.spotify\\.com/(?:intl-[a-zA-Z-]+/)?|spotify:)(playlist|album|track)[/:]([A-Za-z0-9]{10,30})")

    fun isSpotify(s: String) = s.contains("spotify", true)
    fun isYoutube(s: String) = s.contains("youtube.com", true) || s.contains("youtu.be", true)

    // ----------------------------------------------------------------- Spotify

    fun spotify(input: String): RawList {
        var text = input.trim()
        if (!spotifyRegex.containsMatchIn(text) && (text.contains("spotify.link") || text.contains("spotify.app.link"))) {
            text = runCatching { Http.resolveRedirect(text) }.getOrDefault(text)
        }
        val m = spotifyRegex.find(text) ?: throw IOException("Tautan Spotify tidak dikenali")
        val type = m.groupValues[1]
        val id = m.groupValues[2]

        val html = Http.getString("https://open.spotify.com/embed/$type/$id")
        val json = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: throw IOException("Spotify tidak mengembalikan data. Pastikan playlist bersifat publik.")

        val state = JSONObject(json).getJSONObject("props").getJSONObject("pageProps").getJSONObject("state")
        val entity = state.getJSONObject("data").getJSONObject("entity")
        val name = entity.optString("title").ifBlank { entity.optString("name", "Spotify") }
        val out = ArrayList<SourceTrack>()

        val list = entity.optJSONArray("trackList")
        if (list != null) {
            for (i in 0 until list.length()) {
                val t = list.getJSONObject(i)
                val title = t.optString("title")
                if (title.isBlank()) continue
                out += SourceTrack(
                    title = title,
                    artist = t.optString("subtitle").replace('\u00a0', ' '),
                    durationSec = Math.round(t.optLong("duration", 0) / 1000.0),
                )
            }
        } else if (type == "track") {
            val artists = entity.optJSONArray("artists")
            val artist = if (artists != null && artists.length() > 0)
                (0 until artists.length()).joinToString(", ") { artists.getJSONObject(it).optString("name") }
            else entity.optString("subtitle")
            out += SourceTrack(name, artist, Math.round(entity.optLong("duration", 0) / 1000.0))
        }

        var notice: String? = null
        if (type != "track" && out.size >= 100) {
            val more = runCatching { spotifyMore(id, type, state, out.size) }.getOrDefault(emptyList())
            if (more.isNotEmpty()) out += more
            else notice = "Spotify hanya memberi 100 lagu pertama lewat tautan. Untuk playlist lebih besar, " +
                "ekspor ke CSV (exportify.net) lalu impor filenya."
        }
        if (out.isEmpty()) throw IOException("Tidak ada lagu ditemukan. Playlist harus publik (bukan Spotify-editorial privat).")
        return RawList(name, if (type == "album") "Spotify Album" else "Spotify", out, notice)
    }

    /** Lanjutkan paging memakai token anonim dari halaman embed (best-effort). */
    private fun spotifyMore(id: String, type: String, state: JSONObject, offset0: Int): List<SourceTrack> {
        if (type != "playlist") return emptyList()
        val token = state.getJSONObject("settings").getJSONObject("session").getString("accessToken")
        val out = ArrayList<SourceTrack>()
        var offset = offset0
        var guard = 0
        while (guard++ < 40) {
            val body = Http.getString(
                "https://api.spotify.com/v1/playlists/$id/tracks?offset=$offset&limit=100" +
                    "&fields=next,items(track(name,duration_ms,artists(name)))",
                mapOf("Authorization" to "Bearer $token"),
            )
            val o = JSONObject(body)
            val items = o.getJSONArray("items")
            for (i in 0 until items.length()) {
                val tr = items.getJSONObject(i).optJSONObject("track") ?: continue
                val arts = tr.optJSONArray("artists")
                val artist = if (arts == null) "" else (0 until arts.length()).joinToString(", ") { arts.getJSONObject(it).optString("name") }
                out += SourceTrack(tr.optString("name"), artist, Math.round(tr.optLong("duration_ms", 0) / 1000.0))
            }
            if (o.isNull("next") || items.length() == 0) break
            offset += items.length()
        }
        return out
    }

    // ----------------------------------------------------------------- YouTube / YouTube Music

    fun youtube(input: String, onProgress: (Int) -> Unit = {}): RawList {
        val text = input.trim()
        if (YtApi.playlistId(text) != null) {
            val (name, tracks) = YtApi.playlist(text, onProgress)
            if (tracks.isEmpty()) throw IOException("Playlist kosong atau privat.")
            val src = tracks.map { SourceTrack(it.title, it.artist, it.durationSec, direct = it) }
            return RawList(name, "YouTube Music", src)
        }
        val id = YtApi.videoId(text) ?: throw IOException("Tautan YouTube tidak dikenali")
        val t = YtApi.singleVideo(id)
        return RawList(t.title, "YouTube", listOf(SourceTrack(t.title, t.artist, t.durationSec, direct = t)))
    }

    // ----------------------------------------------------------------- Teks / CSV (Exportify, dll.)

    fun text(raw: String, name: String = "Playlist impor"): RawList {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (lines.isEmpty()) throw IOException("Teks kosong")
        val first = lines.lineSequence().first().lowercase()
        val isCsv = first.contains(',') && (first.contains("track name") || first.contains("title") || first.contains("song")) &&
            (first.contains("artist"))
        val tracks = if (isCsv) parseCsv(lines) else parseLines(lines)
        if (tracks.isEmpty()) throw IOException("Tidak ada lagu yang bisa dibaca")
        return RawList(name, if (isCsv) "CSV" else "Teks", tracks)
    }

    private fun parseLines(text: String): List<SourceTrack> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
            val clean = line.replace(Regex("^\\d+[.)]\\s+"), "")
            val parts = clean.split(Regex("\\s+[-–—]\\s+"), limit = 2)
            if (parts.size == 2) SourceTrack(title = parts[1].trim(), artist = parts[0].trim(), fuzzyOrder = true)
            else SourceTrack(title = clean, artist = "", fuzzyOrder = false)
        }

    private fun parseCsv(text: String): List<SourceTrack> {
        val rows = csvRows(text)
        if (rows.size < 2) return emptyList()
        val header = rows[0].map { it.trim().lowercase() }
        fun idx(vararg keys: String) = header.indexOfFirst { h -> keys.any { h.contains(it) } }
        val ti = idx("track name", "title", "song", "name")
        val ai = idx("artist")
        val di = idx("duration")
        if (ti < 0) return emptyList()
        val durIsMs = header.getOrNull(di)?.contains("ms") == true
        return rows.drop(1).mapNotNull { r ->
            val title = r.getOrNull(ti)?.trim().orEmpty()
            if (title.isEmpty()) return@mapNotNull null
            val artist = r.getOrNull(ai)?.trim().orEmpty().replace(";", ", ")
            val dur = r.getOrNull(di)?.trim()?.toDoubleOrNull()?.let { if (durIsMs) it / 1000.0 else it }?.toLong() ?: 0L
            SourceTrack(title, artist, dur)
        }
    }

    private fun csvRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cur = StringBuilder()
        var q = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                q && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> q = !q
                !q && c == ',' -> { row.add(cur.toString()); cur.setLength(0) }
                !q && c == '\n' -> { row.add(cur.toString()); cur.setLength(0); rows.add(row); row = ArrayList() }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); rows.add(row) }
        return rows
    }
}
