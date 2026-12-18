@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import com.melodia.player.download.DownloadCenter

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

fun fmtSec(sec: Long): String = if (sec <= 0) "" else fmtTime(sec * 1000)

fun shareTrack(ctx: Context, t: Track) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "${t.title} – ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}")
    }
    ctx.startActivity(Intent.createChooser(send, null))
}

/** Kategori untuk "Jelajahi": label -> kata kunci pencarian. */
val Genres: List<Pair<String, String>> = listOf(
    "Pop Indonesia" to "lagu pop indonesia terbaru",
    "Hip-Hop" to "hip hop hits",
    "Rock" to "rock classics",
    "Santai" to "chill songs",
    "Dangdut" to "dangdut populer",
    "K-Pop" to "kpop hits",
    "Jazz" to "jazz songs",
    "Elektronik" to "edm hits",
    "Akustik" to "acoustic songs",
    "Galau" to "lagu galau indonesia",
    "Fokus" to "focus instrumental",
    "Olahraga" to "workout songs",
)

val GenreColors = listOf(
    Color(0xFFE91E63), Color(0xFF3F51B5), Color(0xFFFF7043),
    Color(0xFF26A69A), Color(0xFFAB47BC), Color(0xFF29B6F6),
)

@Composable
fun ArtFill(model: Any?, modifier: Modifier = Modifier, radius: Dp = 10.dp) {
    Box(
        modifier.clip(RoundedCornerShape(radius)).background(Brush.linearGradient(listOf(Surface2, Surface1))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Accent.copy(alpha = 0.6f), modifier = Modifier.fillMaxSize(0.4f))
        if (model != null) {
            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun Art(model: Any?, size: Dp, radius: Dp = 10.dp, modifier: Modifier = Modifier) {
    ArtFill(model, modifier.size(size), radius)
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String = "", modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = TextLo, modifier = Modifier.size(48.dp))
        Spacer(Modifier.size(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.size(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextLo, textAlign = TextAlign.Center)
        }
    }
}

/** Chip bulat: terpilih = solid aksen, lainnya = kaca. */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Color.White.copy(alpha = 0.09f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) Color.Black else TextHi, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (selected) Color.Black else TextHi, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Kartu persegi (sampul + judul + artis) untuk deretan horizontal. */
@Composable
fun TrackCard(t: Track, size: Dp = 148.dp, onClick: () -> Unit) {
    Column(Modifier.width(size).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        ArtFill(Library.artwork(t), Modifier.size(size), 14.dp)
        Spacer(Modifier.height(8.dp))
        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = TextLo)
    }
}

/** Deretan artis berfoto bulat (nama -> model gambar). */
@Composable
fun ArtistRow(items: List<Pair<String, Any?>>, onClick: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(items) { _, (name, picture) ->
            Column(
                Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).clickable { onClick(name) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ArtFill(picture, Modifier.size(96.dp), 48.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Baris lagu + menu aksi. [onRename] / [onDelete] hanya diisi untuk lagu di perangkat. */
@Composable
fun TrackRow(
    track: Track,
    vm: MainViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    playlistId: String? = null,
    index: Int? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val downloads by Library.downloads.collectAsState()
    val liked by Library.liked.collectAsState()
    val progress by DownloadCenter.progress.collectAsState()
    val player by vm.player.ui.collectAsState()
    val isDownloaded = downloads.any { it.id == track.id }
    val isLiked = liked.any { it.id == track.id }
    val prog = progress[track.id]
    val current = player.track?.id == track.id
    var menu by remember { mutableStateOf(false) }

    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text(
                "${index + 1}", color = if (current) Accent else TextLo,
                modifier = Modifier.width(28.dp), style = MaterialTheme.typography.labelMedium,
            )
        }
        Art(Library.artwork(track), 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (current) Accent else TextHi,
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isDownloaded) {
                    Icon(Icons.Rounded.DownloadDone, null, tint = Accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    listOf(track.artist, fmtSec(track.durationSec)).filter { it.isNotBlank() }.joinToString(" • "),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = TextLo, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (prog != null) {
                LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = Accent)
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menu", tint = TextLo) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("Putar berikutnya", Icons.Rounded.SkipNext) { menu = false; vm.player.playNext(track); vm.toast("Diputar berikutnya") }
                MenuItem("Tambah ke antrean", Icons.AutoMirrored.Rounded.QueueMusic) { menu = false; vm.player.addToQueue(track); vm.toast("Ditambahkan ke antrean") }
                MenuItem("Tambah ke playlist", Icons.AutoMirrored.Rounded.PlaylistAdd) { menu = false; vm.addToPlaylistTracks.value = listOf(track) }
                MenuItem(if (isLiked) "Hapus dari favorit" else "Tambah ke favorit", if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                    menu = false; Library.toggleLike(track)
                }
                if (!track.isLocal) {
                    MenuItem("Bagikan", Icons.Rounded.Share) { menu = false; shareTrack(ctx, track) }
                    if (isDownloaded) MenuItem("Hapus unduhan", Icons.Rounded.Delete) { menu = false; vm.removeDownload(track) }
                    else MenuItem("Unduh (offline)", Icons.Rounded.FileDownload) { menu = false; vm.download(track) }
                }
                if (onRename != null) MenuItem("Ubah nama", Icons.Rounded.Edit) { menu = false; onRename() }
                if (onDelete != null) MenuItem("Hapus dari perangkat", Icons.Rounded.Delete) { menu = false; onDelete() }
                if (playlistId != null) {
                    MenuItem("Hapus dari playlist", Icons.Rounded.Delete) { menu = false; Library.removeFromPlaylist(playlistId, track.id) }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
fun TextInputDialog(title: String, initial: String = "", confirm: String = "Simpan", onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onOk(text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onOk(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

/** Dialog "Tambah ke playlist". */
@Composable
fun AddToPlaylistDialog(tracks: List<Track>, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val playlists by Library.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("Playlist baru", confirm = "Buat", onDismiss = { creating = false }) { name ->
            Library.createPlaylist(name, tracks)
            onDone("Dibuat \"${name.ifBlank { "Playlist baru" }}\"")
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tambah ke playlist") },
        text = {
            LazyColumn {
                item {
                    Row(Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, null, tint = Color.Black)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("Playlist baru")
                    }
                }
                items(playlists, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val n = Library.addToPlaylist(p.id, tracks)
                            onDone("$n lagu ditambahkan ke ${p.name}")
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(p.tracks.firstOrNull()?.let { Library.artwork(it) }, 40.dp, 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.tracks.size} lagu", style = MaterialTheme.typography.bodySmall, color = TextLo)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

/** Baris aksi daftar lagu: jumlah, unduh semua, acak (berputar tanpa henti), dan tombol putar bulat ala Spotify. */
@Composable
fun PlayAllRow(tracks: List<Track>, vm: MainViewModel, showDownload: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${tracks.size} lagu", color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        if (showDownload) {
            IconButton(onClick = { vm.downloadAll(tracks) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Rounded.FileDownload, "Unduh semua", tint = TextLo)
            }
        }
        IconButton(onClick = { vm.player.play(tracks, 0, true) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Rounded.Shuffle, "Acak", tint = TextLo)
        }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(Accent)
                .clickable(enabled = tracks.isNotEmpty()) { vm.player.play(tracks, 0, false) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, "Putar", tint = Color.Black, modifier = Modifier.size(30.dp))
        }
    }
}
