package dev.shugyo.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.shugyo.App
import dev.shugyo.ai.Ai
import dev.shugyo.build.BookText
import dev.shugyo.build.Passages
import dev.shugyo.build.JsonFix
import dev.shugyo.build.Prompts
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/** A question on an exam, with the set it came from (its choices are already shuffled). */
data class ExamItem(val deckId: String, val q: Question)

/** An optional written question: explain an objective in your own words. */
data class WrittenItem(val deckId: String, val objectiveId: String, val prompt: String)

/** The AI's grade for a written answer (0–4). */
data class WrittenGrade(
    val score: Int,
    val verdict: String,
    val good: List<String>,
    val missing: List<String>,
    val wrong: List<String>,
    val model: String,
)

/** An exam being taken (kept while you move around the app; one at a time). */
class ExamSession(
    val deckIds: List<String>,
    val title: String,
    val items: List<ExamItem>,
    val written: List<WrittenItem>,
    /** 0 = untimed. */
    val seconds: Int,
    /** A boss battle: each answer locks in and lands as a hit (or a counter) right away. */
    val battle: Boolean = false,
    /** Only some sections were on it (so it doesn't count as your best on the whole set). */
    val partial: Boolean = false,
) {
    val startedAt = System.currentTimeMillis()
    val picked = mutableStateMapOf<Int, Set<Int>>()
    /** Battle mode: questions already answered (locked in). */
    val locked = mutableStateMapOf<Int, Boolean>()
    val flagged = mutableStateMapOf<Int, Boolean>()
    val answers = mutableStateMapOf<Int, String>()
    val grades = mutableStateMapOf<Int, WrittenGrade>()
    var at by mutableStateOf(0)
    var finished by mutableStateOf(false)
    var finishedAt by mutableLongStateOf(0L)
    var grading by mutableStateOf(false)
    var gradeError by mutableStateOf("")
    var rewarded = false
    /** Battle mode: HP your partner got back (Potions, bonus questions, a Revival Herb, blocked hits). */
    var hpBack by mutableStateOf(0)
    /** Battle mode: right answers that did no damage (your partner was dazed). */
    var whiffs by mutableStateOf(0)

    val total get() = items.size
    val answered get() = items.indices.count { picked[it]?.isNotEmpty() == true }
    fun isRight(i: Int) = items[i].q.isRight(picked[i].orEmpty())
    val right get() = items.indices.count { isRight(it) }
    val percent get() = if (items.isEmpty()) 0 else (right * 100 + items.size / 2) / items.size

    /** Seconds left (or 0 when untimed or done). */
    fun left(now: Long = System.currentTimeMillis()): Int {
        if (seconds <= 0) return 0
        val end = (if (finished) finishedAt else now)
        return (seconds - ((end - startedAt) / 1000).toInt()).coerceAtLeast(0)
    }

    // The battle's HP is the pass mark: the Shihan falls on the right answer that makes 80% certain, and your
    // partner falls on the miss that makes 80% impossible.
    /** Right answers needed to pass (the fewest that make [percent] reach the pass mark). */
    val need get() = (0..total).firstOrNull { r -> (r * 100 + total / 2) / total.coerceAtLeast(1) >= Exam.PASS } ?: total
    val lockedRight get() = locked.keys.count { isRight(it) }
    val lockedWrong get() = locked.keys.count { !isRight(it) }
    val bossMax get() = need.coerceAtLeast(1) * 10
    val bossHp get() = (bossMax - (lockedRight - whiffs) * 10).coerceIn(0, bossMax)
    val partnerMax get() = (total - need + 1).coerceAtLeast(1) * 10
    val partnerHp get() = (partnerMax - lockedWrong * 10 + hpBack).coerceIn(0, partnerMax)

    val usedSeconds get() = (((if (finished) finishedAt else System.currentTimeMillis()) - startedAt) / 1000).toInt()
}

object Exam {
    const val PASS = 80

    /** The exam in progress, if any. */
    var current by mutableStateOf<ExamSession?>(null)

    fun grade(percent: Int) = when {
        percent >= 90 -> "A"
        percent >= 80 -> "B"
        percent >= 70 -> "C"
        percent >= 60 -> "D"
        else -> "F"
    }

    /** Key for one book section of a set, for [only]. */
    fun sectionKey(deckId: String, section: String) = "$deckId|$section"

    /**
     * The objectives of [d] on the exam: the sections picked for it in [only] (keys from [sectionKey]),
     * or all of them when none are picked for this set.
     */
    fun objectivesFor(d: Deck, only: Set<String>): List<Objective> {
        val mine = only.filter { it.startsWith(d.id + "|") }.map { it.substringAfter('|') }.toSet()
        return if (mine.isEmpty()) d.objectives else d.objectives.filter { it.section in mine }
    }

    /**
     * Picks [count] questions (0 = all) spread evenly over every objective of [decks] (just the sections in
     * [only], if any are picked), so the whole chapter is tested. Within an objective it prefers questions about terms not asked yet (no
     * near-repeats); with [weakFirst], questions you've missed or never seen come first.
     */
    fun pick(
        decks: List<Deck>,
        count: Int,
        weakFirst: Boolean,
        trueFalse: Boolean,
        rnd: Random = Random,
        only: Set<String> = emptySet(),
    ): List<ExamItem> {
        val groups = ArrayList<MutableList<ExamItem>>()
        for (d in decks) {
            val p = Store.progress(d.id)
            for (o in objectivesFor(d, only)) {
                val qs = d.questionsFor(o).filter { trueFalse || it.type != QType.TF }
                    .ifEmpty { d.questionsFor(o) }
                if (qs.isEmpty()) continue
                val ordered = if (weakFirst) {
                    qs.shuffled(rnd).sortedByDescending { q ->
                        val r = p.qRight[q.id] ?: 0
                        val w = p.qWrong[q.id] ?: 0
                        when {
                            w > r -> 2
                            r + w == 0 -> 1
                            else -> 0
                        }
                    }
                } else qs.shuffled(rnd)
                groups.add(ordered.map { ExamItem(d.id, it) }.toMutableList())
            }
        }
        if (groups.isEmpty()) return emptyList()
        val want = if (count <= 0) groups.sumOf { it.size } else count
        val out = ArrayList<ExamItem>()
        val usedTerms = HashSet<String>()
        val order = groups.shuffled(rnd)
        // Round-robin over objectives; in each turn, take the first question about a term not used yet.
        while (out.size < want && order.any { it.isNotEmpty() }) {
            for (g in order) {
                if (out.size >= want) break
                if (g.isEmpty()) continue
                val i = g.indexOfFirst { it.q.term.isEmpty() || (it.deckId + it.q.term) !in usedTerms }.takeIf { it >= 0 } ?: 0
                val item = g.removeAt(i)
                if (item.q.term.isNotEmpty()) usedTerms.add(item.deckId + item.q.term)
                out.add(item.copy(q = item.q.shuffledChoices(rnd)))
            }
        }
        return out.shuffled(rnd)
    }

    /** Questions about side details rather than the concept: figures, captions, the book, names and dates. */
    private val fluff = Regex(
        "\\b(figure|fig\\.|table|photo|caption|chapter|box|page|textbook|the author|according to the (text|book|chapter)|" +
            "discovered|named after|who first|first described|in what year|century)\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Focused mode: just the key concepts, one question each. Every key term of every objective (in the
     * picked sections) gets its single best question, and every learning outcome gets one on the outcome
     * itself. No true/false, no trivia, no second questions on the same thing. Understanding and scenario
     * questions beat plain recall; with [weakFirst], ones you've missed or never seen win. Kept in book
     * order, shuffled within each section.
     */
    fun focused(decks: List<Deck>, only: Set<String>, weakFirst: Boolean, rnd: Random = Random): List<ExamItem> {
        val out = ArrayList<ExamItem>()
        for (d in decks) {
            val p = Store.progress(d.id)
            val used = HashSet<String>()
            fun score(q: Question): Int {
                var s = when (q.level) {
                    2 -> 30
                    3 -> 25
                    else -> 15
                }
                if (q.type == QType.SATA) s += 3
                if (weakFirst) {
                    val r = p.qRight[q.id] ?: 0
                    val w = p.qWrong[q.id] ?: 0
                    s += when {
                        w > r -> 40
                        r + w == 0 -> 20
                        else -> 0
                    }
                }
                return s + rnd.nextInt(6)
            }
            fun best(qs: List<Question>): Question? {
                val clean = qs.filter { it.id !in used && !fluff.containsMatchIn(it.prompt) }
                val pool = clean.filter { it.type != QType.TF }.ifEmpty { clean }
                return pool.maxByOrNull { score(it) }
            }
            for ((_, objectives) in objectivesFor(d, only).groupBy { it.section }) {
                val section = ArrayList<ExamItem>()
                for (o in objectives) {
                    val mine = d.questionsFor(o)
                    val keyTerms = d.termsFor(o)
                    val keyIds = keyTerms.map { it.id }.toSet()
                    // The learning outcome itself (not one of its key terms; those come next).
                    best(mine.filter { it.term.isBlank() || it.term !in keyIds })?.let {
                        used.add(it.id)
                        section.add(ExamItem(d.id, it.shuffledChoices(rnd)))
                    }
                    // Each key term, once.
                    for (t in keyTerms) {
                        val q = best(d.questions.filter { it.term == t.id }) ?: continue
                        used.add(q.id)
                        section.add(ExamItem(d.id, q.shuffledChoices(rnd)))
                    }
                }
                out.addAll(section.shuffled(rnd))
            }
        }
        return out
    }

    /** A few "explain it in your own words" questions, from different objectives. */
    fun written(decks: List<Deck>, count: Int, rnd: Random = Random, only: Set<String> = emptySet()): List<WrittenItem> =
        decks.flatMap { d -> objectivesFor(d, only).filter { it.lesson.isNotEmpty() }.map { d to it } }
            .shuffled(rnd).take(count)
            .map { (d, o) -> WrittenItem(d.id, o.id, "In your own words: ${o.text.trim().trimEnd('.')}.") }

    // ---------------------------------------------------------------- grading written answers

    suspend fun gradeWritten(item: WrittenItem, answer: String): WrittenGrade {
        val deck = Store.deck(item.deckId) ?: throw IllegalStateException("That study set is gone.")
        val o = deck.objective(item.objectiveId) ?: throw IllegalStateException("That objective is gone.")
        val key = StringBuilder()
        key.append("Objective: ").append(o.text).append('\n')
        o.lesson.forEach { key.append("- ").append(it.title).append(": ").append(it.text.replace("**", "")).append('\n') }
        if (o.recap.isNotBlank()) key.append("Remember: ").append(o.recap).append('\n')
        deck.termsFor(o).forEach { key.append("Term ").append(it.term).append(": ").append(it.definition).append('\n') }
        deck.cardsFor(o).take(20).forEach { key.append("Fact: ").append(it.front).append(" ").append(it.back).append('\n') }
        val book = BookText.read(deck.id)
        if (book.isNotBlank()) {
            val passages = Passages(book, deck).forObjectives(listOf(o.id), budget = 8_000, cap = 12_000)
            if (passages.isNotBlank()) key.append("\nFrom the book:\n").append(passages).append('\n')
        }
        val user = "QUESTION: ${item.prompt}\n\nKEY:\n$key\nANSWER:\n${answer.trim().ifEmpty { "(blank)" }}\n\nGrade it as JSON."
        val raw = Ai.ask(Prompts.gradeWritten(), user, maxTokens = 2000, json = true, quick = true)
        val j = JsonFix.parse(raw) ?: throw IllegalStateException("The grader's answer was garbled. Try again.")
        return WrittenGrade(
            j.optInt("score").coerceIn(0, 4),
            j.str("verdict"),
            j.strList("good"),
            j.strList("missing"),
            j.strList("wrong"),
            j.str("model"),
        )
    }

    // ---------------------------------------------------------------- history

    data class Record(
        val time: Long,
        val deckIds: List<String>,
        val title: String,
        val right: Int,
        val total: Int,
        val percent: Int,
        val seconds: Int,
        val partial: Boolean = false,
    )

    private val file get() = File(App.instance.filesDir, "exams.json")

    fun history(): List<Record> = try {
        if (!file.exists()) emptyList()
        else objects(JSONArray(file.readText())).map {
            Record(
                it.optLong("time"), it.strList("decks"), it.str("title"), it.optInt("right"), it.optInt("total"),
                it.optInt("percent"), it.optInt("seconds"), it.optBoolean("partial"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun historyFor(deckId: String) = history().filter { deckId in it.deckIds }

    fun best(deckId: String): Record? = historyFor(deckId).filter { it.deckIds.size == 1 && !it.partial }.maxByOrNull { it.percent }

    /** Saves a finished exam, records each answer in your progress (so missed ones come back), awards XP once. */
    fun finish(s: ExamSession): Int {
        if (s.rewarded) return 0
        s.rewarded = true
        if (s.percent >= PASS) {
            Bag.earn(50, "🏯 Exam passed!")
            Goals.bossDefeated()
        }
        val touched = HashSet<String>()
        s.items.forEachIndexed { i, it ->
            val p = Store.progress(it.deckId)
            if (s.isRight(i)) p.qRight[it.q.id] = (p.qRight[it.q.id] ?: 0) + 1
            else p.qWrong[it.q.id] = (p.qWrong[it.q.id] ?: 0) + 1
            touched.add(it.deckId)
        }
        touched.forEach { Store.progressChanged(it) }
        val rec = Record(System.currentTimeMillis(), s.deckIds, s.title, s.right, s.total, s.percent, s.usedSeconds, s.partial)
        try {
            val all = (history() + rec).takeLast(60)
            file.writeText(
                JSONArray(
                    all.map {
                        JSONObject().put("time", it.time).put("decks", JSONArray(it.deckIds)).put("title", it.title)
                            .put("right", it.right).put("total", it.total).put("percent", it.percent).put("seconds", it.seconds)
                            .put("partial", it.partial)
                    }
                ).toString()
            )
        } catch (e: Exception) {
            // the result still shows
        }
        val xp = s.right * 5 + if (s.percent >= PASS) 150 else 0
        Stats.award(xp)
        return xp
    }
}
