package dev.shugyo.build

import dev.shugyo.ai.Ai
import dev.shugyo.data.Cases
import dev.shugyo.data.Store
import java.io.File

/** Writes a Next-Gen NCLEX case study from a set (or one of its sections) and saves it with the set. */
object CaseMaker {
    /** [section]: one book section to base it on, or "" for the whole set. */
    suspend fun make(deckId: String, section: String): Cases.Case {
        if (!Ai.ready()) throw IllegalStateException("Add an AI key in Settings to make case studies.")
        val d = Store.deck(deckId) ?: throw IllegalStateException("That set is gone.")
        val objs = d.objectives.filter { section.isBlank() || it.section == section }.ifEmpty { d.objectives }
        val ids = objs.map { it.id }.toSet()
        val sb = StringBuilder()
        sb.append("SET: ").append(d.title).append('\n')
        if (section.isNotBlank()) sb.append("SECTION: ").append(section).append('\n')
        sb.append("\nLEARNING OBJECTIVES AND LESSONS:\n")
        for (o in objs) {
            sb.append("- ").append(o.text).append('\n')
            o.answer.takeIf { it.isNotBlank() }?.let { sb.append("  Answer: ").append(it.take(600)).append('\n') }
            o.lesson.forEach { b -> sb.append("  • ").append(b.title).append(": ").append(b.text.replace("**", "").take(400)).append('\n') }
            if (sb.length > 18_000) break
        }
        val drugs = d.drugs.filter { section.isBlank() || it.objective in ids || it.objective.isBlank() }
        if (drugs.isNotEmpty()) {
            sb.append("\nDRUG CARDS:\n")
            drugs.take(25).forEach { dr -> sb.append("- ").append(dr.name).append(": ").append(dr.fields().joinToString("; ") { "${it.first.drop(2).trim()}: ${it.second}" }.take(500)).append('\n') }
        }
        val conds = d.conditions.filter { section.isBlank() || it.objective in ids || it.objective.isBlank() }
        if (conds.isNotEmpty()) {
            sb.append("\nCONDITION CARDS:\n")
            conds.take(15).forEach { c -> sb.append("- ").append(c.name).append(": ").append(c.fields().joinToString("; ") { "${it.first.drop(2).trim()}: ${it.second}" }.take(600)).append('\n') }
        }
        val terms = d.terms.filter { section.isBlank() || it.objective in ids }.take(60)
        if (terms.isNotEmpty()) {
            sb.append("\nKEY TERMS:\n")
            terms.forEach { sb.append("- ").append(it.term).append(": ").append(it.definition.take(160)).append('\n') }
        }
        val src = File(Store.dir(deckId), "source.txt")
        if (src.exists()) {
            val passages = runCatching { Passages(src.readText(), d).forObjectives(objs.map { it.id }, 10_000, 14_000) }.getOrDefault("")
            if (passages.isNotBlank()) sb.append("\nBOOK PASSAGES:\n").append(passages).append('\n')
        }
        sb.append("\nNow write the case study JSON.")
        var last: Exception? = null
        repeat(2) {
            try {
                val raw = Ai.ask(Prompts.ngnCase(), sb.toString(), maxTokens = 7000, json = true)
                val o = JsonFix.parse(raw) ?: throw IllegalStateException("The case couldn't be read.")
                val c = Cases.parse(o, "case" + System.currentTimeMillis().toString(36), section)
                    ?: throw IllegalStateException("The case came out incomplete.")
                Cases.add(deckId, c)
                return c
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw IllegalStateException(last?.message ?: "Couldn't make a case study right now. Try again.")
    }
}
