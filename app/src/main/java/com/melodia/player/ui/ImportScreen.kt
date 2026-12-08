@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.melodia.player.data.ImportItem
import com.melodia.player.data.ImportJob
import com.melodia.player.data.MatchStatus
import com.melodia.player.data.Track

@Composable
fun ImportScreen(vm: MainViewModel, onSaved: (String) -> Unit) {
    val st by vm.importUi.collectAsState()
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        when (val s = st) {
            is ImportUi.Idle -> ImportForm(vm)
            is ImportUi.Loading -> LoadingView(s) { vm.resetImport() }
            is ImportUi.Failed -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = Bad, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("Impor gagal", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(s.message, color = TextLo)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { vm.resetImport() }) { Text("Coba lagi") }
            }
            is ImportUi.Review -> ReviewView(vm, s.job, onSaved)
        }
    }
}

@Composable
private fun ImportForm(vm: MainViewModel) {
    var input by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFromFile(uri) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Impor", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, bottom = 16.dp))
        TextField(
            value = input, onValueChange = { input = it },
            placeholder = { Text("Tempel tautan Spotify, Deezer, atau YouTube Music", color = TextLo) },
            minLines = 3, maxLines = 8,
            shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White.copy(alpha = 0.10f),
                unfocusedContainerColor = Color.White.copy(alpha = 0.07f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                cursorColor = Accent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = { vm.importFromInput(input) }, enabled = input.isNotBlank(),
            shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Impor") }
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = { picker.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.UploadFile, null, tint = Accent)
            Spacer(Modifier.width(8.dp))
            Text("Pilih file CSV / TXT", color = Accent)
        }
    }
}

@Composable
private fun LoadingView(s: ImportUi.Loading, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (s.total > 0) {
            LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth(), color = Accent)
            Spacer(Modifier.height(12.dp))
            Text("${s.done} / ${s.total}", style = MaterialTheme.typography.headlineSmall)
        } else CircularProgressIndicator(color = Accent)
        Spacer(Modifier.height(12.dp))
        Text(s.message, color = TextLo)
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = onCancel) { Text("Batal") }
    }
}

@Composable
private fun ReviewView(vm: MainViewModel, job: ImportJob, onSaved: (String) -> Unit) {
    var name by rememberSaveable(job.name) { mutableStateOf(job.name) }
    var includeUncertain by rememberSaveable { mutableStateOf(true) }
    var downloadToo by rememberSaveable { mutableStateOf(false) }
    var fixing by remember { mutableStateOf<Int?>(null) }

    val exact = job.items.count { it.status == MatchStatus.EXACT || it.status == MatchStatus.CONFIDENT }
    val unsure = job.items.count { it.status == MatchStatus.UNCERTAIN }
    val none = job.items.count { it.status == MatchStatus.NONE }
    val saveCount = exact + if (includeUncertain) unsure else 0

    fixing?.let { idx ->
        ManualPickDialog(vm, job.items[idx], onDismiss = { fixing = null }) { picked ->
            vm.replaceMatch(idx, picked); fixing = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) {
            Text("Hasil pencocokan", style = MaterialTheme.typography.titleLarge)
            Text(job.origin, color = TextLo, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama playlist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("$exact cocok", Good)
                Chip("$unsure ragu", Warn)
                Chip("$none tidak ketemu", Bad)
            }
            job.notice?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Warn, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().clickable { includeUncertain = !includeUncertain }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(includeUncertain, { includeUncertain = it })
                Text("Sertakan yang ragu", style = MaterialTheme.typography.bodyMedium)
            }
            Row(Modifier.fillMaxWidth().clickable { downloadToo = !downloadToo }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(downloadToo, { downloadToo = it })
                Text("Unduh untuk offline", style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(job.items) { i, item -> ReviewRow(item) { fixing = i } }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.resetImport() }) { Text("Batal") }
            Button(
                onClick = { vm.saveImport(name, includeUncertain, downloadToo)?.let(onSaved) },
                enabled = saveCount > 0, modifier = Modifier.weight(1f),
            ) { Text("Simpan $saveCount lagu") }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(color.copy(alpha = 0.14f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun ReviewRow(item: ImportItem, onClick: () -> Unit) {
    val (icon, color) = when (item.status) {
        MatchStatus.EXACT, MatchStatus.CONFIDENT -> Icons.Rounded.CheckCircle to Good
        MatchStatus.UNCERTAIN -> Icons.Rounded.HelpOutline to Warn
        MatchStatus.NONE -> Icons.Rounded.ErrorOutline to Bad
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.source.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                item.source.artist.ifBlank { "—" } + (if (item.source.durationSec > 0) " • ${fmtSec(item.source.durationSec)}" else ""),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = TextLo,
            )
            val m = item.match
            if (m != null && item.status != MatchStatus.EXACT) {
                Text(
                    "→ ${m.artist} – ${m.title} (${fmtSec(m.durationSec)}) • ${(item.score * 100).toInt()}%",
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = color,
                )
            } else if (m == null) {
                Text(
                    if (item.failed) "Gagal mencari (jaringan)" else "Tidak ditemukan",
                    style = MaterialTheme.typography.labelSmall, color = color,
                )
            }
        }
    }
}

/** Cari manual / pilih alternatif untuk satu lagu. */
@Composable
private fun ManualPickDialog(vm: MainViewModel, item: ImportItem, onDismiss: () -> Unit, onPick: (Track?) -> Unit) {
    var q by remember { mutableStateOf("${item.source.title} ${item.source.artist}".trim()) }
    var results by remember { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var trigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(trigger) {
        loading = true
        results = vm.searchOnce(q)
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih versi yang benar") },
        text = {
            Column {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { TextButton(onClick = { trigger++ }) { Text("Cari") } },
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.height(300.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
                    else if (results.isEmpty()) Text("Tidak ada hasil", Modifier.align(Alignment.Center))
                    else LazyColumn {
                        itemsIndexed(results) { _, t ->
                            Row(Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Art(t.thumb, 44.dp, 8.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    Text("${t.artist} • ${fmtSec(t.durationSec)}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = TextLo)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text("Lewati lagu ini") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}
