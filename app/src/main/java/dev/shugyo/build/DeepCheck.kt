package dev.shugyo.build

import dev.shugyo.ai.AiException
import dev.shugyo.data.Beat
import dev.shugyo.data.Deck
import dev.shugyo.data.FactCard
import dev.shugyo.data.Figure
import dev.shugyo.data.Objective
import dev.shugyo.data.QType
import dev.shugyo.data.Question
import dev.shugyo.data.Store
import dev.shugyo.data.TableBlock
import dev.shugyo.data.Term
import dev.shugyo.data.arrays
import dev.shugyo.data.objects
import dev.shugyo.data.str
import dev.shugyo.data.strList
import dev.shugyo.data.stringsOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.min

/**
 * The deep check makes a study set complete and accurate, in three passes:
 *  1. Tidy (no AI): merges duplicate terms, re-links questions to the term they're really about, and
 *     removes near-duplicate questions and cards.
 *  2. Fill: two objectives at a time, the AI gets the book passages that go with them and everything the
 *     set has, rewrites each lesson to teach everything, and adds the missing cards, key terms, tables and
 *     questions that test its learning outcome (at least [TARGET_QUESTIONS], one or more at each level: a
 *     floor, not a goal; more only where part of the outcome isn't tested yet, never padding).
 *  3. Fact-check: an examiner pass checks every term, lesson step, card, figure and question against the
 *     book and fixes or removes what's wrong, and drops questions that don't test their outcome (filler).
 * Every finished AI step is saved, so a check that stops continues where it left off.
 */
object DeepCheck {
    /** The fewest questions an objective needs (at least one per level). A floor, not a goal. */
    const val TARGET_QUESTIONS = 5
    const val TARGET_CARDS = 4
    private const val FILL_BATCH = 2
    private const val VERIFY_BATCH = 2
    private const val REPORT = "check.json"

    // ---------------------------------------------------------------- coverage

    /** Each of an objective's key terms should be asked about at least this many times. */
    const val TERM_QUESTIONS = 1

    data class Cov(
        val steps: Int, val cards: Int, val terms: Int, val questions: Int,
        val l1: Int, val l2: Int, val l3: Int, val tables: Int, val figures: Int,
        /** Key terms asked about at least [TERM_QUESTIONS] times. */
        val termsTested: Int = 0,
        /** It has an answer to its learning outcome. */
        val hasAnswer: Boolean = true,
    ) {
        /** Meets the targets: a real lesson, enough cards, enough questions at every level, every key term tested. */
        val complete
            get() = steps >= 4 && cards >= TARGET_CARDS && questions >= TARGET_QUESTIONS && l1 >= 1 && l2 >= 1 && l3 >= 1 &&
                termsTested >= terms && hasAnswer

        fun json(): JSONObject = JSONObject()
            .put("steps", steps).put("cards", cards).put("terms", terms).put("questions", questions)
            .put("l1", l1).put("l2", l2).put("l3", l3).put("tables", tables).put("figures", figures).put("termsTested", termsTested).put("hasAnswer", hasAnswer)

        companion object {
            fun from(j: JSONObject?): Cov? = j?.let {
                Cov(
                    it.optInt("steps"), it.optInt("cards"), it.optInt("terms"), it.optInt("questions"),
                    it.optInt("l1"), it.optInt("l2"), it.optInt("l3"), it.optInt("tables"), it.optInt("figures"),
                    it.optInt("termsTested", it.optInt("terms")),
                    it.optBoolean("hasAnswer", true),
                )
            }
        }
    }

    /** How many questions in the set ask about each of an objective's key terms (linked to it, or naming it). */
    fun termCounts(d: Deck, o: Objective): List<Pair<Term, Int>> = d.termsFor(o).map { t ->
        t to d.questions.count { q ->
            q.term == t.id || mentions(t, q.prompt) || mentions(t, rightText(q).joinToString(" "))
        }
    }

    fun coverage(d: Deck): Map<String, Cov> = d.objectives.associate { o ->
        val qs = d.questionsFor(o)
        o.id to Cov(
            o.lesson.size, d.cardsFor(o).size, d.termsFor(o).size, qs.size,
            qs.count { it.level == 1 }, qs.count { it.level == 2 }, qs.count { it.level == 3 },
            d.tablesFor(o).size, d.figuresFor(o).size,
            termCounts(d, o).count { it.second >= TERM_QUESTIONS },
            o.answer.isNotBlank(),
        )
    }

    fun loadReport(deckId: String): JSONObject? = try {
        val f = File(Store.dir(deckId), REPORT)
        if (f.exists()) JSONObject(f.readText()) else null
    } catch (e: Exception) {
        null
    }

    // ---------------------------------------------------------------- the check

    private class Log {
        val repairs = ArrayList<String>()
        val fixed = ArrayList<Pair<String, String>>()
        val dropped = ArrayList<Pair<String, String>>()
        val missing = LinkedHashMap<String, MutableList<String>>()
        val skipped = ArrayList<String>()
        var steps = 0
        var cards = 0
        var terms = 0
        var tables = 0
        var questions = 0
    }

    /** New ids for this check, the same every time it's re-run (so saved steps still match). */
    private class Ids(private val tag: String) {
        private val n = HashMap<String, Int>()
        fun next(kind: String): String {
            val k = (n[kind] ?: 0) + 1
            n[kind] = k
            return "$tag$kind$k"
        }
    }

    private enum class Mode { FILL, TOPUP, SWEEP }

    /**
     * A full check: tidy, fill every objective, sweep the whole book for anything missed, fact-check everything,
     * then top up any objective still short. [topUpOnly] ("Finish & re-check") skips the full fill: it sweeps the
     * book, tops up what's short and fact-checks everything again, keeping the lessons as they are.
     */
    suspend fun run(
        deckId: String,
        onUpdate: (status: String, fraction: Float) -> Unit,
        cancelled: () -> Boolean,
        topUpOnly: Boolean = false,
    ): Deck = withContext(Dispatchers.IO) {
        val start = Store.deck(deckId) ?: throw AiException("That study set is gone.")
        if (start.objectives.isEmpty()) throw AiException("This set has no objectives to check.")
        val previous = loadReport(deckId)
        val checkNo = (previous?.optInt("checks") ?: 0) + 1
        val ids = Ids("dc${checkNo}_")
        val book = BookText.read(deckId)
        val usedBook = book.isNotBlank()
        val log = Log()
        val before = coverage(start)

        onUpdate("Tidying the set: repeats and links…", 0.01f)
        var deck = tidy(start, log)
        if (usedBook) {
            // Objectives follow the book's sections, and outcomes the set lacks become objectives to fill.
            val (outlined, notes) = BookOutline.apply(deck, book)
            deck = outlined
            log.repairs.addAll(notes)
        }
        val passages = Passages(if (usedBook) book else Builder.deckText(start), deck)
        val order = deck.objectives.map { it.id }
        val sections = if (usedBook) sections(book) else emptyList()
        val used = ArrayList<File>()
        var done = 0
        var total = (if (topUpOnly) 0 else order.chunked(FILL_BATCH).size) + sections.size + 1 + order.chunked(VERIFY_BATCH).size
        fun at() = 0.02f + 0.95f * done / maxOf(total, done + 1)
        fun range(batch: List<String>): String {
            val x = order.indexOf(batch.first()) + 1
            val y = order.indexOf(batch.last()) + 1
            return if (x == y) "$x" else "$x–$y"
        }
        val where = if (usedBook) "the book" else "the set's notes"

        /** Fills [batch]; an objective the answer skipped (or left empty) gets a turn of its own. */
        suspend fun fillBatch(batch: List<String>, mode: Mode) {
            val r = range(batch)
            val topUp = mode == Mode.TOPUP
            onUpdate(if (topUp) "Topping up objective $r…" else "Filling gaps from $where: objective $r of ${order.size}…", at())
            val limits = if (topUp) {
                val cov = coverage(deck)
                batch.mapNotNull { id -> deck.objective(id)?.let { o -> cov[id]?.let { c -> id to need(deck, o, c) } } }.toMap()
            } else null
            val got = fill(deck, batch, passages, topUp, used, cancelled, { onUpdate(it, at()) }) { c ->
                onUpdate("Writing for objective $r… (${c / 1000}k characters)", at())
            }
            val answered = got.filter { it.str("objective") in batch }.associateBy { it.str("objective") }
            deck = applyFill(deck, answered.values.toList(), ids, log, mode, limits)
            for (oid in batch) {
                val a = answered[oid]
                val empty = a == null || objects(a.optJSONArray("lesson")).isEmpty() && objects(a.optJSONArray("questions")).isEmpty() &&
                    objects(a.optJSONArray("cards")).isEmpty()
                if (!empty) continue
                val one = range(listOf(oid))
                onUpdate("Giving objective $one its own turn…", at())
                val single = fill(deck, listOf(oid), passages, topUp, used, cancelled, { onUpdate(it, at()) }) { c ->
                    onUpdate("Writing objective $one… (${c / 1000}k characters)", at())
                }.firstOrNull { it.str("objective") == oid }
                if (single == null) log.skipped.add(oid) else deck = applyFill(deck, listOf(single), ids, log, mode, limits)
            }
        }

        suspend fun verifyBatch(batch: List<String>) {
            val r = range(batch)
            onUpdate("Fact-checking every card and question: objective $r of ${order.size}…", at())
            val list = items(deck, batch, first = batch.first() == order.first(), book = book)
            if (list.isEmpty()) return
            val got = Builder.step(
                "v", Prompts.verify(), verifyUser(deck, batch, list, passages.forObjectives(batch, 20_000, 36_000)),
                emptyList(), 24_000, cancelled, used,
                onStatus = { onUpdate(it, at()) },
                onChars = { c -> onUpdate("Checking objective $r against $where… (${c / 1000}k characters)", at()) },
            )
            deck = applyFixes(deck, objects(got?.optJSONArray("problems")), list.size, log)
        }

        suspend fun topUpRound() {
            val cov = coverage(deck)
            val thin = order.filter { cov[it]?.complete != true }
            if (thin.isEmpty()) return
            val batches = thin.chunked(FILL_BATCH)
            total += batches.size - 1
            for (batch in batches) {
                fillBatch(batch, Mode.TOPUP)
                done++
            }
        }

        try {
            if (!topUpOnly) {
                for (batch in order.chunked(FILL_BATCH)) {
                    fillBatch(batch, Mode.FILL)
                    done++
                }
            }
            // Read the whole book once more, a section at a time, for anything the set still doesn't teach.
            for ((i, sec) in sections.withIndex()) {
                onUpdate("Reading the book for anything missed: part ${i + 1} of ${sections.size}…", at())
                val got = Builder.step(
                    "w", Prompts.sweep(), sweepUser(deck, sec), emptyList(), 24_000, cancelled, used,
                    onStatus = { onUpdate(it, at()) },
                    onChars = { c -> onUpdate("Adding what part ${i + 1} of the book teaches… (${c / 1000}k characters)", at()) },
                )
                deck = applyFill(deck, objects(got?.optJSONArray("additions")), ids, log, Mode.SWEEP, null)
                done++
            }
            topUpRound()
            for (batch in order.chunked(VERIFY_BATCH)) {
                verifyBatch(batch)
                done++
            }
            // The fact-check can remove a few items: top those objectives up again and check them.
            for (round in 0 until 2) {
                val cov = coverage(deck)
                val thin = order.filter { cov[it]?.complete != true }
                if (thin.isEmpty()) break
                total += thin.chunked(FILL_BATCH).size + thin.chunked(VERIFY_BATCH).size
                topUpRound()
                for (batch in thin.chunked(VERIFY_BATCH)) {
                    verifyBatch(batch)
                    done++
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Builder.stopped(e, done, total.coerceAtLeast(done + 1))
        }

        onUpdate("Final tidy-up…", 0.98f)
        deck = tidy(deck, log)
        deck = deck.copy(
            questions = unique(deck.questions, { it.id }) { q, id -> q.copy(id = id) },
            cards = unique(deck.cards, { it.id }) { c, id -> c.copy(id = id) },
            terms = unique(deck.terms, { it.id }) { t, id -> t.copy(id = id) },
            tables = unique(deck.tables, { it.id }) { t, id -> t.copy(id = id) },
        )
        saveReport(deck, checkNo, usedBook, before, log, if (topUpOnly) previous else null)
        Store.save(deck)
        used.forEach { it.delete() }
        onUpdate("Done!", 1f)
        deck
    }

    /** The book cut into parts for the sweep: one page each, long pages cut at headings into ~16k pieces. */
    private fun sections(book: String): List<String> {
        val pages = ArrayList<String>()
        val cur = StringBuilder()
        for (line in book.split('\n')) {
            if (line.trimStart().startsWith("=== Page") && cur.isNotBlank()) {
                pages.add(cur.toString())
                cur.setLength(0)
            }
            cur.append(line).append('\n')
        }
        if (cur.isNotBlank()) pages.add(cur.toString())
        val out = ArrayList<String>()
        for (p in pages) {
            if (p.length <= 18_000) {
                out.add(p)
                continue
            }
            val piece = StringBuilder()
            for (c in Passages.split(p)) {
                if (piece.length + c.length > 16_000 && piece.isNotEmpty()) {
                    out.add(piece.toString())
                    piece.setLength(0)
                }
                piece.append(c)
            }
            if (piece.isNotBlank()) out.add(piece.toString())
        }
        return out
    }

    private fun sweepUser(d: Deck, section: String): String {
        val sb = StringBuilder()
        sb.append("OBJECTIVES:\n")
        d.objectives.forEach { sb.append("- ").append(it.id).append(": ").append(it.text).append('\n') }
        sb.append("\nWHAT THE SET TEACHES:\n")
        for (o in d.objectives) {
            sb.append("[").append(o.id).append("]\n")
            if (o.lesson.isNotEmpty()) {
                sb.append("  Lesson: ")
                sb.append(o.lesson.joinToString(" | ") { b -> b.title + " — " + b.text.replace("**", "").take(160) }).append('\n')
            }
            val cards = d.cardsFor(o)
            if (cards.isNotEmpty()) sb.append("  Cards: ").append(cards.joinToString("; ") { it.front.take(110) }).append('\n')
        }
        sb.append("KEY TERMS: ").append(d.terms.joinToString("; ") { it.term }).append('\n')
        sb.append("TABLE TITLES: ").append(d.tables.joinToString("; ") { it.title }.ifBlank { "none" }).append('\n')
        sb.append("FIGURES: ").append(d.figures.joinToString("; ") { "${it.id}: ${it.caption.take(90)}" }.ifBlank { "none" }).append('\n')
        sb.append("\nSECTION OF THE BOOK:\n").append(section)
        sb.append("\n\nNow list what's missing as JSON.")
        return sb.toString()
    }

    /** What an objective still lacks (as counts), used to aim a top-up and to cap it. */
    private class Need(val lesson: Boolean, val cards: Int, val questions: Int, val levels: IntArray, val termQuestions: Int)

    private fun need(d: Deck, o: Objective, c: Cov) = Need(
        c.steps < 4,
        (TARGET_CARDS - c.cards).coerceAtLeast(0),
        (TARGET_QUESTIONS - c.questions).coerceAtLeast(0),
        intArrayOf((1 - c.l1).coerceAtLeast(0), (1 - c.l2).coerceAtLeast(0), (1 - c.l3).coerceAtLeast(0)),
        termCounts(d, o).sumOf { (TERM_QUESTIONS - it.second).coerceAtLeast(0) },
    )

    /** Ids of every question, card and term, as the fact-check names them. */
    private fun itemIds(d: Deck): Set<String> =
        d.questions.map { "q:${it.id}" }.toSet() + d.cards.map { "c:${it.id}" } + d.terms.map { "t:${it.id}" }

    /** What an objective still lacks, for the AI to aim at. */
    private fun needs(d: Deck, o: Objective, c: Cov): String {
        val parts = ArrayList<String>()
        val untested = termCounts(d, o).filter { it.second < TERM_QUESTIONS }
        if (untested.isNotEmpty()) {
            parts.add(
                "a question about each of these key terms, testing what the outcome needs to know about it: " +
                    untested.joinToString(", ") { "${it.first.term} (has ${it.second})" }
            )
        }
        if (c.steps < 4) parts.add("a complete lesson (it has ${c.steps} steps)")
        if (!c.hasAnswer) parts.add("an outcome_answer")
        if (c.cards < TARGET_CARDS) parts.add("${TARGET_CARDS - c.cards} more fact cards")
        if (c.questions < TARGET_QUESTIONS) parts.add("${TARGET_QUESTIONS - c.questions} more questions on parts of the outcome not tested yet")
        listOf(1 to c.l1, 2 to c.l2, 3 to c.l3).forEach { (lvl, n) -> if (n < 1) parts.add("a level-$lvl question") }
        if (c.cards >= TARGET_CARDS && c.questions >= TARGET_QUESTIONS && c.l1 >= 1 && c.l2 >= 1 && c.l3 >= 1 && untested.isEmpty()) {
            parts.add("no new questions unless a part of the outcome has none yet (return [] otherwise)")
        }
        return if (parts.isEmpty()) "nothing required; add only what the passages still teach that the set lacks" else parts.joinToString("; ")
    }

    // ---------------------------------------------------------------- 1. tidy (no AI)

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun stem(w: String) = if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w

    /** "Immunoglobulin (Ig)" and "immunoglobulins" are the same term. */
    private fun termKey(name: String) =
        norm(name.replace(Regex("\\s*\\([^)]*\\)"), "")).split(' ').filter { it.isNotEmpty() }.joinToString(" ") { stem(it) }

    private fun termNames(t: Term): List<String> {
        val out = ArrayList<String>()
        out.add(t.term.replace(Regex("\\s*\\([^)]*\\)"), "").trim())
        Regex("\\(([^)]+)\\)").findAll(t.term).forEach { m -> m.groupValues[1].trim().takeIf { it.length >= 2 }?.let { out.add(it) } }
        return out.filter { it.isNotBlank() }
    }

    private val patternCache = java.util.concurrent.ConcurrentHashMap<String, List<Regex>>()

    private fun patterns(t: Term): List<Regex> = patternCache.getOrPut(t.id + "|" + t.term) {
        termNames(t).mapNotNull { name ->
            val words = norm(name).split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) null
            else Regex(
                "\\b" + words.joinToString("[\\W_]+") { w -> Regex.escape(stem(w)) + if (w.length > 2) "(?:s|es)?" else "" } + "\\b",
                RegexOption.IGNORE_CASE,
            )
        }
    }

    private fun mentions(t: Term, text: String) = patterns(t).any { it.containsMatchIn(text) }

    private val STOP = setOf(
        "the", "a", "an", "of", "to", "and", "or", "is", "are", "in", "on", "for", "which", "what", "that", "this", "by", "with", "as",
        "following", "select", "all", "apply", "true", "false", "best", "most", "describes", "describe",
    )

    private fun words(s: String): Set<String> = Regex("[a-z0-9]+").findAll(s.lowercase()).map { it.value }.filter { it !in STOP }.toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        return (a intersect b).size.toDouble() / (a union b).size.coerceAtLeast(1)
    }

    private fun rightText(q: Question) = q.answer.mapNotNull { q.choices.getOrNull(it) }

    /** Same objective and type, same right answer, and nearly the same wording. */
    private fun duplicateOf(q: Question, others: List<Question>): Question? {
        val wq = words(q.prompt)
        val rq = rightText(q).map { norm(it) }.toSet()
        return others.firstOrNull { k ->
            if (k.id == q.id || k.objective != q.objective || k.type != q.type) return@firstOrNull false
            val rk = rightText(k).map { norm(it) }.toSet()
            val sameAnswer = if (q.type == QType.TF) rk == rq else (rk intersect rq).isNotEmpty()
            sameAnswer && jaccard(wq, words(k.prompt)) >= 0.6
        }
    }

    private fun tidy(d0: Deck, log: Log): Deck {
        var d = d0
        // Duplicate terms: keep the first, fill its blanks from the other, point everything at it.
        val keep = LinkedHashMap<String, Term>()
        val remap = HashMap<String, String>()
        for (t in d.terms) {
            val k = termKey(t.term)
            val first = keep[k]
            if (first == null) {
                keep[k] = t
            } else {
                remap[t.id] = first.id
                keep[k] = first.copy(
                    simple = first.simple.ifBlank { t.simple }, mnemonic = first.mnemonic.ifBlank { t.mnemonic },
                    example = first.example.ifBlank { t.example }, definition = first.definition.ifBlank { t.definition },
                )
                log.repairs.add("Merged the duplicate term \"${t.term}\" into \"${first.term}\".")
            }
        }
        val terms = keep.values.toList()
        val termIds = terms.map { it.id }.toSet()
        val objIds = d.objectives.map { it.id }.toSet()
        val figIds = d.figures.map { it.id }.toSet()
        fun tid(x: String) = remap[x] ?: x
        val objectives = d.objectives.map { o ->
            o.copy(
                terms = o.terms.map(::tid).filter { it in termIds }.distinct(),
                lesson = o.lesson.map { b ->
                    b.copy(terms = b.terms.map(::tid).filter { it in termIds }.distinct(), figure = b.figure.takeIf { it in figIds }.orEmpty())
                },
            )
        }
        val fixedTerms = terms.map { t -> if (t.objective in objIds) t else t.copy(objective = objectives.firstOrNull { t.id in it.terms }?.id.orEmpty()) }
        val byId = fixedTerms.associateBy { it.id }

        // Each question links to the term it's really about (that's the creature you battle).
        var relinked = 0
        val questions = d.questions.map { q0 ->
            var q = q0.copy(term = tid(q0.term))
            if (q.objective !in objIds) q = q.copy(objective = byId[q.term]?.objective?.takeIf { it in objIds } ?: objectives.first().id)
            val right = rightText(q).joinToString(" ")
            val current = byId[q.term]
            if (current != null && mentions(current, q.prompt + " " + right + " " + q.explain)) return@map q
            var best: Term? = null
            var bestScore = 0.0
            for (t in fixedTerms) {
                var s = 0.0
                if (mentions(t, q.prompt)) s += 3
                if (mentions(t, right)) s += 2
                if (mentions(t, q.explain)) s += 1
                if (s > 0 && t.objective == q.objective) s += 1.5
                s += t.term.length / 1000.0
                if (s > bestScore) {
                    best = t
                    bestScore = s
                }
            }
            val newTerm = when {
                current == null && best != null && bestScore >= 1 -> best.id
                current == null -> objectives.firstOrNull { it.id == q.objective }?.terms?.firstOrNull().orEmpty()
                best != null && bestScore >= 3 -> best.id
                else -> q.term
            }
            if (newTerm != q0.term) relinked++
            q.copy(term = newTerm)
        }
        if (relinked > 0) log.repairs.add("Linked $relinked questions to the key term they're really about.")

        // Near-duplicate questions and cards.
        val keptQ = ArrayList<Question>()
        var dupQ = 0
        for (q in questions) {
            val dup = duplicateOf(q, keptQ)
            if (dup == null) keptQ.add(q) else {
                dupQ++
                log.dropped.add("Question: ${q.prompt.take(100)}" to "Repeats another question")
            }
        }
        if (dupQ > 0) log.repairs.add("Removed $dupQ questions that repeated another one.")
        val keptC = ArrayList<FactCard>()
        var dupC = 0
        for (c in d.cards) {
            val w = words(c.front)
            val dup = keptC.any { it.objective == c.objective && jaccard(w, words(it.front)) >= 0.85 }
            if (!dup) keptC.add(c) else dupC++
        }
        if (dupC > 0) log.repairs.add("Removed $dupC flashcards that repeated another one.")
        d = d.copy(objectives = objectives, terms = fixedTerms, questions = keptQ, cards = keptC)
        return d
    }

    // ---------------------------------------------------------------- 2. fill

    private suspend fun fill(
        d: Deck,
        batch: List<String>,
        passages: Passages,
        topUp: Boolean,
        used: MutableList<File>,
        cancelled: () -> Boolean,
        onStatus: (String) -> Unit,
        onChars: (Int) -> Unit,
    ): List<JSONObject> {
        val got = Builder.step(
            "d", Prompts.deepFill(TARGET_QUESTIONS, TARGET_CARDS), fillUser(d, batch, passages.forObjectives(batch), topUp),
            emptyList(), 32_000, cancelled, used, onStatus = onStatus, onChars = onChars,
        )
        return objects(got?.optJSONArray("objectives"))
    }

    private fun fillUser(d: Deck, batch: List<String>, passages: String, topUp: Boolean): String {
        val sb = StringBuilder()
        val cov = coverage(d)
        if (topUp) {
            sb.append("MODE: TOP-UP. Write exactly what each objective's NEEDS line lists (at most 2 extra of each). ")
                .append("When NEEDS asks for a complete lesson, return the WHOLE lesson in \"lesson\" (existing steps included, at least 5 steps, covering everything the passages say). ")
                .append("Otherwise return \"lesson\": []. Don't add cards or questions an objective doesn't need.\n")
        }
        sb.append("WORK ON: ").append(batch.joinToString(", ")).append('\n')
        sb.append("TARGETS: every question tests its objective's learning outcome. Each objective needs at least $TARGET_QUESTIONS questions (at least one at each level) and $TARGET_CARDS fact cards: a floor, not a goal. Write more only where a part of the outcome isn't tested yet. Never pad.\n")
        sb.append("ALL KEY TERMS IN THE SET: ").append(d.terms.joinToString("; ") { it.term }.ifBlank { "none" }).append('\n')
        sb.append("TABLE TITLES IN THE SET: ").append(d.tables.joinToString("; ") { it.title }.ifBlank { "none" }).append('\n')
        sb.append("FIGURES IN THE SET: ").append(d.figures.joinToString("; ") { "${it.id}: ${it.caption.take(90)}" }.ifBlank { "none" }).append("\n")
        for (oid in batch) {
            val o = d.objective(oid) ?: continue
            sb.append("\n=== OBJECTIVE ").append(o.id).append(": ").append(o.text).append('\n')
            cov[o.id]?.let { sb.append("NEEDS AT LEAST: ").append(needs(d, o, it)).append('\n') }
            if (o.lesson.isEmpty()) sb.append("Current lesson: none yet\n") else {
                sb.append("Current lesson:\n")
                o.lesson.forEachIndexed { i, b -> sb.append(i + 1).append(". ").append(b.title).append(": ").append(b.text).append('\n') }
            }
            if (o.recap.isNotBlank()) sb.append("Recap: ").append(o.recap).append('\n')
            sb.append("Outcome answer: ").append(o.answer.ifBlank { "none yet" }).append('\n')
            val cards = d.cardsFor(o)
            sb.append("Fact cards (").append(cards.size).append("):\n")
            cards.forEach { sb.append("- ").append(it.front).append(" → ").append(it.back).append('\n') }
            sb.append("Key terms:\n")
            d.termsFor(o).forEach { sb.append("- ").append(it.id).append(": ").append(it.term).append(" — ").append(it.definition).append('\n') }
            d.tablesFor(o).takeIf { it.isNotEmpty() }?.let { ts -> sb.append("Tables: ").append(ts.joinToString("; ") { it.title }).append('\n') }
            val qs = d.questionsFor(o)
            sb.append("Questions (").append(qs.size).append(": level 1 ×").append(qs.count { it.level == 1 })
                .append(", level 2 ×").append(qs.count { it.level == 2 }).append(", level 3 ×").append(qs.count { it.level == 3 }).append("):\n")
            qs.forEach { q ->
                sb.append("- [").append(q.type).append(" L").append(q.level).append("] ").append(q.prompt.take(170))
                    .append(" → ").append(rightText(q).joinToString(" | ").take(90)).append('\n')
            }
        }
        sb.append("\nBOOK PASSAGES:\n").append(passages.ifBlank { "(none: use the set's own notes above)" })
        sb.append("\n\nNow write the JSON for ").append(batch.joinToString(", ")).append('.')
        return sb.toString()
    }

    private fun applyFill(d: Deck, answers: List<JSONObject>, ids: Ids, log: Log, mode: Mode, limits: Map<String, Need>?): Deck {
        val terms = d.terms.toMutableList()
        val keyToId = HashMap<String, String>()
        terms.forEach { keyToId.putIfAbsent(termKey(it.term), it.id) }
        val objectives = LinkedHashMap<String, Objective>()
        d.objectives.forEach { objectives[it.id] = it }
        val cards = d.cards.toMutableList()
        val tables = d.tables.toMutableList()
        val questions = d.questions.toMutableList()
        val figIds = d.figures.map { it.id }.toSet()

        for (a in answers) {
            val oid = a.str("objective")
            val o = objectives[oid] ?: continue
            a.strList("missing").map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let {
                log.missing.getOrPut(oid) { ArrayList() }.addAll(it)
            }

            // New terms first, so the lesson and questions can link to them.
            val newTerms = ArrayList<String>()
            for (t in objects(a.optJSONArray("terms"))) {
                val name = t.str("term").trim()
                val def = t.str("definition").trim()
                if (name.isEmpty() || def.isEmpty()) continue
                val k = termKey(name)
                if (keyToId.containsKey(k)) continue
                val id = ids.next("t")
                terms.add(Term(id, name, def, t.str("simple"), t.str("mnemonic"), t.str("example"), oid))
                keyToId[k] = id
                newTerms.add(id)
                log.terms++
            }
            val termIds = terms.map { it.id }.toSet()
            fun termRef(x: String): String {
                val v = x.trim()
                if (v.isEmpty()) return ""
                if (v in termIds) return v
                return keyToId[termKey(v)].orEmpty()
            }

            // The lesson: a full fill replaces it when the new one is complete; a top-up only when it's longer;
            // the sweep slots its steps in after the step they follow.
            val steps = objects(a.optJSONArray(if (mode == Mode.SWEEP) "steps" else "lesson")).mapNotNull { b ->
                val text = b.str("text").trim()
                if (text.isEmpty()) null
                else Beat(
                    b.str("title").trim(), text,
                    b.strList("terms").map(::termRef).filter { it.isNotEmpty() }.distinct(),
                    b.str("figure").trim().takeIf { it in figIds }.orEmpty(),
                )
            }
            var lesson = o.lesson
            if (steps.isNotEmpty()) {
                val titles = o.lesson.map { norm(it.title) }.toSet()
                val extra = steps.filter { norm(it.title) !in titles }
                when {
                    mode == Mode.SWEEP -> {
                        val after = norm(a.str("after"))
                        val at = o.lesson.indexOfFirst { after.isNotEmpty() && norm(it.title) == after }
                        lesson = if (at < 0) o.lesson + extra else o.lesson.take(at + 1) + extra + o.lesson.drop(at + 1)
                        log.steps += extra.size
                    }
                    mode == Mode.TOPUP && steps.size > o.lesson.size || mode == Mode.FILL && steps.size >= maxOf(3, (o.lesson.size * 0.6).toInt()) -> {
                        log.steps += (steps.size - o.lesson.size).coerceAtLeast(0)
                        lesson = steps
                    }
                    else -> {
                        lesson = o.lesson + extra
                        log.steps += extra.size
                    }
                }
            }
            val limit = limits?.get(oid)
            var cardRoom = if (limit == null) Int.MAX_VALUE else limit.cards + 2
            var questionRoom = if (limit == null) Int.MAX_VALUE else limit.questions + limit.termQuestions + 1
            val levelRoom = limit?.levels?.copyOf()
            val answer = a.str("outcome_answer").trim()
            objectives[oid] = o.copy(
                lesson = lesson,
                recap = a.str("recap").trim().ifEmpty { o.recap },
                terms = (o.terms + newTerms).distinct(),
                answer = if (mode == Mode.SWEEP || answer.isEmpty()) o.answer else answer,
            )

            val have = cards.filter { it.objective == oid }.map { words(it.front) }.toMutableList()
            for (c in objects(a.optJSONArray("cards"))) {
                if (cardRoom <= 0) break
                val front = c.str("front").trim()
                val back = c.str("back").trim()
                if (front.isEmpty() || back.isEmpty()) continue
                val w = words(front)
                if (have.any { jaccard(it, w) >= 0.85 }) continue
                cards.add(FactCard(ids.next("c"), front, back, oid))
                have.add(w)
                cardRoom--
                log.cards++
            }

            val tableKeys = tables.map { norm(it.title) }.toMutableSet()
            for (t in objects(a.optJSONArray("tables"))) {
                val title = t.str("title").trim()
                val rows = arrays(t.optJSONArray("rows")).map { stringsOf(it) }.filter { r -> r.any { it.isNotBlank() } }
                if (title.isEmpty() || rows.isEmpty() || norm(title) in tableKeys) continue
                tables.add(TableBlock(ids.next("tb"), title, t.strList("headers"), rows, t.str("takeaway"), oid, t.str("explain")))
                tableKeys.add(norm(title))
                log.tables++
            }

            for (q in objects(a.optJSONArray("questions"))) {
                q.put("objective", oid)
                val clean = Builder.clean(q, ids.next("q")) { raw -> if (raw == oid) raw else termRef(raw) } ?: continue
                if (duplicateOf(clean, questions) != null) continue
                // A top-up takes what's needed: any question while the total is short, then only levels still short.
                val lvl = clean.level - 1
                val levelWanted = levelRoom != null && (levelRoom.getOrNull(lvl) ?: 0) > 0
                if (questionRoom <= 0 && !levelWanted) continue
                questions.add(clean)
                questionRoom--
                if (levelRoom != null && lvl in levelRoom.indices && levelRoom[lvl] > 0) levelRoom[lvl]--
                log.questions++
            }
        }
        return d.copy(
            objectives = d.objectives.map { objectives[it.id] ?: it },
            terms = terms, cards = cards, tables = tables, questions = questions,
        )
    }

    // ---------------------------------------------------------------- 3. fact-check

    /** Every item for these objectives, one JSON object per line, with the id the checker answers with. */
    private fun items(d: Deck, batch: List<String>, first: Boolean, only: Set<String>? = null, book: String = ""): List<String> =
        allItems(d, batch, first, book).filter { line ->
            if (only == null) true else {
                val id = JSONObject(line).str("id")
                id in only || id.startsWith("s:") && "s:${id.substringAfter(':').substringBeforeLast(':')}" in only
            }
        }

    private val NUMBER = Regex("(?<![A-Za-z0-9])(\\d[\\d,.]*)\\s*(%|percent|times|days?|weeks?|months?|years?|hours?|daltons?|trillion|billion|million|thousand)?", RegexOption.IGNORE_CASE)
    private val LETTERS = Regex("\\b(option|choice|answer) [a-d]\\b|\\([a-d]\\)", RegexOption.IGNORE_CASE)

    /** Numbers in [text] that the book never mentions (as a whole number, with the same unit). */
    private fun unknownNumbers(text: String, bookPlain: String): List<String> {
        if (bookPlain.isEmpty()) return emptyList()
        return NUMBER.findAll(text).mapNotNull { m ->
            val n = m.groupValues[1].replace(",", "").trimEnd('.')
            val unit = m.groupValues[2].lowercase()
            if (n.isEmpty() || Regex("1[0-9]\\.\\d+").matches(n)) return@mapNotNull null   // section numbers like 13.3
            if (unit.isEmpty() && (n.toIntOrNull() ?: 99) <= 12) return@mapNotNull null
            val num = "(?<![\\d.])" + Regex.escape(n) + "(?![\\d])"
            val unitPattern = when (unit) {
                "" -> ""
                "%", "percent" -> "\\s*(%|percent)"
                else -> "\\s*" + Regex.escape(unit.removeSuffix("s")) + "s?"
            }
            val found = Regex(num + unitPattern, RegexOption.IGNORE_CASE).containsMatchIn(bookPlain) ||
                // a table may give "Days" in its heading and the number in a cell
                unit.isNotEmpty() && unit != "%" && unit != "percent" && Regex(num).containsMatchIn(bookPlain)
            if (found) null else m.value.trim()
        }.distinct().toList()
    }

    private fun flagged(o: JSONObject, flags: List<String>): String =
        (if (flags.isEmpty()) o else o.put("flags", JSONArray(flags))).toString()

    private fun allItems(d: Deck, batch: List<String>, first: Boolean, book: String): List<String> {
        val ids = batch.toSet()
        val bookPlain = book.replace(",", "")
        val known = d.objectives.map { it.id }.toSet()
        val out = ArrayList<String>()
        for (t in d.terms) {
            if (t.objective !in ids && !(first && t.objective !in known)) continue
            out.add(
                JSONObject().put("id", "t:${t.id}").put("kind", "term").put("objective", t.objective).put("term", t.term)
                    .put("definition", t.definition).put("simple", t.simple).put("mnemonic", t.mnemonic).put("example", t.example).toString()
            )
        }
        for (oid in batch) {
            val o = d.objective(oid) ?: continue
            if (o.answer.isNotBlank()) {
                out.add(
                    flagged(
                        JSONObject().put("id", "a:$oid").put("kind", "outcome answer").put("objective", oid)
                            .put("outcome", o.text).put("text", o.answer),
                        unknownNumbers(o.answer, bookPlain).map { "number not in the book: $it" },
                    )
                )
            }
            o.lesson.forEachIndexed { i, b ->
                val flags = unknownNumbers(b.text, bookPlain).map { "number not in the book: $it" }
                out.add(flagged(JSONObject().put("id", "s:$oid:$i").put("kind", "step").put("objective", oid).put("title", b.title).put("text", b.text), flags))
            }
        }
        for (c in d.cards) if (c.objective in ids) {
            val flags = unknownNumbers(c.front + " " + c.back, bookPlain).map { "number not in the book: $it" }
            out.add(flagged(JSONObject().put("id", "c:${c.id}").put("kind", "card").put("objective", c.objective).put("front", c.front).put("back", c.back), flags))
        }
        for (f in d.figures) if (f.objective in ids) {
            out.add(JSONObject().put("id", "f:${f.id}").put("kind", "figure").put("objective", f.objective).put("caption", f.caption).put("explain", f.explain).toString())
        }
        for (q in d.questions) if (q.objective in ids) {
            val flags = ArrayList<String>()
            // Wrong choices may hold made-up numbers on purpose; check the prompt, the right answers and the explanation.
            unknownNumbers(q.prompt + " " + q.answer.mapNotNull { q.choices.getOrNull(it) }.joinToString(" ") + " " + q.explain, bookPlain)
                .forEach { flags.add("number not in the book: $it") }
            if (q.type == QType.SATA && q.answer.size >= q.choices.size) flags.add("every choice is marked right")
            if (LETTERS.containsMatchIn(q.explain + " " + q.hint)) flags.add("explanation names a choice by letter")
            out.add(
                flagged(
                    JSONObject().put("id", "q:${q.id}").put("kind", "question").put("objective", q.objective).put("type", q.type)
                        .put("prompt", q.prompt).put("choices", JSONArray(q.choices)).put("answer", JSONArray(q.answer))
                        .put("hint", q.hint).put("explain", q.explain),
                    flags,
                )
            )
        }
        return out
    }

    private fun verifyUser(d: Deck, batch: List<String>, items: List<String>, passages: String): String {
        val sb = StringBuilder()
        sb.append("OBJECTIVES:\n")
        d.objectives.forEach { o -> sb.append("- ").append(o.id).append(": ").append(o.text).append(if (o.id in batch) "  ← checking these\n" else "\n") }
        sb.append("\nITEMS:\n")
        items.forEach { sb.append(it).append('\n') }
        sb.append("\nBOOK PASSAGES:\n").append(passages.ifBlank { "(none: check against standard textbook knowledge)" })
        sb.append("\n\nNow check every item and reply with the problems JSON.")
        return sb.toString()
    }

    private fun applyFixes(d: Deck, problems: List<JSONObject>, itemCount: Int, log: Log): Deck {
        if (problems.isEmpty()) return d
        // A checker that wants to throw out most of a batch has gone wrong: keep the fixes, cap the drops.
        // Questions dropped as filler ("Off-outcome") don't count toward the cap, but every objective keeps at least 3.
        val dropCap = maxOf(2, (itemCount * 0.3).toInt())
        var drops = 0
        val objIds = d.objectives.map { it.id }.toSet()
        val questions = LinkedHashMap<String, Question>().apply { d.questions.forEach { put(it.id, it) } }
        val cards = LinkedHashMap<String, FactCard>().apply { d.cards.forEach { put(it.id, it) } }
        val terms = LinkedHashMap<String, Term>().apply { d.terms.forEach { put(it.id, it) } }
        val figures = LinkedHashMap<String, Figure>().apply { d.figures.forEach { put(it.id, it) } }
        val lessons = HashMap<String, MutableList<Beat?>>()
        d.objectives.forEach { lessons[it.id] = it.lesson.toMutableList() }
        val answers = HashMap<String, String>()

        for (p in problems) {
            val id = p.str("id")
            val drop = p.str("action").equals("drop", true)
            val why = p.str("why").ifBlank { if (drop) "Off-topic or a duplicate" else "Corrected" }
            val fixed = p.optJSONObject("fixed")
            val move = p.str("objective").takeIf { it in objIds }
            val kind = id.substringBefore(':')
            val ref = id.substringAfter(':')
            val filler = drop && kind == "q" && why.startsWith("Off-outcome", ignoreCase = true)
            if (drop && !filler && drops >= dropCap) continue
            when (kind) {
                "q" -> {
                    val q = questions[ref] ?: continue
                    if (filler && questions.values.count { it.objective == q.objective } <= 3) continue
                    if (drop) {
                        questions.remove(ref)
                        if (!filler) drops++
                        log.dropped.add("Question: ${q.prompt.take(100)}" to why)
                    } else {
                        var out = q.copy(objective = move ?: q.objective)
                        if (fixed != null) {
                            val j = JSONObject()
                                .put("type", fixed.str("type").ifBlank { q.type })
                                .put("prompt", fixed.str("prompt").ifBlank { q.prompt })
                                .put("choices", fixed.optJSONArray("choices")?.takeIf { it.length() >= 2 } ?: JSONArray(q.choices))
                                .put("answer", fixed.optJSONArray("answer")?.takeIf { it.length() >= 1 } ?: JSONArray(q.answer))
                                .put("hint", fixed.str("hint").ifBlank { q.hint })
                                .put("explain", fixed.str("explain").ifBlank { q.explain })
                                .put("objective", out.objective).put("term", q.term).put("level", q.level)
                            out = Builder.clean(j, q.id) { it } ?: out
                        }
                        questions[ref] = out
                        log.fixed.add("Question: ${q.prompt.take(100)}" to why)
                    }
                }
                "c" -> {
                    val c = cards[ref] ?: continue
                    if (drop) {
                        cards.remove(ref); drops++
                        log.dropped.add("Flashcard: ${c.front.take(100)}" to why)
                    } else {
                        cards[ref] = c.copy(
                            front = fixed?.str("front")?.trim()?.ifEmpty { null } ?: c.front,
                            back = fixed?.str("back")?.trim()?.ifEmpty { null } ?: c.back,
                            objective = move ?: c.objective,
                        )
                        log.fixed.add("Flashcard: ${c.front.take(100)}" to why)
                    }
                }
                "t" -> {
                    val t = terms[ref] ?: continue
                    if (drop) {
                        terms.remove(ref); drops++
                        log.dropped.add("Key term: ${t.term}" to why)
                    } else {
                        terms[ref] = t.copy(
                            definition = fixed?.str("definition")?.trim()?.ifEmpty { null } ?: t.definition,
                            simple = fixed?.str("simple")?.trim()?.ifEmpty { null } ?: t.simple,
                            mnemonic = fixed?.str("mnemonic")?.trim()?.ifEmpty { null } ?: t.mnemonic,
                            example = fixed?.str("example")?.trim()?.ifEmpty { null } ?: t.example,
                            objective = move ?: t.objective,
                        )
                        log.fixed.add("Key term: ${t.term}" to why)
                    }
                }
                "a" -> {
                    val o = d.objective(ref) ?: continue
                    val text = fixed?.str("text")?.trim().orEmpty()
                    if (!drop && text.isNotEmpty()) {
                        answers[ref] = text
                        log.fixed.add("Outcome answer: ${o.text.take(100)}" to why)
                    }
                }
                "s" -> {
                    val oid = ref.substringBeforeLast(':')
                    val i = ref.substringAfterLast(':').toIntOrNull() ?: continue
                    val list = lessons[oid] ?: continue
                    val b = list.getOrNull(i) ?: continue
                    if (drop) {
                        list[i] = null; drops++
                        log.dropped.add("Lesson step: ${b.title}" to why)
                    } else {
                        list[i] = b.copy(
                            title = fixed?.str("title")?.trim()?.ifEmpty { null } ?: b.title,
                            text = fixed?.str("text")?.trim()?.ifEmpty { null } ?: b.text,
                        )
                        log.fixed.add("Lesson step: ${b.title}" to why)
                    }
                }
                "f" -> {
                    val f = figures[ref] ?: continue
                    if (drop) {
                        figures.remove(ref); drops++
                        log.dropped.add("Figure: ${f.caption.take(100)}" to why)
                    } else {
                        figures[ref] = f.copy(
                            caption = fixed?.str("caption")?.trim()?.ifEmpty { null } ?: f.caption,
                            explain = fixed?.str("explain")?.trim()?.ifEmpty { null } ?: f.explain,
                            objective = move ?: f.objective,
                        )
                        log.fixed.add("Figure: ${f.caption.take(100)}" to why)
                    }
                }
            }
        }
        val termIds = terms.keys
        val figIds = figures.keys
        return d.copy(
            objectives = d.objectives.map { o ->
                o.copy(
                    answer = answers[o.id] ?: o.answer,
                    terms = o.terms.filter { it in termIds },
                    lesson = (lessons[o.id] ?: o.lesson).filterNotNull().map { b ->
                        b.copy(terms = b.terms.filter { it in termIds }, figure = b.figure.takeIf { it in figIds }.orEmpty())
                    },
                )
            },
            terms = terms.values.toList(),
            cards = cards.values.toList(),
            figures = figures.values.toList(),
            questions = questions.values.map { q -> if (q.term.isNotEmpty() && q.term !in termIds) q.copy(term = "") else q },
        )
    }

    // ---------------------------------------------------------------- report

    /** Saves what this check did. A top-up adds to the previous report instead of replacing it. */
    private fun saveReport(d: Deck, checkNo: Int, usedBook: Boolean, before: Map<String, Cov>, log: Log, previous: JSONObject?) {
        val info = BookText.info(d.id)
        val after = coverage(d)
        fun covJson(m: Map<String, Cov>) = JSONObject().apply { m.forEach { (k, v) -> put(k, v.json()) } }
        fun pairs(old: String, list: List<Pair<String, String>>) =
            JSONArray(objects(previous?.optJSONArray(old)) + list.map { JSONObject().put("what", it.first).put("why", it.second) })
        fun strs(old: String, list: List<String>): JSONArray {
            val a = previous?.optJSONArray(old)
            return JSONArray((if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }) + list)
        }
        val missing = previous?.optJSONObject("missing")?.let { JSONObject(it.toString()) } ?: JSONObject()
        log.missing.forEach { (k, v) ->
            val arr = missing.optJSONArray(k) ?: JSONArray().also { missing.put(k, it) }
            v.forEach { arr.put(it) }
        }
        val pa = previous?.optJSONObject("added")
        fun add(key: String, n: Int) = (pa?.optInt(key) ?: 0) + n
        val j = JSONObject()
            .put("checks", checkNo)
            .put("time", System.currentTimeMillis())
            .put("usedBook", usedBook || previous?.optBoolean("usedBook") == true)
            .put("bookPages", info.pages)
            .put("bookChars", info.chars)
            .put("before", previous?.optJSONObject("before") ?: covJson(before))
            .put("after", covJson(after))
            .put("repairs", strs("repairs", log.repairs))
            .put("fixed", pairs("fixed", log.fixed))
            .put("dropped", pairs("dropped", log.dropped))
            .put("missing", missing)
            .put("skipped", JSONArray(log.skipped))
            .put(
                "added",
                JSONObject().put("steps", add("steps", log.steps)).put("cards", add("cards", log.cards)).put("terms", add("terms", log.terms))
                    .put("tables", add("tables", log.tables)).put("questions", add("questions", log.questions)),
            )
        try {
            File(Store.dir(d.id), REPORT).writeText(j.toString())
        } catch (e: Exception) {
            // the set itself still saves
        }
    }

    private fun <T> unique(list: List<T>, idOf: (T) -> String, withId: (T, String) -> T): List<T> {
        val seen = HashSet<String>()
        return list.map { x ->
            val id = idOf(x)
            if (seen.add(id)) x else {
                var n = 2
                while (!seen.add("${id}_$n")) n++
                withId(x, "${id}_$n")
            }
        }
    }
}
