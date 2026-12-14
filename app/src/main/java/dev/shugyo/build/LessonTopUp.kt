package dev.shugyo.build

import android.util.Log
import dev.shugyo.ai.Ai
import dev.shugyo.data.Deck
import dev.shugyo.data.LessonQs
import dev.shugyo.data.Objective
import dev.shugyo.data.Store
import dev.shugyo.data.objects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/**
 * Writes more practice questions for a lesson whose objective has too few for a full spar (7–10), aimed at
 * the key terms and steps no question tests yet. Runs in the background while the lesson is read, and keeps
 * going if the lesson is left.
 */
object LessonTopUp {
    private const val TAG = "LessonTopUp"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    /** Objectives tried this session (so a failure or an AI that writes nothing isn't asked again and again). */
    private val tried = HashSet<String>()

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    /** Objective ids being written for right now. */
    val busy: StateFlow<Set<String>> = _busy

    /** Whether this objective's lesson would get more questions from a top-up. */
    fun short(d: Deck, o: Objective): Boolean =
        d.questionsFor(o).size < LessonQs.target(d, o, steps(o))

    private fun steps(o: Objective) = o.lesson.size.coerceAtLeast(1)

    /** Tops up these objectives, one after another, if the AI is set up and they're short. */
    fun ensure(deckId: String, objectiveIds: List<String>) {
        if (!Ai.ready()) return
        val todo = synchronized(tried) {
            objectiveIds.filter { "$deckId:$it" !in tried }.also { ids -> ids.forEach { tried.add("$deckId:$it") } }
        }
        if (todo.isEmpty()) return
        scope.launch {
            lock.withLock {
                for (oid in todo) {
                    val d = Store.deck(deckId) ?: return@withLock
                    val o = d.objective(oid) ?: continue
                    if (!short(d, o)) continue
                    _busy.value = _busy.value + oid
                    try {
                        write(deckId, oid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "couldn't top up $oid", e)
                    } finally {
                        _busy.value = _busy.value - oid
                    }
                }
            }
        }
    }

    private suspend fun write(deckId: String, oid: String) {
        val d = Store.deck(deckId) ?: return
        val o = d.objective(oid) ?: return
        val have = d.questionsFor(o)
        val need = (LessonQs.target(d, o, steps(o)) - have.size).coerceIn(1, 8)
        val terms = d.termsFor(o)
        val untested = terms.filter { t -> have.none { it.term == t.id } }
        val sb = StringBuilder()
        sb.append("OUTCOME: ").append(o.text).append('\n')
        sb.append("LESSON STEPS:\n")
        if (o.lesson.isEmpty()) sb.append("1. ").append(o.explain).append('\n')
        o.lesson.forEachIndexed { i, b -> sb.append(i + 1).append(". ").append(b.title).append(": ").append(b.text).append('\n') }
        if (o.answer.isNotBlank()) sb.append("ANSWER TO THE OUTCOME: ").append(o.answer).append('\n')
        sb.append("KEY TERMS:\n")
        terms.forEach { sb.append("- ").append(it.id).append(": ").append(it.term).append(" — ").append(it.definition).append('\n') }
        sb.append("UNTESTED TERMS: ").append(untested.joinToString(", ") { it.id }.ifBlank { "none" }).append('\n')
        // A step counts as tested when a question shares several of its words.
        val asked = have.joinToString(" ") { it.prompt + " " + it.choices.joinToString(" ") }.lowercase()
        val loose = o.lesson.withIndex().filter { (_, b) ->
            val w = Regex("[a-z]{5,}").findAll((b.title + " " + b.text).lowercase()).map { it.value }.toSet()
            w.count { it in asked } < 3
        }.map { it.index + 1 }
        sb.append("UNTESTED STEPS: ").append(loose.joinToString(", ").ifBlank { "none" }).append('\n')
        if (have.isNotEmpty()) {
            sb.append("ALREADY HAVE:\n")
            have.forEach { sb.append("- ").append(it.prompt.take(160)).append('\n') }
        }
        val src = File(Store.dir(deckId), "source.txt")
        val passages = if (src.exists()) runCatching { Passages(src.readText(), d).forObjectives(listOf(oid), 9_000, 14_000) }.getOrDefault("") else ""
        if (passages.isNotBlank()) sb.append("\nBOOK PASSAGES:\n").append(passages).append('\n')
        sb.append("\nNow write the questions JSON.")

        val raw = Ai.ask(Prompts.lessonQuestionsSystem(need), sb.toString(), maxTokens = 6000, json = true)
        val obj = JsonFix.parse(raw) ?: return
        val termIds = terms.map { it.id }.toSet()
        val tag = "l" + System.currentTimeMillis().toString(36).takeLast(5) + "_"
        val fresh = objects(obj.optJSONArray("questions")).take(need + 2).mapIndexedNotNull { i, q: JSONObject ->
            q.put("objective", oid)
            if (q.optString("term") !in termIds) q.put("term", "")
            Builder.clean(q, "$tag${oid}_${i + 1}", { it })
        }
        if (fresh.isEmpty()) return
        // Save onto the newest copy of the set (it may have changed while the AI wrote).
        val now = Store.deck(deckId) ?: return
        val seen = now.questions.map { it.prompt.trim().lowercase() }.toSet()
        val add = fresh.filter { it.prompt.trim().lowercase() !in seen }
        if (add.isNotEmpty()) Store.save(now.copy(questions = now.questions + add))
    }
}
