package dev.shugyo.build

import dev.shugyo.data.Deck
import dev.shugyo.data.Objective
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * The book, cut into short passages, with each passage matched to the objectives it teaches. Every
 * passage belongs to the objective it fits best, so when each objective is worked on with its own
 * passages, every part of the book is read at least once.
 */
internal class Passages(source: String, private val deck: Deck) {
    val chunks: List<String> = split(source)
    private val tf: List<Map<String, Int>> = chunks.map { c -> tokens(c).groupingBy { it }.eachCount() }
    private val len: List<Int> = tf.map { it.values.sum() }
    private val avgLen = len.average().takeIf { !it.isNaN() && it > 0 } ?: 1.0
    private val idf: Map<String, Double>

    /** The book section each passage is in ("13.2"), or "" when it isn't in a numbered section. */
    private val chunkSection: List<String> = run {
        var cur = ""
        chunks.map { c ->
            var atStart = cur
            var first = true
            for (line in c.split('\n')) {
                if (line.isBlank()) continue
                val s = BookOutline.sectionStart(line)
                if (s != null) {
                    if (first) atStart = s
                    cur = s
                }
                first = false
            }
            atStart
        }
    }

    /** Objective id → how well each passage fits it (0–1, 1 for its best passage). */
    private val fit: Map<String, DoubleArray>

    /** Passage index → the objective it fits best. */
    val owner: List<String>

    init {
        val df = HashMap<String, Int>()
        tf.forEach { m -> m.keys.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val n = chunks.size
        idf = df.mapValues { (_, f) -> ln(1.0 + (n - f + 0.5) / (f + 0.5)) }
        fit = deck.objectives.associate { o ->
            val q = query(o)
            // A passage from the objective's own book section counts for more; one from another section, for less.
            val own = BookOutline.numberOf(o.section)
            val raw = DoubleArray(n) { i ->
                val sec = chunkSection[i]
                val factor = if (own.isEmpty() || sec.isEmpty()) 1.0 else if (sec == own) 1.6 else 0.45
                score(q, i) * factor
            }
            val top = raw.maxOrNull()?.takeIf { it > 0 } ?: 1.0
            o.id to DoubleArray(n) { raw[it] / top }
        }
        owner = List(n) { i -> deck.objectives.maxByOrNull { fit[it.id]!![i] }?.id.orEmpty() }
    }

    val isEmpty get() = chunks.isEmpty()

    /**
     * The passages for these objectives, in book order: all the ones they own, then the next best
     * fits until [budget] characters (never more than [cap]).
     */
    fun forObjectives(ids: List<String>, budget: Int = 24_000, cap: Int = 44_000): String {
        if (chunks.isEmpty()) return ""
        val best = DoubleArray(chunks.size) { i -> ids.maxOfOrNull { fit[it]?.get(i) ?: 0.0 } ?: 0.0 }
        val owned = chunks.indices.filter { owner[it] in ids }.sortedByDescending { best[it] }
        val picked = LinkedHashSet<Int>()
        var size = 0
        for (i in owned) {
            if (size + chunks[i].length > cap && picked.isNotEmpty()) break
            picked.add(i)
            size += chunks[i].length
        }
        for (i in chunks.indices.sortedByDescending { best[it] }) {
            if (i in picked) continue
            if (best[i] < 0.15 || size + chunks[i].length > budget) continue
            picked.add(i)
            size += chunks[i].length
        }
        return picked.sorted().joinToString("\n…\n") { chunks[it].trim() }
    }

    private fun query(o: Objective): Map<String, Double> {
        val q = HashMap<String, Double>()
        fun add(text: String, w: Double) = tokens(text).forEach { q[it] = (q[it] ?: 0.0) + w }
        add(o.text, 3.0)
        add(o.simple, 1.0)
        add(o.explain, 1.0)
        deck.termsFor(o).forEach { add(it.term, 3.0); add(it.definition, 0.5) }
        o.lesson.forEach { add(it.title, 1.0); add(it.text, 0.5) }
        deck.cardsFor(o).forEach { add(it.front, 0.5) }
        deck.tablesFor(o).forEach { add(it.title, 1.5) }
        deck.figuresFor(o).forEach { add(it.caption, 1.0) }
        return q
    }

    private fun score(q: Map<String, Double>, i: Int): Double {
        val k1 = 1.2
        val b = 0.75
        var s = 0.0
        val m = tf[i]
        for ((t, w) in q) {
            val f = m[t] ?: continue
            val idfT = idf[t] ?: continue
            s += sqrt(w) * idfT * f * (k1 + 1) / (f + k1 * (1 - b + b * len[i] / avgLen))
        }
        return s
    }

    companion object {
        private const val TARGET = 2_000
        private val STOP = setOf(
            "the", "and", "for", "are", "with", "that", "this", "from", "into", "they", "their", "them", "its",
            "can", "has", "have", "been", "was", "were", "will", "not", "but", "all", "any", "each", "which",
            "what", "when", "how", "why", "who", "also", "such", "than", "then", "these", "those", "there",
            "other", "more", "most", "some", "only", "one", "two", "may", "use", "used", "using", "like",
            "your", "you", "our", "out", "about", "over", "between", "both", "after", "before", "during",
        )

        fun tokens(text: String): List<String> =
            Regex("[a-z0-9]+").findAll(text.lowercase()).map { it.value }
                .filter { (it.length >= 3 || it.any(Char::isDigit)) && it !in STOP }
                .map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
                .toList()

        /** About [TARGET] characters each, breaking at a heading, a new page or a blank line, never mid-table. */
        fun split(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val out = ArrayList<String>()
            val cur = StringBuilder()
            for (line in text.split('\n')) {
                val t = line.trimStart()
                val heading = t.startsWith("#") || t.startsWith("=== Page")
                val inTable = t.startsWith("|")
                val canBreak = !inTable && (heading || t.isEmpty())
                if (cur.length >= TARGET && canBreak || cur.length >= TARGET * 3 && !inTable) {
                    if (cur.isNotBlank()) out.add(cur.toString())
                    cur.setLength(0)
                }
                cur.append(line).append('\n')
            }
            if (cur.isNotBlank()) out.add(cur.toString())
            // Fold tiny pieces into the one before.
            val merged = ArrayList<String>()
            for (c in out) {
                if (merged.isNotEmpty() && c.length < TARGET / 4) merged[merged.size - 1] = merged.last() + c
                else merged.add(c)
            }
            return merged
        }
    }
}
