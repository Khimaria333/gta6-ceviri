// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Vays Siti: Whisper modeli (base.en, q5_1, ~60 MB). Ücretsiz; Hugging Face'ten bir kez indirilir, telefonda kalır. */
object RadioModel {
    const val URL_TEXT = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q5_1.bin"
    private const val NAME = "ggml-base.en-q5_1.bin"
    private const val MIN_BYTES = 50_000_000L

    fun file(context: Context) = File(File(context.filesDir, "whisper"), NAME)
    fun ready(context: Context) = file(context).let { it.isFile && it.length() >= MIN_BYTES }

    /** İndirir; [progress] 0..100. Başarısızsa istisna atar (yarım dosya silinir). Arka plan iş parçacığından çağrılmalı. */
    fun download(context: Context, progress: (Int) -> Unit) {
        val target = file(context)
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, "$NAME.part")
        try {
            var url = URL(URL_TEXT)
            var connection: HttpURLConnection
            var hops = 0
            while (true) {
                connection = url.openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                val code = connection.responseCode
                if (code in 300..399 && hops++ < 5) {
                    url = URL(url, connection.getHeaderField("Location"))
                    connection.disconnect()
                    continue
                }
                if (code != 200) throw java.io.IOException("HTTP $code")
                break
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != last) { last = percent; progress(percent) }
                    }
                }
            }
            if (part.length() < MIN_BYTES) throw java.io.IOException("eksik dosya")
            if (!part.renameTo(target)) throw java.io.IOException("kaydedilemedi")
        } finally {
            if (part.exists()) part.delete()
        }
    }

    fun delete(context: Context) {
        file(context).delete()
    }
}
