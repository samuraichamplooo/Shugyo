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

    data class Best(val percent: Int, val cleared: Boolean, val time: Long)

    data class Plan(val terms: List<Term>, val questions: List<Question>)

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private val file get() = File(App.instance.filesDir, "trials.json")

    private fun all(): JSONObject = try {
        if (file.exists()) JSONObject(file.readText()) else JSONObject()
    } catch (e: Exception) {
        JSONObject()
    }

    fun best(deckId: String, section: String): Best? =
        all().optJSONObject(deckId)?.optJSONObject(section)?.let { Best(it.optInt("best"), it.optBoolean("cleared"), it.optLong("time")) }

    fun save(deckId: String, section: String, percent: Int) {
        val root = all()
        val d = root.optJSONObject(deckId) ?: JSONObject().also { root.put(deckId, it) }
        val old = d.optJSONObject(section)
        val best = maxOf(percent, old?.optInt("best") ?: 0)
        d.put(section, JSONObject().put("best", best).put("cleared", best >= CLEAR).put("time", System.currentTimeMillis()))
        try {
            file.writeText(root.toString())
        } catch (e: Exception) {
            // the result still shows
        }
        _version.value++
    }

    /** The section's key terms, and questions covering every objective (levels 1–3) and every key term. */
    fun plan(d: Deck, section: String, rnd: Random = Random): Plan {
        val objs = d.objectives.filter { it.section == section }
        val terms = objs.flatMap { d.termsFor(it) }.distinctBy { it.id }
        val qs = ArrayList<Question>()
        for (o in objs) {
            val pool = d.questionsFor(o).filter { it.type != QType.TF }.ifEmpty { d.questionsFor(o) }.shuffled(rnd)
            val picked = (1..3).mapNotNull { l -> pool.firstOrNull { it.level == l } }.toMutableList()
            picked.addAll(pool.filter { it !in picked }.take((3 - picked.size).coerceAtLeast(0)))
            qs.addAll(picked)
        }
        for (t in terms) {
            if (qs.any { it.term == t.id }) continue
            d.questions.filter { it.term == t.id && it !in qs }.shuffled(rnd).firstOrNull()?.let { qs.add(it) }
        }
        return Plan(terms.shuffled(rnd), qs.shuffled(rnd).map { it.shuffledChoices(rnd) })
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
