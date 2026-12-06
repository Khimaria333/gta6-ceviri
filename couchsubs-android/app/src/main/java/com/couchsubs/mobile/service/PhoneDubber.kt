// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.couchsubs.mobile.core.DubbingOutput
import com.couchsubs.mobile.core.DubbingVoice
import com.couchsubs.mobile.core.SpokenLine
import com.couchsubs.mobile.core.SubtitleServer
import com.couchsubs.mobile.core.VoiceCast
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Telefonda Türkçe dublaj: çeviri telefonun kendi Türkçe sesiyle (TextToSpeech) okunur. iPhone PhoneDubber ve Windows'taki
 * "Hızlı" dublajla aynı: indirme yok, karakterler ton ve hızla ayrılır ([DubbingVoice.pitch], [DubbingVoice.rate]), ses
 * atamaları ([VoiceCast]) masaüstüyle aynı kural. Ses ya bu telefondan çalar ya da WAV olarak TV uygulamasına gider
 * ([SubtitleServer.sendSpeech]). Yeni altyazı gelince eski cümleler kesilir: dublaj hep ekrandaki altyazıyı söyler.
 */
class PhoneDubber(context: Context) {
    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "CouchSubs dubbing").apply { isDaemon = true } }
    private val generation = AtomicInteger()
    private val ready = CountDownLatch(1)
    @Volatile private var turkish = false
    private val done = java.util.concurrent.ConcurrentHashMap<String, CountDownLatch>()
    // Vays Siti: Google'ın konuşma motoru kuruluysa o (Türkçede birden çok gerçek ses var); yoksa telefonun varsayılanı.
    private val tts: TextToSpeech = TextToSpeech(appContext, { status ->
        if (status == TextToSpeech.SUCCESS) turkish = setTurkish()
        ready.countDown()
    }, "com.google.android.tts")

    /** Vays Siti: telefonun Türkçe sesleri kadın/erkek ayrılmış (ilk kullanımda bir kez ölçülür, saklanır). */
    private var cast6: Map<DubbingVoice, android.speech.tts.Voice>? = null
    private var castTried = false

    /** Altyazı sunucusu (çeviri sürerken); yoksa TV'ye ses gitmez. */
    @Volatile var server: SubtitleServer? = null
    /** Yeni bir karaktere ses verildi; ayarlara kaydedilir (JSON, bkz. [VoiceCast.toJson]). */
    @Volatile var onCastChanged: ((String) -> Unit)? = null
    /** Ses atamaları: ayarlardaki JSON değişince yeniden okunur; tireli konuşmanın sırası oturum boyunca korunur. */
    private var cast = VoiceCast()
    private var castJson: String? = null

    init {
        // Türkçe sesler ilk kullanımı beklemeden ayrılsın (bir kez; sonraki açılışlarda kayıttan).
        worker.execute { if (ready.await(10, TimeUnit.SECONDS)) realVoices() }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { utteranceId?.let { done.remove(it)?.countDown() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { utteranceId?.let { done.remove(it)?.countDown() } }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { done.remove(it)?.countDown() } }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceId?.let { done.remove(it)?.countDown() } }
        })
    }

    /** Telefonda Türkçe ses var mı (yoksa ayarlarda ses paketinin nereden ekleneceği yazar). */
    fun hasTurkishVoice(): Boolean {
        ready.await(2, TimeUnit.SECONDS)
        return turkish
    }

    private fun setTurkish(): Boolean = try {
        tts.setLanguage(Locale.forLanguageTag("tr-TR")) >= TextToSpeech.LANG_AVAILABLE
    } catch (error: Exception) {
        false
    }

    fun speak(lines: List<SpokenLine>, castJson: String?, output: DubbingOutput) {
        if (lines.isEmpty()) return
        stop()
        val number = generation.get()
        val queue = lines.takeLast(BACKLOG)
        worker.execute {
            busy.set(true)
            try { speakQueued(number, queue, output, castJson) } finally { busy.set(false) }
        }
    }

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun speakQueued(number: Int, queue: List<SpokenLine>, output: DubbingOutput, castJson: String?) {
        if (castJson != this.castJson) {
            cast = VoiceCast.fromJson(castJson)
            this.castJson = castJson
        }
        run(number, queue, output)
    }

    /** Ayarlardaki "Dinle": deneme cümlesi her zaman bu telefondan çalar. */
    fun preview(voice: DubbingVoice) {
        stop()
        worker.execute {
            if (!ready.await(5, TimeUnit.SECONDS)) return@execute
            realVoices()
            tone(voice)
            tts.speak(PREVIEW, TextToSpeech.QUEUE_FLUSH, null, "preview")
        }
    }

    fun stop() {
        generation.incrementAndGet()
        runCatching { tts.stop() }
        done.values.forEach { it.countDown() }
        done.clear()
        server?.stopSpeech()
    }

    private fun run(number: Int, lines: List<SpokenLine>, output: DubbingOutput) {
        if (!ready.await(5, TimeUnit.SECONDS)) return
        realVoices()
        for ((index, line) in lines.withIndex()) {
            if (generation.get() != number) return
            val before = cast.assignments
            val voice = cast.voiceFor(line)
            if (cast.assignments != before) cast.toJson().let { json -> castJson = json; onCastChanged?.invoke(json) }
            // Sırada bekleyen replik varsa biraz hızlanır (altyazının gerisinde kalmasın); ünlemde biraz daha canlı.
            val waiting = lines.size - 1 - index
            val shout = line.turkish.trimEnd().endsWith("!")
            tone(voice, rate = 1f + 0.12f * waiting + (if (shout) 0.06f else 0f), pitch = if (shout) 1.04f else 1f)
            val id = "line-$number-${System.nanoTime()}"
            val finished = CountDownLatch(1).also { done[id] = it }
            when (output) {
                DubbingOutput.PHONE -> {
                    tts.speak(line.turkish, TextToSpeech.QUEUE_ADD, null, id)
                    finished.await(30, TimeUnit.SECONDS)
                }
                DubbingOutput.TV -> {
                    val file = File(appContext.cacheDir, "speech.wav")
                    if (tts.synthesizeToFile(line.turkish, null, file, id) != TextToSpeech.SUCCESS) { done.remove(id); continue }
                    finished.await(30, TimeUnit.SECONDS)
                    if (generation.get() != number) return
                    val wav = runCatching { file.readBytes() }.getOrNull() ?: continue
                    val milliseconds = wavDurationMs(wav) ?: continue
                    server?.sendSpeech(wav, milliseconds)
                    // TV sesi ağdan alıp çalmaya biraz geç başlar; sıradaki cümle bunu kesmesin.
                    sleepUnlessStopped(number, milliseconds + 250L)
                }
            }
        }
    }

    private fun tone(voice: DubbingVoice, rate: Float = 1f, pitch: Float = 1f) {
        val real = cast6?.get(voice)
        if (real != null) {
            runCatching { tts.voice = real }
            // Gerçek ses kendi cinsiyetinde: ton yalnız aynı sesi paylaşan karakterleri ayıracak kadar oynar.
            tts.setPitch((VARIATION[voice] ?: 1f) * pitch)
            tts.setSpeechRate((voice.rate * rate).coerceIn(0.8f, 1.5f))
        } else {
            tts.setPitch(voice.pitch * pitch)
            tts.setSpeechRate((voice.rate * rate).coerceIn(0.8f, 1.5f))
        }
    }

    /**
     * Vays Siti: telefonun Türkçe seslerini (internet istemeyenler) bir kez kadın/erkek ayırır: her sesle kısa bir cümle
     * dosyaya okunur, perdesi ölçülür ([PitchTracker.estimate]). Sonuç ayarlarda saklanır. Kadın seslerinden üçü kadın
     * karakterlere, erkek seslerinden üçü erkek karakterlere dağıtılır; bir cinsiyette ses yoksa eski yönteme (tek sesin
     * tonuyla oynama) düşülür.
     */
    private fun realVoices() {
        if (castTried) return
        castTried = true
        try {
            val prefs = appContext.getSharedPreferences("vays_dublaj", Context.MODE_PRIVATE)
            val voices = tts.voices.orEmpty().filter {
                it.locale.language == "tr" && !it.isNetworkConnectionRequired &&
                    !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }.sortedBy { it.name }
            if (voices.size < 2) return
            val female = ArrayList<android.speech.tts.Voice>()
            val male = ArrayList<android.speech.tts.Voice>()
            for (voice in voices) {
                val key = "hz:" + voice.name
                var hz = prefs.getFloat(key, -1f)
                if (hz < 0f) {
                    hz = measure(voice) ?: 0f
                    prefs.edit().putFloat(key, hz).apply()
                }
                if (hz <= 0f) continue
                if (hz >= com.couchsubs.mobile.core.PitchTracker.FEMALE_HZ) female += voice else male += voice
            }
            if (female.isEmpty() || male.isEmpty()) return
            val map = HashMap<DubbingVoice, android.speech.tts.Voice>()
            val f = DubbingVoice.entries.filter { it.female }
            val m = DubbingVoice.entries.filter { !it.female }
            f.forEachIndexed { i, v -> map[v] = female[i % female.size] }
            m.forEachIndexed { i, v -> map[v] = male[i % male.size] }
            VARIATION.clear()
            // Aynı sesi paylaşan karakterler hafif tonla ayrılır (ses sayısı 3'ten azsa).
            for ((group, list) in listOf(f to female, m to male)) {
                group.forEachIndexed { i, v -> VARIATION[v] = if (list.size >= group.size) 1f else listOf(1f, 1.09f, 0.92f)[i / list.size % 3] }
            }
            cast6 = map
            Log.i(TAG, "Türkçe sesler: kadın ${female.map { it.name }}, erkek ${male.map { it.name }}")
        } catch (error: Exception) {
            Log.w(TAG, "Türkçe sesler ayrılamadı", error)
        }
    }

    private fun measure(voice: android.speech.tts.Voice): Float? {
        val file = File(appContext.cacheDir, "voice-probe.wav")
        val id = "probe-${System.nanoTime()}"
        val finished = CountDownLatch(1).also { done[id] = it }
        tts.voice = voice
        tts.setPitch(1f)
        tts.setSpeechRate(1f)
        if (tts.synthesizeToFile("Merhaba, bugün hava çok güzel ve deniz sakin görünüyor.", null, file, id) != TextToSpeech.SUCCESS) {
            done.remove(id); return null
        }
        finished.await(15, TimeUnit.SECONDS)
        val wav = runCatching { file.readBytes() }.getOrNull() ?: return null
        val pcm = wavPcm(wav) ?: return null
        return com.couchsubs.mobile.core.PitchTracker.estimate(pcm.first, pcm.second)
    }

    /** Vays Siti: telsiz satırını telsiz sesiyle (dar bant, hafif cızırtı) TV'de okur; dublaj sürüyorsa araya girmez. */
    fun speakRadio(text: String) {
        val output = com.couchsubs.mobile.Services.settings.dubbingOutput
        if (busy.get()) return
        val number = generation.get()
        worker.execute {
            if (!ready.await(5, TimeUnit.SECONDS) || generation.get() != number) return@execute
            realVoices()
            tone(DubbingVoice.MALE_3, rate = 1.1f)
            val id = "radio-${System.nanoTime()}"
            val finished = CountDownLatch(1).also { done[id] = it }
            if (output == DubbingOutput.PHONE) {
                tts.speak(text, TextToSpeech.QUEUE_ADD, null, id)
                finished.await(30, TimeUnit.SECONDS)
                return@execute
            }
            val file = File(appContext.cacheDir, "radio.wav")
            if (tts.synthesizeToFile(text, null, file, id) != TextToSpeech.SUCCESS) { done.remove(id); return@execute }
            finished.await(30, TimeUnit.SECONDS)
            if (generation.get() != number) return@execute
            val wav = runCatching { file.readBytes() }.getOrNull() ?: return@execute
            radioize(wav)
            val milliseconds = wavDurationMs(wav) ?: return@execute
            server?.sendSpeech(wav, milliseconds)
        }
    }

    private fun sleepUnlessStopped(number: Int, milliseconds: Long) {
        val until = System.currentTimeMillis() + milliseconds
        while (generation.get() == number && System.currentTimeMillis() < until) Thread.sleep(50)
    }

    companion object {
        private const val TAG = "CouchSubsDubbing"
        /** Aynı gerçek sesi paylaşan karakterlerin ton çarpanı ([realVoices]). */
        private val VARIATION = java.util.concurrent.ConcurrentHashMap<DubbingVoice, Float>()

        /** WAV'ın 16 bit PCM'i tek kanal float (-1..1) ve örnekleme hızı; değilse null. */
        fun wavPcm(wav: ByteArray): Pair<FloatArray, Int>? {
            val (offset, size, rate, channels) = wavData(wav) ?: return null
            val frames = size / 2 / channels
            val out = FloatArray(frames)
            for (i in 0 until frames) {
                var sum = 0
                for (c in 0 until channels) {
                    val at = offset + (i * channels + c) * 2
                    sum += ((wav[at + 1].toInt() shl 8) or (wav[at].toInt() and 0xff)).toShort().toInt()
                }
                out[i] = sum / channels / 32768f
            }
            return out to rate
        }

        /** (veri başı, veri boyu, hız, kanal) — 16 bit PCM WAV değilse null. */
        private fun wavData(wav: ByteArray): IntArray? {
            fun int(at: Int) = (wav[at].toInt() and 0xff) or ((wav[at + 1].toInt() and 0xff) shl 8) or
                ((wav[at + 2].toInt() and 0xff) shl 16) or ((wav[at + 3].toInt() and 0xff) shl 24)
            fun short(at: Int) = (wav[at].toInt() and 0xff) or ((wav[at + 1].toInt() and 0xff) shl 8)
            if (wav.size < 44 || String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
            var at = 12
            var rate = 0; var channels = 1; var bits = 16
            while (at + 8 <= wav.size) {
                val id = String(wav, at, 4, Charsets.US_ASCII)
                val size = int(at + 4)
                if (size < 0) return null
                if (id == "fmt " && at + 24 <= wav.size) { channels = short(at + 10).coerceAtLeast(1); rate = int(at + 12); bits = short(at + 22) }
                if (id == "data") {
                    if (bits != 16 || rate <= 0) return null
                    return intArrayOf(at + 8, minOf(size, wav.size - at - 8), rate, channels)
                }
                at += 8 + size
            }
            return null
        }

        /**
         * Telsiz efekti (yerinde): 300–3000 Hz dar bant (birinci derece süzgeçler), hafif doyurma ve çok az cızırtı.
         */
        fun radioize(wav: ByteArray) {
            val (offset, size, rate, channels) = wavData(wav) ?: return
            val dt = 1.0 / rate
            val hpA = 1.0 / (1.0 + 2 * Math.PI * 300 * dt)
            val lpA = (2 * Math.PI * 3000 * dt) / (1.0 + 2 * Math.PI * 3000 * dt)
            var prevIn = 0.0; var hp = 0.0; var lp = 0.0
            val random = java.util.Random(7)
            val samples = size / 2
            for (i in 0 until samples step channels) {
                val at = offset + i * 2
                val x = ((wav[at + 1].toInt() shl 8) or (wav[at].toInt() and 0xff)).toShort() / 32768.0
                hp = hpA * (hp + x - prevIn); prevIn = x
                lp += lpA * (hp - lp)
                var y = Math.tanh(lp * 2.2) * 0.8 + (random.nextDouble() - 0.5) * 0.02
                y = y.coerceIn(-1.0, 1.0)
                val v = (y * 32767).toInt()
                for (c in 0 until channels) {
                    val o = offset + (i + c) * 2
                    if (o + 1 < wav.size) { wav[o] = (v and 0xff).toByte(); wav[o + 1] = ((v shr 8) and 0xff).toByte() }
                }
            }
        }

        /** Bekleyen en çok cümle (masaüstüyle aynı): fazlası eskiden başlayarak atlanır. */
        const val BACKLOG = 3
        const val PREVIEW = "Merhaba, oyundaki karakterleri Türkçe seslendireceğim."

        /** RIFF/WAVE başlığından süre (ms); PCM değilse ya da başlık bozuksa null. */
        fun wavDurationMs(wav: ByteArray): Int? {
            fun int(at: Int) = (wav[at].toInt() and 0xff) or ((wav[at + 1].toInt() and 0xff) shl 8) or
                ((wav[at + 2].toInt() and 0xff) shl 16) or ((wav[at + 3].toInt() and 0xff) shl 24)
            if (wav.size < 44 || String(wav, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null
            var at = 12
            var byteRate = 0
            while (at + 8 <= wav.size) {
                val id = String(wav, at, 4, Charsets.US_ASCII)
                val size = int(at + 4)
                if (id == "fmt " && at + 16 <= wav.size) byteRate = int(at + 16)
                if (id == "data") {
                    if (byteRate <= 0) return null
                    val bytes = minOf(size.toLong() and 0xffffffffL, (wav.size - at - 8).toLong())
                    return (bytes * 1000 / byteRate).toInt()
                }
                at += 8 + size
                if (size < 0) return null
            }
            Log.w(TAG, "WAV: veri parçası yok")
            return null
        }
    }
}
