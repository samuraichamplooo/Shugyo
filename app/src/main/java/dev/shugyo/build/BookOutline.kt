package dev.shugyo.build

import dev.shugyo.data.Deck
import dev.shugyo.data.Objective
import kotlin.math.ln

/**
 * The book's own structure: its numbered sections ("13.2 Stage I: …") and each section's Learning
 * Outcomes. Used to put a set's objectives into their sections in book order, and to add any outcome
 * the set is missing as a new objective (the deep check then fills it).
 */
object BookOutline {
    data class Section(val number: String, val title: String, val outcomes: List<String>, val start: Int, val end: Int) {
        val label get() = "$number $title"
    }

    private val HEAD = Regex("^#{1,3}\\s*(\\d+\\.\\d+)\\s+(.+)$")
    private val OUTCOMES = Regex("^#{1,6}\\s*(\\d+\\.\\d+)\\s+LEARNING OUTCOMES", RegexOption.IGNORE_CASE)
    private val PAGE = Regex("^=== Page:?\\s*(\\d+\\.\\d+)?")

    /** "13.10" sorts after "13.9". */
    fun order(number: String): Long {
        val parts = number.split('.').map { it.toLongOrNull() ?: 0 }
        return (parts.getOrElse(0) { 0 }) * 1000 + (parts.getOrElse(1) { 0 })
    }

    fun numberOf(section: String) = section.substringBefore(' ').takeIf { Regex("\\d+\\.\\d+").matches(it) }.orEmpty()

    /** The section a line of the book starts (a numbered heading or a page for one), or null. */
    fun sectionStart(line: String): String? {
        val t = line.trim()
        if (OUTCOMES.containsMatchIn(t)) return null
        HEAD.find(t)?.let { return it.groupValues[1] }
        PAGE.find(t)?.let { return it.groupValues[1] }   // "" for a page with no section (end-of-chapter)
        return null
    }

    fun sections(book: String): List<Section> {
        if (book.isBlank()) return emptyList()
        val lines = book.split('\n')
        val offsets = IntArray(lines.size + 1)
        for (i in lines.indices) offsets[i + 1] = offsets[i] + lines[i].length + 1
        val heads = LinkedHashMap<String, Pair<Int, String>>()   // number → (line, title)
        val outcomeLines = HashMap<String, MutableList<String>>()
        var i = 0
        while (i < lines.size) {
            val t = lines[i].trim()
            val oc = OUTCOMES.find(t)
            if (oc != null) {
                val num = oc.groupValues[1]
                val list = outcomeLines.getOrPut(num) { ArrayList() }
                var k = i + 1
                while (k < lines.size) {
                    val x = lines[k].trim()
                    if (x.isEmpty()) {
                        k++
                        continue
                    }
                    if (x.startsWith("#") || x.startsWith("GLOSSARY") || x.startsWith("===") || x.startsWith("**") ||
                        x.startsWith("- ") || x.startsWith("Page ") || x.startsWith("|")
                    ) break
                    val clean = x.trimStart('•', '·', '*', ' ').replace(Regex("^\\d+[.)]\\s*"), "").trim()
                    if (clean.length >= 12) list.add(clean)
                    k++
                }
                i = k
                continue
            }
            HEAD.find(t)?.let { m -> heads.putIfAbsent(m.groupValues[1], i to m.groupValues[2].trim()) }
            i++
        }
        val nums = heads.keys.sortedBy { order(it) }
        return nums.mapIndexed { n, num ->
            val (line, title) = heads.getValue(num)
            val nextLine = nums.getOrNull(n + 1)?.let { heads.getValue(it).first } ?: lines.size
            Section(num, title, outcomeLines[num].orEmpty().distinct(), offsets[line], offsets[nextLine])
        }
    }

    private fun words(s: String): Set<String> = Passages.tokens(s).toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else (a intersect b).size.toDouble() / (a union b).size

    /**
     * Puts each objective in its book section, adds outcomes the set doesn't have yet as new (empty)
     * objectives, and orders everything like the book. Returns the set unchanged when the book has no
     * numbered sections. The messages say what changed.
     */
    fun apply(d: Deck, book: String): Pair<Deck, List<String>> {
        val secs = sections(book)
        if (secs.isEmpty()) return d to emptyList()
        val notes = ArrayList<String>()

        // 1. Objectives that are one of the book's outcomes (matched one-to-one, best matches first).
        data class Hit(val obj: Int, val sec: Int, val out: Int, val sim: Double)
        val hits = ArrayList<Hit>()
        d.objectives.forEachIndexed { oi, o ->
            val wo = words(o.text)
            secs.forEachIndexed { si, s ->
                s.outcomes.forEachIndexed { k, text ->
                    val sim = jaccard(wo, words(text))
                    if (sim >= 0.5) hits.add(Hit(oi, si, k, sim))
                }
            }
        }
        val placed = HashMap<Int, Pair<Int, Int>>()   // objective → (section, position)
        val usedOutcomes = HashSet<Pair<Int, Int>>()
        for (h in hits.sortedByDescending { it.sim }) {
            if (h.obj in placed || (h.sec to h.out) in usedOutcomes) continue
            placed[h.obj] = h.sec to h.out
            usedOutcomes.add(h.sec to h.out)
        }

        // 2. Other objectives go to the section whose text fits them best.
        val texts = secs.map { s -> Passages.tokens(book.substring(s.start.coerceAtMost(book.length), s.end.coerceAtMost(book.length))) }
        val tf = texts.map { t -> t.groupingBy { it }.eachCount() }
        val df = HashMap<String, Int>()
        tf.forEach { m -> m.keys.forEach { df[it] = (df[it] ?: 0) + 1 } }
        fun idf(t: String) = ln(1.0 + secs.size.toDouble() / (df[t] ?: secs.size))
        d.objectives.forEachIndexed { oi, o ->
            if (oi in placed) return@forEachIndexed
            val q = HashMap<String, Double>()
            fun add(s: String, w: Double) = Passages.tokens(s).forEach { q[it] = (q[it] ?: 0.0) + w }
            add(o.text, 3.0)
            d.termsFor(o).forEach { add(it.term, 2.0) }
            o.lesson.forEach { add(it.title, 1.0) }
            val best = secs.indices.maxByOrNull { si -> q.entries.sumOf { (t, w) -> w * idf(t) * ln(1.0 + (tf[si][t] ?: 0)) } } ?: 0
            placed[oi] = best to 1000 + oi
        }

        // 3. Outcomes no objective covers become new objectives.
        val existing = d.objectives.map { it.id }.toMutableSet()
        val added = ArrayList<Pair<Objective, Pair<Int, Int>>>()
        secs.forEachIndexed { si, s ->
            s.outcomes.forEachIndexed { k, text ->
                if ((si to k) in usedOutcomes) return@forEachIndexed
                var id = "bk${s.number.replace('.', '_')}_o${k + 1}"
                while (id in existing) id += "b"
                existing.add(id)
                added.add(Objective(id, text, "", "", emptyList(), section = s.label) to (si to k))
            }
        }
        if (added.isNotEmpty()) notes.add("Added ${added.size} objective${if (added.size == 1) "" else "s"} from the book's Learning Outcomes that the set was missing.")

        val all = d.objectives.mapIndexed { oi, o ->
            val (si, pos) = placed.getValue(oi)
            Triple(o.copy(section = secs[si].label), si, pos)
        } + added.map { (o, at) -> Triple(o, at.first, at.second) }
        val sorted = all.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
        val moved = sorted.map { it.id } != d.objectives.map { it.id } || sorted.zip(d.objectives).any { (a, b) -> a.section != b.section }
        if (moved) notes.add("Put the objectives into the book's sections, in book order.")
        return (if (moved) d.copy(objectives = sorted) else d) to notes
    }
}
