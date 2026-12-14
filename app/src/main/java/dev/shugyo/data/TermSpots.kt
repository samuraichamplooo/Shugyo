package dev.shugyo.data

import java.io.File

/**
 * Finds the key words in a lesson step: the words it marks **bold**, and any of the set's key terms it names
 * (plural or not, by any of their names). Each one gets colored and explained right there in the step.
 */
object TermSpots {
    /** A run of a step's text: plain, or a key word ([key] set; [name] picks its color). */
    data class Piece(val text: String, val key: String? = null, val name: String = "")

    /** A key word in the step. [term] is null for a bold word that isn't one of the set's key terms. */
    data class Spot(val key: String, val name: String, val term: Term?)

    data class Found(val pieces: List<Piece>, val spots: List<Spot>)

    private class Matcher(val term: Term, val rx: Regex, val len: Int)

    private val cache = HashMap<String, List<Matcher>>()

    private fun matchers(d: Deck): List<Matcher> = synchronized(cache) {
        val key = d.id + ":" + d.terms.size + ":" + d.terms.hashCode()
        cache.getOrPut(key) {
            if (cache.size > 4) cache.clear()
            d.terms.flatMap { t ->
                Trials.names(t).mapNotNull { n -> pattern(n)?.let { Matcher(t, it, n.length) } }
            }.sortedByDescending { it.len }
        }
    }

    /** A name as a whole word, plural or singular. Abbreviations (MHC) match their case exactly. */
    private fun pattern(name: String): Regex? {
        val n = name.trim()
        val abbr = n.length in 2..6 && n.none { it.isLowerCase() } && n.any { it.isLetter() }
        if (!abbr && n.length < 3) return null
        val body = when {
            abbr -> Regex.escape(n) + "s?"
            n.length > 3 && n.endsWith("ies") -> Regex.escape(n.dropLast(3)) + "(?:y|ies)"
            n.length > 3 && n.endsWith("s") && !n.endsWith("ss") -> Regex.escape(n.dropLast(1)) + "(?:s|es)?"
            n.length > 3 && n.endsWith("y") -> Regex.escape(n.dropLast(1)) + "(?:y|ies)"
            else -> Regex.escape(n) + "(?:s|es)?"
        }
        val opts = if (abbr) emptySet() else setOf(RegexOption.IGNORE_CASE)
        return Regex("(?<![\\p{L}\\p{N}])$body(?![\\p{L}\\p{N}])", opts)
    }

    fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun stem(s: String) = norm(s).split(' ').joinToString(" ") { w ->
        when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 3 && w.endsWith("es") && !w.endsWith("ses") -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
    }

    /** [preferred]: the step's own key terms, which win when two terms share a name. */
    fun find(text: String, d: Deck, preferred: List<String> = emptyList()): Found {
        val all = matchers(d)
        val pref = preferred.toSet()
        val ordered = all.filter { it.term.id in pref } + all.filter { it.term.id !in pref }
        val pieces = ArrayList<Piece>()
        val spots = LinkedHashMap<String, Spot>()

        fun plain(s: String) {
            if (s.isEmpty()) return
            // Longest names first, so "helper T cell" wins over "T cell".
            val taken = ArrayList<Pair<IntRange, Term>>()
            for (m in ordered.sortedByDescending { it.len }) {
                for (hit in m.rx.findAll(s)) {
                    if (taken.any { it.first.first <= hit.range.last && hit.range.first <= it.first.last }) continue
                    taken.add(hit.range to m.term)
                }
            }
            var at = 0
            for ((range, t) in taken.sortedBy { it.first.first }) {
                if (range.first > at) pieces.add(Piece(s.substring(at, range.first)))
                pieces.add(Piece(s.substring(range), t.id, t.term))
                spots.getOrPut(t.id) { Spot(t.id, t.term, t) }
                at = range.last + 1
            }
            if (at < s.length) pieces.add(Piece(s.substring(at)))
        }

        var i = 0
        while (i < text.length) {
            val start = text.indexOf("**", i)
            val end = if (start >= 0) text.indexOf("**", start + 2) else -1
            if (start < 0 || end < 0) {
                plain(text.substring(i))
                break
            }
            plain(text.substring(i, start))
            val word = text.substring(start + 2, end)
            if (word.isNotBlank()) {
                val s = stem(word)
                val t = ordered.firstOrNull { m -> Trials.names(m.term).any { stem(it) == s } }?.term
                    // "microbiota" in bold, and the key term is "normal microbiota": the one term it heads.
                    ?: ordered.map { it.term }.distinctBy { it.id }
                        .filter { m -> s.length >= 5 && Trials.names(m).any { stem(it).endsWith(" $s") } }
                        .singleOrNull()
                val key = t?.id ?: ("b:" + s)
                pieces.add(Piece(word, key, t?.term ?: word))
                spots.getOrPut(key) { Spot(key, t?.term ?: word.trim(), t) }
            }
            i = end + 2
        }
        return Found(pieces, spots.values.toList())
    }
}

/**
 * What the book says a word means, for bold words that aren't one of the set's key terms: the sentence in
 * the saved reading that best defines it, or else in the set's own notes (which came from the book).
 */
object BookMeaning {
    data class Meaning(val text: String, val fromReading: Boolean)

    private val readings = object : LinkedHashMap<String, List<String>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 3
    }

    private val SPLIT = Regex("(?<=[.!?])\\s+(?=[A-Z0-9(\"“])")

    private fun sentences(text: String) = text.replace(Regex("\\s+"), " ").split(SPLIT).map { it.trim() }.filter { it.length >= 25 }

    /** The reading's sentences (read from disk once per set). Call off the main thread. */
    fun reading(deckId: String): List<String> = synchronized(readings) {
        readings.getOrPut(deckId) {
            val f = File(Store.dir(deckId), "source.txt")
            if (f.exists()) runCatching { sentences(f.readText()) }.getOrDefault(emptyList()) else emptyList()
        }
    }

    private val DEFINES = Regex("\\b(called|known as|refers? to|defined as|means|termed|is a|is an|are the|is the)\\b", RegexOption.IGNORE_CASE)
    private val VERB_AFTER = Regex("^(\\([^)]*\\)\\s*)?,?\\s*(is|are|was|were|refers?|means)\\b", RegexOption.IGNORE_CASE)

    private fun score(s: String, rx: Regex): Int {
        val m = rx.find(s) ?: return Int.MIN_VALUE
        var sc = 0
        if (VERB_AFTER.containsMatchIn(s.substring(m.range.last + 1).trimStart())) sc += 5
        if (DEFINES.containsMatchIn(s)) sc += 3
        if (m.range.first < 50) sc += 2
        if (s.length in 40..260) sc += 1
        if (s.length > 360) sc -= 3
        return sc
    }

    private fun trim(s: String): String {
        if (s.length <= 320) return s
        val cut = s.take(320)
        return cut.substring(0, cut.lastIndexOf(' ').coerceAtLeast(200)).trimEnd(',', ';', ' ') + "…"
    }

    /** [skip]: the step's own text, which isn't an explanation of itself. */
    fun find(d: Deck, name: String, skip: String = ""): Meaning? {
        val n = name.trim()
        if (n.length < 3) return null
        val rx = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n.removeSuffix("s")) + "(?:s|es)?(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        fun best(list: List<String>): String? =
            list.map { it to score(it, rx) }.filter { it.second > Int.MIN_VALUE }.maxByOrNull { it.second }?.first
        // The book's own glossary entry first.
        val key = TermSpots.norm(n).removeSuffix("s")
        runCatching { SpeedRead.book(d).glossary }.getOrNull()?.entries
            ?.firstOrNull { TermSpots.norm(it.key).removeSuffix("s") == key }
            ?.let { return Meaning(trim(it.value), true) }
        best(reading(d.id))?.let { return Meaning(trim(it), true) }
        val own = TermSpots.norm(skip)
        val notes = buildList {
            d.sections.forEach { s -> add(s.summary); addAll(s.points) }
            d.objectives.forEach { o -> add(o.explain); add(o.answer); o.lesson.forEach { add(it.text) } }
            d.cards.forEach { add(it.back) }
            d.figures.forEach { add(it.explain) }
        }.flatMap { sentences(it.replace("**", "")) }.filter { TermSpots.norm(it) !in own }
        return best(notes)?.let { Meaning(trim(it), false) }
    }
}
