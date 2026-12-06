// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import android.os.SystemClock
import android.util.Log
import com.couchsubs.mobile.Services
import com.couchsubs.mobile.remoteplay.NativeAudioListener
import com.couchsubs.mobile.remoteplay.NativeBridge
import com.couchsubs.mobile.service.TranslationService
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Vays Siti: polis telsizi çevirisi. Oyun telsizi altyazılamaz; PS5'in sesi (Remote Play) telefonda Whisper'la yazıya
 * çevrilir, oyunun telsiz satırlarıyla eşleşirse Türkçesi TV'de sol üstte 🚓 ile gösterilir. Ayar kapalıyken PS5'ten ses
 * hiç istenmez. Her şey telefonda; internet yalnız modelin bir kez indirilmesi için.
 *
 * Ses akışı: libchiaki (Opus) → [OpusPcm] → [RadioAudio] (16 kHz, 6 sn pencere, 2 sn adım) → Whisper → [RadioMatcher].
 */
object PoliceRadio : NativeAudioListener {
    private const val TAG = "VaysTelsiz"
    private const val PROMPT = "Dispatch, this is 391. Suspect on foot, heading north. Requesting backup. Copy that, all units respond."

    private val packets = ArrayBlockingQueue<ByteArray>(400)
    @Volatile private var header: Pair<Int, Int>? = null
    private val running = AtomicBoolean(false)
    private val busy = AtomicBoolean(false)
    @Volatile private var matcher: RadioMatcher? = null
    @Volatile private var whisper = 0L
    private val guard = RadioRepeatGuard()
    /** Vays Siti: konuşanın ses perdesi (dublaj sesi seçimi için); PS5 sesi açıkken sürekli beslenir. */
    val pitch = com.couchsubs.mobile.core.PitchTracker()
    @Volatile private var radioOn = false

    // Tanı bilgisi (Ayarlar'daki telsiz kutusunda canlı gösterilir).
    @Volatile private var state = "Kapalı"
    @Volatile private var packetCount = 0L
    @Volatile private var pcmCount = 0L
    @Volatile private var windowCount = 0
    @Volatile private var heardCount = 0
    @Volatile private var hitCount = 0
    @Volatile private var lastHeard = ""
    @Volatile private var lastMs = 0L
    @Volatile private var lastError = ""

    /** Ayarlar'da gösterilen durum satırları. */
    fun status(): String = buildString {
        append("Durum: ").append(state)
        append("\nPS5 ses paketi: ").append(packetCount).append(" · çözülen ses: ").append(pcmCount / 48000).append(" sn")
        append("\nDinlenen parça: ").append(windowCount).append(" · yazıya dökülen: ").append(heardCount)
        if (lastMs > 0) append(" (son ").append(lastMs).append(" ms)")
        append(" · eşleşen: ").append(hitCount)
        if (lastHeard.isNotEmpty()) append("\nSon duyulan: ").append(lastHeard.take(160))
        if (lastError.isNotEmpty()) append("\nHata: ").append(lastError.take(160))
    }

    /**
     * Oturum başlamadan çağrılır: ayar açık ve model hazırsa PS5'ten ses istenir ve işleme başlar. Döner: ses istendi mi.
     */
    fun prepare(): Boolean {
        val context = Services.appContext
        val on = Services.settings.policeRadio
        val model = RadioModel.ready(context)
        val library = on && model && WhisperBridge.loaded
        radioOn = on && model && library
        // Dublaj açıkken de ses istenir: konuşanın sesi kalın mı ince mi, Türkçe ses ona göre seçilir.
        val wanted = radioOn || Services.settings.dubbingEnabled
        state = when {
            !on && wanted -> "Telsiz kapalı (PS5 sesi dublaj için alınıyor)"
            !on -> "Kapalı"
            !model -> "Model indirilmemiş"
            !library -> "Konuşma tanıma kütüphanesi yüklenemedi"
            else -> "PS5'ten ses isteniyor (bağlantı kuruldu)"
        }
        val set = runCatching { NativeBridge.setAudioWanted(wanted) }
        set.exceptionOrNull()?.let { lastError = "ses isteği: ${it.javaClass.simpleName} ${it.message}" }
        if (!wanted) {
            runCatching { NativeBridge.setAudioListener(null) }
            return false
        }
        runCatching { NativeBridge.setAudioListener(this) }
        if (running.compareAndSet(false, true)) Thread(::loop, "Vays telsiz").apply { isDaemon = true }.start()
        return true
    }

    override fun onAudioHeader(channels: Int, rate: Int, frameSize: Int) {
        header = channels.coerceIn(1, 2) to (if (rate > 0) rate else 48000)
        state = "PS5 sesi geliyor ($channels kanal, $rate Hz)"
        Log.i(TAG, "PS5 sesi: $channels kanal $rate Hz, kare $frameSize")
    }

    override fun onAudioFrame(opus: ByteArray) {
        packetCount++
        packets.offer(opus) // kuyruk doluysa (telefon yetişemedi) paket atılır
    }

    private fun loop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        var decoder: OpusPcm? = null
        val audio = RadioAudio()
        try {
            while (true) {
                val packet = packets.poll(30, java.util.concurrent.TimeUnit.SECONDS)
                if (packet == null) {
                    // Akış durdu (oturum bitti): çözücü bırakılır, sonraki oturumda yeniden kurulur.
                    decoder?.close(); decoder = null; audio.reset()
                    continue
                }
                val (channels, rate) = header ?: (2 to 48000)
                if (decoder == null || decoder.channels != channels || decoder.rate != rate) {
                    decoder?.close()
                    decoder = try { OpusPcm(channels, rate) } catch (error: Exception) {
                        Log.w(TAG, "Opus çözücü açılamadı", error)
                        lastError = "Opus çözücü: ${error.javaClass.simpleName} ${error.message}"
                        null
                    } ?: continue
                    audio.reset()
                }
                try {
                    decoder.decode(packet) { pcm, count ->
                        pcmCount += count / channels
                        pitch.push(pcm, count, channels, rate)
                        if (radioOn && Services.settings.policeRadio) audio.push(pcm, count, channels, rate)?.let(::recognize)
                    }
                } catch (error: Exception) {
                    lastError = "çözme: ${error.javaClass.simpleName} ${error.message}"
                    decoder.close(); decoder = null
                }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "telsiz döngüsü durdu", error)
        } finally {
            decoder?.close()
            running.set(false)
        }
    }

    /** Pencereyi ayrı iş parçacığında yazıya çevirir; önceki bitmediyse bu pencere atlanır (gecikme birikmesin). */
    private fun recognize(window: FloatArray) {
        windowCount++
        if (SystemClock.elapsedRealtime() < restUntil) return
        if (hot()) { state = "Telefon ısındı: telsiz ekran çevirisi yavaşlamasın diye bekliyor"; return }
        if (!busy.compareAndSet(false, true)) return
        if (state.startsWith("Telefon ısındı")) state = "PS5 sesi geliyor, dinliyor"
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try {
                val m = matcher ?: openPack().use { RadioMatcher.load(it) }.also { matcher = it }
                if (whisper == 0L) whisper = WhisperBridge.open(RadioModel.file(Services.appContext).path)
                if (whisper == 0L) { lastError = "model açılamadı (dosya bozuk olabilir: modeli silip yeniden indir)"; return@Thread }
                val started = SystemClock.elapsedRealtime()
                val heard = WhisperBridge.transcribe(whisper, window, THREADS, PROMPT).orEmpty()
                val took = SystemClock.elapsedRealtime() - started
                lastMs = took
                val flat = heard.trim().replace('\n', ' ')
                if (flat.isNotBlank()) {
                    heardCount++
                    lastHeard = flat
                    Log.d(TAG, "duyulan (${took} ms): $flat")
                    if (Services.settings.policeRadioDebug) TranslationService.sendRadio("👂 " + flat.take(140), 4000)
                }
                for (hit in m.match(heard)) {
                    if (!guard.allow(hit.english, SystemClock.elapsedRealtime())) continue
                    hitCount++
                    Log.i(TAG, "telsiz: ${hit.english} → ${hit.turkish} (${"%.2f".format(hit.score)})")
                    TranslationService.sendRadio(hit.turkish, radioDurationMs(hit.turkish))
                    // Dublaj açıksa telsiz satırı da telsiz sesiyle okunur (konuşma sürüyorsa araya girmez).
                    if (Services.settings.dubbingEnabled) Services.dubber.speakRadio(hit.turkish)
                }
            } catch (error: Throwable) {
                Log.w(TAG, "tanıma hatası", error)
                lastError = "tanıma: ${error.javaClass.simpleName} ${error.message}"
            } finally {
                restUntil = SystemClock.elapsedRealtime() + REST_MS
                busy.set(false)
            }
        }, "Vays Whisper").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    /** Paket: Android .gz uzantısını kaldırıp açılmış koyabilir; iki ad da denenir. */
    private fun openPack(): java.io.InputStream {
        val assets = Services.appContext.assets
        return try { assets.open("gta6-telsiz.json") } catch (_: java.io.IOException) { assets.open("gta6-telsiz.json.gz") }
    }

    /** Ekran okumanın önüne geçmesin: 2 çekirdek, düşük öncelik. */
    private const val THREADS = 3
    /** İki tanıma arasında en az bu kadar boşluk (işlemci ekran okumaya kalsın, telefon ısınmasın). */
    private const val REST_MS = 500L
    @Volatile private var restUntil = 0L

    /** Telefon ciddi ısındıysa telsiz bekler: ısınınca ekran okuma da yavaşlar. */
    private fun hot(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 29) return false
        val power = Services.appContext.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager ?: return false
        // Oyun sırasında (şarjda) telefon çoğu zaman "orta" ısıda; telsiz yalnız ciddi ısınmada bekler.
        return power.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_SEVERE
    }
}
