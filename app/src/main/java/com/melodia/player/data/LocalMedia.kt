package com.melodia.player.data

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Ubah nama / hapus lagu di perangkat lewat MediaStore. */
object LocalMedia {
    /** Persetujuan lewat dialog sistem (API 30+); null bila tidak diperlukan. */
    fun consent(ctx: Context, uri: Uri, delete: Boolean): IntentSender? {
        if (Build.VERSION.SDK_INT < 30) return null
        val r = ctx.contentResolver
        val req = if (delete) MediaStore.createDeleteRequest(r, listOf(uri)) else MediaStore.createWriteRequest(r, listOf(uri))
        return req.intentSender
    }

    /** Hapus langsung (API < 30). Di API 30+ file dihapus sistem setelah pengguna setuju. */
    fun delete(ctx: Context, uri: Uri): Boolean = ctx.contentResolver.delete(uri, null, null) > 0

    /**
     * Ubah nama file (ekstensi tetap) sekaligus judul lagu. Mengembalikan nama baru, atau null bila tidak valid / gagal.
     * SecurityException dilempar apa adanya agar pemanggil bisa meminta izin (API 29).
     */
    fun rename(ctx: Context, uri: Uri, newName: String): String? {
        val name = newName.replace(Regex("[\\\\/:*?\"<>|]"), "").trim()
        if (name.isEmpty()) return null
        val r = ctx.contentResolver
        val old = r.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: return null
        val ext = old.substringAfterLast('.', "")
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, if (ext.isEmpty()) name else "$name.$ext")
            put(MediaStore.Audio.Media.TITLE, name)
        }
        return try {
            if (r.update(uri, values, null, null) > 0) name else null
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
