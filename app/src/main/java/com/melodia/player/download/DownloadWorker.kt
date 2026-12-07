package com.melodia.player.download

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.melodia.player.MelodiaApp
import com.melodia.player.R
import com.melodia.player.data.Library
import com.melodia.player.data.Track
import com.melodia.player.net.Http
import com.melodia.player.net.YtApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Status unduhan yang bisa diamati UI (id -> progres 0..1). */
object DownloadCenter {
    val progress = MutableStateFlow<Map<String, Float>>(emptyMap())

    fun enqueue(ctx: Context, track: Track) {
        if (track.isLocal || Library.isDownloaded(track.id)) return
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("track" to track.toJson().toString()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        progress.update { it + (track.id to 0f) }
        WorkManager.getInstance(ctx).enqueueUniqueWork("dl_${track.id}", ExistingWorkPolicy.KEEP, req)
    }

    fun enqueueAll(ctx: Context, tracks: List<Track>) = tracks.forEach { enqueue(ctx, it) }

    fun cancel(ctx: Context, id: String) {
        WorkManager.getInstance(ctx).cancelUniqueWork("dl_$id")
        progress.update { it - id }
    }
}

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        private val gate = Semaphore(2)
        private const val NOTIF_ID = 4711
        private const val CHUNK = 1024L * 1024L
    }

    private fun notification(title: String): Notification =
        NotificationCompat.Builder(applicationContext, MelodiaApp.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle("Mengunduh untuk offline")
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val track = Track.fromJson(JSONObject(inputData.getString("track") ?: return@withContext Result.failure()))
        try {
            val info = if (Build.VERSION.SDK_INT >= 29)
                ForegroundInfo(NOTIF_ID, notification(track.title), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else ForegroundInfo(NOTIF_ID, notification(track.title))
            setForeground(info)
        } catch (_: Exception) {
        }

        gate.withPermit {
            try {
                var url = YtApi.streamUrl(track.id)
                val target = Library.audioFile(track.id)
                try {
                    fetch(url, target) { p -> DownloadCenter.progress.update { it + (track.id to p) } }
                } catch (e: IOException) {
                    // URL kedaluwarsa? ambil ulang sekali
                    if (e is CancellationException) throw e
                    url = YtApi.streamUrl(track.id, forceRefresh = true)
                    fetch(url, target) { p -> DownloadCenter.progress.update { it + (track.id to p) } }
                }
                track.thumb?.let { runCatching { fetchSmall(it, Library.thumbFile(track.id)) } }
                Library.markDownloaded(track)
                DownloadCenter.progress.update { it - track.id }
                Result.success()
            } catch (e: CancellationException) {
                DownloadCenter.progress.update { it - track.id }
                throw e
            } catch (e: Exception) {
                DownloadCenter.progress.update { it - track.id }
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            }
        }
    }

    private fun fetchSmall(url: String, to: File) {
        Http.client.newCall(Request.Builder().url(url).header("User-Agent", Http.UA).build()).execute().use { r ->
            if (!r.isSuccessful) return
            r.body?.byteStream()?.use { input -> to.outputStream().use { input.copyTo(it) } }
        }
    }

    /** Unduh dengan potongan 1 MB (Range) agar tidak di-throttle YouTube. */
    private fun fetch(url: String, target: File, onProgress: (Float) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".part")
        var pos = 0L
        var total = -1L
        tmp.outputStream().use { out ->
            while (true) {
                val req = Request.Builder().url(url)
                    .header("User-Agent", Http.UA)
                    .header("Range", "bytes=$pos-${pos + CHUNK - 1}")
                    .build()
                Http.client.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        206 -> {
                            val cr = resp.header("Content-Range") // bytes 0-1023/2048
                            total = cr?.substringAfter('/')?.toLongOrNull() ?: total
                            val n = resp.body!!.byteStream().copyTo(out)
                            pos += n
                            if (n == 0L) throw IOException("Respon kosong")
                        }
                        200 -> { // server tidak mendukung Range: ambil semuanya
                            out.channel.truncate(0)
                            out.channel.position(0)
                            val len = resp.body!!.contentLength()
                            val input = resp.body!!.byteStream()
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            var got = 0L
                            while (input.read(buf).also { read = it } >= 0) {
                                out.write(buf, 0, read)
                                got += read
                                if (len > 0) onProgress(got.toFloat() / len)
                            }
                            pos = got
                            total = got
                        }
                        else -> throw IOException("HTTP ${resp.code}")
                    }
                }
                if (total > 0) onProgress((pos.toFloat() / total).coerceIn(0f, 1f))
                if (total in 1..pos) break
                if (total <= 0) break
            }
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        if (target.length() < 1024) { target.delete(); throw IOException("File unduhan rusak") }
    }
}
