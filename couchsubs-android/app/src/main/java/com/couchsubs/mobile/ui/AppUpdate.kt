// SPDX-License-Identifier: AGPL-3.0-only
// Vays Siti: uygulama içinden güncelleme. GitHub'daki son sürüme bakılır (api.github.com, ücretsiz, hesapsız); yenisi varsa
// ana ekranda kart çıkar, dokununca APK indirilir, SHA256SUMS.txt ile doğrulanır ve Android'in kurulum ekranı açılır.
// Aynı imza olduğu için yeni sürüm eskisinin üstüne kurulur, ayarlar kalır.
package com.couchsubs.mobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.couchsubs.mobile.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object AppUpdate {
    private const val TAG = "VaysGuncelleme"
    private const val LATEST = "https://api.github.com/repos/Khimaria333/gta6-ceviri/releases/latest"
    private const val CHECK_EVERY_MS = 3 * 60 * 60 * 1000L

    data class Release(val version: String, val apkUrl: String, val sumsUrl: String?, val sizeBytes: Long)

    sealed interface State {
        data object Idle : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val percent: Int) : State
        data class Failed(val release: Release?, val message: String) : State
        data object UpToDate : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    @Volatile private var lastCheck = 0L

    /** "1.0.31" > "1.0.30" (sayı sayı). Biçim tutmazsa false. */
    fun newer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() }
        val a = parts(remote)
        val b = parts(local)
        if (a.any { it == null } || a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrNull(i) ?: 0
            val y = b.getOrNull(i) ?: return true
            if (x != y) return x > y
        }
        return false
    }

    /** Son sürüme bakar (arka planda; [force] değilse en çok 3 saatte bir). */
    fun check(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < CHECK_EVERY_MS) return
        if (state is State.Downloading) return
        lastCheck = now
        Thread({
            try {
                val json = JSONObject(get(LATEST))
                val version = json.getString("tag_name").removePrefix("v")
                val assets = json.getJSONArray("assets")
                var apk: Pair<String, Long>? = null
                var sums: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    when (asset.getString("name")) {
                        "VaysSiti.apk" -> apk = asset.getString("browser_download_url") to asset.optLong("size")
                        "SHA256SUMS.txt" -> sums = asset.getString("browser_download_url")
                    }
                }
                val found = apk
                state = if (found != null && newer(version, BuildConfig.VERSION_NAME))
                    State.Available(Release(version, found.first, sums, found.second))
                else if (force) State.UpToDate else State.Idle
            } catch (error: Exception) {
                Log.w(TAG, "Sürüm denetlenemedi", error)
                if (force) state = State.Failed(null, "İnternete ulaşılamadı. Bağlantını kontrol edip tekrar dene.")
            }
        }, "Vays güncelleme").apply { isDaemon = true }.start()
    }

    /** İndirir, doğrular ve kurulum ekranını açar. */
    fun install(context: Context, release: Release) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !app.packageManager.canRequestPackageInstalls()) {
            // Bir kez: "Bu kaynaktan uygulama yüklemeye izin ver". İzin verip geri dönünce tekrar dokunulur.
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        if (state is State.Downloading) return
        state = State.Downloading(release, 0)
        Thread({
            try {
                val folder = File(app.cacheDir, "update").apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                val file = File(folder, "VaysSiti-${release.version}.apk")
                download(release.apkUrl, file) { percent -> state = State.Downloading(release, percent) }
                release.sumsUrl?.let { url ->
                    val expected = get(url).lines().firstOrNull { it.trim().endsWith("VaysSiti.apk") }?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                    if (expected != null && !expected.equals(sha256(file), ignoreCase = true)) {
                        file.delete()
                        throw IllegalStateException("İndirilen dosya bozuk çıktı, tekrar dene.")
                    }
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.logs", file)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                state = State.Available(release)
            } catch (error: Exception) {
                Log.w(TAG, "Güncelleme indirilemedi", error)
                state = State.Failed(release, error.message?.takeIf { error is IllegalStateException }
                    ?: "İndirme yarıda kaldı. Wi-Fi'ı kontrol edip tekrar dene.")
            }
        }, "Vays güncelleme indirme").apply { isDaemon = true }.start()
    }

    private fun open(url: String): HttpURLConnection {
        var target = URL(url)
        repeat(6) {
            val connection = target.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "VaysSiti/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("Accept", "application/vnd.github+json, */*")
            val code = connection.responseCode
            if (code in 300..399) {
                target = URL(target, connection.getHeaderField("Location"))
                connection.disconnect()
            } else if (code == 200) return connection
            else throw java.io.IOException("HTTP $code")
        }
        throw java.io.IOException("çok fazla yönlendirme")
    }

    private fun get(url: String): String = open(url).inputStream.bufferedReader().use { it.readText() }

    private fun download(url: String, file: File, progress: (Int) -> Unit) {
        val connection = open(url)
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(128 * 1024)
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
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Ana ekrandaki güncelleme kartı: yeni sürüm yoksa hiçbir şey çizmez. */
@Composable
fun AppUpdateCard() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { AppUpdate.check() }
    val state = AppUpdate.state
    val release = when (state) {
        is AppUpdate.State.Available -> state.release
        is AppUpdate.State.Downloading -> state.release
        is AppUpdate.State.Failed -> state.release
        else -> null
    } ?: return
    Tile(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.inline)) {
            Text("Yeni sürüm hazır: ${release.version}", style = Tokens.Type.headline, color = Tokens.Color.accentText)
            val mb = if (release.sizeBytes > 0) " (${release.sizeBytes / 1_000_000} MB)" else ""
            Text(
                when (state) {
                    is AppUpdate.State.Downloading -> "İndiriliyor: %${state.percent}"
                    is AppUpdate.State.Failed -> state.message
                    else -> "Şu an ${BuildConfig.VERSION_NAME}. Güncellemek ayarlarını silmez$mb."
                },
                style = Tokens.Type.caption, color = Tokens.Color.secondary,
            )
            if (state !is AppUpdate.State.Downloading) {
                PrimaryButton(if (state is AppUpdate.State.Failed) "Tekrar dene" else "Güncelle") { AppUpdate.install(context, release) }
            }
        }
    }
}

/** Ayarlar › Uygulama: sürüm ve elle denetleme. */
@Composable
fun AppUpdateRow() {
    val state = AppUpdate.state
    var asked by androidx.compose.runtime.remember { mutableStateOf(false) }
    Tile(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.inline)) {
            Text("Sürüm ${BuildConfig.VERSION_NAME}", style = Tokens.Type.headline, color = Tokens.Color.text)
            if (asked) Text(
                when (state) {
                    is AppUpdate.State.UpToDate -> "En son sürümü kullanıyorsun."
                    is AppUpdate.State.Available -> "Yeni sürüm var: ${state.release.version}. Ana ekrandan güncelleyebilirsin."
                    is AppUpdate.State.Downloading -> "İndiriliyor: %${state.percent}"
                    is AppUpdate.State.Failed -> state.message
                    else -> "Bakılıyor…"
                },
                style = Tokens.Type.caption, color = Tokens.Color.secondary,
            )
            SecondaryButton("Güncellemeleri denetle", Modifier.fillMaxWidth()) { asked = true; AppUpdate.check(force = true) }
        }
    }
}
