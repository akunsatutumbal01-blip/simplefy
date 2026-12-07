package com.melodia.player

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.melodia.player.data.Library
import com.melodia.player.net.YtApi
import com.melodia.player.playback.PlayerController

class MelodiaApp : Application() {
    companion object {
        const val CHANNEL_DOWNLOAD = "melodia_download"
        lateinit var player: PlayerController
            private set
    }

    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        Thread { YtApi.init() }.start()
        player = PlayerController(this)

        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DOWNLOAD, "Unduhan offline", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}
