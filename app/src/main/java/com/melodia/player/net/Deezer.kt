package com.melodia.player.net

import com.melodia.player.data.SourceTrack
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

data class ArtistItem(val name: String, val picture: String?)

/** Deezer: API publik tanpa kunci. Dipakai untuk tangga lagu, artis populer, dan impor playlist/album. */
object Deezer {
    private const val API = "https://api.deezer.com"
    private const val WORLD = 3155776842L // playlist resmi "Top Worldwide"

    private val link = Regex("deezer\\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(playlist|album)/(\\d+)", RegexOption.IGNORE_CASE)

    @Volatile private var genreIds: Map<String, Long>? = null

    fun isDeezer(s: String) = s.contains("deezer", true)

    private fun get(path: String) = JSONObject(Http.getString("$API$path"))

    private fun parse(arr: JSONArray): List<SourceTrack> = (0 until arr.length()).mapNotNull { i ->
        val t = arr.optJSONObject(i) ?: return@mapNotNull null
        val title = t.optString("title")
        if (title.isBlank()) return@mapNotNull null
        SourceTrack(title, t.optJSONObject("artist")?.optString("name").orEmpty(), t.optLong("duration", 0))
    }

    /** Isi playlist/album (halaman 100 lagu per permintaan). */
    private fun collect(path: String, cap: Int): List<SourceTrack> {
        val out = ArrayList<SourceTrack>()
        var index = 0
        while (out.size < cap && index < 4000) {
            val o = get("$path/tracks?limit=${minOf(100, cap - out.size)}&index=$index")
            val data = o.optJSONArray("data") ?: break
            if (data.length() == 0) break
            out += parse(data)
            if (!o.has("next")) break
            index += data.length()
        }
        return out
    }

    /** Cari playlist resmi "Top <negara>" milik Deezer Charts. */
    private fun chartId(region: String): Long? {
        val title = "Top $region"
        val data = get("/search/playlist?q=${URLEncoder.encode(title, "UTF-8")}&limit=25").optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val p = data.getJSONObject(i)
            val owner = p.optJSONObject("user")?.optString("name").orEmpty()
            if (p.optString("title").equals(title, true) && owner.contains("deezer", true)) return p.getLong("id")
        }
        return null
    }

    /** Tangga lagu: negara bila ada (origin = nama negara), jika tidak dunia (origin kosong). */
    fun top(region: String?): RawList {
        val local = region?.let { runCatching { chartId(it) }.getOrNull() }
        var origin = if (local != null) region.orEmpty() else ""
        var tracks = runCatching { collect("/playlist/${local ?: WORLD}", 50) }.getOrDefault(emptyList())
        if (tracks.isEmpty() && local != null) {
            origin = ""
            tracks = runCatching { collect("/playlist/$WORLD", 50) }.getOrDefault(emptyList())
        }
        if (tracks.isEmpty()) tracks = parse(get("/chart/0/tracks?limit=50").optJSONArray("data") ?: JSONArray())
        if (tracks.isEmpty()) throw IOException("Tangga lagu kosong")
        return RawList("Top", origin, tracks)
    }

    private fun genreId(name: String): Long? {
        val known = genreIds ?: run {
            val data = get("/genre").optJSONArray("data") ?: JSONArray()
            (0 until data.length()).associate { i ->
                val g = data.getJSONObject(i)
                g.optString("name").lowercase() to g.optLong("id")
            }.also { genreIds = it }
        }
        return known[name.lowercase()]
    }

    /** Tangga lagu per genre (nama genre Deezer, mis. "Pop", "Rap/Hip Hop"). */
    fun genreChart(genre: String, limit: Int): List<SourceTrack> {
        val id = genreId(genre) ?: throw IOException("Genre tidak ditemukan: $genre")
        return parse(get("/chart/$id/tracks?limit=$limit").optJSONArray("data") ?: JSONArray())
    }

    /** Artis terpopuler dunia. */
    fun topArtists(limit: Int): List<ArtistItem> {
        val data = get("/chart/0/artists?limit=$limit").optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name")
            if (name.isBlank()) return@mapNotNull null
            val pic = o.optString("picture_big").ifBlank { o.optString("picture_medium") }.ifBlank { null }
            ArtistItem(name, pic)
        }
    }

    /** Impor playlist/album Deezer dari tautan (termasuk tautan pendek). */
    fun fromLink(input: String): RawList {
        var text = input.trim()
        if (!link.containsMatchIn(text)) text = runCatching { Http.resolveRedirect(text) }.getOrDefault(text)
        val m = link.find(text) ?: throw IOException("Tautan Deezer tidak dikenali (pakai tautan playlist atau album)")
        val type = m.groupValues[1].lowercase()
        val id = m.groupValues[2]
        val name = runCatching { get("/$type/$id").optString("title") }.getOrDefault("").ifBlank { "Deezer" }
        val tracks = collect("/$type/$id", 3000)
        if (tracks.isEmpty()) throw IOException("Tidak ada lagu ditemukan. Pastikan playlist bersifat publik.")
        return RawList(name, if (type == "album") "Deezer Album" else "Deezer", tracks)
    }
}
