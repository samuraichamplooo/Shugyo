package dev.shugyo.data

import kotlin.random.Random

/**
 * The questions for one objective's lesson spar. Every key term gets asked about and every level shows up,
 * then more until the spar is long enough for the lesson: 7–10 for a full one, fewer for a short one.
 */
object LessonQs {
    /** Enough to touch every key term and every step once, plus the outcome as a whole: 4 to 10. */
    fun target(d: Deck, o: Objective, steps: Int): Int = (d.termsFor(o).size + steps + 1).coerceIn(4, 10)

    fun pick(d: Deck, o: Objective, steps: Int): List<Question> {
        val terms = d.termsFor(o)
        val real = d.questionsFor(o)
        val target = target(d, o, steps)
        val out = ArrayList<Question>()
        fun dup(q: Question) = out.any { similar(it.prompt, q.prompt) }

        // 1. Every key term: a written question about it, or one made from its book definition.
        for (t in terms) {
            if (out.any { it.term == t.id }) continue
            val mine = real.filter { it.term == t.id && it !in out && !dup(it) }
            val q = mine.firstOrNull { l -> out.none { it.level == l.level } } ?: mine.minByOrNull { it.level }
            if (q != null) out.add(q) else termQuestion(d, o, t)?.let { out.add(it) }
        }
        // 2. Every level at least once.
        for (l in 1..3) {
            if (out.any { it.level == l }) continue
            real.firstOrNull { it.level == l && it !in out && !dup(it) }?.let { out.add(it) }
        }
        // 3. More until it's long enough, keeping the levels even.
        val rest = real.filter { it !in out }.toMutableList()
        while (out.size < target && rest.isNotEmpty()) {
            val counts = (1..3).associateWith { l -> out.count { it.level == l } }
            val q = rest.minByOrNull { counts[it.level] ?: 0 } ?: break
            rest.remove(q)
            if (!dup(q)) out.add(q)
        }
        // Recall first, then understanding, then scenarios.
        return out.sortedBy { it.level }
    }

    /** True for questions made here from a key term (not written by the AI). */
    fun isMade(q: Question) = q.id.startsWith(MADE)

    private const val MADE = "kt_"

    /**
     * A recall question from a key term's book definition: pick the term for the meaning, or the meaning for
     * the term. The wrong choices are the terms most easily mixed up with it.
     */
    fun termQuestion(d: Deck, o: Objective, t: Term): Question? {
        if (t.definition.isBlank()) return null
        val name = Trials.mainName(t)
        val rnd = Random((o.id + t.id).hashCode())
        val others = Trials.lookAlikes(t, d.terms, o.section)
            .filter { it.definition.isNotBlank() && norm(it.definition) != norm(t.definition) && norm(Trials.mainName(it)) != norm(name) }
            .distinctBy { norm(Trials.mainName(it)) }
            .take(3)
        val explain = "$name: ${t.definition.trim()}"
        if (others.size >= 3) {
            // "Which term…" would give itself away when the definition says the term.
            val pickTerm = rnd.nextBoolean() && !norm(t.definition).contains(norm(name))
            val opts = (others + t).shuffled(rnd)
            return if (pickTerm) Question(
                id = "$MADE${o.id}_${t.id}", type = QType.MC,
                prompt = "Which key term means: \"${t.definition.trim().trimEnd('.')}\"?",
                choices = opts.map { Trials.mainName(it) }, answer = listOf(opts.indexOf(t)),
                hint = Trials.letterHint(t), explain = explain, objective = o.id, term = t.id, level = 1,
            ) else Question(
                id = "$MADE${o.id}_${t.id}", type = QType.MC,
                prompt = "What does \"$name\" mean?",
                choices = opts.map { it.definition.trim() }, answer = listOf(opts.indexOf(t)),
                hint = if (t.example.isNotBlank()) "Example: ${t.example}" else "Think back to this lesson's steps.",
                explain = explain, objective = o.id, term = t.id, level = 1,
            )
        }
        val other = others.firstOrNull() ?: return null
        val truth = rnd.nextBoolean()
        val shown = if (truth) t.definition.trim() else other.definition.trim()
        return Question(
            id = "$MADE${o.id}_${t.id}", type = QType.TF,
            prompt = "True or false: \"$name\" means: ${shown.trimEnd('.')}.",
            choices = listOf("True", "False"), answer = listOf(if (truth) 0 else 1),
            hint = "Think back to this lesson's steps.",
            explain = if (truth) explain else "$explain (That other meaning is ${Trials.mainName(other)}.)",
            objective = o.id, term = t.id, level = 1,
        )
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private val STOP = setOf("the", "a", "an", "of", "to", "in", "is", "are", "which", "what", "and", "or", "for", "on", "by", "with", "that", "this")
    private fun words(s: String) = norm(s).split(' ').filter { it.length > 1 && it !in STOP }.toSet()

    /** Near-duplicate prompts: most of their words the same. */
    private fun similar(a: String, b: String): Boolean {
        val x = words(a)
        val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return (x intersect y).size.toDouble() / (x union y).size > 0.7
    }
}
