package com.melodia.player.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object Http {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun getString(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = okhttp3.Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code} untuk $url")
            return r.body?.string() ?: ""
        }
    }

    /** Ikuti redirect (mis. spotify.link) dan kembalikan URL akhir. */
    fun resolveRedirect(url: String): String {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { return it.request.url.toString() }
    }
}
