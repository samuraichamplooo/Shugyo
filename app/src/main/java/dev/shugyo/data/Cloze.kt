package dev.shugyo.data

import kotlin.random.Random

/**
 * Fill in the blanks: the outcome's model answer with its key terms taken out, plus a word bank with a few
 * look-alike terms mixed in. Made on the phone in an instant (no AI wait), from what the set already has.
 * Blanks are the chapter's key terms first; only if there are too few does it fall back to the words the
 * lesson leans on most, never words the question itself gives away.
 */
object Cloze {
    sealed interface Item {
        /** Plain text (one word or a few). */
        class Words(val text: String) : Item
        /** Blank number [index]; [after] is punctuation stuck to it ("." in "…cells."). */
        class Gap(val index: Int, val after: String) : Item
    }

    class Puzzle(val items: List<Item>, val answers: List<String>, val bank: List<String>) {
        fun isRight(i: Int, word: String?) = word != null && norm(word) == norm(answers[i])
    }

    /** The puzzle for an objective, or null when its answer doesn't have enough to blank out. */
    fun forObjective(deck: Deck, o: Objective): Puzzle? {
        val passage = clean(o.answer.ifBlank { o.recap }.ifBlank { o.explain })
        if (passage.split(' ').size < 8) return null
        val mine = deck.termsFor(o)
        val others = deck.terms.filter { t -> mine.none { it.id == t.id } }
        val context = buildString {
            o.lesson.forEach { append(it.title).append(". ").append(it.text).append(' ') }
            mine.forEach { append(it.definition).append(' ') }
        }
        val spare = (mine + others).map { Trials.mainName(it) }
        return build(
            passage = passage,
            mine = mine.map { forms(it) },
            others = others.map { forms(it) },
            avoid = o.text,
            context = context,
            spare = { answers ->
                // Look-alikes of the blanked terms make the best wrong choices.
                val blanked = (mine + others).filter { t -> forms(t).any { f -> answers.any { norm(it) == norm(f) } } }
                val alike = blanked.flatMap { Trials.lookAlikes(it, deck.terms, o.section).take(3) }.map { Trials.mainName(it) }
                alike + spare
            },
            seed = o.id.hashCode(),
        )
    }

    /**
     * Rapid recall on an outcome card: its step-by-step answer with only the essentials blanked (the key
     * terms, and the words each step marks in **bold**), plus a line per key term with the term blanked
     * beside its plain meaning. Nothing else is ever blanked. Lines are split by "¶".
     */
    fun forOutcome(deck: Deck, o: Objective, steps: List<String>): Puzzle? {
        val mine = deck.termsFor(o)
        val bold = steps.flatMap { st -> Regex("\\*\\*(.+?)\\*\\*").findAll(st).map { it.groupValues[1].trim() }.toList() }
            .filter { it.length in 2..40 && it.split(' ').size <= 5 }
            .distinctBy { norm(it) }
        // "Helper T cells" in a step is the key term "Helper T cell".
        fun same(a: String, b: String) = norm(a).removeSuffix("s").removeSuffix("e") == norm(b).removeSuffix("s").removeSuffix("e")
        val passage = steps.mapIndexed { i, st -> "${i + 1}. " + st.replace("**", "").replace(Regex("\\s+"), " ").trim() }.joinToString(" ¶ ")
        // A key term in bold counts as that term (all its names, plural or not); other bold words stand alone.
        val groups = mine.map { t -> forms(t) + bold.filter { b -> forms(t).any { same(it, b) } } } +
            bold.filter { b -> mine.none { t -> forms(t).any { same(it, b) } } }.map { listOf(it) }
        val core = if (passage.isBlank()) null else build(
            passage = passage,
            mine = groups,
            others = emptyList(),
            avoid = o.text,
            context = "",
            spare = { emptyList() },
            seed = o.id.hashCode(),
            max = (passage.split(' ').size / 7).coerceIn(2, 8),
            fill = false,
            trimLong = false,
        )
        val items = ArrayList<Item>(core?.items.orEmpty())
        val answers = ArrayList<String>(core?.answers.orEmpty())
        // The key terms the steps didn't already blank: "____ — what it means".
        val avoidN = " ${norm(o.text)} "
        for (t in mine) {
            val name = Trials.mainName(t)
            if (answers.any { a -> forms(t).any { same(it, a) } }) continue
            if (forms(t).any { avoidN.contains(" ${norm(it)} ") }) continue
            val def = t.simple.ifBlank { t.definition }.replace("**", "").replace(Regex("\\s+"), " ").trim()
            if (def.isBlank() || forms(t).any { f -> " ${norm(def)} ".contains(" ${norm(f)} ") }) continue
            val short = if (def.length <= 110) def else def.take(108).substringBeforeLast(' ') + "…"
            if (items.isNotEmpty()) items.add(Item.Words("¶"))
            items.add(Item.Words("🔑"))
            items.add(Item.Gap(answers.size, ""))
            answers.add(name)
            ("— $short").split(' ').filter { it.isNotBlank() }.forEach { items.add(Item.Words(it)) }
        }
        if (answers.size < 2) return null
        // A couple of look-alike terms from the same set as wrong choices.
        val taken = answers.map { norm(it).removeSuffix("s") }.toMutableSet()
        val others = deck.terms.filter { t -> mine.none { it.id == t.id } }.shuffled(Random(o.id.hashCode()))
        val alike = (mine.flatMap { Trials.lookAlikes(it, deck.terms, o.section).take(2) } + others).map { Trials.mainName(it) }
            .filter { it.length <= 40 && taken.add(norm(it).removeSuffix("s")) }
            .take(if (answers.size >= 6) 2 else 3)
        return Puzzle(items, answers, (answers + alike).shuffled(Random(o.id.hashCode())))
    }

    /** A term's names: as written, without its bracketed abbreviation, and the abbreviation itself. */
    private fun forms(t: Term): List<String> {
        val main = Trials.mainName(t)
        val abbr = Regex("\\(([^)]{2,12})\\)").find(t.term)?.groupValues?.get(1)?.trim()
        return listOfNotNull(t.term, main, abbr?.takeIf { it.any(Char::isUpperCase) }).filter { it.length >= 2 }.distinct()
    }

    /** No markdown, bullets or line breaks. */
    internal fun clean(s: String): String = s.lines()
        .map { it.trim().removePrefix("•").removePrefix("- ").removePrefix("* ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ") { if (it.last() in ".!?:;,") it else "$it." }
        .replace("**", "").replace("__", "")
        .replace(Regex("\\s+"), " ")
        .trim()

    internal fun build(
        passage: String,
        mine: List<List<String>>,
        others: List<List<String>>,
        avoid: String,
        context: String,
        spare: (List<String>) -> List<String>,
        seed: Int,
        /** Most blanks (default: one per ten words, 2–6). */
        max: Int? = null,
        /** Short of key terms, also blank words the lesson keeps coming back to. */
        fill: Boolean = true,
        /** Long passages are cut to about 100 words. */
        trimLong: Boolean = true,
    ): Puzzle? {
        val avoidN = " ${norm(avoid)} "
        fun givenAway(s: String) = avoidN.contains(" ${norm(s)} ")
        val text = if (trimLong) trim(passage, (mine + others).flatten()) else passage
        val words = text.split(' ').size
        val max = max ?: (words / 10).coerceIn(2, 6)
        val ranges = ArrayList<IntRange>()
        val answers = HashSet<String>()

        /** Overlapping or side by side (nothing but spaces and punctuation between). */
        fun near(a: IntRange, b: IntRange): Boolean {
            if (a.first <= b.last && b.first <= a.last) return true
            val (l, r) = if (a.first < b.first) a to b else b to a
            return text.substring(l.last + 1, r.first).none { it.isLetterOrDigit() }
        }

        fun find(form: String) = Regex("(?<![A-Za-z0-9-])" + Regex.escape(form) + "(?![A-Za-z0-9-])", RegexOption.IGNORE_CASE).findAll(text)

        /** How many places the passage says it (any of its names): a word said twice would give its blank away. */
        fun said(forms: List<String>): Int {
            val at = forms.flatMap { f -> find(f).map { it.range }.toList() }.sortedBy { it.first }
            var n = 0
            var end = -1
            for (r in at) {
                if (r.first > end) n++
                end = maxOf(end, r.last)
            }
            return n
        }

        fun take(form: String): Boolean {
            if (ranges.size >= max || norm(form).isEmpty() || norm(form) in answers || givenAway(form)) return false
            val m = find(form).firstOrNull { r -> ranges.none { near(it, r.range) } } ?: return false
            ranges.add(m.range)
            answers.add(norm(form))
            return true
        }

        // This outcome's own terms first, then any other key term the answer uses; longer terms first.
        // A term the question names (any of its names) is never blanked: that would give it away.
        fun terms(groups: List<List<String>>) = groups
            .filter { g -> g.none { givenAway(it) || givenAway(it.replace(Regex("\\s*\\([^)]*\\)"), "")) } && said(g) == 1 }
            .sortedByDescending { g -> g.maxOf { it.length } }
            .forEach { g -> g.sortedByDescending { it.length }.firstOrNull { take(it) } }
        terms(mine)
        terms(others)

        // Too few: the answer's words the lesson keeps coming back to.
        if (fill && ranges.size < minOf(3, max)) {
            val ctx = " ${norm(context)} "
            Regex("[A-Za-z][A-Za-z-]{5,}").findAll(text)
                .map { it.value }
                .filter { norm(it) !in STOP && !givenAway(it) && said(listOf(it)) == 1 }
                .distinctBy { norm(it) }
                .map { w -> w to Regex(" ${Regex.escape(norm(w))} ").findAll(ctx).count() }
                .filter { it.second >= 2 }
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenByDescending { it.first.length })
                .forEach { (w, _) -> if (ranges.size < minOf(3, max)) take(w) }
        }
        if (ranges.size < (if (fill) 2 else 1)) return null

        ranges.sortBy { it.first }
        val items = ArrayList<Item>()
        val shown = ArrayList<String>()
        var at = 0
        var after = false
        fun words(s: String) {
            var rest = s
            if (after) {
                // Punctuation right after a blank stays with it.
                val stuck = rest.takeWhile { !it.isWhitespace() }
                if (stuck.isNotEmpty() && stuck.none { it.isLetterOrDigit() }) {
                    val g = items.last() as Item.Gap
                    items[items.size - 1] = Item.Gap(g.index, stuck)
                    rest = rest.drop(stuck.length)
                }
                after = false
            }
            rest.split(' ').filter { it.isNotBlank() }.forEach { items.add(Item.Words(it)) }
        }
        for (r in ranges) {
            words(text.substring(at, r.first))
            val raw = text.substring(r.first, r.last + 1)
            // "Phagocytes" at the start of a sentence goes in the bank as "phagocytes".
            val word = if (raw.length > 1 && raw[0].isUpperCase() && raw.drop(1).none { it.isUpperCase() } && atSentenceStart(text, r.first))
                raw[0].lowercase() + raw.drop(1) else raw
            items.add(Item.Gap(shown.size, ""))
            shown.add(word)
            after = true
            at = r.last + 1
        }
        words(text.substring(at))

        val taken = shown.map { norm(it) }.toMutableSet()
        val lower = " ${norm(text)} "
        val wrong = spare(shown)
            .filter { s -> norm(s).isNotEmpty() && norm(s) !in taken && !lower.contains(" ${norm(s)} ") && s.length <= 40 }
            .filter { taken.add(norm(it)) }
            .take(if (shown.size >= 5) 2 else 3)
        val bank = (shown + wrong).shuffled(Random(seed))
        return Puzzle(items, shown, bank)
    }

    private fun atSentenceStart(text: String, i: Int): Boolean {
        var k = i - 1
        while (k >= 0 && text[k] == ' ') k--
        return k < 0 || text[k] in ".!?:"
    }

    /** Long answers: the first sentence, then the ones that use key terms, to about 100 words. */
    private fun trim(passage: String, forms: List<String>): String {
        val sentences = passage.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        if (passage.split(' ').size <= 110 || sentences.size <= 2) return passage
        val low = forms.map { " ${norm(it)} " }.filter { it.length > 3 }
        val keep = BooleanArray(sentences.size)
        keep[0] = true
        var n = sentences[0].split(' ').size
        for (i in 1 until sentences.size) {
            val s = " ${norm(sentences[i])} "
            val w = sentences[i].split(' ').size
            if (low.any { s.contains(it) } && n + w <= 110) {
                keep[i] = true
                n += w
            }
        }
        return sentences.filterIndexed { i, _ -> keep[i] }.joinToString(" ")
    }

    internal fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private val STOP = setOf(
        "because", "between", "through", "without", "another", "different", "however", "therefore", "although",
        "important", "example", "examples", "several", "usually", "including", "include", "includes", "called",
        "process", "produce", "produces", "produced", "certain", "specific", "function", "functions", "number",
        "within", "around", "against", "during", "before", "toward", "towards", "whether", "others", "itself",
        "themselves", "becomes", "become", "making", "helps", "should", "really", "things", "something",
    )
}
