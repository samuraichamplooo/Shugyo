package dev.shugyo.build

import dev.shugyo.data.Store
import dev.shugyo.scan.Basket
import dev.shugyo.scan.BasketItem
import java.io.File

/**
 * The book pages a study set was made from, kept as text next to the set. The deep check reads them to
 * fill gaps and to fact-check everything. Pages can be attached later without rebuilding the set.
 */
object BookText {
    data class Info(val pages: Int, val chars: Int)

    private const val HEADER = "=== Page"

    fun file(deckId: String) = File(Store.dir(deckId), "source.txt")

    fun read(deckId: String): String = try {
        val f = file(deckId)
        if (f.exists()) f.readText().trim() else ""
    } catch (e: Exception) {
        ""
    }

    fun info(deckId: String): Info {
        val text = read(deckId)
        if (text.isEmpty()) return Info(0, 0)
        val pages = blocks(text).count { it.first.startsWith(HEADER) }
        return Info(pages.coerceAtLeast(1), text.length)
    }

    /** Saves [pages] as the set's book text. A page scanned again replaces its earlier copy. */
    @Synchronized
    fun attach(deckId: String, pages: List<BasketItem.Page>): Info {
        val map = LinkedHashMap<String, String>()
        blocks(read(deckId)).forEach { (header, body) -> map[header] = body }
        for (p in pages) {
            val text = Basket.render(p).trim()
            if (text.isEmpty()) continue
            val header = text.lineSequence().first().trim()
            map[header] = text
        }
        file(deckId).writeText(map.values.joinToString("\n\n") { it.trim() } + "\n")
        outline(deckId)
        return info(deckId)
    }

    /** Puts the set's objectives into the book's sections (adding outcomes it lacks). Returns true if it changed. */
    fun outline(deckId: String): Boolean {
        val deck = Store.deck(deckId) ?: return false
        val book = read(deckId)
        if (book.isEmpty()) return false
        val (outlined, notes) = BookOutline.apply(deck, book)
        if (notes.isEmpty()) return false
        Store.save(outlined)
        return true
    }

    /** The text cut into pages: (header line, whole block). Text before the first page header gets "". */
    private fun blocks(text: String): List<Pair<String, String>> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        var header = ""
        val cur = StringBuilder()
        fun flush() {
            if (cur.isNotBlank()) out.add(header to cur.toString())
            cur.setLength(0)
        }
        for (line in text.split('\n')) {
            if (line.trimStart().startsWith(HEADER)) {
                flush()
                header = line.trim()
            }
            cur.append(line).append('\n')
        }
        flush()
        return out
    }
}
