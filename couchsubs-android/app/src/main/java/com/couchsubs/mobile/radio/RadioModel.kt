// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Vays Siti: Whisper modeli (tiny.en, q5_1, ~32 MB). Ücretsiz; Hugging Face'ten bir kez indirilir, telefonda kalır. base.en
 * (60 MB) iki çekirdekte 5 sn'lik parçayı ~5 sn'de çözüyor, telsizin çoğu kaçıyordu; tiny.en birkaç kat hızlı ve telefonu
 * daha az ısıtır. Eşleştirme listesi hataları zaten tolere ediyor. Eski base.en dosyası tiny gelene kadar kullanılır.
 */
object RadioModel {
    const val URL_TEXT = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en-q5_1.bin"
    private const val NAME = "ggml-tiny.en-q5_1.bin"
    private const val OLD_NAME = "ggml-base.en-q5_1.bin"
    private const val MIN_BYTES = 25_000_000L

    private fun fast(context: Context) = File(File(context.filesDir, "whisper"), NAME)
    private fun old(context: Context) = File(File(context.filesDir, "whisper"), OLD_NAME)
    private fun ok(file: File) = file.isFile && file.length() >= MIN_BYTES

    /** Kullanılacak model: hızlı olan varsa o, yoksa eski. */
    fun file(context: Context): File = fast(context).takeIf { ok(it) } ?: old(context)
    fun ready(context: Context) = ok(fast(context)) || ok(old(context))
    /** Yalnız eski (yavaş) model var: hızlı modele geçiş önerilir. */
    fun onlyOld(context: Context) = !ok(fast(context)) && ok(old(context))

    /** İndirir; [progress] 0..100. Başarısızsa istisna atar (yarım dosya silinir). Arka plan iş parçacığından çağrılmalı. */
    fun download(context: Context, progress: (Int) -> Unit) {
        val target = fast(context)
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
            old(context).delete()
        } finally {
            if (part.exists()) part.delete()
        }
    }

    fun delete(context: Context) {
        fast(context).delete()
        old(context).delete()
    }
}
