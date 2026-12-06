// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vays Siti: bütün karede paketteki yazıların alan olması ([PackSweep]). */
class PackSweepTest {
    private val pack = setOf("Go to the motel.", "Hold the button to open the map.", "Lose the cops.", "Map", "Settings", "Better hope one of you is a good shot.")
        .map { PackKey.canon(it) }.toSet()
    private var now = 0L
    private fun sweep() = PackSweep({ PackKey.canon(it) in pack }, { now })

    private fun line(text: String, left: Double, top: Double, width: Double = 0.2, height: Double = 0.03) =
        TextLine(text, TextBox(left, top, left + width, top + height))

    @Test
    fun knownTextBecomesAreaAfterTwoSightings() {
        val sweep = sweep()
        val lines = listOf(line("Go to the motel.", 0.40, 0.88), line("PIZZA THIS", 0.10, 0.30))
        assertTrue(sweep.update(lines, emptyList()).isEmpty())
        now += PackSweep.INTERVAL_MS
        val areas = sweep.update(lines, emptyList())
        assertEquals(1, areas.size)
        assertTrue(areas[0].auto)
        assertTrue(areas[0].region.top < 0.88 && areas[0].region.bottom > 0.91)
    }

    @Test
    fun longKnownTextIsShownAtOnce() {
        val sweep = sweep()
        assertEquals(1, sweep.update(listOf(line("Hold the button to open the map.", 0.30, 0.10, 0.4)), emptyList()).size)
    }

    @Test
    fun shortMenuLabelsAreFound() {
        val sweep = sweep()
        val lines = listOf(line("Map", 0.05, 0.10, 0.05), line("Settings", 0.05, 0.30, 0.08))
        sweep.update(lines, emptyList())
        now += PackSweep.INTERVAL_MS
        assertEquals(2, sweep.update(lines, emptyList()).size)
    }

    @Test
    fun movingTextIsNotKept() {
        val sweep = sweep()
        sweep.update(listOf(line("Lose the cops.", 0.10, 0.20)), emptyList())
        now += PackSweep.INTERVAL_MS
        assertTrue(sweep.update(listOf(line("Lose the cops.", 0.30, 0.50)), emptyList()).isEmpty())
    }

    @Test
    fun textInsideAnotherAreaIsSkipped() {
        val sweep = sweep()
        val lines = listOf(line("Go to the motel.", 0.40, 0.88))
        val subtitle = TextBox(0.14, 0.62, 0.86, 0.97)
        sweep.update(lines, listOf(subtitle))
        now += PackSweep.INTERVAL_MS
        assertTrue(sweep.update(lines, listOf(subtitle)).isEmpty())
    }

    @Test
    fun goneTextIsDropped() {
        val sweep = sweep()
        val lines = listOf(line("Lose the cops.", 0.10, 0.20))
        sweep.update(lines, emptyList())
        now += PackSweep.INTERVAL_MS
        assertEquals(1, sweep.update(lines, emptyList()).size)
        now += PackSweep.GONE_MS + 1
        assertTrue(sweep.update(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun controllerGlyphReadsAreTrimmed() {
        val sweep = sweep()
        val lines = listOf(line("SETTINGS L1", 0.70, 0.40), line("O Map", 0.70, 0.50))
        sweep.update(lines, emptyList())
        now += PackSweep.INTERVAL_MS
        assertEquals(2, sweep.update(lines, emptyList()).size)
        assertEquals(listOf("RADIO MENU ©", "RADIO MENU"), PackSweep.glyphVariants("RADIO MENU ©"))
    }

    @Test
    fun glyphTrimNarrowsTheBoxToTheWords() {
        val known: (String) -> Boolean = { PackKey.canon(it) in pack }
        val words = listOf(TextWord("Settings", TextBox(0.70, 0.40, 0.78, 0.43)), TextWord("L3", TextBox(0.79, 0.40, 0.81, 0.43)))
        val line = TextLine("Settings L3", TextBox(0.70, 0.40, 0.81, 0.43), words)
        val trimmed = GlyphTrim.trim(line, known)
        assertEquals("Settings", trimmed.text)
        assertEquals(0.78, trimmed.box!!.right, 1e-9)
        // Atılınca da pakette yoksa satıra dokunulmaz.
        val other = TextLine("Pizza L3", TextBox(0.70, 0.40, 0.81, 0.43),
            listOf(TextWord("Pizza", TextBox(0.70, 0.40, 0.78, 0.43)), TextWord("L3", TextBox(0.79, 0.40, 0.81, 0.43))))
        assertTrue(GlyphTrim.trim(other, known) === other)
    }

    @Test
    fun gateAcceptsOnlyPackText() {
        PackGate.known = { PackKey.canon(it) in pack }
        try {
            assertTrue(PackGate.allKnown(listOf("Map", "Settings")))
            assertFalse(PackGate.allKnown(listOf("Map", "Pizza")))
        } finally {
            PackGate.known = null
        }
        assertFalse(PackGate.allKnown(listOf("Map")))
    }
}
