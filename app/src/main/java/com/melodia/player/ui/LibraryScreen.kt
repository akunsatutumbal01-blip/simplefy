@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.melodia.player.data.Library
import com.melodia.player.data.LocalMedia
import com.melodia.player.data.Playlist
import com.melodia.player.data.Track

@Composable
fun LibraryScreen(vm: MainViewModel, openPlaylistId: String?, onOpenPlaylist: (String?) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val titles = listOf("Playlist", "Favorit", "Unduhan", "Riwayat", "Perangkat")

    if (openPlaylistId != null) {
        PlaylistDetail(vm, openPlaylistId) { onOpenPlaylist(null) }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Perpustakaan", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            itemsIndexed(titles) { i, t -> Pill(t, tab == i, { tab = i }) }
        }
        when (tab) {
            0 -> PlaylistsTab(onOpenPlaylist)
            1 -> {
                val liked by Library.liked.collectAsState()
                TrackList(vm, liked, "Belum ada favorit", Icons.Rounded.FavoriteBorder)
            }
            2 -> {
                val dl by Library.downloads.collectAsState()
                TrackList(vm, dl, "Belum ada unduhan", Icons.Rounded.FileDownload, showDownload = false)
            }
            3 -> {
                val history by Library.history.collectAsState()
                Column(Modifier.fillMaxSize()) {
                    if (history.isNotEmpty()) {
                        TextButton(onClick = { Library.clearHistory() }, modifier = Modifier.padding(start = 8.dp)) {
                            Text("Hapus riwayat", color = TextLo)
                        }
                    }
                    TrackList(vm, history.map { it.track }, "Belum ada riwayat", Icons.Rounded.History, showDownload = false)
                }
            }
            else -> LocalTab(vm)
        }
    }
}

@Composable
private fun TrackList(
    vm: MainViewModel, tracks: List<Track>, emptyTitle: String,
    icon: ImageVector, showDownload: Boolean = true,
    onRename: ((Track) -> Unit)? = null, onDelete: ((Track) -> Unit)? = null,
) {
    if (tracks.isEmpty()) { EmptyState(icon, emptyTitle); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item { PlayAllRow(tracks, vm, showDownload) }
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(
                t, vm, onClick = { vm.player.play(tracks, i) },
                onRename = onRename?.let { f -> { f(t) } },
                onDelete = onDelete?.let { f -> { f(t) } },
            )
        }
    }
}

@Composable
private fun PlaylistsTab(onOpen: (String?) -> Unit) {
    val playlists by Library.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    if (creating) TextInputDialog("Playlist baru", confirm = "Buat", onDismiss = { creating = false }) {
        Library.createPlaylist(it); creating = false
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().clickable { creating = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(52.dp).background(Accent, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, null, tint = Color.Black) }
                Spacer(Modifier.width(12.dp))
                Text("Buat playlist baru", style = MaterialTheme.typography.bodyLarge)
            }
        }
        itemsIndexed(playlists, key = { _, p -> p.id }) { _, p ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(p.id) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(p.tracks.firstOrNull()?.let { Library.artwork(it) }, 52.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${p.tracks.size} lagu" + (p.source?.let { " • $it" } ?: ""),
                        color = TextLo, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetail(vm: MainViewModel, id: String, onBack: () -> Unit) {
    val playlists by Library.playlists.collectAsState()
    val p: Playlist? = playlists.firstOrNull { it.id == id }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // playlist hilang (mis. baru dihapus): kembali setelah komposisi, bukan di tengahnya
    LaunchedEffect(p == null) { if (p == null) onBack() }
    if (p == null) return

    if (renaming) TextInputDialog("Ubah nama", p.name, onDismiss = { renaming = false }) { Library.renamePlaylist(p.id, it); renaming = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Hapus playlist?") },
        text = { Text("\"${p.name}\" akan dihapus (lagu yang diunduh tetap tersimpan).") },
        confirmButton = { TextButton(onClick = { Library.deletePlaylist(p.id); deleting = false; onBack() }) { Text("Hapus") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Batal") } },
    )

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { renaming = true }) { Icon(Icons.Rounded.Edit, "Ubah nama", tint = TextLo) }
            IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, "Hapus", tint = TextLo) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
            Art(p.tracks.firstOrNull()?.let { Library.artwork(it) }, 116.dp, 14.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${p.tracks.size} lagu" + (p.source?.let { " • $it" } ?: ""),
                    color = TextLo, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (p.tracks.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "Playlist kosong")
        } else LazyColumn(Modifier.fillMaxSize()) {
            item { PlayAllRow(p.tracks, vm) }
            itemsIndexed(p.tracks, key = { _, t -> t.id }) { i, t ->
                TrackRow(t, vm, onClick = { vm.player.play(p.tracks, i) }, playlistId = p.id, index = i)
            }
        }
    }
}

@Composable
private fun LocalTab(vm: MainViewModel) {
    val ctx = LocalContext.current
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; if (it) vm.scanLocal() }
    val tracks by vm.local.collectAsState()
    var renaming by remember { mutableStateOf<Track?>(null) }
    var deleting by remember { mutableStateOf<Track?>(null) } // konfirmasi sebelum API 30; di API 30+ dialog sistem sudah meminta persetujuan
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val work = after
        after = null
        if (r.resultCode == Activity.RESULT_OK && work != null) {
            runCatching { work() }.onFailure { vm.toast("Gagal: ${it.message}") }
        }
    }
    LaunchedEffect(granted) { if (granted) vm.scanLocal() }

    /** Jalankan [work] setelah akses sah: dialog sistem (API 30+), RecoverableSecurityException (API 29), atau langsung. */
    fun withAccess(uri: Uri, delete: Boolean, work: () -> Unit) {
        val sender = LocalMedia.consent(ctx, uri, delete)
        if (sender != null) {
            after = work
            consent.launch(IntentSenderRequest.Builder(sender).build())
            return
        }
        try {
            work()
        } catch (e: SecurityException) {
            val s = if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) e.userAction.actionIntent.intentSender else null
            if (s != null) {
                after = work
                consent.launch(IntentSenderRequest.Builder(s).build())
            } else vm.toast("Tidak diizinkan mengubah file ini")
        }
    }

    fun rename(t: Track, name: String) {
        val uri = Uri.parse(t.localUri)
        withAccess(uri, false) {
            val title = LocalMedia.rename(ctx, uri, name)
            if (title == null) vm.toast("Gagal mengubah nama") else {
                Library.renameLocal(t.id, title)
                vm.scanLocal()
                vm.toast("Nama diubah")
            }
        }
    }

    fun delete(t: Track) {
        val uri = Uri.parse(t.localUri)
        val done = {
            Library.forgetTrack(t.id)
            vm.scanLocal()
            vm.toast("Lagu dihapus")
        }
        if (Build.VERSION.SDK_INT >= 30) withAccess(uri, true, done) // file dihapus sistem setelah disetujui
        else withAccess(uri, true) { if (LocalMedia.delete(ctx, uri)) done() else vm.toast("Gagal menghapus") }
    }

    renaming?.let { t ->
        TextInputDialog("Ubah nama", t.title, onDismiss = { renaming = null }) { name ->
            renaming = null
            if (name.isNotBlank()) rename(t, name)
        }
    }
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus lagu?") },
            text = { Text("\"${t.title}\" dihapus permanen dari perangkat.") },
            confirmButton = { TextButton(onClick = { deleting = null; delete(t) }) { Text("Hapus", color = Bad) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } },
        )
    }

    if (!granted) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.PhoneAndroid, null, tint = TextLo, modifier = Modifier.size(48.dp))
            Spacer(Modifier.size(16.dp))
            Button(onClick = { launcher.launch(perm) }) { Text("Izinkan akses musik") }
        }
    } else TrackList(
        vm, tracks, "Tidak ada musik di perangkat", Icons.Rounded.PhoneAndroid, showDownload = false,
        onRename = { renaming = it },
        onDelete = { if (Build.VERSION.SDK_INT >= 30) delete(it) else deleting = it },
    )
}
