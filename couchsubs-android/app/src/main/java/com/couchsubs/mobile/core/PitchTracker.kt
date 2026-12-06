// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.core

import kotlin.math.sqrt

/**
 * Vays Siti: oyundaki konuşanın ses perdesi (temel frekans). PS5 sesinin son ~2 saniyesi 8 kHz tek kanalda tutulur;
 * altyazı gelince konuşanın sesi kalın mı ince mi bakılır ve dublaj ona uygun Türkçe sesi seçer. Aynı yöntem telefonun
 * Türkçe seslerinin kadın mı erkek mi olduğunu anlamak için de kullanılır ([estimate]). Saf Kotlin, birim testli.
 */
class PitchTracker(seconds: Int = 2) {
    private val ring = FloatArray(RATE * seconds)
    private var write = 0
    private var filled = 0
    private var carry = 0f
    private var carryCount = 0

    /** [pcm]: 16 bit iç içe örnekler (PS5: 48 kHz, 2 kanal). */
    @Synchronized
    fun push(pcm: ShortArray, count: Int, channels: Int, rate: Int) {
        val ratio = (rate / RATE).coerceAtLeast(1)
        var i = 0
        while (i + channels <= count) {
            var sum = 0f
            for (c in 0 until channels) sum += pcm[i + c]
            carry += sum / channels / 32768f
            if (++carryCount == ratio) {
                ring[write] = carry / ratio
                write = (write + 1) % ring.size
                if (filled < ring.size) filled++
                carry = 0f
                carryCount = 0
            }
            i += channels
        }
    }

    /** Son [millis] ms'deki konuşmanın perdesi (Hz); konuşma bulunamazsa null. */
    @Synchronized
    fun current(millis: Int = 1500): Float? {
        val n = minOf(filled, RATE * millis / 1000)
        if (n < FRAME * 3) return null
        val out = FloatArray(n)
        for (k in 0 until n) out[k] = ring[(write - n + k + ring.size) % ring.size]
        return estimate(out, RATE)
    }

    @Synchronized
    fun reset() {
        write = 0; filled = 0; carry = 0f; carryCount = 0
    }

    companion object {
        const val RATE = 8000
        private const val FRAME = 320 // 40 ms
        private const val HOP = 160
        private const val MIN_HZ = 70
        private const val MAX_HZ = 400
        /** Bu perdeden ince ses kadın sayılır. */
        const val FEMALE_HZ = 165f

        /**
         * Örneklerin ([rate] Hz, tek kanal, -1..1) konuşma perdesi: 40 ms'lik sesli çerçevelerde normalize öz ilinti, en az
         * 5 çerçevenin ortancası. Yeterli sesli çerçeve yoksa null.
         */
        fun estimate(samples: FloatArray, rate: Int): Float? {
            val signal = if (rate == RATE) samples else resample(samples, rate)
            val found = ArrayList<Float>()
            var start = 0
            val minLag = RATE / MAX_HZ
            val maxLag = RATE / MIN_HZ
            while (start + FRAME + maxLag <= signal.size) {
                var energy = 0.0
                for (k in start until start + FRAME) energy += signal[k] * signal[k]
                val rms = sqrt(energy / FRAME)
                if (rms >= 0.01) {
                    val corr = DoubleArray(maxLag - minLag + 1)
                    var best = 0.0
                    for (lag in minLag..maxLag) {
                        var dot = 0.0; var a = 0.0; var b = 0.0
                        for (k in start until start + FRAME) {
                            val x = signal[k]; val y = signal[k + lag]
                            dot += x * y; a += x * x; b += y * y
                        }
                        corr[lag - minLag] = if (a > 0 && b > 0) dot / sqrt(a * b) else 0.0
                        if (corr[lag - minLag] > best) best = corr[lag - minLag]
                    }
                    // En güçlüye yakın ilk tepe: periyodun katlarını (oktav hatası, ince sesi kalın sanma) seçmez.
                    if (best >= 0.6) for (i in corr.indices) {
                        val prev = if (i > 0) corr[i - 1] else -1.0
                        val next = if (i + 1 < corr.size) corr[i + 1] else -1.0
                        if (corr[i] >= 0.85 * best && corr[i] >= prev && corr[i] >= next) {
                            found += RATE.toFloat() / (minLag + i)
                            break
                        }
                    }
                }
                start += HOP
            }
            if (found.size < 5) return null
            found.sort()
            return found[found.size / 2]
        }

        private fun resample(samples: FloatArray, rate: Int): FloatArray {
            val step = rate.toDouble() / RATE
            val out = FloatArray((samples.size / step).toInt())
            for (k in out.indices) {
                val from = (k * step).toInt()
                val to = minOf(samples.size, ((k + 1) * step).toInt().coerceAtLeast(from + 1))
                var sum = 0f
                for (j in from until to) sum += samples[j]
                out[k] = sum / (to - from)
            }
            return out
        }

        /** Perdeye göre dublaj sesi: kalından inceye üç erkek, üç kadın. */
        fun voiceFor(hz: Float): DubbingVoice = when {
            hz < 115f -> DubbingVoice.MALE_1
            hz < 140f -> DubbingVoice.MALE_3
            hz < FEMALE_HZ -> DubbingVoice.MALE_2
            hz < 205f -> DubbingVoice.FEMALE_2
            hz < 245f -> DubbingVoice.FEMALE_3
            else -> DubbingVoice.FEMALE_1
        }
    }
}
