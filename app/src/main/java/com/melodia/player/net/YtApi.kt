package com.melodia.player.net

import com.melodia.player.data.Track
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.MediaFormat
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Semua akses ke YouTube / YouTube Music lewat NewPipeExtractor. */
object YtApi {
    const val SONGS = YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
    const val MUSIC_VIDEOS = YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS
    const val VIDEOS = YoutubeSearchQueryHandlerFactory.VIDEOS

    @Volatile private var ready = false
    private val yt get() = ServiceList.YouTube

    @Synchronized
    fun init() {
        if (ready) return
        NewPipe.init(NPDownloader(), Localization("en", "US"), ContentCountry("US"))
        ready = true
    }

    private data class Cached(val url: String, val expires: Long)
    private val urlCache = ConcurrentHashMap<String, Cached>()

    private val idRegex = Regex("(?:v=|youtu\\.be/|/shorts/|/embed/)([A-Za-z0-9_-]{11})")

    fun invalidate(videoId: String) { urlCache.remove(videoId) }

    fun videoId(url: String): String? = idRegex.find(url)?.groupValues?.get(1)

    private fun cleanArtist(s: String?): String =
        (s ?: "").replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "").trim()

    private fun hiRes(url: String?): String? =
        url?.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")

    private fun toTrack(item: StreamInfoItem): Track? {
        val id = videoId(item.url) ?: return null
        val thumb = hiRes(item.thumbnails.maxByOrNull { it.height }?.url)
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        return Track(
            id = id,
            title = item.name.orEmpty(),
            artist = cleanArtist(item.uploaderName),
            durationSec = item.duration.coerceAtLeast(0),
            thumb = thumb,
        )
    }

    /** Cari lagu. filter = SONGS (YouTube Music), MUSIC_VIDEOS, atau VIDEOS. */
    fun search(query: String, filter: String = SONGS): List<Track> {
        init()
        val handler = yt.searchQHFactory.fromQuery(query, listOf(filter), "")
        val info = SearchInfo.getInfo(yt, handler)
        return info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { toTrack(it) }
    }

    /** Pencarian untuk layar Cari: lagu (atau video musik), tanpa duplikat judul+artis. */
    fun searchTracks(query: String, videos: Boolean): List<Track> {
        val main = search(query, if (videos) MUSIC_VIDEOS else SONGS)
        val list = main.ifEmpty { search(query, VIDEOS) }
        return list.filter { it.durationSec <= 1800 }.distinctBy { Matcher.fold(it.title + "|" + it.artist) }
    }

    /** Saran pencarian (autocomplete) dari YouTube. */
    fun suggest(query: String): List<String> {
        init()
        return yt.suggestionExtractor.suggestionList(query).take(8)
    }

    /** Radio YouTube (mix) dari satu lagu: lagu-lagu yang mirip. */
    fun radio(videoId: String): List<Track> {
        init()
        val info = PlaylistInfo.getInfo(yt, "https://www.youtube.com/watch?v=$videoId&list=RD$videoId")
        return info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { toTrack(it) }
            .filter { it.id != videoId && it.durationSec in 60..720 }
            .distinctBy { it.id }
    }

    /** Lagu mirip: radio dulu; kalau gagal, lagu-lagu lain dari artis yang sama. */
    fun similar(seed: Track): List<Track> {
        val viaRadio = runCatching { radio(seed.id) }.getOrDefault(emptyList())
        val list = viaRadio.ifEmpty {
            runCatching { search(seed.artist.ifBlank { seed.title }, SONGS) }.getOrDefault(emptyList())
        }
        return list.filter { it.id != seed.id }.distinctBy { it.id }.take(20)
    }

    fun playlistId(input: String): String? =
        Regex("[?&]list=([A-Za-z0-9_-]+)").find(input)?.groupValues?.get(1)

    /** Ambil seluruh isi playlist YouTube / YouTube Music. */
    fun playlist(input: String, onProgress: (Int) -> Unit = {}): Pair<String, List<Track>> {
        init()
        val id = playlistId(input) ?: throw IOException("Tautan playlist YouTube tidak valid")
        val url = "https://www.youtube.com/playlist?list=$id"
        val info = PlaylistInfo.getInfo(yt, url)
        val out = ArrayList<Track>()
        info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNullTo(out) { toTrack(it) }
        onProgress(out.size)
        var page = info.nextPage
        var guard = 0
        while (page != null && guard++ < 60) {
            val more = PlaylistInfo.getMoreItems(yt, url, page)
            more.items.filterIsInstance<StreamInfoItem>().mapNotNullTo(out) { toTrack(it) }
            onProgress(out.size)
            page = more.nextPage
        }
        val name = info.name?.takeIf { it.isNotBlank() } ?: "Playlist YouTube"
        return name to out.distinctBy { it.id }
    }

    fun singleVideo(id: String): Track {
        init()
        val info = StreamInfo.getInfo(yt, "https://www.youtube.com/watch?v=$id")
        return Track(
            id = id,
            title = info.name.orEmpty(),
            artist = cleanArtist(info.uploaderName),
            durationSec = info.duration.coerceAtLeast(0),
            thumb = hiRes(info.thumbnails.maxByOrNull { it.height }?.url) ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        )
    }

    /** URL audio langsung (di-cache ±3 jam). Memilih kualitas terbaik, utamakan M4A/AAC. */
    fun streamUrl(videoId: String, forceRefresh: Boolean = false): String {
        init()
        val now = System.currentTimeMillis()
        if (!forceRefresh) urlCache[videoId]?.let { if (it.expires > now) return it.url }

        val url = try {
            fromNewPipe(videoId)
        } catch (e: Exception) {
            fromPiped(videoId) ?: throw IOException(
                "Gagal mengambil audio: ${e.message ?: e.javaClass.simpleName}", e,
            )
        }
        urlCache[videoId] = Cached(url, now + 3 * 60 * 60 * 1000L)
        return url
    }

    private fun fromNewPipe(videoId: String): String {
        val info = StreamInfo.getInfo(yt, "https://www.youtube.com/watch?v=$videoId")
        val candidates: List<AudioStream> = info.audioStreams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl
        }
        val best = candidates.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
            ?: candidates.maxByOrNull { it.averageBitrate }
            ?: throw IOException("Tidak ada stream audio untuk $videoId")
        return best.content
    }

    private val pipedHosts = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
    )

    /** Cadangan bila NewPipe diblokir/gagal. */
    private fun fromPiped(videoId: String): String? {
        for (host in pipedHosts) {
            try {
                val json = org.json.JSONObject(Http.getString("$host/streams/$videoId"))
                val arr = json.getJSONArray("audioStreams")
                var bestUrl: String? = null
                var bestRate = -1
                var bestIsM4a = false
                for (i in 0 until arr.length()) {
                    val a = arr.getJSONObject(i)
                    val m4a = a.optString("format").contains("M4A", true) || a.optString("mimeType").contains("mp4")
                    val rate = a.optInt("bitrate")
                    if ((m4a && !bestIsM4a) || (m4a == bestIsM4a && rate > bestRate)) {
                        bestUrl = a.optString("url"); bestRate = rate; bestIsM4a = m4a
                    }
                }
                if (!bestUrl.isNullOrBlank()) return bestUrl
            } catch (_: Exception) {
            }
        }
        return null
    }
}
