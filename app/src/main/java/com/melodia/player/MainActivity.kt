@file:OptIn(ExperimentalLayoutApi::class)

package com.melodia.player

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.melodia.player.data.Library
import com.melodia.player.ui.AddToPlaylistDialog
import com.melodia.player.ui.Accent
import com.melodia.player.ui.AppBackground
import com.melodia.player.ui.Bg
import com.melodia.player.ui.FullPlayer
import com.melodia.player.ui.GlassBorder
import com.melodia.player.ui.HomeScreen
import com.melodia.player.ui.ImportScreen
import com.melodia.player.ui.LibraryScreen
import com.melodia.player.ui.MainViewModel
import com.melodia.player.ui.MelodiaTheme
import com.melodia.player.ui.MiniPlayer
import com.melodia.player.ui.SearchScreen
import com.melodia.player.ui.SplashScreen
import com.melodia.player.ui.Surface1
import com.melodia.player.ui.TextHi
import com.melodia.player.ui.TextLo
import com.melodia.player.ui.rememberArtColor
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Ikon status/navigasi selalu terang karena latar selalu gelap
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        MelodiaApp.player.connect()
        setContent {
            MelodiaTheme {
                AppRoot(vm)
            }
        }
    }
}

@Composable
private fun AppRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 Beranda, 1 Cari, 2 Perpustakaan, 3 Impor
    var openPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var splash by rememberSaveable { mutableStateOf(true) }
    val homeList = rememberLazyListState() // posisi gulir Beranda bertahan saat pindah tab
    val addTracks by vm.addToPlaylistTracks.collectAsState()
    val playerUi by vm.player.ui.collectAsState()
    val imeVisible = WindowInsets.isImeVisible
    val tint = rememberArtColor(playerUi.track?.let { Library.artwork(it) })

    // layar pembuka 3 detik (2,7 dtk tampil + 0,3 dtk memudar); Beranda dimuat di belakangnya
    LaunchedEffect(Unit) {
        delay(2700)
        splash = false
    }

    // izin notifikasi (Android 13+) diminta setelah layar pembuka
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(splash) {
        if (!splash && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = !showPlayer && tab != 0 && !(tab == 2 && openPlaylist != null)) { tab = 0 }
    BackHandler(enabled = !showPlayer && tab == 2 && openPlaylist != null) { openPlaylist = null }
    BackHandler(enabled = showPlayer) { showPlayer = false }

    addTracks?.let { tracks ->
        AddToPlaylistDialog(tracks, onDismiss = { vm.addToPlaylistTracks.value = null }) { msg ->
            vm.addToPlaylistTracks.value = null
            vm.toast(msg)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Bg, contentColor = TextHi) {
        AppBackground(tint) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Crossfade(targetState = tab, label = "tab") { t ->
                        when (t) {
                            0 -> HomeScreen(vm, homeList) { q -> vm.search(q, record = false); tab = 1 }
                            1 -> SearchScreen(vm)
                            2 -> LibraryScreen(vm, openPlaylist) { openPlaylist = it }
                            else -> ImportScreen(vm) { id -> openPlaylist = id; tab = 2 }
                        }
                    }
                }
                if (!imeVisible) {
                    Column(Modifier.navigationBarsPadding()) {
                        if (playerUi.track != null) MiniPlayer(vm, tint) { showPlayer = true }
                        Dock(tab) { i -> tab = i; if (i == 2) openPlaylist = null }
                    }
                }
            }

            AnimatedVisibility(
                visible = showPlayer,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                FullPlayer(vm) { showPlayer = false }
            }

            AnimatedVisibility(visible = splash, enter = EnterTransition.None, exit = fadeOut(tween(300))) {
                SplashScreen()
            }
        }
    }
}

/** Bilah navigasi mengambang bergaya kaca. */
@Composable
private fun Dock(tab: Int, onTab: (Int) -> Unit) {
    val items = listOf(
        Triple("Beranda", Icons.Rounded.Home, 0),
        Triple("Cari", Icons.Rounded.Search, 1),
        Triple("Perpustakaan", Icons.Rounded.LibraryMusic, 2),
        Triple("Impor", Icons.Rounded.CloudDownload, 3),
    )
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(shape).background(Surface1.copy(alpha = 0.94f)).border(1.dp, GlassBorder, shape).padding(6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        items.forEach { (label, icon, i) ->
            val sel = tab == i
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(22.dp))
                    .background(if (sel) Accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onTab(i) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, label, tint = if (sel) Accent else TextLo, modifier = Modifier.size(22.dp))
                Text(label, color = if (sel) Accent else TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}
