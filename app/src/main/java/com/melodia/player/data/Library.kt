package com.melodia.player.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Penyimpanan lokal: playlist, favorit, unduhan (offline), riwayat putar, dan riwayat pencarian. */
object Library {
    private lateinit var file: File
    private lateinit var cacheDir: File
    lateinit var musicDir: File
        private set
    private val io = Executors.newSingleThreadExecutor()

    val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val liked = MutableStateFlow<List<Track>>(emptyList())
    val downloads = MutableStateFlow<List<Track>>(emptyList())
    /** Terbaru di depan. */
    val history = MutableStateFlow<List<PlayRecord>>(emptyList())
    val searches = MutableStateFlow<List<String>>(emptyList())

    fun init(ctx: Context) {
        musicDir = File(ctx.filesDir, "music").apply { mkdirs() }
        cacheDir = File(ctx.cacheDir, "home").apply { mkdirs() }
        file = File(ctx.filesDir, "library.json")
        if (!file.exists()) return
        val ok = runCatching {
            val o = JSONObject(file.readText())
            playlists.value = o.optJSONArray("playlists").toList { Playlist.fromJson(it) }
            liked.value = o.optJSONArray("liked").toList { Track.fromJson(it) }
            // hanya lagu yang filenya benar-benar ada
            downloads.value = o.optJSONArray("downloads").toList { Track.fromJson(it) }
                .filter { audioFile(it.id).exists() }
            runCatching { history.value = o.optJSONArray("history").toList { PlayRecord.fromJson(it) } }
            val s = o.optJSONArray("searches")
            searches.value = if (s == null) emptyList() else (0 until s.length()).map { s.getString(it) }
        }.isSuccess
        // file rusak: simpan salinan sebelum tersimpan ulang agar playlist tidak hilang permanen
        if (!ok) runCatching { file.copyTo(File(file.parentFile, "library.json.bak"), overwrite = true) }
    }

    private fun <T> JSONArray?.toList(f: (JSONObject) -> T): List<T> =
        if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }

    private fun persist() {
        val snapshot = JSONObject()
            .put("playlists", JSONArray().also { a -> playlists.value.forEach { a.put(it.toJson()) } })
            .put("liked", JSONArray().also { a -> liked.value.forEach { a.put(it.toJson()) } })
            .put("downloads", JSONArray().also { a -> downloads.value.forEach { a.put(it.toJson()) } })
            .put("history", JSONArray().also { a -> history.value.forEach { a.put(it.toJson()) } })
            .put("searches", JSONArray().also { a -> searches.value.forEach { a.put(it) } })
            .toString()
        io.execute {
            // tulis ke file sementara lalu ganti: aplikasi mati di tengah penulisan tidak merusak data
            runCatching {
                val tmp = File(file.parentFile, "library.json.tmp")
                tmp.writeText(snapshot)
                if (!tmp.renameTo(file)) {
                    file.writeText(snapshot)
                    tmp.delete()
                }
            }
        }
    }

    // ---- file helpers
    fun audioFile(id: String) = File(musicDir, "$id.audio")
    fun thumbFile(id: String) = File(musicDir, "$id.jpg")

    fun isDownloaded(id: String) = downloads.value.any { it.id == id } && audioFile(id).exists()

    /** File audio offline bila ada. */
    fun offlineFile(track: Track): File? = if (isDownloaded(track.id)) audioFile(track.id) else null

    /** Model gambar untuk Coil: file lokal bila ada, jika tidak URL. */
    fun artwork(track: Track): Any? {
        val f = thumbFile(track.id)
        return if (f.exists()) f else track.thumb
    }

    fun artworkUri(track: Track): Uri? {
        val f = thumbFile(track.id)
        return if (f.exists()) Uri.fromFile(f) else track.thumb?.let { Uri.parse(it) }
    }

    // ---- cache sementara (tangga lagu, rekomendasi); kedaluwarsa menurut umur file
    fun cacheRead(key: String, maxAgeMs: Long): List<Track>? = runCatching {
        val f = File(cacheDir, "$key.json")
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > maxAgeMs) null
        else JSONArray(f.readText()).let { a -> (0 until a.length()).map { Track.fromJson(a.getJSONObject(it)) } }
            .takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun cacheWrite(key: String, tracks: List<Track>) {
        val text = JSONArray().also { a -> tracks.forEach { a.put(it.toJson()) } }.toString()
        io.execute { runCatching { File(cacheDir, "$key.json").writeText(text) } }
    }

    // ---- riwayat putar & pencarian
    fun recordPlay(t: Track) {
        history.update { list ->
            val old = list.firstOrNull { it.track.id == t.id }
            val rec = PlayRecord(t, (old?.count ?: 0) + 1, System.currentTimeMillis())
            (listOf(rec) + list.filterNot { it.track.id == t.id }).take(300)
        }
        persist()
    }

    fun clearHistory() {
        history.value = emptyList()
        persist()
    }

    fun addSearch(q: String) {
        searches.update { list -> (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(10) }
        persist()
    }

    fun clearSearches() {
        searches.value = emptyList()
        persist()
    }

    // ---- lagu perangkat yang dihapus / diganti namanya
    /** Buang lagu dari favorit, semua playlist, dan riwayat (filenya sudah dihapus). */
    fun forgetTrack(id: String) {
        liked.update { l -> l.filterNot { it.id == id } }
        playlists.update { l -> l.map { p -> p.copy(tracks = p.tracks.filterNot { it.id == id }) } }
        history.update { l -> l.filterNot { it.track.id == id } }
        persist()
    }

    /** Samakan judul lagu perangkat di favorit, playlist, dan riwayat setelah diganti namanya. */
    fun renameLocal(id: String, title: String) {
        fun Track.fix() = if (this.id == id) copy(title = title) else this
        liked.update { l -> l.map { it.fix() } }
        playlists.update { l -> l.map { p -> p.copy(tracks = p.tracks.map { it.fix() }) } }
        history.update { l -> l.map { it.copy(track = it.track.fix()) } }
        persist()
    }

    // ---- playlist
    fun createPlaylist(name: String, tracks: List<Track> = emptyList(), source: String? = null): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.ifBlank { "Playlist baru" }, tracks.distinctBy { it.id }, source)
        playlists.update { it + p }
        persist()
        return p
    }

    fun addToPlaylist(pid: String, tracks: List<Track>): Int {
        var added = 0
        playlists.update { list ->
            list.map { p ->
                if (p.id != pid) p else {
                    val have = p.tracks.map { it.id }.toHashSet()
                    val fresh = tracks.filter { have.add(it.id) }
                    added = fresh.size
                    p.copy(tracks = p.tracks + fresh)
                }
            }
        }
        persist()
        return added
    }

    fun removeFromPlaylist(pid: String, trackId: String) {
        playlists.update { list -> list.map { if (it.id == pid) it.copy(tracks = it.tracks.filterNot { t -> t.id == trackId }) else it } }
        persist()
    }

    fun renamePlaylist(pid: String, name: String) {
        playlists.update { list -> list.map { if (it.id == pid) it.copy(name = name.ifBlank { it.name }) else it } }
        persist()
    }

    fun deletePlaylist(pid: String) {
        playlists.update { list -> list.filterNot { it.id == pid } }
        persist()
    }

    // ---- favorit
    fun isLiked(id: String) = liked.value.any { it.id == id }

    fun toggleLike(track: Track) {
        liked.update { list -> if (list.any { it.id == track.id }) list.filterNot { it.id == track.id } else listOf(track) + list }
        persist()
    }

    // ---- unduhan
    fun markDownloaded(track: Track) {
        downloads.update { list -> list.filterNot { it.id == track.id } + track }
        persist()
    }

    fun removeDownload(id: String) {
        runCatching { audioFile(id).delete() }
        runCatching { thumbFile(id).delete() }
        downloads.update { list -> list.filterNot { it.id == id } }
        persist()
    }
}
