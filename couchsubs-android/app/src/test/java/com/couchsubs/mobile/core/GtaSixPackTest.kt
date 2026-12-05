// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** gta6-ceviri: açık kaynaklardan kurulan GTA VI paketi (tools/packs/gta6_tr_yama.py) yüklenir, bulunur ve bellekte küçük kalır. */
class GtaSixPackTest {
    private val file = System.getProperty("gta6ceviri.pack")?.let(::File)?.takeIf { it.isFile }

    private fun used(): Long {
        val runtime = Runtime.getRuntime()
        repeat(3) {
            System.gc()
            Thread.sleep(100)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    @Test
    fun packLoadsAndFindsScreenText() {
        val pack = file ?: return
        val before = used()
        val started = System.nanoTime()
        val library = GamePackLibrary({ listOf(pack.name to { pack.readBytes() }) }, null)
        assertEquals(listOf("gta-6"), library.infos.map { it.id })
        val loadMs = (System.nanoTime() - started) / 1_000_000
        val retainedMb = (used() - before) / (1 shl 20)
        println("GTA 6 PAKETİ: $loadMs ms, $retainedMb MB, ${library.infos.sumOf { it.entries }} satır")
        assertTrue("paket bellekte $retainedMb MB", retainedMb < 120)
        assertTrue("paket $loadMs ms'de yüklendi", loadMs < 15_000)

        // Görev hedefi, menü ve diyalog (tam satır).
        assertEquals("Motele git", PackLookup.match(library, "Go to the motel.")?.text)
        assertEquals("Polisleri atlat", PackLookup.match(library, "Lose the cops.")?.text)
        assertEquals("Galibiyet Serisi", PackLookup.match(library, "Winning Streak")?.text)
        assertEquals("Dua edin de içinizden biri iyi nişancı olsun.",
            PackLookup.match(library, "Better hope one of you is a good shot.")?.text)
        // Yazı tanımanın bozduğu uzun satır, oyun tanındıktan sonra bulanık imzayla bulunur.
        val garbled = PackLookup.match(library, "Better hope one of yoU is a good sh0t")
        assertNotNull(garbled)
        // Bulamadığı satırın araması da hızlı.
        val searchStarted = System.nanoTime()
        repeat(20) { PackLookup.match(library, "The quick brown fox jumps over the lazy dog near the river $it.") }
        val perLineMs = (System.nanoTime() - searchStarted) / 1e6 / 20
        println("GTA 6 bulanık arama: satır başına ${"%.2f".format(perLineMs)} ms")
        assertTrue("satır başına $perLineMs ms", perLineMs < 40)
    }
}
