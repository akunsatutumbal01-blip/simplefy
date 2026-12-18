@file:OptIn(UnstableApi::class)

package com.melodia.player.playback

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.melodia.player.net.Http
import com.melodia.player.net.YtApi
import java.io.IOException

/**
 * Layanan pemutar: ExoPlayer + MediaSession (notifikasi, layar kunci, Bluetooth, background).
 * Lagu online memakai URI "melodia://stream/<videoId>" yang di-resolve ke URL audio YouTube
 * tepat sebelum diputar; lagu offline memakai file lokal.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var retriedId: String? = null
    private var errors = 0

    override fun onCreate() {
        super.onCreate()
        YtApi.init()

        val resolver = ResolvingDataSource.Resolver { spec: DataSpec ->
            val uri = spec.uri
            if (uri.scheme == "melodia") {
                val id = uri.lastPathSegment ?: throw IOException("ID lagu kosong")
                val real = try {
                    YtApi.streamUrl(id)
                } catch (e: Exception) {
                    throw IOException(e.message ?: "Gagal mengambil stream", e)
                }
                spec.withUri(Uri.parse(real))
            } else spec
        }

        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.UA)
        val upstream = DefaultDataSource.Factory(this, http)
        val factory = ResolvingDataSource.Factory(upstream, resolver)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                retriedId = null
                // Mode acak: tiap siklus kembali ke awal, acak ulang urutannya supaya putaran berikutnya tidak sama.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    player.shuffleModeEnabled && player.mediaItemCount > 2 &&
                    player.currentMediaItemIndex == player.currentTimeline.getFirstWindowIndex(true)
                ) {
                    player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(player.mediaItemCount, System.nanoTime()))
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) errors = 0
            }

            override fun onPlayerError(error: PlaybackException) {
                // Ulang-semua bisa berputar tanpa henti bila semua lagu gagal (mis. offline): berhenti setelah 5 galat beruntun
                if (++errors > 5) {
                    player.pause()
                    return
                }
                val item = player.currentMediaItem
                val id = item?.mediaId
                val online = item?.localConfiguration?.uri?.scheme == "melodia"
                if (online && id != null && retriedId != id) {
                    // URL mungkin kedaluwarsa -> ambil ulang sekali
                    retriedId = id
                    YtApi.invalidate(id)
                    player.prepare()
                    player.play()
                } else if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val items = mediaItems.map {
                        it.buildUpon()
                            .setUri(it.requestMetadata.mediaUri ?: it.localConfiguration?.uri)
                            .build()
                    }.toMutableList()
                    return Futures.immediateFuture(items)
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
