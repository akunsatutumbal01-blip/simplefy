package com.melodia.player.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.melodia.player.MelodiaApp
import com.melodia.player.data.ImportItem
import com.melodia.player.data.ImportJob
import com.melodia.player.data.Library
import com.melodia.player.data.LocalMusic
import com.melodia.player.data.MatchStatus
import com.melodia.player.data.SourceTrack
import com.melodia.player.data.Track
import com.melodia.player.download.DownloadCenter
import com.melodia.player.net.AppleCharts
import com.melodia.player.net.ArtistItem
import com.melodia.player.net.Deezer
import com.melodia.player.net.Importer
import com.melodia.player.net.Matcher
import com.melodia.player.net.RawList
import com.melodia.player.net.YtApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class SearchState(
    val loading: Boolean = false,
    val items: List<Track> = emptyList(),
    val error: String? = null,
    val query: String = "",
    val videos: Boolean = false,
)

data class SimilarRow(val title: String, val tracks: List<Track>)

data class HomeState(
    val popular: List<Track> = emptyList(),
    val popularLoading: Boolean = false,
    val popularFailed: Boolean = false,
    val global: Boolean = false,
    /** Nama negara tangga lagu yang tampil; kosong = dunia. */
    val region: String = "",
    val similar: List<SimilarRow> = emptyList(),
    /** Naik tiap kali pengguna menyegarkan beranda, agar baris yang sedang tampil ikut dimuat ulang. */
    val tick: Int = 0,
)

sealed interface ImportUi {
    data object Idle : ImportUi
    data class Loading(val message: String, val done: Int = 0, val total: Int = 0) : ImportUi
    data class Review(val job: ImportJob) : ImportUi
    data class Failed(val message: String) : ImportUi
}

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    val player get() = MelodiaApp.player

    // ------------------------------------------------------------- pencarian
    val search = MutableStateFlow(SearchState())
    val suggestions = MutableStateFlow<List<String>>(emptyList())
    private var searchJob: Job? = null
    private var sugJob: Job? = null

    /** [record] = simpan ke riwayat pencarian (tidak untuk kategori jelajah / ganti filter). */
    fun search(q: String, videos: Boolean = false, record: Boolean = true) {
        val query = q.trim()
        searchJob?.cancel()
        if (query.isEmpty()) { search.value = SearchState(); return }
        if (record) Library.addSearch(query)
        val old = search.value
        val keep = if (old.query == query && old.videos == videos) old.items else emptyList()
        search.value = SearchState(loading = true, query = query, items = keep, videos = videos)
        searchJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { YtApi.searchTracks(query, videos) } }
            search.value = result.fold(
                onSuccess = {
                    SearchState(items = it, query = query, videos = videos, error = if (it.isEmpty()) "Tidak ada hasil untuk \"$query\"" else null)
                },
                onFailure = {
                    SearchState(
                        query = query, videos = videos,
                        error = "Tidak bisa mencari. Periksa koneksi internet.\nMode offline: buka Perpustakaan → Unduhan.",
                    )
                },
            )
        }
    }

    fun suggest(q: String) {
        sugJob?.cancel()
        val text = q.trim()
        if (text.isEmpty()) { suggestions.value = emptyList(); return }
        sugJob = viewModelScope.launch {
            delay(250)
            suggestions.value = withContext(Dispatchers.IO) { runCatching { YtApi.suggest(text) }.getOrDefault(emptyList()) }
        }
    }

    suspend fun searchOnce(q: String): List<Track> = withContext(Dispatchers.IO) {
        runCatching { YtApi.search(q, YtApi.SONGS) + YtApi.search(q, YtApi.VIDEOS).take(5) }.getOrDefault(emptyList())
            .distinctBy { it.id }
    }

    // ------------------------------------------------------------- beranda
    val home = MutableStateFlow(HomeState())
    /** Baris genre (kunci -> lagu). Tidak ada kunci = belum dimuat; daftar kosong = gagal/tidak tersedia. */
    val rows = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    val topArtists = MutableStateFlow<List<ArtistItem>>(emptyList())
    private var popJob: Job? = null
    private var simJob: Job? = null
    private val rowJobs = HashMap<String, Job>()
    private val matchGate = Semaphore(4)
    private var homeAt = 0L

    fun loadHome(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - homeAt < 30 * 60_000L) return
        homeAt = now
        if (force) {
            rowJobs.values.forEach { it.cancel() }
            rowJobs.clear()
            rows.value = emptyMap()
            topArtists.value = emptyList()
            home.update { it.copy(tick = it.tick + 1) }
        }
        loadPopular(force)
        loadSimilar()
        loadArtists()
    }

    fun setGlobal(g: Boolean) {
        home.update { it.copy(global = g) }
        loadPopular(false)
    }

    private fun regionCode(): String? {
        val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        return listOf(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
            .firstOrNull { it != null && it.length == 2 }?.uppercase()
    }

    /** Lagu populer: Apple Music negara -> Deezer negara -> Deezer dunia. Pair(lagu, apakah tangga lagu negara). */
    private fun chartSource(cc: String?): Pair<List<SourceTrack>, Boolean> {
        if (cc == null) return Deezer.top(null).tracks to false
        val apple = AppleCharts.mostPlayed(cc, 50)
        if (apple.size >= 10) return apple to true
        val raw = Deezer.top(Locale("", cc).getDisplayCountry(Locale.ENGLISH))
        return raw.tracks to raw.origin.isNotBlank()
    }

    /**
     * Cocokkan daftar mentah ke YouTube Music secara berurutan; hanya yang yakin yang dipakai.
     * [onPart] menerima awalan daftar yang sudah siap agar peringkat tidak melompat saat memuat.
     */
    private suspend fun matchChart(src: List<SourceTrack>, stopAt: Double, onPart: (List<Track>) -> Unit): List<Track> =
        coroutineScope {
            val out = arrayOfNulls<Track>(src.size)
            val ready = BooleanArray(src.size)
            src.mapIndexed { i, s ->
                async(Dispatchers.IO) {
                    matchGate.withPermit {
                        val m = runCatching { Matcher.match(s, stopAt) }.getOrNull()
                        if (m != null && (m.status == MatchStatus.CONFIDENT || m.status == MatchStatus.EXACT)) out[i] = m.match
                    }
                    ready[i] = true
                    onPart(src.indices.takeWhile { ready[it] }.mapNotNull { out[it] }.distinctBy { it.id })
                }
            }.awaitAll()
            out.filterNotNull().distinctBy { it.id }
        }

    fun loadPopular(force: Boolean = false) {
        popJob?.cancel()
        val cc = if (home.value.global) null else regionCode()
        val shown = cc?.let { Locale("", it).getDisplayCountry(Locale("id")) }.orEmpty()
        val key = "popular_" + (cc ?: "world").lowercase()
        popJob = viewModelScope.launch {
            home.update { it.copy(popularLoading = true, popularFailed = false, popular = emptyList(), region = shown) }
            val cached = if (force) null else Library.cacheRead(key, 6 * 3_600_000L)
            if (cached != null) {
                home.update { it.copy(popular = cached, popularLoading = false) }
                return@launch
            }
            try {
                val (src, local) = withContext(Dispatchers.IO) { chartSource(cc) }
                if (!local && cc != null) home.update { it.copy(region = "") }
                val list = matchChart(src.take(25), 0.8) { part -> home.update { it.copy(popular = part) } }
                if (list.isEmpty()) {
                    home.update { it.copy(popularLoading = false, popularFailed = true) }
                } else {
                    Library.cacheWrite(if (local || cc == null) key else "popular_world", list)
                    home.update { it.copy(popular = list, popularLoading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                home.update { it.copy(popularLoading = false, popularFailed = true) }
            }
        }
    }

    /** Baris genre dimuat saat pertama kali tampil di layar (lazy), disimpan 12 jam. */
    fun ensureGenre(key: String, genre: String, fresh: Boolean) {
        if (rowJobs.containsKey(key)) return
        rowJobs[key] = viewModelScope.launch {
            val cacheKey = "genre_$key"
            val cached = if (fresh) null else Library.cacheRead(cacheKey, 12 * 3_600_000L)
            if (cached != null) {
                rows.update { it + (key to cached) }
                return@launch
            }
            val list = try {
                val src = withContext(Dispatchers.IO) { Deezer.genreChart(genre, 15) }
                matchChart(src, 0.88) { part -> if (part.isNotEmpty()) rows.update { it + (key to part) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (list.isNotEmpty()) Library.cacheWrite(cacheKey, list)
            rows.update { it + (key to list) }
        }
    }

    private fun loadArtists() {
        if (topArtists.value.isNotEmpty()) return
        viewModelScope.launch {
            topArtists.value = withContext(Dispatchers.IO) { runCatching { Deezer.topArtists(20) }.getOrDefault(emptyList()) }
        }
    }

    /** Lagu yang paling sering diputar (lalu favorit) jadi bibit rekomendasi. */
    private fun recSeeds(): List<Track> {
        val top = Library.history.value.filter { !it.track.isLocal }.sortedByDescending { it.count }.take(3).map { it.track }
        val likes = Library.liked.value.filter { !it.isLocal }.take(3)
        return (top + likes).distinctBy { it.id }
    }

    /** Sampai tiga baris "Karena kamu suka …", masing-masing dari satu bibit, tanpa lagu ganda. */
    private fun loadSimilar() {
        simJob?.cancel()
        val seeds = recSeeds().take(3)
        home.update { it.copy(similar = emptyList()) }
        if (seeds.isEmpty()) return
        simJob = viewModelScope.launch {
            val seen = HashSet<String>()
            seeds.forEach { seen.add(it.id) }
            for (seed in seeds) {
                val key = "similar_${seed.id}"
                val list = Library.cacheRead(key, 3 * 3_600_000L)
                    ?: withContext(Dispatchers.IO) { YtApi.similar(seed) }.also { if (it.isNotEmpty()) Library.cacheWrite(key, it) }
                val fresh = list.filter { seen.add(it.id) }
                if (fresh.isNotEmpty()) {
                    home.update { it.copy(similar = it.similar + SimilarRow("Karena kamu suka ${seed.title}", fresh)) }
                }
            }
        }
    }

    // ------------------------------------------------------------- perangkat
    val local = MutableStateFlow<List<Track>>(emptyList())
    fun scanLocal() {
        viewModelScope.launch { local.value = withContext(Dispatchers.IO) { LocalMusic.scan(app) } }
    }

    // ------------------------------------------------------------- aksi lagu
    val addToPlaylistTracks = MutableStateFlow<List<Track>?>(null)

    fun toast(msg: String) = Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()

    fun download(t: Track) {
        if (t.isLocal) { toast("Lagu ini sudah ada di perangkat"); return }
        DownloadCenter.enqueue(app, t)
        toast("Mengunduh: ${t.title}")
    }

    fun downloadAll(tracks: List<Track>) {
        val todo = tracks.filter { !it.isLocal && !Library.isDownloaded(it.id) }
        DownloadCenter.enqueueAll(app, todo)
        toast(if (todo.isEmpty()) "Semua lagu sudah diunduh" else "Mengunduh ${todo.size} lagu…")
    }

    fun removeDownload(t: Track) {
        DownloadCenter.cancel(app, t.id)
        Library.removeDownload(t.id)
        toast("Unduhan dihapus")
    }

    // ------------------------------------------------------------- impor
    val importUi = MutableStateFlow<ImportUi>(ImportUi.Idle)
    private var importJob: Job? = null

    fun resetImport() { importJob?.cancel(); importUi.value = ImportUi.Idle }

    fun importFromInput(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val isUrl = !text.contains('\n') && Regex("^(https?://|spotify:)", RegexOption.IGNORE_CASE).containsMatchIn(text)
        startImport("Membaca sumber…") {
            when {
                isUrl && Importer.isSpotify(text) -> Importer.spotify(text)
                isUrl && Deezer.isDeezer(text) -> Deezer.fromLink(text)
                isUrl && Importer.isYoutube(text) -> Importer.youtube(text) { n ->
                    importUi.value = ImportUi.Loading("Membaca playlist YouTube… $n lagu")
                }
                isUrl -> throw IllegalArgumentException("Tautan harus dari Spotify, Deezer, atau YouTube / YouTube Music")
                else -> Importer.text(text)
            }
        }
    }

    fun importFromFile(uri: Uri) {
        startImport("Membaca file…") {
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Playlist impor"
            val txt = app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: throw IllegalArgumentException("File tidak bisa dibaca")
            Importer.text(txt.removePrefix("\uFEFF"), name)
        }
    }

    private fun startImport(msg: String, read: () -> RawList) {
        importJob?.cancel()
        importUi.value = ImportUi.Loading(msg)
        importJob = viewModelScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { read() }
                matchAll(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                importUi.value = ImportUi.Failed(e.message ?: "Gagal mengimpor")
            }
        }
    }

    private suspend fun matchAll(raw: RawList) {
        val total = raw.tracks.size
        val results = arrayOfNulls<ImportItem>(total)
        val done = AtomicInteger(0)
        val gate = Semaphore(4)
        importUi.value = ImportUi.Loading("Mencocokkan lagu ke YouTube Music…", 0, total)
        coroutineScope {
            raw.tracks.mapIndexed { i, s ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        results[i] = runCatching { Matcher.match(s) }
                            .getOrElse { ImportItem(s, null, 0.0, MatchStatus.NONE, failed = true) }
                    }
                    val d = done.incrementAndGet()
                    importUi.value = ImportUi.Loading("Mencocokkan lagu ke YouTube Music…", d, total)
                }
            }.awaitAll()
        }
        val failedCount = results.count { it?.failed == true }
        val extra = if (failedCount > 0) "$failedCount lagu gagal dicari karena jaringan. Ketuk barisnya untuk mencari manual, atau impor ulang." else null
        val notice = listOfNotNull(raw.notice, extra).joinToString("\n").ifEmpty { null }
        importUi.value = ImportUi.Review(ImportJob(raw.name, raw.origin, results.filterNotNull(), notice))
    }

    fun replaceMatch(index: Int, track: Track?) {
        importUi.update { st ->
            if (st !is ImportUi.Review) st else {
                val items = st.job.items.toMutableList()
                val old = items[index]
                items[index] = old.copy(
                    match = track,
                    score = if (track != null) 1.0 else 0.0,
                    status = if (track != null) MatchStatus.CONFIDENT else MatchStatus.NONE,
                    failed = false,
                )
                st.copy(job = st.job.copy(items = items))
            }
        }
    }

    /** Simpan hasil impor sebagai playlist. Mengembalikan id playlist. */
    fun saveImport(name: String, includeUncertain: Boolean, downloadToo: Boolean): String? {
        val st = importUi.value as? ImportUi.Review ?: return null
        val tracks = st.job.items.filter {
            it.match != null && (includeUncertain || it.status != MatchStatus.UNCERTAIN)
        }.mapNotNull { it.match }
        if (tracks.isEmpty()) { toast("Tidak ada lagu untuk disimpan"); return null }
        val p = Library.createPlaylist(name, tracks, st.job.origin)
        if (downloadToo) downloadAll(tracks)
        importUi.value = ImportUi.Idle
        toast("Playlist \"${p.name}\" disimpan (${p.tracks.size} lagu)")
        return p.id
    }
}
