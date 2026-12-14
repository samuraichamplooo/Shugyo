package dev.shugyo.build

import dev.shugyo.ai.Ai
import dev.shugyo.data.SpeedRead
import dev.shugyo.data.Store
import org.json.JSONObject
import java.io.File

/**
 * "In short" lines for Speed Read: each longer paragraph of a book section said in one plain sentence, only
 * from that paragraph. Kept next to the set, so each section is asked for once.
 */
object Gists {
    private fun file(deckId: String) = File(Store.dir(deckId), "gists.json")

    fun key(p: SpeedRead.Para) = p.text.hashCode().toString(36)

    /** Paragraphs worth a gist: a few sentences or more. */
    fun wants(p: SpeedRead.Para) = p.sentences.size >= 2 && p.text.split(' ').size >= 28

    @Synchronized
    fun saved(deckId: String): Map<String, String> = try {
        val f = file(deckId)
        if (!f.exists()) emptyMap() else JSONObject(f.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
    } catch (e: Exception) {
        emptyMap()
    }

    @Synchronized
    private fun save(deckId: String, add: Map<String, String>) {
        val o = try {
            file(deckId).takeIf { it.exists() }?.readText()?.let { JSONObject(it) } ?: JSONObject()
        } catch (e: Exception) {
            JSONObject()
        }
        add.forEach { (k, v) -> o.put(k, v) }
        file(deckId).writeText(o.toString())
    }

    /** Writes the gists a section is missing (nothing if the AI isn't set up). */
    suspend fun make(deckId: String, part: SpeedRead.Part) {
        if (!Ai.ready()) return
        val have = saved(deckId)
        val todo = part.blocks.filterIsInstance<SpeedRead.Para>().filter { wants(it) && key(it) !in have }
        for (chunk in todo.chunked(14)) {
            val user = buildString {
                append("SECTION: ").append(part.number).append(' ').append(part.title).append("\n\n")
                chunk.forEachIndexed { i, p -> append(i + 1).append(". ").append(p.text).append("\n\n") }
                append("Now the JSON, with exactly ").append(chunk.size).append(" gists.")
            }
            val raw = Ai.ask(SYSTEM, user, maxTokens = 3000, json = true)
            val arr = JsonFix.parse(raw)?.optJSONArray("gists") ?: continue
            val got = HashMap<String, String>()
            for (i in chunk.indices) {
                val g = arr.optString(i).trim()
                if (g.isNotEmpty()) got[key(chunk[i])] = g
            }
            if (got.isNotEmpty()) save(deckId, got)
        }
    }

    private val SYSTEM = """
You help a nursing student review a textbook section fast, without losing anything the exam could ask.
You get the section's paragraphs, numbered. For EACH paragraph write ONE plain sentence (at most 20 words) that says what that paragraph says: its main fact or point, in simple words.
Rules: only what that paragraph says, no new facts, no opinions, no filler ("This paragraph explains…"). Keep the book's key terms and put them in **bold**. Keep numbers and names of microbes exact.
Reply with ONE JSON object only, no markdown: {"gists": ["", ""]} with exactly one gist per paragraph, in order.
""".trim()
}
