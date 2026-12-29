package dev.shugyo.data

import org.json.JSONArray
import org.json.JSONObject

/** One part of the chapter, in plain words. */
data class Section(val title: String, val summary: String, val points: List<String>)

/** One step of a lesson: a small idea, explained simply. */
data class Beat(
    val title: String,
    val text: String,
    val terms: List<String> = emptyList(),
    val figure: String = "",
    /** A table this step shows and explains ("" if none). */
    val table: String = "",
)

/** A learning objective (outcome) from the book, with a plain-words version and a step-by-step lesson. */
data class Objective(
    val id: String,
    val text: String,
    val simple: String,
    val explain: String,
    val terms: List<String>,
    val lesson: List<Beat> = emptyList(),
    val recap: String = "",
    /** The book section it belongs to, like "13.2 Stage I: The Development of Lymphocyte Diversity" ("" if unknown). */
    val section: String = "",
    /** The answer the learning outcome asks for (the four stages listed, the MHC in two sentences…). */
    val answer: String = "",
    /** That answer as a few very simple steps, for rapid review (made once per set). */
    val steps: List<String> = emptyList(),
)

/** A drug from a pharmacology reading, the way a nurse needs to know it ("" where the reading doesn't say). */
data class Drug(
    val id: String,
    val name: String,
    val brand: String,
    val drugClass: String,
    val action: String,
    val uses: String,
    val adverse: String,
    val serious: String,
    val contraindications: String,
    val nursing: String,
    val teaching: String,
    val labs: String,
    val interactions: String,
    val antidote: String,
    val objective: String,
) {
    /** The filled-in parts, labeled, in the order a drug card reads. */
    fun fields(): List<Pair<String, String>> = listOf(
        "🏷 Class" to drugClass, "⚙️ How it works" to action, "🎯 Used for" to uses,
        "😣 Side effects" to adverse, "🚨 Serious / black box" to serious, "⛔ Don't give if" to contraindications,
        "🩺 Nursing actions" to nursing, "🗣 Teach the patient" to teaching, "🧪 Labs to watch" to labs,
        "🔀 Interactions" to interactions, "🛟 Antidote" to antidote,
    ).filter { it.second.isNotBlank() }
}

/** A disease or disorder from a med-surg reading, the way a nurse needs to know it. */
data class Condition(
    val id: String,
    val name: String,
    val patho: String,
    val risk: String,
    val signs: String,
    val diagnostics: String,
    val treatment: String,
    val nursing: String,
    val complications: String,
    val teaching: String,
    val objective: String,
) {
    fun fields(): List<Pair<String, String>> = listOf(
        "🧬 What goes wrong" to patho, "⚠️ Risk factors" to risk, "👀 Signs & symptoms" to signs,
        "🔬 Diagnostics" to diagnostics, "💊 Treatment" to treatment, "🩺 Nursing actions" to nursing,
        "🚨 Complications" to complications, "🗣 Teach the patient" to teaching,
    ).filter { it.second.isNotBlank() }
}

/** A flashcard for a fact from the reading (a question on the front, the answer on the back). */
data class FactCard(val id: String, val front: String, val back: String, val objective: String)

data class Term(
    val id: String,
    val term: String,
    val definition: String,
    val simple: String,
    val mnemonic: String,
    val example: String,
    val objective: String,
)

data class TableBlock(
    val id: String,
    val title: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val takeaway: String,
    val objective: String,
    /** How to read it and what it shows, in plain words. */
    val explain: String = "",
)

/** A diagram or picture saved with the study set (the file lives in the set's folder). */
data class Figure(
    val id: String,
    val file: String,
    val caption: String,
    val explain: String,
    val labels: List<String>,
    val objective: String,
)

object QType {
    const val MC = "mc"       // one right answer
    const val SATA = "sata"   // select all that apply
    const val TF = "tf"       // true / false
}

data class Question(
    val id: String,
    val type: String,
    val prompt: String,
    val choices: List<String>,
    val answer: List<Int>,
    val hint: String,
    val explain: String,
    val objective: String,
    val term: String,
    val level: Int,
) {
    val isMulti get() = type == QType.SATA
    fun isRight(picked: Set<Int>) = picked == answer.toSet()
    val typeLabel
        get() = when (type) {
            QType.SATA -> "Select all that apply"
            QType.TF -> "True or false"
            else -> "Multiple choice"
        }
}

private val POSITIONAL = Regex("\\b(all|none|both) of the (above|these)\\b|\\b[a-d] (and|or) [a-d]\\b", RegexOption.IGNORE_CASE)
private val LETTER_REF = Regex("\\b(option|choice|answer) [a-d]\\b|\\([a-d]\\)", RegexOption.IGNORE_CASE)

/**
 * The same question with its choices in a fresh random order, so the right answer isn't always in the same
 * spot. True/false stays True, False; questions whose wording depends on the order are left as they are.
 */
fun Question.shuffledChoices(rnd: kotlin.random.Random = kotlin.random.Random): Question {
    if (type == QType.TF || choices.size < 3) return this
    if (choices.any { POSITIONAL.containsMatchIn(it) } || LETTER_REF.containsMatchIn(explain + " " + hint)) return this
    val order = choices.indices.shuffled(rnd)
    return copy(choices = order.map { choices[it] }, answer = answer.map { order.indexOf(it) }.sorted())
}

/** A study set: usually one chapter (or part of one). */
data class Deck(
    val id: String,
    val title: String,
    val subject: String,
    val source: String,
    val created: Long,
    val overview: String,
    val sections: List<Section>,
    val objectives: List<Objective>,
    val terms: List<Term>,
    val tables: List<TableBlock>,
    val figures: List<Figure>,
    val questions: List<Question>,
    val cards: List<FactCard> = emptyList(),
    val drugs: List<Drug> = emptyList(),
    val conditions: List<Condition> = emptyList(),
) {
    val hasLessons get() = objectives.any { it.lesson.isNotEmpty() }
    fun term(id: String) = terms.firstOrNull { it.id == id }
    fun figure(id: String) = figures.firstOrNull { it.id == id }
    fun table(id: String) = tables.firstOrNull { it.id == id }
    fun card(id: String) = cards.firstOrNull { it.id == id }
    fun cardsFor(o: Objective) = cards.filter { it.objective == o.id }
    fun objective(id: String) = objectives.firstOrNull { it.id == id }
    fun termsFor(o: Objective): List<Term> {
        val linked = o.terms.mapNotNull { term(it) }
        val back = terms.filter { it.objective == o.id }
        return (linked + back).distinctBy { it.id }
    }
    fun tablesFor(o: Objective) = tables.filter { it.objective == o.id }
    fun figuresFor(o: Objective) = figures.filter { it.objective == o.id }
    fun questionsFor(o: Objective) = questions.filter { it.objective == o.id }

    /** The book's numbering for an objective: "13.1 · 2" (its section, then its place there), or "" if unknown. */
    fun outcomeLabel(o: Objective): String {
        val num = o.section.substringBefore(' ').takeIf { Regex("\\d+\\.\\d+").matches(it) } ?: return ""
        val n = objectives.filter { it.section == o.section }.indexOfFirst { it.id == o.id } + 1
        return if (n > 0) "$num · $n" else num
    }

    /**
     * Objectives grouped by book section, in the order they come: (section, indexes into [objectives]).
     * One group with "" when the sections aren't known.
     */
    fun sectionGroups(): List<Pair<String, List<Int>>> {
        val out = ArrayList<Pair<String, MutableList<Int>>>()
        objectives.forEachIndexed { i, o ->
            if (out.isEmpty() || out.last().first != o.section) out.add(o.section to mutableListOf(i)) else out.last().second.add(i)
        }
        return out
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("subject", subject).put("source", source)
        .put("created", created).put("overview", overview)
        .put("sections", JSONArray(sections.map {
            JSONObject().put("title", it.title).put("summary", it.summary).put("points", strings(it.points))
        }))
        .put("objectives", JSONArray(objectives.map {
            JSONObject().put("id", it.id).put("text", it.text).put("simple", it.simple)
                .put("explain", it.explain).put("terms", strings(it.terms)).put("recap", it.recap).put("section", it.section).put("answer", it.answer)
                .put("steps", strings(it.steps))
                .put("lesson", JSONArray(it.lesson.map { b ->
                    JSONObject().put("title", b.title).put("text", b.text).put("terms", strings(b.terms)).put("figure", b.figure).put("table", b.table)
                }))
        }))
        .put("cards", JSONArray(cards.map {
            JSONObject().put("id", it.id).put("front", it.front).put("back", it.back).put("objective", it.objective)
        }))
        .put("drugs", JSONArray(drugs.map {
            JSONObject().put("id", it.id).put("name", it.name).put("brand", it.brand).put("class", it.drugClass)
                .put("action", it.action).put("uses", it.uses).put("adverse", it.adverse).put("serious", it.serious)
                .put("contraindications", it.contraindications).put("nursing", it.nursing).put("teaching", it.teaching)
                .put("labs", it.labs).put("interactions", it.interactions).put("antidote", it.antidote).put("objective", it.objective)
        }))
        .put("conditions", JSONArray(conditions.map {
            JSONObject().put("id", it.id).put("name", it.name).put("patho", it.patho).put("risk", it.risk)
                .put("signs", it.signs).put("diagnostics", it.diagnostics).put("treatment", it.treatment)
                .put("nursing", it.nursing).put("complications", it.complications).put("teaching", it.teaching)
                .put("objective", it.objective)
        }))
        .put("terms", JSONArray(terms.map {
            JSONObject().put("id", it.id).put("term", it.term).put("definition", it.definition)
                .put("simple", it.simple).put("mnemonic", it.mnemonic).put("example", it.example)
                .put("objective", it.objective)
        }))
        .put("tables", JSONArray(tables.map {
            JSONObject().put("id", it.id).put("title", it.title).put("headers", strings(it.headers))
                .put("rows", JSONArray(it.rows.map { r -> strings(r) }))
                .put("takeaway", it.takeaway).put("objective", it.objective).put("explain", it.explain)
        }))
        .put("figures", JSONArray(figures.map {
            JSONObject().put("id", it.id).put("file", it.file).put("caption", it.caption)
                .put("explain", it.explain).put("labels", strings(it.labels)).put("objective", it.objective)
        }))
        .put("questions", JSONArray(questions.map {
            JSONObject().put("id", it.id).put("type", it.type).put("prompt", it.prompt)
                .put("choices", strings(it.choices)).put("answer", JSONArray(it.answer))
                .put("hint", it.hint).put("explain", it.explain).put("objective", it.objective)
                .put("term", it.term).put("level", it.level)
        }))

    companion object {
        fun fromJson(o: JSONObject): Deck = Deck(
            id = o.optString("id"),
            title = o.optString("title"),
            subject = o.optString("subject"),
            source = o.optString("source"),
            created = o.optLong("created"),
            overview = o.optString("overview"),
            sections = objects(o.optJSONArray("sections")).map {
                Section(it.str("title"), it.str("summary"), it.strList("points"))
            },
            objectives = objects(o.optJSONArray("objectives")).map {
                Objective(
                    it.str("id"), it.str("text"), it.str("simple"), it.str("explain"), it.strList("terms"),
                    objects(it.optJSONArray("lesson")).map { b -> Beat(b.str("title"), b.str("text"), b.strList("terms"), b.str("figure"), b.str("table")) },
                    it.str("recap"),
                    it.str("section"),
                    it.str("answer"),
                    it.strList("steps"),
                )
            },
            terms = objects(o.optJSONArray("terms")).map {
                Term(
                    it.str("id"), it.str("term"), it.str("definition"), it.str("simple"),
                    it.str("mnemonic"), it.str("example"), it.str("objective"),
                )
            },
            tables = objects(o.optJSONArray("tables")).map {
                TableBlock(
                    it.str("id"), it.str("title"), it.strList("headers"),
                    arrays(it.optJSONArray("rows")).map { r -> stringsOf(r) },
                    it.str("takeaway"), it.str("objective"), it.str("explain"),
                )
            },
            figures = objects(o.optJSONArray("figures")).map {
                Figure(
                    it.str("id"), it.str("file"), it.str("caption"), it.str("explain"),
                    it.strList("labels"), it.str("objective"),
                )
            },
            questions = objects(o.optJSONArray("questions")).map {
                Question(
                    it.str("id"), it.str("type"), it.str("prompt"), it.strList("choices"),
                    ints(it.optJSONArray("answer")), it.str("hint"), it.str("explain"),
                    it.str("objective"), it.str("term"), it.optInt("level", 1),
                )
            },
            cards = objects(o.optJSONArray("cards")).map {
                FactCard(it.str("id"), it.str("front"), it.str("back"), it.str("objective"))
            },
            drugs = objects(o.optJSONArray("drugs")).map { drugFromJson(it, it.str("id")) },
            conditions = objects(o.optJSONArray("conditions")).map { conditionFromJson(it, it.str("id")) },
        )

        fun drugFromJson(it: JSONObject, id: String) = Drug(
            id, it.str("name"), it.str("brand"), it.str("class"), it.str("action"), it.str("uses"), it.str("adverse"),
            it.str("serious"), it.str("contraindications"), it.str("nursing"), it.str("teaching"), it.str("labs"),
            it.str("interactions"), it.str("antidote"), it.str("objective"),
        )

        fun conditionFromJson(it: JSONObject, id: String) = Condition(
            id, it.str("name"), it.str("patho"), it.str("risk"), it.str("signs"), it.str("diagnostics"),
            it.str("treatment"), it.str("nursing"), it.str("complications"), it.str("teaching"), it.str("objective"),
        )
    }
}

/** Spaced-repetition state of one flashcard. */
/**
 * A flashcard's schedule. [box] is how well you know it (days between reviews grow with it); [due] is the
 * day it's next due. While it's being learned (new, or missed), [step] is its learning step (≥ 0) and it
 * comes back at [dueAt] (a clock time) within minutes; -1 once it has moved on to days.
 */
data class CardState(
    val box: Int = 0,
    val due: Long = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val step: Int = -1,
    val dueAt: Long = 0,
)

/** What you've done with one study set. Saved next to it. */
class Progress(
    val cards: MutableMap<String, CardState> = HashMap(),
    val learned: MutableSet<String> = HashSet(),
    val qRight: MutableMap<String, Int> = HashMap(),
    val qWrong: MutableMap<String, Int> = HashMap(),
    val starred: MutableSet<String> = HashSet(),
    /** Term creatures befriended in battle, and ones you've met. */
    val friends: MutableSet<String> = HashSet(),
    val seen: MutableSet<String> = HashSet(),
    var newDay: Long = -1,
    var newToday: Int = 0,
    var lastStudied: Long = 0,
) {
    fun toJson(): JSONObject {
        val c = JSONObject()
        for ((k, v) in cards) {
            c.put(k, JSONObject().put("box", v.box).put("due", v.due).put("reps", v.reps).put("lapses", v.lapses).put("step", v.step).put("dueAt", v.dueAt))
        }
        return JSONObject()
            .put("cards", c)
            .put("learned", JSONArray(learned.toList()))
            .put("qRight", JSONObject(qRight as Map<*, *>))
            .put("qWrong", JSONObject(qWrong as Map<*, *>))
            .put("starred", JSONArray(starred.toList()))
            .put("friends", JSONArray(friends.toList()))
            .put("seen", JSONArray(seen.toList()))
            .put("newDay", newDay)
            .put("newToday", newToday)
            .put("lastStudied", lastStudied)
    }

    companion object {
        fun fromJson(o: JSONObject): Progress {
            val p = Progress()
            o.optJSONObject("cards")?.let { c ->
                for (k in c.keys()) {
                    val v = c.optJSONObject(k) ?: continue
                    p.cards[k] = CardState(v.optInt("box"), v.optLong("due"), v.optInt("reps"), v.optInt("lapses"), v.optInt("step", -1), v.optLong("dueAt"))
                }
            }
            p.learned.addAll(stringsOf(o.optJSONArray("learned")))
            o.optJSONObject("qRight")?.let { m -> for (k in m.keys()) p.qRight[k] = m.optInt(k) }
            o.optJSONObject("qWrong")?.let { m -> for (k in m.keys()) p.qWrong[k] = m.optInt(k) }
            p.starred.addAll(stringsOf(o.optJSONArray("starred")))
            p.friends.addAll(stringsOf(o.optJSONArray("friends")))
            p.seen.addAll(stringsOf(o.optJSONArray("seen")))
            p.newDay = o.optLong("newDay", -1)
            p.newToday = o.optInt("newToday")
            p.lastStudied = o.optLong("lastStudied")
            return p
        }
    }
}

// ---------------------------------------------------------------- JSON helpers

fun strings(list: List<String>) = JSONArray().also { a -> list.forEach { a.put(it) } }

fun stringsOf(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>(a.length())
    for (i in 0 until a.length()) {
        val v = a.opt(i) ?: continue
        if (v == JSONObject.NULL) continue
        val s = v.toString().trim()
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}

fun ints(a: JSONArray?): List<Int> {
    if (a == null) return emptyList()
    val out = ArrayList<Int>()
    for (i in 0 until a.length()) {
        val v = a.opt(i)
        val n = when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
        if (n != null) out.add(n)
    }
    return out
}

fun objects(a: JSONArray?): List<JSONObject> {
    if (a == null) return emptyList()
    val out = ArrayList<JSONObject>(a.length())
    for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
    return out
}

fun arrays(a: JSONArray?): List<JSONArray> {
    if (a == null) return emptyList()
    val out = ArrayList<JSONArray>(a.length())
    for (i in 0 until a.length()) a.optJSONArray(i)?.let { out.add(it) }
    return out
}

/** A string field, with JSON nulls treated as empty. */
fun JSONObject.str(key: String): String {
    val v = opt(key) ?: return ""
    if (v == JSONObject.NULL) return ""
    return v.toString().trim()
}

/** A list of strings, also accepting a single string. */
fun JSONObject.strList(key: String): List<String> {
    val v = opt(key) ?: return emptyList()
    return when (v) {
        is JSONArray -> stringsOf(v)
        JSONObject.NULL -> emptyList()
        else -> listOf(v.toString()).filter { it.isNotBlank() }
    }
}
