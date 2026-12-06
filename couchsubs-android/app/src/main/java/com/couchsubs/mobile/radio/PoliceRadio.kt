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

    /**
     * Oturum başlamadan çağrılır: ayar açık ve model hazırsa PS5'ten ses istenir ve işleme başlar. Döner: ses istendi mi.
     */
    fun prepare(): Boolean {
        val context = Services.appContext
        val wanted = Services.settings.policeRadio && RadioModel.ready(context) && WhisperBridge.loaded
        runCatching { NativeBridge.setAudioWanted(wanted) }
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
        Log.i(TAG, "PS5 sesi: $channels kanal $rate Hz, kare $frameSize")
    }

    override fun onAudioFrame(opus: ByteArray) {
        if (!Services.settings.policeRadio) return
        packets.offer(opus) // kuyruk doluysa (telefon yetişemedi) paket atılır
    }

    private fun loop() {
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
                        Log.w(TAG, "Opus çözücü açılamadı", error); null
                    } ?: continue
                    audio.reset()
                }
                decoder.decode(packet) { pcm, count ->
                    audio.push(pcm, count, channels, rate)?.let(::recognize)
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
        if (!busy.compareAndSet(false, true)) return
        Thread({
            try {
                val m = matcher ?: Services.appContext.assets.open("gta6-telsiz.json.gz").use { RadioMatcher.load(it) }.also { matcher = it }
                if (whisper == 0L) whisper = WhisperBridge.open(RadioModel.file(Services.appContext).path)
                if (whisper == 0L) return@Thread
                val started = SystemClock.elapsedRealtime()
                val heard = WhisperBridge.transcribe(whisper, window, THREADS, PROMPT).orEmpty()
                val took = SystemClock.elapsedRealtime() - started
                if (heard.isNotBlank()) Log.d(TAG, "duyulan (${took} ms): ${heard.trim().replace('\n', ' ')}")
                for (hit in m.match(heard)) {
                    if (!guard.allow(hit.english, SystemClock.elapsedRealtime())) continue
                    Log.i(TAG, "telsiz: ${hit.english} → ${hit.turkish} (${"%.2f".format(hit.score)})")
                    TranslationService.sendRadio(hit.turkish, radioDurationMs(hit.turkish))
                }
            } catch (error: Throwable) {
                Log.w(TAG, "tanıma hatası", error)
            } finally {
                busy.set(false)
            }
        }, "Vays Whisper").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    private val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
}
