package dev.shugyo.data

import dev.shugyo.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/**
 * Section Trials: at the end of each book section in the Dojo Journey. Part 1 asks for every key term of
 * the section from its definition (typed, from memory); part 2 asks concept questions on every objective
 * (all three levels) and on every key term. Anything missed comes back until it's right.
 */
object Trials {
    const val CLEAR = 80
    /** A shorter trial (Quick or Half) earns the seal too, at this first-try score. */
    const val CHECK_SEAL = 90

    /** Whether a trial of [length] with this first-try [score] earns the section's seal. */
    fun earnsSeal(score: Int, length: Int) = if (length == FULL) score >= CLEAR else score >= CHECK_SEAL

    /** How many sections (in every set) have their seal. */
    fun sealCount(): Int {
        val root = all()
        var n = 0
        for (deck in root.keys()) {
            val d = root.optJSONObject(deck) ?: continue
            for (sec in d.keys()) if (d.optJSONObject(sec)?.optBoolean("cleared") == true) n++
        }
        return n
    }

    /** [percent] is the best Full trial (-1 if none yet); [check] the last Quick or Half check (-1 if none). */
    data class Best(val percent: Int, val cleared: Boolean, val time: Long, val check: Int = -1, val checkLength: Int = FULL)

    /** How a key term is asked: pick the term, pick its meaning, true or false, or type it. */
    enum class Format { PICK_TERM, PICK_MEANING, TRUE_FALSE, TYPE }

    /** Trial styles for key terms (saved in settings). */
    const val MIXED = 0
    const val CHOICE = 1
    const val TYPE_ALL = 2
    val styles = listOf("Mixed (recommended)", "Multiple choice", "Type everything")

    /** Trial lengths (saved in settings). Only the Full trial earns the section's seal. */
    const val QUICK = 0
    const val HALF = 1
    const val FULL = 2
    val lengths = listOf("Quick", "Half", "Full")

    /**
     * One key-term round. [choices] and [answer] for the pick formats; for true/false, [shown] is the term
     * the definition is paired with (the right one or a look-alike) and [answer] is 0 for True, 1 for False.
     */
    data class Recall(
        val term: Term,
        val format: Format,
        val choices: List<String> = emptyList(),
        val answer: Int = -1,
        val shown: Term? = null,
        val hint: Boolean = false,
    )

    data class Plan(val recalls: List<Recall>, val questions: List<Question>)

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private val file get() = File(App.instance.filesDir, "trials.json")

    private fun all(): JSONObject = try {
        if (file.exists()) JSONObject(file.readText()) else JSONObject()
    } catch (e: Exception) {
        JSONObject()
    }

    fun best(deckId: String, section: String): Best? =
        all().optJSONObject(deckId)?.optJSONObject(section)?.let {
            Best(it.optInt("best", -1), it.optBoolean("cleared"), it.optLong("time"), it.optInt("check", -1), it.optInt("checkLength", FULL))
        }

    fun save(deckId: String, section: String, percent: Int, length: Int = FULL) {
        val root = all()
        val d = root.optJSONObject(deckId) ?: JSONObject().also { root.put(deckId, it) }
        val rec = d.optJSONObject(section) ?: JSONObject()
        if (length == FULL) {
            val best = maxOf(percent, rec.optInt("best", 0))
            rec.put("best", best).put("cleared", rec.optBoolean("cleared") || best >= CLEAR)
        } else {
            rec.put("check", percent).put("checkLength", length)
            if (percent >= CHECK_SEAL) rec.put("cleared", true)
        }
        d.put(section, rec.put("time", System.currentTimeMillis()))
        try {
            file.writeText(root.toString())
        } catch (e: Exception) {
            // the result still shows
        }
        _version.value++
    }

    /**
     * The trial for a section.
     * Full: every key term, three questions per learning outcome (levels 1–3), and a question for every key term.
     * Half: half the key terms and two questions per outcome (levels 2–3). Quick: 3 key terms and one question
     * per outcome (level 2+). The shorter ones take your weakest first: low flashcard boxes, questions you've missed.
     */
    fun plan(d: Deck, section: String, style: Int = MIXED, length: Int = FULL, p: Progress? = null, rnd: Random = Random): Plan {
        val objs = d.objectives.filter { it.section == section }
        val allTerms = objs.flatMap { d.termsFor(it) }.distinctBy { it.id }
        fun termStrength(t: Term) = p?.cards?.get("t:${t.id}")?.let { it.box * 3 - it.lapses } ?: 0
        fun qStrength(q: Question) = (p?.qRight?.get(q.id) ?: 0) - 2 * (p?.qWrong?.get(q.id) ?: 0)
        val terms = when (length) {
            FULL -> allTerms
            HALF -> allTerms.shuffled(rnd).sortedBy { termStrength(it) }.take((allTerms.size + 1) / 2)
            else -> allTerms.shuffled(rnd).sortedBy { termStrength(it) }.take(3)
        }
        val qs = ArrayList<Question>()
        for (o in objs) {
            val raw = d.questionsFor(o).filter { it.type != QType.TF }.ifEmpty { d.questionsFor(o) }.shuffled(rnd)
            val pool = if (length == FULL) raw else raw.sortedBy { qStrength(it) }
            val (levels, count) = when (length) {
                FULL -> listOf(1, 2, 3) to 3
                HALF -> listOf(2, 3) to 2
                else -> listOf(if (rnd.nextBoolean()) 2 else 3) to 1
            }
            val picked = levels.mapNotNull { l -> pool.firstOrNull { it.level == l } }.toMutableList()
            if (length == QUICK && picked.isEmpty()) pool.firstOrNull { it.level >= 2 }?.let { picked.add(it) }
            picked.addAll(pool.filter { it !in picked }.take((count - picked.size).coerceAtLeast(0)))
            qs.addAll(picked.take(count))
        }
        if (length == FULL) for (t in terms) {
            if (qs.any { it.term == t.id }) continue
            d.questions.filter { it.term == t.id && it !in qs }.shuffled(rnd).firstOrNull()?.let { qs.add(it) }
        }
        // Mixed: mostly recognition, about a third typed (with a letter hint).
        val cycle = listOf(Format.PICK_TERM, Format.TYPE, Format.PICK_MEANING, Format.PICK_TERM, Format.TRUE_FALSE, Format.TYPE, Format.PICK_MEANING)
        val offset = rnd.nextInt(cycle.size)
        val recalls = terms.shuffled(rnd).mapIndexed { i, t ->
            val f = when (style) {
                TYPE_ALL -> Format.TYPE
                CHOICE -> if (i % 2 == 0) Format.PICK_TERM else Format.PICK_MEANING
                else -> cycle[(i + offset) % cycle.size]
            }
            recall(t, f, d.terms, section, style, rnd)
        }
        return Plan(recalls, qs.shuffled(rnd).map { it.shuffledChoices(rnd) })
    }

    /** A missed term comes back harder: typed with a hint (or the other pick format, for multiple choice only). */
    fun retry(r: Recall, all: List<Term>, section: String, style: Int, rnd: Random = Random): Recall = when (style) {
        CHOICE -> recall(r.term, if (r.format == Format.PICK_TERM) Format.PICK_MEANING else Format.PICK_TERM, all, section, style, rnd)
        else -> Recall(r.term, Format.TYPE, hint = style == MIXED)
    }

    fun recall(t: Term, format: Format, all: List<Term>, section: String, style: Int, rnd: Random = Random): Recall {
        // Distinct names and definitions, so exactly one choice is right.
        val others = lookAlikes(t, all, section)
            .filter { it.definition.isNotBlank() && norm(it.definition) != norm(t.definition) }
            .distinctBy { norm(mainName(it)) }
            .take(3)
        val typed = Recall(t, Format.TYPE, hint = style == MIXED)
        return when (format) {
            Format.TYPE -> typed
            Format.PICK_TERM, Format.PICK_MEANING -> {
                if (others.size < 3) return typed
                val opts = (others + t).shuffled(rnd)
                Recall(t, format, opts.map { if (format == Format.PICK_TERM) it.term else it.definition }, opts.indexOf(t))
            }
            Format.TRUE_FALSE -> {
                if (others.isEmpty()) return typed
                val truth = rnd.nextBoolean()
                Recall(t, format, listOf("True", "False"), if (truth) 0 else 1, if (truth) t else others.first())
            }
        }
    }

    /**
     * Other key terms most easily mixed up with [t]: shared words, similar spelling, same section.
     * These make the wrong choices, so a pick question still tests the difference (TH1 vs TH2).
     */
    fun lookAlikes(t: Term, all: List<Term>, section: String): List<Term> {
        val name = norm(mainName(t))
        val words = name.split(' ').map { singular(it) }.toSet()
        val objectiveOf = all.associate { it.id to it.objective }
        return all.filter { it.id != t.id && norm(it.term) != norm(t.term) }.map { o ->
            val on = norm(mainName(o))
            val ow = on.split(' ').map { singular(it) }.toSet()
            val shared = (words intersect ow).size
            val spelling = 1.0 - distance(name, on).toDouble() / maxOf(name.length, on.length, 1)
            val same = if (o.objective.isNotEmpty() && objectiveOf[o.id] == t.objective) 0.5 else 0.0
            o to shared * 2.0 + spelling * 2.0 + same
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** "clonal selection" → "c _ _ _ _ _   s _ _ _ _ _ _ _ _". */
    fun letterHint(t: Term): String =
        mainName(t).split(' ').filter { it.isNotEmpty() }.joinToString("   ") { w ->
            w.mapIndexed { i, c -> if (i == 0 || !c.isLetter()) c.toString() else "_" }.joinToString(" ")
        }

    // ---------------------------------------------------------------- typed answers

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun singular(s: String) = s.split(' ').joinToString(" ") { w ->
        when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 3 && w.endsWith("es") && !w.endsWith("ses") -> w.dropLast(1)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
    }

    /** The term without its bracketed abbreviation: "antigen-presenting cells (APCs)" → "antigen-presenting cells". */
    fun mainName(t: Term) = t.term.replace(Regex("\\s*\\([^)]*\\)"), "").trim().ifEmpty { t.term }

    /** The names a term can be typed as: "antigen-presenting cells (APCs)" → that, without the brackets, and "APCs". */
    fun names(t: Term): List<String> {
        val out = ArrayList<String>()
        out.add(t.term)
        out.add(t.term.replace(Regex("\\s*\\([^)]*\\)"), ""))
        Regex("\\(([^)]+)\\)").findAll(t.term).forEach { out.add(it.groupValues[1]) }
        return out.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun same(x: String, y: String) = x == y || x.replace(" ", "") == y.replace(" ", "")

    /**
     * Accepts the term, its abbreviation, singular or plural, and a small typo per word. Numbers must match
     * (TH1 isn't TH2), and another term's name is a different answer, not a typo (clonal deletion ≠ selection).
     */
    fun matches(t: Term, typed: String, others: List<Term> = emptyList()): Boolean {
        val a = singular(norm(typed))
        if (a.isEmpty()) return false
        if (names(t).any { same(a, singular(norm(it))) }) return true
        if (others.any { o -> o.id != t.id && names(o).any { same(a, singular(norm(it))) } }) return false
        return names(t).any { close(a, singular(norm(it))) }
    }

    private fun close(a: String, b: String): Boolean {
        val wa = a.split(' ')
        val wb = b.split(' ')
        if (wa.size != wb.size) return false
        var typos = 0
        for ((x, y) in wa.zip(wb)) {
            if (x == y) continue
            if (x.any(Char::isDigit) || y.any(Char::isDigit) || y.length < 5) return false
            val d = distance(x, y)
            if (d > 1 + if (y.length >= 10) 1 else 0) return false
            typos += d
        }
        return typos <= maxOf(1, wb.size)
    }

    private fun distance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }
}
