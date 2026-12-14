package dev.shugyo.data

import java.io.File

/**
 * The book itself, the way it was scanned, made fast to read: cut into its sections, each paragraph split
 * into sentences, and the sentences that carry the facts (definitions, key terms, causes, numbers) marked so
 * they can show bright while the rest dims. Nothing is left out; the book's own glossary is kept too.
 */
object SpeedRead {
    class Sentence(val text: String, val key: Boolean)

    sealed interface Block { val id: String }
    class Heading(override val id: String, val text: String) : Block
    class Para(override val id: String, val sentences: List<Sentence>) : Block {
        val text get() = sentences.joinToString(" ") { it.text }
    }
    class Bullets(override val id: String, val items: List<String>) : Block
    class Fig(override val id: String, val caption: String) : Block
    class Table(override val id: String, val title: String, val rows: List<List<String>>) : Block

    /** One section of the book ("11.2", its title, what's in it). */
    class Part(val number: String, val title: String, val blocks: List<Block>) {
        /** Minutes to read just the bright lines, at an easy pace. */
        val minutes: Int
            get() {
                val words = blocks.sumOf { b ->
                    when (b) {
                        is Para -> b.sentences.filter { it.key }.sumOf { it.text.split(' ').size }
                        is Bullets -> b.items.sumOf { it.split(' ').size }
                        else -> 0
                    }
                }
                return (words / 180).coerceAtLeast(1)
            }
    }

    class Book(val parts: List<Part>, val glossary: Map<String, String>)

    private val cache = HashMap<String, Pair<Long, Book>>()

    fun has(deckId: String) = File(Store.dir(deckId), "source.txt").let { it.exists() && it.length() > 200 }

    /** The set's book, read and cut up once (call off the main thread). */
    fun book(d: Deck): Book {
        val f = File(Store.dir(d.id), "source.txt")
        if (!f.exists()) return Book(emptyList(), emptyMap())
        val stamp = f.lastModified() + f.length() + d.terms.size
        synchronized(cache) { cache[d.id]?.let { if (it.first == stamp) return it.second } }
        val book = parse(f.readText(), d)
        synchronized(cache) { cache[d.id] = stamp to book }
        return book
    }

    private val HEAD = Regex("^(#{1,6})\\s*(.+)$")
    private val NUMBERED = Regex("^(\\d+\\.\\d+)\\s+(.+)$")
    private val PAGE = Regex("^=== Page:?\\s*(.*?)\\s*(\\(.*\\))?\\s*===\\s*$")
    private val SPLIT = Regex("(?<=[.!?])\\s+(?=[A-Z0-9(\"“])")
    private val DEFINES = Regex("\\b(is|are) (a|an|the|called|known|defined)\\b|\\brefers? to\\b|\\bcalled\\b|\\bknown as\\b|\\bdefined as\\b|\\bmeans\\b|\\bterm\\b", RegexOption.IGNORE_CASE)
    private val CAUSE = Regex("\\b(because|causes?|caused by|results? in|leads? to|due to|therefore|so that|responsible for|required|essential|most|primary|main|major|unlike|whereas|in contrast|both|help|protect|produc\\w*|prevent|compet\\w*|form|contain|consist|include|involv\\w*|kill|destroy|block|bind|enter|spread|transmit\\w*|infect\\w*|only|always|never|all|first|example)\\b", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("\\d")

    fun parse(text: String, d: Deck): Book {
        val glossary = LinkedHashMap<String, String>()
        // First pass: the book's own glossary, so its terms count as key words too.
        var inGloss = false
        for (raw in text.split('\n')) {
            val t = raw.trim()
            if (t.startsWith("=== Page")) inGloss = false
            else if (t.startsWith("GLOSSARY")) inGloss = true
            else if (inGloss && t.startsWith("- ")) {
                val body = t.removePrefix("- ")
                val at = body.indexOf(": ")
                if (at in 1..60) glossary.putIfAbsent(body.substring(0, at).trim(), body.substring(at + 2).trim())
            }
        }
        val known = d.copy(terms = d.terms + glossary.keys.mapIndexed { i, k -> Term("g$i", k, glossary.getValue(k), "", "", "", "") })

        val parts = ArrayList<Part>()
        var number = ""
        var title = ""
        var blocks = ArrayList<Block>()
        val seen = HashSet<String>()
        var ids = 0
        var bullets = ArrayList<String>()
        var tableTitle: String? = null
        var rows = ArrayList<List<String>>()
        var mode = 0 // 0 reading, 1 glossary, 2 table

        fun flushBullets() {
            if (bullets.isNotEmpty()) blocks.add(Bullets("b${ids++}", bullets))
            bullets = ArrayList()
        }
        fun flushTable() {
            if (tableTitle != null && rows.isNotEmpty()) blocks.add(Table("t${ids++}", tableTitle.orEmpty(), rows))
            tableTitle = null
            rows = ArrayList()
        }
        fun startPart(n: String, ttl: String) {
            flushBullets(); flushTable()
            if (blocks.any { it !is Heading }) parts.add(Part(number, title, blocks))
            number = n
            title = ttl
            blocks = ArrayList()
        }

        for (raw in text.split('\n')) {
            val t = raw.trim()
            if (t.startsWith("=== Page")) {
                flushBullets(); flushTable()
                mode = 0
                val pt = PAGE.find(t)?.groupValues?.get(1)?.trim().orEmpty()
                val m = NUMBERED.find(pt)
                if (m != null && m.groupValues[1] != number) startPart(m.groupValues[1], m.groupValues[2])
                else if (number.isEmpty() && pt.isNotEmpty() && pt != title && parts.isEmpty() && blocks.isEmpty()) title = pt
                continue
            }
            if (t.startsWith("GLOSSARY")) { flushBullets(); flushTable(); mode = 1; continue }
            if (mode == 1) continue
            if (t.startsWith("TABLE")) {
                flushBullets(); flushTable()
                mode = 2
                tableTitle = t.removePrefix("TABLE").removePrefix(":").trim()
                continue
            }
            if (mode == 2) {
                if (t.startsWith("|")) {
                    rows.add(t.trim('|').split('|').map { it.trim() })
                    continue
                }
                flushTable()
                mode = 0
            }
            if (t.isEmpty()) { flushBullets(); continue }
            if (t.startsWith("[FIGURE")) {
                flushBullets()
                val cap = t.substringAfter(": ", "").removeSuffix("]").trim()
                if (cap.isNotBlank() && cap != "no caption") blocks.add(Fig("f${ids++}", cap))
                continue
            }
            val h = HEAD.find(t)
            if (h != null) {
                flushBullets()
                val ht = h.groupValues[2].trim()
                val m = NUMBERED.find(ht)
                if (m != null && !ht.contains("LEARNING OUTCOMES", true) && m.groupValues[1] != number) startPart(m.groupValues[1], m.groupValues[2])
                else if (ht != title) blocks.add(Heading("h${ids++}", ht))
                continue
            }
            if (t.startsWith("- ") || t.startsWith("• ")) {
                bullets.add(t.drop(2).trim())
                continue
            }
            flushBullets()
            // Page furniture repeats from page to page; the book's sentences don't.
            val key = t.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
            if (key.split(' ').size < 4 || !seen.add(key)) continue
            blocks.add(Para("p${ids++}", sentences(t, known)))
        }
        startPart("", "")
        return Book(parts, glossary)
    }

    /** The sentences of a paragraph, the ones that carry its facts marked (at least one per paragraph). */
    fun sentences(p: String, known: Deck): List<Sentence> {
        val list = p.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (list.size <= 1) return list.map { Sentence(it, true) }
        val scores = list.mapIndexed { i, s ->
            var sc = 0
            if (TermSpots.find(s, known).spots.isNotEmpty()) sc += 2
            if (DEFINES.containsMatchIn(s)) sc += 2
            sc += CAUSE.findAll(s).count().coerceAtMost(2)
            if (NUMBER.containsMatchIn(s)) sc += 1
            if (s.contains(':') || s.contains(';')) sc += 1
            if (i == 0) sc += 1
            if (s.split(' ').size < 6) sc -= 1
            sc
        }
        val best = scores.indices.maxByOrNull { scores[it] } ?: 0
        return list.mapIndexed { i, s -> Sentence(s, scores[i] >= 2 || i == best) }
    }
}
