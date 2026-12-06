// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Vays Siti: polis telsizi eşleştirmesi ([RadioMatcher]) ve ses penceresi ([RadioAudio]). */
class RadioMatcherTest {
    private val small = RadioMatcher(listOf(
        "615, requesting backup, got an armed suspect here." to "615, destek istiyorum, burada silahlı bir şüpheli var.",
        "Shots fired Shots fired!" to "Ateş açıldı! Ateş açıldı!",
        "214, all responding units take the east side." to "214, tüm müdahale birimleri doğu tarafını tutsun.",
    ))

    @Test fun matchesWhatWhisperHears() {
        val hit = small.best("Requesting back up, I got an armed suspect here.")
        assertNotNull(hit)
        assertEquals("615, destek istiyorum, burada silahlı bir şüpheli var.", hit!!.turkish)
    }

    @Test fun replacesUnitNumberWithTheHeardOne() {
        assertEquals("569, tüm müdahale birimleri doğu tarafını tutsun.",
            small.best("569, all responding units, take the east side.")!!.turkish)
        // Harf harf okunan numara tek sayı sayılır; eşleşme bozulmaz (numara satırdaki gibi kalır).
        assertNotNull(small.best("5-6-9, all responding units take the east side"))
    }

    @Test fun ignoresSpeechThatIsNotARadioLine() {
        assertNull(small.best("Thank you for watching."))
        assertNull(small.best("I'm going to the store to buy some milk."))
        assertNull(small.best("Hey man, what are you doing over there?"))
    }

    @Test fun findsEachLineInAWindow() {
        val hits = small.match("Shots fired, shots fired! 214, all responding units take the east side.")
        assertEquals(listOf("Shots fired Shots fired!", "214, all responding units take the east side."), hits.map { it.english })
    }

    @Test fun bundledPackLoads() {
        val file = File("src/main/assets/gta6-telsiz.json.gz")
        val matcher = file.inputStream().use { RadioMatcher.load(it) }
        assertTrue(matcher.size > 3000)
        assertNotNull(matcher.best("Officer down. Repeat, officer down."))
    }

    @Test fun plainJsonPackLoadsToo() {
        val json = java.util.zip.GZIPInputStream(File("src/main/assets/gta6-telsiz.json.gz").inputStream()).readBytes()
        assertTrue(RadioMatcher.load(json.inputStream()).size > 3000)
    }

    @Test fun shortLinesMatchOnlyExactly() {
        val m = RadioMatcher(listOf("Copy that!" to "Anlaşıldı!", "Shots fired Shots fired!" to "Ateş açıldı! Ateş açıldı!"))
        assertEquals("Anlaşıldı!", m.best("Copy that.")!!.turkish)
        assertNull(m.best("Copy this."))
        assertNull(m.best("Copy"))
    }

    @Test fun repeatGuardShowsALineOnce() {
        val guard = RadioRepeatGuard(holdMs = 10_000)
        assertTrue(guard.allow("a", 0))
        assertTrue(!guard.allow("a", 4_000))
        assertTrue(guard.allow("a", 15_000))
    }

    @Test fun audioWindowIs16kMonoAndSkipsSilence() {
        val audio = RadioAudio(windowMs = 1000, stepMs = 500)
        val quiet = ShortArray(48_000 * 2)
        assertNull(audio.push(quiet, quiet.size, 2, 48_000))
        val loud = ShortArray(48_000 * 2) { if ((it / 2) % 40 < 20) 8000 else -8000 }
        val window = audio.push(loud, loud.size, 2, 48_000)
        assertNotNull(window)
        assertEquals(16_000, window!!.size)
        assertTrue(RadioAudio.rms(window) > 0.1f)
    }
}
