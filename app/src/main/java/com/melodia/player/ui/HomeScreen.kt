@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import java.util.Calendar

/** Baris genre di beranda: kunci cache, judul, nama genre Deezer. */
private class GenreRow(val key: String, val label: String, val deezer: String)

private val genreRows = listOf(
    GenreRow("pop", "Pop terpopuler", "Pop"),
    GenreRow("hiphop", "Hip-Hop & Rap", "Rap/Hip Hop"),
    GenreRow("rock", "Rock", "Rock"),
    GenreRow("dance", "Dance", "Dance"),
    GenreRow("rnb", "R&B", "R&B"),
    GenreRow("electro", "Elektronik", "Electro"),
    GenreRow("asia", "Musik Asia", "Asian Music"),
    GenreRow("jazz", "Jazz", "Jazz"),
)

/** Beranda: pintasan, baru diputar, rekomendasi, tangga lagu, artis, dan genre populer. */
@Composable
fun HomeScreen(vm: MainViewModel, listState: LazyListState, onExplore: (String) -> Unit) {
    val home by vm.home.collectAsState()
    val rows by vm.rows.collectAsState()
    val artists by vm.topArtists.collectAsState()
    val history by Library.history.collectAsState()
    val liked by Library.liked.collectAsState()
    val downloads by Library.downloads.collectAsState()
    val playlists by Library.playlists.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.loadHome() }

    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when (hour) {
        in 4..10 -> "Selamat pagi"
        in 11..14 -> "Selamat siang"
        in 15..17 -> "Selamat sore"
        else -> "Selamat malam"
    }
    val recent = history.map { it.track }.take(15)
    val tiles = buildList {
        if (liked.isNotEmpty()) add("Lagu favorit" to liked)
        if (downloads.isNotEmpty()) add("Unduhan" to downloads)
        playlists.forEach { if (it.tracks.isNotEmpty()) add(it.name to it.tracks) }
    }.take(6)
    val favArtists: List<Pair<String, Any?>> = remember(history) {
        history.filter { it.track.artist.isNotBlank() }
            .groupBy { it.track.artist.substringBefore(',').trim() }
            .entries.sortedByDescending { e -> e.value.sumOf { it.count } }
            .take(12)
            .map { e -> e.key to Library.artwork(e.value.maxByOrNull { it.count }!!.track) }
    }
    val shownPopular = if (expanded) home.popular else home.popular.take(10)

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        state = listState,
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(greeting, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.loadHome(force = true) }) { Icon(Icons.Rounded.Refresh, "Muat ulang", tint = TextLo) }
            }
        }

        if (tiles.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { (name, tracks) ->
                            QuickTile(name, Library.artwork(tracks.first()), Modifier.weight(1f)) { vm.player.play(tracks, 0) }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                items(Genres) { (label, query) -> Pill(label, false, { onExplore(query) }) }
            }
        }

        if (recent.isNotEmpty()) {
            item { SectionHeader("Baru diputar") }
            item { CardRow(recent) { i -> vm.player.play(recent, i) } }
        }

        home.similar.forEach { row ->
            item { SectionHeader(row.title) }
            item { CardRow(row.tracks) { i -> vm.player.play(row.tracks, i) } }
        }

        if (favArtists.size >= 2) {
            item { SectionHeader("Artis favoritmu") }
            item { ArtistRow(favArtists, onExplore) }
        }

        item {
            SectionHeader(if (home.region.isBlank()) "Populer di dunia" else "Populer di ${home.region}") {
                Pill("Dunia", home.global, { vm.setGlobal(!home.global) })
            }
        }
        when {
            home.popular.isNotEmpty() -> {
                itemsIndexed(shownPopular) { i, t ->
                    TrackRow(t, vm, onClick = { vm.player.play(home.popular, i) }, index = i)
                }
                item { PlayAllRow(home.popular, vm, showDownload = false) }
                if (home.popular.size > 10) item {
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(start = 8.dp)) {
                        Text(if (expanded) "Ringkas" else "Lihat semua", color = Accent)
                    }
                }
            }
            home.popularLoading -> items(4) { SkeletonRow() }
            home.popularFailed -> item {
                TextButton(onClick = { vm.loadPopular(force = true) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Tidak bisa memuat. Coba lagi", color = TextLo)
                }
            }
        }

        if (artists.isNotEmpty()) {
            item { SectionHeader("Artis populer") }
            item { ArtistRow(artists.map { it.name to it.picture }, onExplore) }
        }

        genreRows.forEach { g ->
            item(key = "g_${g.key}") { GenreSection(vm, g, rows[g.key], home.tick) }
        }
    }
}

/** Baris genre: skeleton saat memuat, tersembunyi bila gagal. Memuat hanya saat sudah mendekati layar. */
@Composable
private fun GenreSection(vm: MainViewModel, g: GenreRow, tracks: List<Track>?, tick: Int) {
    LaunchedEffect(g.key, tick) { vm.ensureGenre(g.key, g.deezer, tick > 0) }
    if (tracks == null) {
        Column {
            SectionHeader(g.label)
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Box(Modifier.size(148.dp).glass(RoundedCornerShape(14.dp), 0.05f)) }
            }
        }
    } else if (tracks.isNotEmpty()) {
        Column {
            SectionHeader(g.label)
            CardRow(tracks) { i -> vm.player.play(tracks, i) }
        }
    }
}

@Composable
private fun CardRow(list: List<Track>, onClick: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list) { i, t -> TrackCard(t) { onClick(i) } }
    }
}

@Composable
private fun QuickTile(title: String, art: Any?, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(56.dp).glass(RoundedCornerShape(12.dp), 0.09f).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtFill(art, Modifier.size(56.dp), 0.dp)
        Text(
            title, modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
        )
    }
}

@Composable
private fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).glass(RoundedCornerShape(10.dp), 0.06f))
        Spacer(Modifier.width(12.dp))
        Column {
            Box(Modifier.width(160.dp).height(12.dp).glass(RoundedCornerShape(6.dp), 0.06f))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.width(100.dp).height(10.dp).glass(RoundedCornerShape(6.dp), 0.05f))
        }
    }
}
