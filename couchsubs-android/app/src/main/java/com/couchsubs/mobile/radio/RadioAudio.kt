// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import kotlin.math.sqrt

/**
 * Vays Siti: PS5'in 48 kHz sesini Whisper'ın istediği 16 kHz tek kanala indirir ve son [windowMs] milisaniyeyi tutar. Her
 * [stepMs]'de bir pencere hazır olur; çok sessiz pencereler atlanır (pil). Saf Kotlin, birim testli.
 */
class RadioAudio(
    private val windowMs: Int = 6000,
    private val stepMs: Int = 2000,
    private val silence: Float = 0.006f,
) {
    private val ring = FloatArray(RATE * windowMs / 1000)
    private var filled = 0
    private var write = 0
    private var sinceStep = 0
    private var carry = 0f
    private var carryCount = 0

    /** [pcm]: 16 bit iç içe (interleaved) örnekler. Hazır pencere varsa döner (sıradan eskiye doğru sıralı kopya). */
    fun push(pcm: ShortArray, count: Int, channels: Int, rate: Int): FloatArray? {
        val ratio = (rate / RATE).coerceAtLeast(1)
        var ready: FloatArray? = null
        var i = 0
        while (i + channels <= count) {
            var sum = 0f
            for (c in 0 until channels) sum += pcm[i + c]
            carry += sum / channels / 32768f
            carryCount++
            if (carryCount == ratio) {
                ring[write] = carry / ratio
                write = (write + 1) % ring.size
                if (filled < ring.size) filled++
                carry = 0f
                carryCount = 0
                sinceStep++
                if (sinceStep >= RATE * stepMs / 1000 && filled == ring.size) {
                    sinceStep = 0
                    val window = snapshot()
                    if (rms(window) >= silence) ready = window
                }
            }
            i += channels
        }
        return ready
    }

    fun reset() {
        filled = 0; write = 0; sinceStep = 0; carry = 0f; carryCount = 0
    }

    private fun snapshot(): FloatArray {
        val out = FloatArray(ring.size)
        val head = ring.size - write
        System.arraycopy(ring, write, out, 0, head)
        System.arraycopy(ring, 0, out, head, write)
        return out
    }

    companion object {
        const val RATE = 16000
        fun rms(samples: FloatArray): Float {
            var sum = 0.0
            for (s in samples) sum += s * s
            return sqrt(sum / maxOf(1, samples.size)).toFloat()
        }
    }
}

/** Aynı satır (pencereler üst üste bindiği için iki üç kez duyulur) kısa sürede bir kez gösterilir. */
class RadioRepeatGuard(private val holdMs: Long = 12_000) {
    private val shown = LinkedHashMap<String, Long>()
    fun allow(english: String, now: Long): Boolean {
        shown.entries.removeAll { now - it.value > holdMs }
        if (shown.containsKey(english)) return false
        shown[english] = now
        return true
    }
}
