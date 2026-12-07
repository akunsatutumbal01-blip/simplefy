package com.melodia.player.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore

/** Pindai musik yang tersimpan di perangkat (MediaStore). */
object LocalMusic {
    fun scan(ctx: Context): List<Track> {
        val out = ArrayList<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
        )
        val sel = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 30000"
        runCatching {
            ctx.contentResolver.query(collection, proj, sel, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val artist = c.getString(iArtist)?.takeIf { it != "<unknown>" } ?: "Artis tidak diketahui"
                    out += Track(
                        id = "local:$id",
                        title = c.getString(iTitle) ?: "Tanpa judul",
                        artist = artist,
                        durationSec = c.getLong(iDur) / 1000,
                        thumb = null,
                        localUri = ContentUris.withAppendedId(collection, id).toString(),
                    )
                }
            }
        }
        return out
    }
}
