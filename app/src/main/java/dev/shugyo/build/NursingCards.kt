package dev.shugyo.build

import android.util.Log
import dev.shugyo.ai.Ai
import dev.shugyo.data.Condition
import dev.shugyo.data.Deck
import dev.shugyo.data.Drug
import dev.shugyo.data.Store
import dev.shugyo.data.objects
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Drug cards and condition (disease) cards for nursing chapters, pulled from the set's saved reading a part
 * at a time and merged by name. Runs at the end of a build when the reading looks like pharmacology or
 * med-surg, and on demand for sets built earlier.
 */
object NursingCards {
    private const val TAG = "NursingCards"
    private const val CHUNK = 22_000

    private val DRUGGY = Regex("\\b(drug|medication|dose|dosage|adverse effect|side effect|contraindicat|mg|nursing implications?|pharmacolog|antagonist|agonist|inhibitor|blocker|therapeutic)\\w*", RegexOption.IGNORE_CASE)
    private val DISEASY = Regex("\\b(disease|disorder|syndrome|signs and symptoms|clinical manifestations|patho\\w*|diagnos\\w*|nursing (care|management|interventions)|complications?|risk factors?)\\b", RegexOption.IGNORE_CASE)

    /** Whether a reading looks like it teaches drugs or diseases (so cards are worth asking for). */
    fun worth(text: String): Boolean {
        if (text.length < 2000) return false
        val per10k = 10_000.0 / text.length
        return DRUGGY.findAll(text).count() * per10k >= 6 || DISEASY.findAll(text).count() * per10k >= 5
    }

    fun hasReading(deckId: String) = File(Store.dir(deckId), "source.txt").let { it.exists() && it.length() > 500 }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Fields of two versions of the same card: keep the fuller one of each. */
    private fun pick(a: String, b: String) = if (b.length > a.length) b else a

    /** Makes (or tops up) the set's drug and condition cards. Returns how many there are now. */
    suspend fun make(deckId: String, onUpdate: (String) -> Unit = {}): Pair<Int, Int> {
        if (!Ai.ready()) throw IllegalStateException("Add an AI key in Settings first.")
        val src = File(Store.dir(deckId), "source.txt")
        if (!src.exists()) throw IllegalStateException("This set has no saved reading. Rebuild it from its pages to get drug and disease cards.")
        val text = src.readText()
        val d0 = Store.deck(deckId) ?: return 0 to 0
        val objectives = d0.objectives.joinToString("\n") { "${it.id}: ${it.text}" }
        val chunks = chunks(text)
        val drugs = LinkedHashMap<String, Drug>()
        val conds = LinkedHashMap<String, Condition>()
        d0.drugs.forEach { drugs[norm(it.name)] = it }
        d0.conditions.forEach { conds[norm(it.name)] = it }
        val tag = System.currentTimeMillis().toString(36).takeLast(4)
        var n = 0
        for ((i, chunk) in chunks.withIndex()) {
            onUpdate("Reading part ${i + 1} of ${chunks.size} for drugs and diseases…")
            try {
                val raw = Ai.ask(
                    Prompts.nursingCards(),
                    "OBJECTIVES:\n$objectives\n\nREADING (part ${i + 1} of ${chunks.size}):\n$chunk\n\nNow the JSON.",
                    maxTokens = 8000, json = true,
                )
                val o = JsonFix.parse(raw) ?: continue
                for (j in objects(o.optJSONArray("drugs"))) {
                    val dr = Deck.drugFromJson(j, "dr${tag}_${n++}")
                    if (dr.name.isBlank()) continue
                    val k = norm(dr.name)
                    val old = drugs[k]
                    drugs[k] = if (old == null) dr else old.copy(
                        brand = pick(old.brand, dr.brand), drugClass = pick(old.drugClass, dr.drugClass), action = pick(old.action, dr.action),
                        uses = pick(old.uses, dr.uses), adverse = pick(old.adverse, dr.adverse), serious = pick(old.serious, dr.serious),
                        contraindications = pick(old.contraindications, dr.contraindications), nursing = pick(old.nursing, dr.nursing),
                        teaching = pick(old.teaching, dr.teaching), labs = pick(old.labs, dr.labs), interactions = pick(old.interactions, dr.interactions),
                        antidote = pick(old.antidote, dr.antidote), objective = old.objective.ifBlank { dr.objective },
                    )
                }
                for (j in objects(o.optJSONArray("conditions"))) {
                    val c = Deck.conditionFromJson(j, "cd${tag}_${n++}")
                    if (c.name.isBlank()) continue
                    val k = norm(c.name)
                    val old = conds[k]
                    conds[k] = if (old == null) c else old.copy(
                        patho = pick(old.patho, c.patho), risk = pick(old.risk, c.risk), signs = pick(old.signs, c.signs),
                        diagnostics = pick(old.diagnostics, c.diagnostics), treatment = pick(old.treatment, c.treatment),
                        nursing = pick(old.nursing, c.nursing), complications = pick(old.complications, c.complications),
                        teaching = pick(old.teaching, c.teaching), objective = old.objective.ifBlank { c.objective },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "part ${i + 1} failed", e)
            }
            // Save as it goes, so a stop part-way keeps what's done.
            val now = Store.deck(deckId) ?: return 0 to 0
            val ids = now.objectives.map { it.id }.toSet()
            Store.save(now.copy(
                drugs = drugs.values.map { if (it.objective in ids) it else it.copy(objective = "") },
                conditions = conds.values.map { if (it.objective in ids) it else it.copy(objective = "") },
            ))
        }
        return drugs.size to conds.size
    }

    /** The reading in parts of about [CHUNK] characters, cut between paragraphs. */
    private fun chunks(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (para in text.split(Regex("\n\\s*\n"))) {
            if (sb.length + para.length > CHUNK && sb.isNotEmpty()) {
                out.add(sb.toString())
                sb.setLength(0)
            }
            sb.append(para).append("\n\n")
        }
        if (sb.isNotBlank()) out.add(sb.toString())
        return out
    }
}
