@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import com.melodia.player.download.DownloadCenter
import com.melodia.player.net.Lyrics
import com.melodia.player.net.LyricsApi
import com.melodia.player.playback.PlayerUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Pemutar mini mengambang di atas bilah navigasi, diwarnai sampul lagu. */
@Composable
fun MiniPlayer(vm: MainViewModel, tint: Color, onOpen: () -> Unit) {
    val ui by vm.player.ui.collectAsState()
    val t = ui.track ?: return
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(ui.isPlaying, t.id) {
        pos = vm.player.position()
        while (ui.isPlaying) {
            delay(500)
            pos = vm.player.position()
        }
    }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(shape)
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.55f), Surface2.copy(alpha = 0.96f))))
            .border(1.dp, GlassBorder, shape)
            .clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(Library.artwork(t), 44.dp, 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
            }
            if (ui.buffering) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
            IconButton(onClick = { vm.player.toggle() }) {
                Icon(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Putar/Jeda", modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { vm.player.next() }) { Icon(Icons.Rounded.SkipNext, "Berikutnya") }
        }
        val frac = if (ui.durationMs > 0) (pos.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(2.dp), color = Accent, trackColor = Color.Transparent)
    }
}

private fun fmtClock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Penggeser posisi tipis: trek 4dp dan bulatan kecil. [onChange] saat disentuh/digeser, [onDone] saat dilepas. */
@Composable
private fun SeekBar(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    var w by remember { mutableFloatStateOf(1f) }
    val v = value.coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().height(32.dp)
            .onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { o -> onChange((o.x / w).coerceIn(0f, 1f)); onDone() }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> onChange((o.x / w).coerceIn(0f, 1f)) },
                    onDragEnd = { onDone() },
                    onDragCancel = { onDone() },
                ) { change, _ ->
                    change.consume()
                    onChange((change.position.x / w).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.fillMaxWidth(v).height(4.dp).clip(CircleShape).background(Color.White))
        Box(
            Modifier.offset { IntOffset((v * w - 7.dp.toPx()).roundToInt(), 0) }
                .size(14.dp).clip(CircleShape).background(Color.White),
        )
    }
}

/** Pemutar layar penuh: latar sampul buram, kontrol, antrean, lirik, timer tidur. */
@Composable
fun FullPlayer(vm: MainViewModel, onClose: () -> Unit) {
    val ui by vm.player.ui.collectAsState()
    val liked by Library.liked.collectAsState()
    val downloads by Library.downloads.collectAsState()
    val progress by DownloadCenter.progress.collectAsState()
    val sleepEnd by vm.player.sleepEnd.collectAsState()
    val ctx = LocalContext.current
    val t = ui.track
    var pos by remember { mutableLongStateOf(0L) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var panel by remember { mutableIntStateOf(0) } // 0 sampul, 1 antrean, 2 lirik
    var sleepDialog by remember { mutableStateOf(false) }
    val tint = rememberArtColor(t?.let { Library.artwork(it) })
    val artScale by animateFloatAsState(if (ui.isPlaying) 1f else 0.9f, label = "art")

    LaunchedEffect(ui.isPlaying, t?.id) {
        pos = vm.player.position()
        while (ui.isPlaying) {
            delay(400)
            pos = vm.player.position()
        }
    }
    LaunchedEffect(t == null) { if (t == null) onClose() }
    if (t == null) return

    val art = Library.artwork(t)
    val isLiked = liked.any { it.id == t.id }
    val isDownloaded = downloads.any { it.id == t.id }
    val dur = if (ui.durationMs > 0) ui.durationMs else t.durationSec * 1000

    if (sleepDialog) AlertDialog(
        onDismissRequest = { sleepDialog = false },
        title = { Text("Timer tidur") },
        text = {
            Column {
                listOf(15, 30, 45, 60).forEach { m ->
                    TextButton(onClick = {
                        vm.player.sleepIn(m)
                        sleepDialog = false
                        vm.toast("Musik berhenti dalam $m menit")
                    }) { Text("$m menit") }
                }
                if (sleepEnd != null) {
                    TextButton(onClick = { vm.player.sleepIn(0); sleepDialog = false }) { Text("Matikan timer", color = Bad) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { sleepDialog = false }) { Text("Tutup") } },
    )

    // pointerInput menahan sentuhan agar tidak tembus ke layar di bawah pemutar
    Box(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }) {
        if (Build.VERSION.SDK_INT >= 31 && art != null) {
            AsyncImage(
                model = art, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(90.dp).alpha(0.5f),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), Bg.copy(alpha = 0.9f), Bg))))

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Tutup", modifier = Modifier.size(32.dp)) }
                Text(
                    when (panel) { 1 -> "Antrean"; 2 -> "Lirik"; else -> "Sedang diputar" },
                    Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.7f),
                )
                Spacer(Modifier.size(48.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                when (panel) {
                    1 -> QueuePanel(vm, ui)
                    2 -> LyricsPanel(t, pos)
                    else -> ArtFill(art, Modifier.fillMaxWidth().aspectRatio(1f).scale(artScale), 24.dp)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { Library.toggleLike(t) }) {
                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorit", tint = if (isLiked) Accent else Color.White)
                }
                if (!t.isLocal) {
                    val p = progress[t.id]
                    IconButton(onClick = { if (isDownloaded) vm.removeDownload(t) else vm.download(t) }) {
                        when {
                            p != null -> CircularProgressIndicator(progress = { p }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                            isDownloaded -> Icon(Icons.Rounded.DownloadDone, "Hapus unduhan", tint = Accent)
                            else -> Icon(Icons.Rounded.FileDownload, "Unduh")
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            SeekBar(
                value = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                onChange = { drag = it },
                onDone = {
                    drag?.let { v ->
                        val ms = (v * dur).toLong()
                        vm.player.seekTo(ms)
                        pos = ms
                    }
                    drag = null
                },
            )
            Row(Modifier.fillMaxWidth()) {
                val shown = drag?.let { (it * dur).toLong() } ?: pos
                Text(fmtTime(shown), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
                Spacer(Modifier.weight(1f))
                Text(fmtTime(dur), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.player.toggleShuffle() }) {
                    Icon(Icons.Rounded.Shuffle, "Acak", tint = if (ui.shuffle) Accent else Color.White)
                }
                IconButton(onClick = { vm.player.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Sebelumnya", modifier = Modifier.size(38.dp)) }
                Box(Modifier.size(72.dp).clip(CircleShape).background(Color.White).clickable { vm.player.toggle() }, contentAlignment = Alignment.Center) {
                    if (ui.buffering) CircularProgressIndicator(Modifier.size(32.dp), color = Color.Black, strokeWidth = 3.dp)
                    else Icon(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Putar/Jeda", tint = Color.Black, modifier = Modifier.size(40.dp))
                }
                IconButton(onClick = { vm.player.next() }) { Icon(Icons.Rounded.SkipNext, "Berikutnya", modifier = Modifier.size(38.dp)) }
                IconButton(onClick = { vm.player.cycleRepeat() }) {
                    Icon(
                        if (ui.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Ulangi",
                        tint = if (ui.repeat == Player.REPEAT_MODE_OFF) Color.White else Accent,
                    )
                }
            }

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Antrean", panel == 1, { panel = if (panel == 1) 0 else 1 }, icon = Icons.AutoMirrored.Rounded.QueueMusic)
                Pill("Lirik", panel == 2, { panel = if (panel == 2) 0 else 2 })
                Pill(
                    sleepEnd?.let { "Tidur ${fmtClock(it)}" } ?: "Timer tidur",
                    sleepEnd != null, { sleepDialog = true }, icon = Icons.Rounded.Bedtime,
                )
                if (!t.isLocal) Pill("Bagikan", false, { shareTrack(ctx, t) }, icon = Icons.Rounded.Share)
            }
        }
    }
}

@Composable
private fun QueuePanel(vm: MainViewModel, ui: PlayerUi) {
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(ui.queue) { i, q ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.player.skipTo(i) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(Library.artwork(q), 44.dp, 8.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (i == ui.index) Accent else TextHi)
                    Text(q.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = TextLo)
                }
                IconButton(onClick = { vm.player.removeAt(i) }) {
                    Icon(Icons.Rounded.Close, "Hapus dari antrean", tint = TextLo, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Lirik dari LRCLIB; bila tersinkron, baris aktif disorot dan digulir otomatis. */
@Composable
private fun LyricsPanel(t: Track, pos: Long) {
    val res by produceState(initialValue = false to (null as Lyrics?), t.id) {
        value = false to null // ganti lagu: buang lirik lagu sebelumnya selagi memuat
        value = true to withContext(Dispatchers.IO) { runCatching { LyricsApi.get(t) }.getOrNull() }
    }
    val (done, lyr) = res
    if (!done) {
        CircularProgressIndicator(color = Accent)
    } else if (lyr == null) {
        Text("Lirik tidak ditemukan", color = TextLo)
    } else {
        val state = rememberLazyListState()
        val active = if (lyr.synced) lyr.lines.indexOfLast { it.ms <= pos + 300 } else -1
        LaunchedEffect(active) { if (active > 1) state.animateScrollToItem(active - 1) }
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(vertical = 60.dp)) {
            itemsIndexed(lyr.lines) { i, line ->
                Text(
                    line.text,
                    color = if (!lyr.synced || i == active) Color.White else Color.White.copy(alpha = 0.4f),
                    fontWeight = if (i == active) FontWeight.Bold else FontWeight.Medium,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }
}
