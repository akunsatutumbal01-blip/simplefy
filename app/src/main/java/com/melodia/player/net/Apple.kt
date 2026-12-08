package com.melodia.player.net

import com.melodia.player.data.SourceTrack
import org.json.JSONObject

/** Tangga lagu Apple Music per negara (RSS resmi Apple, tanpa kunci). */
object AppleCharts {
    private val hosts = listOf("https://rss.marketingtools.apple.com", "https://rss.applemarketingtools.com")

    /** Lagu paling sering diputar di negara [cc] (kode 2 huruf). Kosong bila tidak tersedia. */
    fun mostPlayed(cc: String, limit: Int = 50): List<SourceTrack> {
        for (host in hosts) {
            try {
                val results = JSONObject(Http.getString("$host/api/v2/${cc.lowercase()}/music/most-played/$limit/songs.json"))
                    .getJSONObject("feed").optJSONArray("results") ?: continue
                val out = (0 until results.length()).mapNotNull { i ->
                    val o = results.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("name")
                    if (name.isBlank()) null else SourceTrack(name, o.optString("artistName"))
                }
                if (out.isNotEmpty()) return out
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }
}
