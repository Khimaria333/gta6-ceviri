// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.core

import kotlin.math.max
import kotlin.math.min

/**
 * Vays Siti: oyunun kendi metniyle ekran yazısı bulma. Karenin tamamı aralıklarla okunur; satırları ya da blokları GTA 6
 * paketinde bulunan yazılar ([known]) geçici ekran yazısı alanı ([ExtraArea.auto]) olur ve [RegionWatcher] onları
 * okuyup paketten çevirir, yerinde çizer. Karo bulucunun ([ScreenTextDetector]) kaçırdığı menü, görev, ipucu ve kısa
 * etiketleri yakalar: paketteki 579 bin satır oyunun bütün yazısıdır, eşleşen satır kesinlikle oyunun yazısıdır.
 *
 * Kurallar: yazı en az iki taramada aynı yerde görünmeli (kamera dönerken kayan dünya yazısı alan olmaz); başka bir alanın
 * (altyazı, telefon, bildirim, bulucunun alanı) içindeki yazı ikinci kez önerilmez; görünmez olunca [GONE_MS] sonra düşer.
 */
class PackSweep(private val known: (String) -> Boolean, private val clock: () -> Long = monotonicClock) {
    companion object {
        /** İki tarama arası (bütün kare okuması ~60–120 ms; altyazı okumasını aksatmasın). */
        const val INTERVAL_MS = 500L
        const val FAST_LETTERS = 16
        /** Görünmeyen yazının alanı bu kadar sonra bırakılır. */
        const val GONE_MS = 1500L
        /** Alanın yazının çevresine payı (karenin oranı). */
        const val PAD_X = 0.01
        const val PAD_Y = 0.008
        /** Aynı anda en çok bu kadar tarama alanı. */
        const val MAX_AREAS = 16
        /** Yazıda en az bu kadar harf. */
        const val MIN_LETTERS = 2
        /** İki taramada yeri bu kadar oynayan yazı aynı yazıdır. */
        const val MOVE = 0.012
        /** Başka alanla örtüşmesi kutusunun bu oranını aşan yazı o alanındır. */
        const val OVERLAP = 0.4
        const val NAME = "Paket yazısı"
        const val ID_PREFIX = "pack-sweep-"

        fun overlapShare(a: TextBox, b: TextBox): Double {
            val w = min(a.right, b.right) - max(a.left, b.left)
            val h = min(a.bottom, b.bottom) - max(a.top, b.top)
            if (w <= 0 || h <= 0) return 0.0
            val area = (a.right - a.left) * (a.bottom - a.top)
            return if (area <= 0) 0.0 else w * h / area
        }

        fun letters(text: String) = text.count { it.isLetter() }

        /**
         * Tuş simgesi okuması atılmış biçimler: menü etiketinin yanındaki simge (L1, R3, ⊗, ○) yazı tanımada "L1", "O",
         * "©" gibi kısa bir parça olur ve satır paketteki etiketle eşleşmez. Baştaki ve sondaki en çok iki kısa parça
         * (≤2 karakter ya da harfsiz) atılarak denenir; özgün metin ilk sıradadır.
         */
        fun glyphVariants(text: String): List<String> {
            val out = linkedSetOf(text.trim())
            var words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            // Önce yalnız sondaki simge, sonra baştaki de: "3D View R3" → "3D View" (3D sözcüktür, atılmaz).
            while (words.size > 1 && isGlyph(words.last())) words = words.dropLast(1)
            out.add(words.joinToString(" "))
            while (words.size > 1 && isGlyph(words.first())) words = words.drop(1)
            out.add(words.joinToString(" "))
            return out.filter { letters(it) >= MIN_LETTERS }
        }

        private val PAD_BUTTONS = setOf("L1", "L2", "L3", "R1", "R2", "R3", "LB", "RB", "LT", "RT", "LS", "RS")

        /** Kumanda simgesinin okunuşu: tuş adı (L3, R1), tek karakter (O, X, ©) ya da harfsiz parça (○, ⊗, □). */
        fun isGlyph(word: String): Boolean {
            val w = word.trim().trim('(', ')', '[', ']')
            return w.isEmpty() || w.length == 1 || w.none { it.isLetter() } || w.uppercase() in PAD_BUTTONS
        }
    }

    private class Track(val id: String, val key: String, var box: TextBox, var sightings: Int, var lastSeen: Long) {
        /** Vays Siti: uzun yazı (en az [FAST_LETTERS] harf) pakette birebir bulunduysa ilk görüşte gösterilir: okuma hatası
         *  uzun bir cümleyi pakettekiyle tesadüfen eşleştiremez. Kısa yazılar ("Map") yine iki kez görülmeyi bekler. */
        val fast = key.count { it.isLetter() } >= FAST_LETTERS
        val shown get() = sightings >= 2 || fast
    }

    private val tracks = mutableListOf<Track>()
    private var counter = 0
    @Volatile private var lastAt = Long.MIN_VALUE / 2

    /** Taramanın zamanı geldi mi (iş parçacığı dışında da çağrılır). */
    fun due(now: Long = clock()): Boolean = now - lastAt >= INTERVAL_MS

    /** Şu an önerilen alanlar (en az iki kez görülmüş yazılar). */
    @get:Synchronized
    val areas: List<ExtraArea>
        get() = tracks.filter { it.shown }.take(MAX_AREAS).map { area(it) }

    @Synchronized
    fun reset() {
        tracks.clear()
    }

    /**
     * Bütün karenin satırları ([lines], kutular kareye oranla) ve başka alanların yerleri ([excluded]); paketteki yazıların
     * güncel alanları döner.
     */
    @Synchronized
    fun update(lines: List<TextLine>, excluded: List<TextBox>): List<ExtraArea> {
        val now = clock()
        lastAt = now
        val found = matches(lines).filter { (_, box) -> excluded.none { overlapShare(box, it) > OVERLAP } }
        for ((key, box) in found) {
            val same = tracks.firstOrNull { it.key == key && close(it.box, box) }
            if (same != null) {
                same.box = box
                same.sightings++
                same.lastSeen = now
            } else {
                tracks.add(Track(ID_PREFIX + (counter++), key, box, 1, now))
            }
        }
        tracks.removeAll { now - it.lastSeen > GONE_MS || (!it.shown && it.lastSeen != now) }
        return areas
    }

    /** Pakette bulunan bloklar ve tek satırlar: (anahtar, kareye oranla kutu). Blok eşleşirse satırları ayrıca denenmez. */
    internal fun matches(lines: List<TextLine>): List<Pair<String, TextBox>> {
        val boxed = lines.filter { it.box != null && letters(it.text) >= MIN_LETTERS }
        if (boxed.isEmpty()) return emptyList()
        val out = mutableListOf<Pair<String, TextBox>>()
        for (block in Reading.blocks(boxed, TextBox(0.0, 0.0, 1.0, 1.0))) {
            val members = block.map { boxed[it] }
            val whole = members.joinToString(" ") { it.text.trim() }
            if (members.size > 1 && accept(whole)) {
                out.add(PackKey.canon(whole) to members.map { it.box!! }.reduce { a, b -> a.union(b) })
                continue
            }
            for (line in members) if (accept(line.text)) out.add(PackKey.canon(line.text) to line.box!!)
        }
        return out
    }

    private fun accept(text: String): Boolean {
        val plain = text.trim()
        if (letters(plain) < MIN_LETTERS || PackKey.canon(plain).isEmpty()) return false
        // Yalnız sayı ve simge (sayaç, para) paketten gelse de çevrilmez.
        if (plain.count { it.isDigit() } > letters(plain)) return false
        return glyphVariants(plain).any { variant -> runCatching { known(variant) }.getOrDefault(false) }
    }

    private fun close(a: TextBox, b: TextBox) =
        kotlin.math.abs(a.left - b.left) <= MOVE && kotlin.math.abs(a.top - b.top) <= MOVE &&
            kotlin.math.abs(a.right - b.right) <= MOVE * 2 && kotlin.math.abs(a.bottom - b.bottom) <= MOVE

    private fun area(track: Track): ExtraArea {
        val b = track.box
        val region = CropRegion(
            top = max(0.0, b.top - PAD_Y), bottom = min(1.0, b.bottom + PAD_Y),
            left = max(0.0, b.left - PAD_X), right = min(1.0, b.right + PAD_X),
        )
        return ExtraArea(id = track.id, name = NAME, region = region, auto = true)
    }
}

/** Vays Siti: oyunun paketinde bulunan yazı (tam eşleşme); paket yüklenince [TranslationService] verir. */
object PackGate {
    @Volatile var known: ((String) -> Boolean)? = null

    /** Bütün parçalar pakette mi (kısa menü etiketi gürültü sayılmasın diye). */
    fun allKnown(paragraphs: List<String>): Boolean {
        val check = known ?: return false
        if (paragraphs.isEmpty()) return false
        return paragraphs.all { part ->
            PackSweep.glyphVariants(part).any { variant -> runCatching { check(variant) }.getOrDefault(false) }
        }
    }
}

/**
 * Vays Siti: menü satırının başında ya da sonunda okunan tuş simgesi ("ORTALA" yanında "L3", "⊗" yerine "©") satırdan
 * atılır; kutu kalan sözcüklere daralır. Böylece örtü simgenin üstüne gelmez (oyunun kendi simgesi görünür kalır) ve satır
 * paketle eşleşir. Yalnız atılınca pakette bulunan satırda uygulanır; özgün satır pakette varsa ya da sözcük kutuları yoksa
 * dokunulmaz ("3D View" gibi gerçek kısa sözcükler korunur).
 */
object GlyphTrim {
    fun apply(reading: Reading): Reading {
        val known = PackGate.known ?: return reading
        var changed = false
        val lines = reading.lines.map { line ->
            val trimmed = trim(line, known)
            if (trimmed !== line) changed = true
            trimmed
        }
        return if (changed) Reading(lines) else reading
    }

    internal fun trim(line: TextLine, known: (String) -> Boolean): TextLine {
        val words = line.words ?: return line
        if (words.size < 2 || line.box == null) return line
        if (runCatching { known(line.text.trim()) }.getOrDefault(false)) return line
        var end = words.size
        while (end > 1 && PackSweep.isGlyph(words[end - 1].text)) end--
        var start = 0
        // Önce yalnız sondaki simge atılır; satır yine bulunmazsa baştaki de.
        var text = words.subList(0, end).joinToString(" ") { it.text }
        if (end == words.size || !runCatching { known(text) }.getOrDefault(false)) {
            while (end - start > 1 && PackSweep.isGlyph(words[start].text)) start++
            if (start == 0 && end == words.size) return line
            text = words.subList(start, end).joinToString(" ") { it.text }
            if (!runCatching { known(text) }.getOrDefault(false)) return line
        }
        val kept = words.subList(start, end)
        val box = kept.map { it.box }.reduce { a, b -> a.union(b) }
        val icons = line.icons?.filter { PackSweep.overlapShare(it.box, box) > 0.5 }?.takeIf { it.isNotEmpty() }
        return line.copy(text = text, box = box, words = kept, icons = icons)
    }
}
