// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

/**
 * Vays Siti: konuşma tanımanın duyduğu yazıyı oyunun telsiz satırlarıyla eşleştirir. Yalnız güçlü bir eşleşme gösterilir
 * (Whisper'ın müzik ve gürültüde uydurduğu cümleler listede olmadığı için elenir). Birim numarası ("391, ...") duyulanla
 * değiştirilir.
 */
class RadioMatcher(lines: List<Pair<String, String>>, private val minScore: Double = 0.78) {
    data class Hit(val english: String, val turkish: String, val score: Double)

    private class Line(val english: String, val turkish: String, val tokens: List<String>) {
        val keys = tokens.filter { it.length >= 3 && it !in STOP }.toSet()
    }

    // Vays Siti: iki sözcüklü kısa telsiz satırları da ("Copy that!", "Shots fired!") var; onlar yalnız birebir eşleşir.
    private val lines = lines.map { (en, tr) -> Line(en, tr, tokens(en)) }.filter { it.tokens.size >= 2 && it.keys.isNotEmpty() }
    private val index = HashMap<String, MutableList<Int>>().also { map ->
        this.lines.forEachIndexed { i, line -> line.keys.forEach { map.getOrPut(it) { ArrayList() }.add(i) } }
    }

    val size: Int get() = lines.size

    /** Duyulan yazıdaki (birden çok cümle olabilir) eşleşmeler, duyulma sırasıyla. */
    fun match(heard: String): List<Hit> {
        val sentences = heard.split(SENTENCE).map { it.trim() }.filter { it.isNotEmpty() }
        val candidates = ArrayList<String>()
        sentences.forEachIndexed { i, s ->
            candidates += s
            if (i + 1 < sentences.size) candidates += s + " " + sentences[i + 1]
            if (i + 2 < sentences.size) candidates += s + " " + sentences[i + 1] + " " + sentences[i + 2]
        }
        val hits = ArrayList<Hit>()
        for (candidate in candidates) {
            val hit = best(candidate) ?: continue
            if (hits.none { it.english == hit.english }) hits += hit
        }
        // Birleşik aday tek cümleyi de kapsıyorsa (aynı satıra iki yoldan) yinelenmez; üst üste binen satırlardan yüksek puanlı kalır.
        return hits
    }

    fun best(heard: String): Hit? {
        val words = tokens(heard)
        if (words.size < 2) return null
        val counts = HashMap<Int, Int>()
        words.filter { it.length >= 3 && it !in STOP }.toSet().forEach { w -> index[w]?.forEach { counts[it] = (counts[it] ?: 0) + 1 } }
        var best: Line? = null
        var bestScore = 0.0
        for ((i, shared) in counts) {
            val line = lines[i]
            if (shared < minOf(2, line.keys.size)) continue
            val score = 2.0 * lcs(words, line.tokens) / (words.size + line.tokens.size)
            // Kısa satır (üç sözcükten az) yalnız birebir: "copy" tek başına "copy that" sayılmaz.
            if (line.tokens.size < 3 && score < 1.0) continue
            if (score > bestScore || (score == bestScore && best != null && line.tokens.size > best.tokens.size)) {
                best = line
                bestScore = score
            }
        }
        val line = best ?: return null
        if (bestScore < minScore) return null
        return Hit(line.english, withUnit(line, heard), bestScore)
    }

    private fun withUnit(line: Line, heard: String): String {
        val lineNumbers = NUMBER.findAll(line.english).map { it.value }.toList()
        val heardNumbers = NUMBER.findAll(heard).map { it.value }.toList()
        if (lineNumbers.size != 1 || heardNumbers.size != 1 || lineNumbers[0] == heardNumbers[0]) return line.turkish
        return if (line.turkish.contains(lineNumbers[0])) line.turkish.replace(lineNumbers[0], heardNumbers[0]) else line.turkish
    }

    companion object {
        private val SENTENCE = Regex("(?<=[.!?])\\s+|\\n+")
        private val NUMBER = Regex("\\b\\d{2,4}\\b")
        private val STOP = setOf("the", "and", "you", "are", "for", "this", "that", "with", "have", "got", "what", "here", "there")

        /** Küçük harf, noktalama yok, her sayı "#" (birim numaraları satırlarda değişir). */
        fun tokens(text: String): List<String> {
            val words = text.lowercase().replace("'", "").replace("’", "").replace("backup", "back up")
                .replace(Regex("\\d+"), " # ").split(Regex("[^a-z#]+")).filter { it.isNotEmpty() && it !in FILLER }
            // "3-9-1" gibi harf harf okunan numara tek "#" sayılır.
            return words.filterIndexed { i, w -> !(w == "#" && i > 0 && words[i - 1] == "#") }
        }

        private val FILLER = setOf("uh", "um", "uhh", "umm", "hmm")

        private fun lcs(a: List<String>, b: List<String>): Int {
            val row = IntArray(b.size + 1)
            for (x in a) {
                var diag = 0
                for (j in 1..b.size) {
                    val up = row[j]
                    row[j] = if (x == b[j - 1]) diag + 1 else maxOf(row[j], row[j - 1])
                    diag = up
                }
            }
            return row[b.size]
        }

        /** Paket: gzip JSON {format:1, lines:[[en, tr], ...]} (tools/packs/gta6_telsiz.py). */
        fun load(stream: java.io.InputStream): RadioMatcher {
            // Android paketlerken .gz uzantılı varlığı açıp düz JSON olarak koyabilir: ilk iki bayta bakılır.
            val buffered = java.io.BufferedInputStream(stream)
            buffered.mark(2)
            val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
            buffered.reset()
            val source = if (gzip) java.util.zip.GZIPInputStream(buffered) else buffered
            val text = source.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = org.json.JSONObject(text).getJSONArray("lines")
            val lines = ArrayList<Pair<String, String>>(array.length())
            for (i in 0 until array.length()) {
                val pair = array.getJSONArray(i)
                lines += pair.getString(0) to pair.getString(1)
            }
            return RadioMatcher(lines)
        }
    }
}

/** Ekranda kalma süresi: okumaya yetecek kadar, telsizi kapatmayacak kadar kısa. */
fun radioDurationMs(text: String): Int = (2500 + 55 * text.length).coerceAtMost(8000)
