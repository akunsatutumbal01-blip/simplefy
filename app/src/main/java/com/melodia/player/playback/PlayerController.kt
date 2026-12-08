package com.melodia.player.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

data class PlayerUi(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
)

/** Jembatan UI -> PlaybackService lewat MediaController. */
class PlayerController(private val ctx: Context) {
    val ui = MutableStateFlow(PlayerUi())
    /** Waktu (epoch ms) timer tidur berakhir; null bila tidak aktif. */
    val sleepEnd = MutableStateFlow<Long?>(null)
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private val handler = Handler(Looper.getMainLooper())

    // ---- riwayat putar: lagu dihitung setelah diputar 20 detik
    private var armedId: String? = null
    private val countRun = Runnable {
        val s = ui.value
        val tr = s.track
        if (tr != null && s.isPlaying && tr.id == armedId) Library.recordPlay(tr) else armedId = null
    }

    private fun arm(s: PlayerUi) {
        val tr = s.track ?: return
        if (!s.isPlaying || tr.id == armedId) return
        armedId = tr.id
        handler.removeCallbacks(countRun)
        handler.postDelayed(countRun, 20_000L)
    }

    // ---- timer tidur
    private val sleepRun = Runnable {
        withController { it.pause() }
        sleepEnd.value = null
    }

    fun sleepIn(minutes: Int) {
        handler.removeCallbacks(sleepRun)
        if (minutes <= 0) {
            sleepEnd.value = null
            return
        }
        sleepEnd.value = System.currentTimeMillis() + minutes * 60_000L
        handler.postDelayed(sleepRun, minutes * 60_000L)
    }

    fun connect() {
        if (controller != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
            })
            refresh()
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending.add(block); connect() }
    }

    private fun toItem(t: Track): MediaItem {
        val offline = Library.offlineFile(t)
        val uri: Uri = when {
            t.isLocal -> Uri.parse(t.localUri)
            offline != null -> Uri.fromFile(offline)
            else -> Uri.parse("melodia://stream/${t.id}")
        }
        val extras = Bundle().apply { putString("track", t.toJson().toString()) }
        return MediaItem.Builder()
            .setMediaId(t.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artist)
                    .setArtworkUri(Library.artworkUri(t))
                    .setIsPlayable(true)
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    private fun MediaItem.toTrack(): Track? =
        mediaMetadata.extras?.getString("track")?.let { runCatching { Track.fromJson(JSONObject(it)) }.getOrNull() }

    private fun refresh() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).toTrack() }
        ui.value = PlayerUi(
            track = c.currentMediaItem?.toTrack(),
            isPlaying = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            queue = queue,
            index = c.currentMediaItemIndex,
        )
        arm(ui.value)
    }

    // ---- perintah
    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        withController { c ->
            c.setMediaItems(tracks.map { toItem(it) }, startIndex.coerceIn(0, tracks.lastIndex), 0L)
            c.shuffleModeEnabled = shuffle
            c.prepare()
            c.play()
        }
    }

    fun playNext(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) { c.setMediaItem(toItem(t)); c.prepare(); c.play() }
        else c.addMediaItem(c.currentMediaItemIndex + 1, toItem(t))
    }

    fun addToQueue(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) { c.setMediaItem(toItem(t)); c.prepare(); c.play() } else c.addMediaItem(toItem(t))
    }

    fun toggle() = withController { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun next() = withController { it.seekToNextMediaItem() }
    fun previous() = withController { if (it.currentPosition > 4000) it.seekTo(0) else it.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { it.seekTo(index, 0L); it.play() }
    fun removeAt(index: Int) = withController { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun position(): Long = controller?.currentPosition ?: 0L
}
