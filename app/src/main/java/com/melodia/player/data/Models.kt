package com.melodia.player.data

import org.json.JSONArray
import org.json.JSONObject

/** Satu lagu. id = ID video YouTube, atau "local:<id>" untuk lagu di perangkat. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val thumb: String?,
    val localUri: String? = null,
) {
    val isLocal: Boolean get() = id.startsWith("local:")

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("artist", artist)
        .put("dur", durationSec)
        .put("thumb", thumb ?: JSONObject.NULL)
        .put("local", localUri ?: JSONObject.NULL)

    companion object {
        private fun JSONObject.str(k: String): String? = if (isNull(k)) null else getString(k)

        fun fromJson(o: JSONObject) = Track(
            id = o.getString("id"),
            title = o.optString("title", ""),
            artist = o.optString("artist", ""),
            durationSec = o.optLong("dur", 0),
            thumb = o.str("thumb"),
            localUri = o.str("local"),
        )
    }
}

/** Catatan putar: berapa kali lagu diputar dan kapan terakhir (untuk beranda & rekomendasi). */
data class PlayRecord(val track: Track, val count: Int, val last: Long) {
    fun toJson(): JSONObject = JSONObject().put("track", track.toJson()).put("n", count).put("t", last)

    companion object {
        fun fromJson(o: JSONObject) =
            PlayRecord(Track.fromJson(o.getJSONObject("track")), o.optInt("n", 1), o.optLong("t", 0))
    }
}

data class Playlist(
    val id: String,
    val name: String,
    val tracks: List<Track>,
    val source: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("source", source ?: JSONObject.NULL)
        .put("tracks", JSONArray().also { a -> tracks.forEach { a.put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Playlist {
            val arr = o.optJSONArray("tracks") ?: JSONArray()
            return Playlist(
                id = o.getString("id"),
                name = o.optString("name", "Playlist"),
                tracks = (0 until arr.length()).map { Track.fromJson(arr.getJSONObject(it)) },
                source = if (o.isNull("source")) null else o.getString("source"),
            )
        }
    }
}

/** Lagu mentah dari sumber impor (Spotify / Deezer / teks / CSV / YouTube). */
data class SourceTrack(
    val title: String,
    val artist: String,
    val durationSec: Long = 0,
    /** Jika sudah pasti (mis. dari playlist YouTube) tidak perlu dicari lagi. */
    val direct: Track? = null,
    /** Untuk impor teks "A - B": urutan artis/judul bisa terbalik. */
    val fuzzyOrder: Boolean = false,
) {
    fun artists(): List<String> =
        artist.split(Regex("\\s*(?:,|;|&|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}

enum class MatchStatus { EXACT, CONFIDENT, UNCERTAIN, NONE }

data class ImportItem(
    val source: SourceTrack,
    val match: Track?,
    val score: Double,
    val status: MatchStatus,
    /** true bila pencarian gagal karena jaringan (bukan karena lagunya tidak ada). */
    val failed: Boolean = false,
)

data class ImportJob(
    val name: String,
    val origin: String,
    val items: List<ImportItem>,
    val notice: String? = null,
)
