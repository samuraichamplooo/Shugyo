package dev.shugyo.data

import kotlin.random.Random

/**
 * Cram: fast recall across chapters, one card at a time. Key terms (say what it means, then flip), mix-ups
 * (two look-alike terms: say the difference), and learning outcomes (answer it, then see the steps), in
 * book order section by section.
 */
object Cram {
    sealed interface Card {
        val id: String
        val deck: Deck
        val section: String
    }

    class TermCard(override val id: String, override val deck: Deck, override val section: String, val term: Term) : Card
    class MixCard(override val id: String, override val deck: Deck, override val section: String, val a: Term, val b: Term) : Card
    class OutcomeCard(override val id: String, override val deck: Deck, override val section: String, val o: Objective) : Card
    /** A practice question on the section, answered right there. */
    class QCard(override val id: String, override val deck: Deck, override val section: String, val q: Question) : Card

    /**
     * [essentials]: just what each learning objective needs: the objective itself, the key term it rests on,
     * and one question per section (the full chapter has every key term, the mix-ups and two questions per
     * objective).
     */
    fun build(
        decks: List<Deck>, terms: Boolean, mixes: Boolean, outcomes: Boolean, shuffle: Boolean, seed: Int,
        questions: Boolean = true, essentials: Boolean = false,
    ): List<Card> {
        val out = ArrayList<Card>()
        for (d in decks) {
            val pairs = if (mixes) pairs(d) else emptyList()
            val usedPair = HashSet<String>()
            val bySection = d.objectives.groupBy { it.section }
            for ((section, objs) in bySection) {
                val part = ArrayList<Card>()
                val shown = HashSet<String>()
                var sectionMix = 0
                val sectionQs = ArrayList<Question>()
                // Each learning objective first, then its own key terms, their mix-ups, and its questions.
                for (o in objs) {
                    if (outcomes) part.add(OutcomeCard("o:${d.id}:${o.id}", d, section, o))
                    val ts = (if (essentials) core(d, o) else d.termsFor(o)).filter { it.definition.isNotBlank() && shown.add(it.id) }
                    if (terms) ts.forEach { part.add(TermCard("t:${d.id}:${it.id}", d, section, it)) }
                    if (mixes) {
                        val ids = ts.map { it.id }.toSet()
                        pairs.filter { (a, b) -> a.id in ids || b.id in ids }.forEach { (a, b) ->
                            val key = listOf(a.id, b.id).sorted().joinToString("|")
                            if (!essentials && usedPair.add(key)) {
                                part.add(MixCard("m:${d.id}:$key", d, section, a, b))
                                sectionMix++
                            }
                        }
                    }
                    // Two practice questions per objective: understanding and a scenario first (the key terms
                    // already cover plain recall).
                    if (questions && essentials) sectionQs.addAll(d.questionsFor(o))
                    if (questions && !essentials) {
                        val qs = d.questionsFor(o).sortedByDescending { it.level }
                        val picked = (listOfNotNull(qs.firstOrNull { it.level == 3 }, qs.firstOrNull { it.level == 2 }) + qs).distinct().take(2)
                        picked.forEach { q -> part.add(QCard("q:${d.id}:${q.id}", d, section, q.shuffledChoices(Random((q.id + seed).hashCode())))) }
                    }
                }
                // Essentials: one question for the whole section, a scenario if there is one, at the end.
                (sectionQs.firstOrNull { it.level == 3 } ?: sectionQs.firstOrNull { it.level == 2 } ?: sectionQs.firstOrNull())?.let { q ->
                    part.add(QCard("q:${d.id}:${q.id}", d, section, q.shuffledChoices(Random((q.id + seed).hashCode()))))
                }
                out.addAll(part)
            }
        }
        return if (shuffle) out.shuffled(Random(seed)) else out
    }

    /**
     * The key term an objective really rests on: the one its own words, answer and steps use most.
     */
    fun core(d: Deck, o: Objective): List<Term> {
        val text = norm(o.text + " " + o.answer + " " + o.steps.joinToString(" ") + " " + o.lesson.joinToString(" ") { it.text })
        val ranked = d.termsFor(o).map { t ->
            val hits = Trials.names(t).map { norm(it) }.filter { it.length >= 2 }.sumOf { n ->
                val base = if (n.length > 3 && n.endsWith("s")) n.dropLast(1) else n
                Regex("\\b" + Regex.escape(base) + "(s|es)?\\b").findAll(text).count()
            }
            t to hits
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        return ranked.take(1).ifEmpty { d.termsFor(o).take(1) }
    }

    /** Wrong choices for a key term: the terms most easily mixed up with it, each with its own meaning. */
    fun others(t: Term, d: Deck, section: String): List<Term> =
        Trials.lookAlikes(t, d.terms, section)
            .filter { it.definition.isNotBlank() && norm(it.definition) != norm(t.definition) && norm(Trials.mainName(it)) != norm(Trials.mainName(t)) }
            .distinctBy { norm(Trials.mainName(it)) }
            .take(3)

    private val STOP = setOf("the", "of", "and", "or", "a", "an", "in", "to", "for", "by", "on", "with")
    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun stem(w: String) = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }
    private fun words(t: Term) = norm(Trials.mainName(t)).split(' ').filter { it.length > 2 && it !in STOP }.map(::stem).toSet()

    private fun prefix(a: String, b: String): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return i
    }

    /**
     * Terms easily mixed up: they share a word (helper T cell / cytotoxic T cell), a stem (endotoxin /
     * exotoxin) or a start (bacteriostatic / bactericidal). Each term in at most two pairs.
     */
    fun pairs(d: Deck): List<Pair<Term, Term>> {
        val ts = d.terms.filter { it.definition.isNotBlank() }.distinctBy { norm(Trials.mainName(it)) }
        val scored = ArrayList<Triple<Term, Term, Double>>()
        for (i in ts.indices) for (j in i + 1 until ts.size) {
            val a = ts[i]
            val b = ts[j]
            val na = norm(Trials.mainName(a)).replace(" ", "")
            val nb = norm(Trials.mainName(b)).replace(" ", "")
            if (na == nb || na.isEmpty() || nb.isEmpty()) continue
            var s = (words(a) intersect words(b)).size * 2.0
            if (prefix(na, nb) >= 5) s += 1.5
            if (prefix(na.reversed(), nb.reversed()) >= 5) s += 1.5
            if (a.objective.isNotEmpty() && a.objective == b.objective) s += 0.5
            if (s >= 2.0) scored.add(Triple(a, b, s))
        }
        val count = HashMap<String, Int>()
        val out = ArrayList<Pair<Term, Term>>()
        for ((a, b, _) in scored.sortedByDescending { it.third }) {
            if ((count[a.id] ?: 0) >= 2 || (count[b.id] ?: 0) >= 2) continue
            count[a.id] = (count[a.id] ?: 0) + 1
            count[b.id] = (count[b.id] ?: 0) + 1
            out.add(a to b)
        }
        return out
    }
}
