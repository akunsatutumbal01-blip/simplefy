@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import java.util.Calendar

/** Beranda: pintasan, baru diputar, tangga lagu populer, rekomendasi "mirip yang kamu dengar", dan jelajah. */
@Composable
fun HomeScreen(vm: MainViewModel, onExplore: (String) -> Unit) {
    val home by vm.home.collectAsState()
    val history by Library.history.collectAsState()
    val liked by Library.liked.collectAsState()
    val downloads by Library.downloads.collectAsState()
    val playlists by Library.playlists.collectAsState()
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

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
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

        item {
            SectionHeader(if (home.region.isBlank()) "Populer di dunia" else "Populer di ${home.region}") {
                Pill("Dunia", home.global, { vm.setGlobal(!home.global) }, icon = Icons.Rounded.Whatshot)
            }
        }
        when {
            home.popular.isNotEmpty() -> {
                itemsIndexed(home.popular.take(10)) { i, t ->
                    TrackRow(t, vm, onClick = { vm.player.play(home.popular, i) }, index = i)
                }
                item { PlayAllRow(home.popular, vm, showDownload = false) }
            }
            home.popularLoading -> items(4) { SkeletonRow() }
            home.popularFailed -> item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Hint("Tangga lagu belum bisa dimuat. Periksa koneksi internet.")
                    TextButton(onClick = { vm.loadPopular(force = true) }) { Text("Coba lagi", color = Accent) }
                }
            }
        }

        if (home.similar.isNotEmpty()) {
            item { SectionHeader(home.similarTitle) }
            item { CardRow(home.similar) { i -> vm.player.play(home.similar, i) } }
        } else if (history.isEmpty() && liked.isEmpty()) {
            item { Hint("Putar atau sukai beberapa lagu. Rekomendasi “mirip yang kamu dengar” akan muncul di sini.") }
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
