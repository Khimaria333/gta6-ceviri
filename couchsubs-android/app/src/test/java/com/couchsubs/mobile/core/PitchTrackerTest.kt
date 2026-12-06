// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.core

import com.couchsubs.mobile.service.PhoneDubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Vays Siti: konuşanın ses perdesi ([PitchTracker]) ve dublajda kullanımı. */
class PitchTrackerTest {
    private fun voice(hz: Double, rate: Int = PitchTracker.RATE, seconds: Double = 1.0) =
        FloatArray((rate * seconds).toInt()) { t -> (0.3 * (1..5).sumOf { h -> sin(2 * PI * hz * h * t / rate) / h }).toFloat() }

    @Test fun findsLowAndHighVoices() {
        for (hz in listOf(95.0, 120.0, 200.0, 240.0, 290.0)) {
            val found = PitchTracker.estimate(voice(hz), PitchTracker.RATE)
            assertNotNull(found)
            assertEquals(hz, found!!.toDouble(), hz * 0.06)
        }
    }

    @Test fun silenceHasNoPitch() {
        assertNull(PitchTracker.estimate(FloatArray(8000), PitchTracker.RATE))
    }

    @Test fun tracksTheGameStream() {
        val tracker = PitchTracker()
        val wave = voice(220.0, rate = 48_000)
        val pcm = ShortArray(wave.size * 2) { (wave[it / 2] * 32767).toInt().toShort() }
        tracker.push(pcm, pcm.size, 2, 48_000)
        val hz = tracker.current()
        assertNotNull(hz)
        assertTrue(PitchTracker.voiceFor(hz!!).female)
        assertTrue(!PitchTracker.voiceFor(110f).female)
    }

    @Test fun hintChoosesTheVoiceForUnnamedLines() {
        val cast = VoiceCast()
        assertEquals(DubbingVoice.FEMALE_3, cast.voiceFor(SpokenLine("Hi", "Selam", hint = DubbingVoice.FEMALE_3)))
        assertEquals(DubbingVoice.MALE_1, cast.voiceFor(SpokenLine("Hi", "Selam")))
    }

    @Test fun radioEffectKeepsTheWavReadable() {
        val rate = 22_050
        val samples = 2205
        val wav = ByteArray(44 + samples * 2)
        fun put(at: Int, text: String) = text.forEachIndexed { i, c -> wav[at + i] = c.code.toByte() }
        fun int(at: Int, v: Int) { for (i in 0..3) wav[at + i] = (v shr (8 * i)).toByte() }
        fun short(at: Int, v: Int) { wav[at] = v.toByte(); wav[at + 1] = (v shr 8).toByte() }
        put(0, "RIFF"); int(4, 36 + samples * 2); put(8, "WAVE"); put(12, "fmt "); int(16, 16); short(20, 1); short(22, 1)
        int(24, rate); int(28, rate * 2); short(32, 2); short(34, 16); put(36, "data"); int(40, samples * 2)
        for (i in 0 until samples) short(44 + i * 2, (sin(2 * PI * 1000 * i / rate) * 12000).toInt())
        PhoneDubber.radioize(wav)
        assertEquals(100, PhoneDubber.wavDurationMs(wav))
        assertNotNull(PhoneDubber.wavPcm(wav))
    }
}
