@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.melodia.player.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.melodia.player.data.Library

/** Cari: saran otomatis saat mengetik, hasil lagu / video musik, riwayat pencarian, dan jelajah kategori. */
@Composable
fun SearchScreen(vm: MainViewModel) {
    val st by vm.search.collectAsState()
    val sug by vm.suggestions.collectAsState()
    val recents by Library.searches.collectAsState()
    var q by rememberSaveable { mutableStateOf(st.query) }
    val focus = LocalFocusManager.current

    /** [record] = false untuk kategori jelajah agar riwayat hanya berisi ketikan sendiri. */
    fun go(text: String, record: Boolean = true) {
        q = text
        vm.search(text, false, record)
        focus.clearFocus()
    }
    LaunchedEffect(q) { vm.suggest(q) }

    val typing = q.isNotBlank() && q.trim() != st.query

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Cari", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 10.dp))
        SearchField(q, { q = it }, { go(q) }, { q = ""; vm.search("") })
        when {
            typing -> SuggestionList(q, sug) { go(it) }
            q.isBlank() && st.items.isEmpty() && !st.loading -> Idle(recents, { go(it) }, { go(it, false) }, { Library.clearSearches() })
            else -> Results(vm, st) { videos -> vm.search(st.query, videos, false) }
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSearch: () -> Unit, onClear: () -> Unit) {
    TextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text("Lagu, artis, atau album", color = TextLo) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextLo) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Hapus") } },
        shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.White.copy(alpha = 0.10f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.07f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = Accent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

@Composable
private fun SuggestionList(q: String, sug: List<String>, onPick: (String) -> Unit) {
    val typed = q.trim()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp)) {
        item { SuggestionRow(typed, Icons.Rounded.Search, true, onPick) }
        items(sug.filterNot { it.equals(typed, ignoreCase = true) }) { s -> SuggestionRow(s, Icons.Rounded.Search, false, onPick) }
    }
}

@Composable
private fun SuggestionRow(text: String, icon: ImageVector, bold: Boolean, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick(text) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = TextLo, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun Idle(recents: List<String>, onPick: (String) -> Unit, onGenre: (String) -> Unit, onClear: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (recents.isNotEmpty()) {
            item { SectionHeader("Pencarian terakhir") { TextButton(onClick = onClear) { Text("Hapus", color = TextLo) } } }
            items(recents) { r -> SuggestionRow(r, Icons.Rounded.History, false, onPick) }
        }
        item { SectionHeader("Jelajahi") }
        item { ExploreGrid(onGenre) }
    }
}

@Composable
private fun ExploreGrid(onPick: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Genres.chunked(2).forEachIndexed { r, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { c, (label, query) ->
                    val tint = GenreColors[(r * 2 + c) % GenreColors.size]
                    val shape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier.weight(1f).height(84.dp).clip(shape)
                            .background(tint.copy(alpha = 0.32f))
                            .border(1.dp, GlassBorder, shape)
                            .clickable { onPick(query) }
                            .padding(12.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Results(vm: MainViewModel, st: SearchState, onFilter: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Lagu", !st.videos, { onFilter(false) })
            Pill("Video musik", st.videos, { onFilter(true) })
        }
        when {
            st.loading && st.items.isEmpty() ->
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            st.items.isEmpty() ->
                EmptyState(Icons.Rounded.Search, "Tidak ada hasil", st.error ?: "")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item { PlayAllRow(st.items, vm, showDownload = false) }
                itemsIndexed(st.items) { i, t -> TrackRow(t, vm, onClick = { vm.player.play(st.items, i) }) }
            }
        }
    }
}
