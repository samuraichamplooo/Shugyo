package dev.shugyo.build

import dev.shugyo.App
import dev.shugyo.ai.Ai
import dev.shugyo.ai.AudioTags
import dev.shugyo.data.Deck
import dev.shugyo.data.Prefs
import dev.shugyo.data.Store
import dev.shugyo.game.Creatures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One line of a podcast: who says it (0 Sensei, 1 your partner) and what they say. [text] may hold
 * voice directions like [laughs] for the studio voices; [plain] is the line without them.
 */
data class PodLine(val who: Int, val text: String) {
    val plain: String by lazy { AudioTags.strip(text) }
}

data class PodSegment(val title: String, val lines: List<PodLine>)

/** An episode: a friendly two-host talk through one book section (or the whole chapter). */
data class Episode(
    val id: String,
    val section: String,
    val title: String,
    val segments: List<PodSegment>,
    val made: Long,
    val listened: Boolean = false,
) {
    val lines: List<PodLine> by lazy { segments.flatMap { it.lines } }

    /** Where each segment starts in [lines]. */
    val starts: List<Int> by lazy { segments.runningFold(0) { at, s -> at + s.lines.size }.dropLast(1) }

    val words get() = lines.sumOf { l -> l.plain.count { it == ' ' } + 1 }

    /** About how long it runs at normal speed. */
    val minutes get() = (words / 150f).let { if (it < 1f) 1 else Math.round(it) }

    fun segmentAt(line: Int) = starts.indexOfLast { it <= line }.coerceAtLeast(0)
}

/**
 * The podcast: for each book section of a set, an episode where Sensei explains and your partner asks
 * what a student would ask, following the section's learning outcomes, written for the ear. Made from
 * the set's own lessons, outcome answers and key terms (already checked), plus the book if attached.
 */
object Podcasts {
    const val WHOLE = "*"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One episode is written at a time (the AI has per-minute limits). */
    private val one = Mutex()
    private val _making = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Episodes being written: "deckId|section" → a progress line. */
    val making: StateFlow<Map<String, String>> = _making

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun dir() = File(App.instance.filesDir, "podcasts").apply { mkdirs() }
    private fun file(deckId: String) = File(dir(), "$deckId.json")

    fun episodes(deckId: String): List<Episode> = try {
        val f = file(deckId)
        if (!f.exists()) emptyList() else {
            val a = JSONObject(f.readText()).optJSONArray("episodes") ?: JSONArray()
            (0 until a.length()).map { i ->
                val e = a.getJSONObject(i)
                val segs = e.optJSONArray("segments") ?: JSONArray()
                Episode(
                    e.optString("id"), e.optString("section"), e.optString("title"),
                    (0 until segs.length()).map { k ->
                        val s = segs.getJSONObject(k)
                        val ls = s.optJSONArray("lines") ?: JSONArray()
                        PodSegment(s.optString("title"), (0 until ls.length()).map { n -> ls.getJSONObject(n).let { PodLine(it.optInt("w"), it.optString("t")) } })
                    },
                    e.optLong("made"), e.optBoolean("listened"),
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun episode(deckId: String, id: String) = episodes(deckId).firstOrNull { it.id == id }

    @Synchronized
    private fun save(deckId: String, list: List<Episode>) {
        val a = JSONArray()
        for (e in list) {
            a.put(
                JSONObject().put("id", e.id).put("section", e.section).put("title", e.title).put("made", e.made).put("listened", e.listened)
                    .put("segments", JSONArray().apply {
                        e.segments.forEach { s ->
                            put(JSONObject().put("title", s.title).put("lines", JSONArray().apply { s.lines.forEach { put(JSONObject().put("w", it.who).put("t", it.text)) } }))
                        }
                    }),
            )
        }
        file(deckId).writeText(JSONObject().put("episodes", a).toString())
        _version.value++
    }

    fun markListened(deckId: String, id: String) {
        val list = episodes(deckId)
        if (list.any { it.id == id && !it.listened }) save(deckId, list.map { if (it.id == id) it.copy(listened = true) else it })
    }

    fun delete(deckId: String, id: String) {
        StudioAudio.delete(deckId, id)
        save(deckId, episodes(deckId).filter { it.id != id })
    }

    /** Writes (or rewrites) the episode for [section] in the background. */
    fun make(deckId: String, section: String) {
        val key = "$deckId|$section"
        if (key in _making.value) return
        _making.value = _making.value + (key to "Writing the script…")
        scope.launch {
            try {
                _making.value = _making.value + (key to "Waiting its turn…")
                val ep = one.withLock {
                    _making.value = _making.value + (key to "Writing the script…")
                    val deck = Store.deck(deckId) ?: throw IllegalStateException("The set is gone.")
                    write(deck, section) { chars -> _making.value = _making.value + (key to "Writing the script… ${chars / 1000}k characters") }
                }
                save(deckId, episodes(deckId).filter { it.id != ep.id } + ep)
                _making.value = _making.value - key
                // Record it with the studio voices right away (the old recording no longer matches).
                if (StudioAudio.available()) {
                    StudioAudio.clearError(deckId, ep.id)
                    StudioAudio.record(deckId, ep.id)
                }
            } catch (e: Exception) {
                _making.value = _making.value + (key to "⚠ ${e.message ?: "Couldn't write it"}. Tap to try again.")
                kotlinx.coroutines.delay(100)
            }
        }
    }

    fun clearError(deckId: String, section: String) {
        _making.value = _making.value - "$deckId|$section"
    }

    private suspend fun write(deck: Deck, section: String, onChars: (Int) -> Unit): Episode {
        val whole = section == WHOLE
        val objs = if (whole) deck.objectives else deck.objectives.filter { it.section == section }
        if (objs.isEmpty()) throw IllegalStateException("No learning outcomes here yet.")
        val partner = if (Creatures.hasPartner()) Creatures.partner().first.name else "Hinoko"
        val sensei = Creatures.sensei(deck, objs.first()).name
        val sb = StringBuilder()
        sb.append(if (whole) "WHOLE CHAPTER RECAP: ${deck.title}\n" else "SECTION: $section (from ${deck.title})\n")
        sb.append("HOSTS: S = $sensei, P = $partner\n\nLEARNING OUTCOMES, IN ORDER:\n")
        for (o in objs) {
            sb.append("\n=== ").append(deck.outcomeLabel(o).ifEmpty { o.id }).append(": ").append(o.text).append('\n')
            if (o.answer.isNotBlank()) sb.append("What the book wants you to be able to say: ").append(o.answer).append('\n')
            if (!whole) {
                o.lesson.forEach { b -> sb.append("- ").append(b.title).append(": ").append(b.text).append('\n') }
            } else if (o.recap.isNotBlank()) {
                sb.append("Recap: ").append(o.recap).append('\n')
            }
            val terms = deck.termsFor(o)
            if (terms.isNotEmpty()) sb.append("Key terms: ").append(terms.joinToString("; ") { "${it.term}: ${it.definition}" }).append('\n')
        }
        if (!whole) {
            val book = try {
                Passages(BookText.read(deck.id), deck).forObjectives(objs.map { it.id }, budget = 10_000, cap = 14_000)
            } catch (e: Exception) {
                ""
            }
            if (book.isNotBlank()) sb.append("\nBOOK PASSAGES (for accuracy and extra detail):\n").append(book).append('\n')
        }
        val minutes = if (whole) 9 else (4 + objs.size * 2).coerceIn(6, 14)
        sb.append("\nWrite the episode as JSON, about $minutes minutes spoken.")
        val raw = Ai.ask(Prompts.podcast(partner, sensei, minutes, whole), sb.toString(), maxTokens = 9000, json = true, quick = false, onProgress = onChars)
        val j = JsonFix.parse(raw) ?: throw IllegalStateException("The script came back garbled")
        val segs = j.optJSONArray("segments") ?: JSONArray()
        val segments = (0 until segs.length()).mapNotNull { k ->
            val s = segs.optJSONObject(k) ?: return@mapNotNull null
            val ls = s.optJSONArray("lines") ?: return@mapNotNull null
            val lines = (0 until ls.length()).mapNotNull { n ->
                val l = ls.optJSONObject(n) ?: return@mapNotNull null
                val t = speakable(l.optString("text"))
                if (AudioTags.strip(t).isBlank()) null else PodLine(if (l.optString("who").uppercase().startsWith("P")) 1 else 0, t)
            }
            if (lines.isEmpty()) null else PodSegment(s.optString("title").ifBlank { "Part ${k + 1}" }, lines)
        }
        if (segments.isEmpty()) throw IllegalStateException("The script came back empty")
        val title = j.optString("title").ifBlank { if (whole) "Chapter recap" else section }
        return Episode(if (whole) WHOLE else "s:$section", section, title, segments, System.currentTimeMillis())
    }

    /** Clean a line for the voice: no markdown or symbols the speech engine would read out (voice tags stay). */
    private fun speakable(s: String) = AudioTags.clean(
        s.replace(Regex("[*_#`>|]"), "")
            .replace("&", " and ")
            .replace(Regex("\\s+"), " ")
    )
}
