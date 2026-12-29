package dev.shugyo.data

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/**
 * Next-Generation NCLEX (NGN) case studies: one client, a chart (nurses' notes, vitals, labs, orders) and
 * six items, one per step of clinical judgment (recognize cues → evaluate outcomes), in the NGN item types:
 * highlight, matrix, drop-down, select-all-that-apply and bowtie. Scored the NGN way, with partial credit
 * (+/− for highlight and select-all, so guessing everything doesn't pay).
 */
object Cases {
    class Tab(val name: String, val text: String)
    class Seg(val text: String, val key: Boolean)
    class Row(val text: String, val answer: Int)
    class Blank(val options: List<String>, val answer: Int)
    class Pick(val options: List<String>, val answers: List<Int>)

    class Item(
        val kind: String,
        val step: String,
        val prompt: String,
        val rationale: String,
        val segments: List<Seg> = emptyList(),
        val columns: List<String> = emptyList(),
        val rows: List<Row> = emptyList(),
        val text: String = "",
        val blanks: List<Blank> = emptyList(),
        val choices: List<String> = emptyList(),
        val answers: List<Int> = emptyList(),
        val condition: Pick? = null,
        val actions: Pick? = null,
        val monitor: Pick? = null,
    ) {
        val max: Int
            get() = when (kind) {
                "highlight" -> segments.count { it.key }
                "matrix" -> rows.size
                "dropdown" -> blanks.size
                "sata" -> answers.size
                "bowtie" -> 1 + (actions?.answers?.size ?: 0) + (monitor?.answers?.size ?: 0)
                else -> 1
            }
    }

    class Case(
        val id: String,
        val title: String,
        val client: String,
        val section: String,
        val chart: List<Tab>,
        val items: List<Item>,
        val created: Long,
        val best: Int = -1,
    ) {
        val max get() = items.sumOf { it.max }
    }

    val steps = listOf("Recognize cues", "Analyze cues", "Prioritize hypotheses", "Generate solutions", "Take action", "Evaluate outcomes")

    // ================================================================ scoring

    /** +1 for each right pick, −1 for each wrong one, never below 0 (highlight and select-all). */
    fun plusMinus(picked: Set<Int>, right: Set<Int>) = (picked.count { it in right } - picked.count { it !in right }).coerceAtLeast(0)

    fun scoreHighlight(i: Item, picked: Set<Int>) = plusMinus(picked, i.segments.indices.filter { i.segments[it].key }.toSet())
    fun scoreMatrix(i: Item, chosen: List<Int>) = i.rows.indices.count { chosen.getOrNull(it) == i.rows[it].answer }
    fun scoreDropdown(i: Item, chosen: List<Int>) = i.blanks.indices.count { chosen.getOrNull(it) == i.blanks[it].answer }
    fun scoreSata(i: Item, picked: Set<Int>) = plusMinus(picked, i.answers.toSet())
    fun scoreBowtie(i: Item, cond: Int, actions: Set<Int>, monitor: Set<Int>): Int =
        (if (cond == i.condition?.answers?.firstOrNull()) 1 else 0) +
            actions.count { it in (i.actions?.answers ?: emptyList()) } +
            monitor.count { it in (i.monitor?.answers ?: emptyList()) }

    // ================================================================ reading the AI's case

    private fun strs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it).trim() }
    private fun ints(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optInt(it, -1) }

    /** Shuffles a list of options, carrying the right answers along. */
    private fun <T> shuffle(options: List<T>, answers: List<Int>, r: Random): Pair<List<T>, List<Int>> {
        val order = options.indices.shuffled(r)
        return order.map { options[it] } to answers.map { order.indexOf(it) }.sorted()
    }

    private fun pick(o: JSONObject?, need: Int, r: Random): Pick? {
        o ?: return null
        val opts = strs(o.optJSONArray("options")).filter { it.isNotEmpty() }
        val ans = (o.optJSONArray("answer")?.let { ints(it) } ?: listOf(o.optInt("answer", -1))).filter { it in opts.indices }.distinct()
        if (opts.size < 3 || ans.size != need) return null
        val (so, sa) = shuffle(opts, ans, r)
        return Pick(so, sa)
    }

    /** A case from the AI's JSON, keeping only items that are complete and well formed (null if too few). */
    fun parse(o: JSONObject, id: String, section: String): Case? {
        val r = Random(id.hashCode())
        val chart = (0 until (o.optJSONArray("chart")?.length() ?: 0)).mapNotNull { k ->
            val t = o.getJSONArray("chart").optJSONObject(k) ?: return@mapNotNull null
            val name = t.optString("tab").trim()
            val text = t.optString("text").trim()
            if (name.isEmpty() || text.isEmpty()) null else Tab(name, text)
        }
        val items = ArrayList<Item>()
        val arr = o.optJSONArray("items") ?: return null
        for (k in 0 until arr.length()) {
            val j = arr.optJSONObject(k) ?: continue
            val kind = j.optString("kind").trim().lowercase()
            val step = j.optString("step").trim().ifEmpty { steps.getOrElse(items.size) { "" } }
            val prompt = j.optString("prompt").trim()
            val why = j.optString("rationale").trim()
            if (prompt.isEmpty()) continue
            val item: Item? = when (kind) {
                "highlight" -> {
                    val segs = (0 until (j.optJSONArray("segments")?.length() ?: 0)).mapNotNull { n ->
                        val s = j.getJSONArray("segments").optJSONObject(n) ?: return@mapNotNull null
                        val t = s.optString("text").trim()
                        if (t.isEmpty()) null else Seg(t, s.optBoolean("key", false))
                    }
                    if (segs.size >= 4 && segs.count { it.key } in 1 until segs.size) Item(kind, step, prompt, why, segments = segs) else null
                }
                "matrix" -> {
                    val cols = strs(j.optJSONArray("columns")).filter { it.isNotEmpty() }
                    val rows = (0 until (j.optJSONArray("rows")?.length() ?: 0)).mapNotNull { n ->
                        val rw = j.getJSONArray("rows").optJSONObject(n) ?: return@mapNotNull null
                        val t = rw.optString("text").trim()
                        val a = rw.optInt("answer", -1)
                        if (t.isEmpty() || a !in cols.indices) null else Row(t, a)
                    }
                    if (cols.size >= 2 && rows.size >= 2) Item(kind, step, prompt, why, columns = cols, rows = rows.shuffled(r)) else null
                }
                "dropdown" -> {
                    val blanks = (0 until (j.optJSONArray("blanks")?.length() ?: 0)).mapNotNull { n ->
                        val b = j.getJSONArray("blanks").optJSONObject(n) ?: return@mapNotNull null
                        val opts = strs(b.optJSONArray("options")).filter { it.isNotEmpty() }
                        val a = b.optInt("answer", -1)
                        if (opts.size < 2 || a !in opts.indices) null else {
                            val (so, sa) = shuffle(opts, listOf(a), r)
                            Blank(so, sa[0])
                        }
                    }
                    var text = j.optString("text").trim()
                    if (blanks.isNotEmpty() && text.isNotEmpty()) {
                        // Every blank needs its {n} in the sentence.
                        blanks.indices.forEach { n -> if (!text.contains("{${n + 1}}")) text += " {${n + 1}}" }
                        Item(kind, step, prompt, why, text = text, blanks = blanks)
                    } else null
                }
                "sata", "mc" -> {
                    val ch = strs(j.optJSONArray("choices")).filter { it.isNotEmpty() }
                    val ans = (j.optJSONArray("answer")?.let { ints(it) } ?: listOf(j.optInt("answer", -1))).filter { it in ch.indices }.distinct()
                    if (ch.size >= 3 && ans.isNotEmpty() && ans.size < ch.size) {
                        val (so, sa) = shuffle(ch, ans, r)
                        Item(if (ans.size == 1 && kind == "mc") "mc" else "sata", step, prompt, why, choices = so, answers = sa)
                    } else null
                }
                "bowtie" -> {
                    val c = pick(j.optJSONObject("condition"), 1, r)
                    val a = pick(j.optJSONObject("actions"), 2, r)
                    val m = pick(j.optJSONObject("monitor"), 2, r)
                    if (c != null && a != null && m != null) Item(kind, step, prompt, why, condition = c, actions = a, monitor = m) else null
                }
                else -> null
            }
            item?.let { items.add(it) }
        }
        if (items.size < 3) return null
        return Case(id, o.optString("title").trim().ifEmpty { "Case study" }, o.optString("client").trim(), section, chart, items, System.currentTimeMillis())
    }

    // ================================================================ saving (next to the set)

    private fun file(deckId: String) = File(Store.dir(deckId), "cases.json")

    private fun pickJson(p: Pick?) = p?.let { JSONObject().put("options", JSONArray(it.options)).put("answer", JSONArray(it.answers)) }

    private fun toJson(c: Case): JSONObject = JSONObject()
        .put("id", c.id).put("title", c.title).put("client", c.client).put("section", c.section)
        .put("created", c.created).put("best", c.best)
        .put("chart", JSONArray(c.chart.map { JSONObject().put("tab", it.name).put("text", it.text) }))
        .put("items", JSONArray(c.items.map { i ->
            JSONObject().put("kind", i.kind).put("step", i.step).put("prompt", i.prompt).put("rationale", i.rationale)
                .put("segments", JSONArray(i.segments.map { JSONObject().put("text", it.text).put("key", it.key) }))
                .put("columns", JSONArray(i.columns))
                .put("rows", JSONArray(i.rows.map { JSONObject().put("text", it.text).put("answer", it.answer) }))
                .put("text", i.text)
                .put("blanks", JSONArray(i.blanks.map { JSONObject().put("options", JSONArray(it.options)).put("answer", it.answer) }))
                .put("choices", JSONArray(i.choices)).put("answer", JSONArray(i.answers))
                .apply {
                    pickJson(i.condition)?.let { put("condition", it) }
                    pickJson(i.actions)?.let { put("actions", it) }
                    pickJson(i.monitor)?.let { put("monitor", it) }
                }
        }))

    /** Reads saved cases back (they were checked when made, so they load as they are). */
    private fun fromJson(o: JSONObject): Case? {
        fun pk(x: JSONObject?) = x?.let { Pick(strs(it.optJSONArray("options")), ints(it.optJSONArray("answer"))) }
        val items = (0 until (o.optJSONArray("items")?.length() ?: 0)).mapNotNull { k ->
            val j = o.getJSONArray("items").optJSONObject(k) ?: return@mapNotNull null
            Item(
                j.optString("kind"), j.optString("step"), j.optString("prompt"), j.optString("rationale"),
                segments = (0 until (j.optJSONArray("segments")?.length() ?: 0)).map { n -> j.getJSONArray("segments").getJSONObject(n).let { Seg(it.optString("text"), it.optBoolean("key")) } },
                columns = strs(j.optJSONArray("columns")),
                rows = (0 until (j.optJSONArray("rows")?.length() ?: 0)).map { n -> j.getJSONArray("rows").getJSONObject(n).let { Row(it.optString("text"), it.optInt("answer")) } },
                text = j.optString("text"),
                blanks = (0 until (j.optJSONArray("blanks")?.length() ?: 0)).map { n -> j.getJSONArray("blanks").getJSONObject(n).let { Blank(strs(it.optJSONArray("options")), it.optInt("answer")) } },
                choices = strs(j.optJSONArray("choices")), answers = ints(j.optJSONArray("answer")),
                condition = pk(j.optJSONObject("condition")), actions = pk(j.optJSONObject("actions")), monitor = pk(j.optJSONObject("monitor")),
            )
        }
        if (items.isEmpty()) return null
        val chart = (0 until (o.optJSONArray("chart")?.length() ?: 0)).map { n -> o.getJSONArray("chart").getJSONObject(n).let { Tab(it.optString("tab"), it.optString("text")) } }
        return Case(o.optString("id"), o.optString("title"), o.optString("client"), o.optString("section"), chart, items, o.optLong("created"), o.optInt("best", -1))
    }

    @Synchronized
    fun load(deckId: String): List<Case> = try {
        val f = file(deckId)
        if (!f.exists()) emptyList() else {
            val a = JSONObject(f.readText()).optJSONArray("cases") ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> fromJson(o) } }
        }
    } catch (e: Exception) {
        Log.w("Cases", "couldn't read cases", e)
        emptyList()
    }

    @Synchronized
    fun save(deckId: String, cases: List<Case>) {
        try {
            file(deckId).writeText(JSONObject().put("cases", JSONArray(cases.map { toJson(it) })).toString())
        } catch (e: Exception) {
            Log.w("Cases", "couldn't save cases", e)
        }
    }

    fun add(deckId: String, c: Case) = save(deckId, load(deckId) + c)

    fun remove(deckId: String, id: String) = save(deckId, load(deckId).filter { it.id != id })

    fun scored(deckId: String, id: String, score: Int) = save(deckId, load(deckId).map {
        if (it.id == id && score > it.best) Case(it.id, it.title, it.client, it.section, it.chart, it.items, it.created, score) else it
    })
}
