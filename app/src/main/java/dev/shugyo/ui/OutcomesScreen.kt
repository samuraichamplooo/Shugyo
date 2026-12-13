package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.ai.Ai
import dev.shugyo.build.Prompts
import dev.shugyo.data.Deck
import dev.shugyo.data.Objective
import dev.shugyo.data.Store
import org.json.JSONObject

// ================================================================ outcome cards: rapid review

/** Makes each outcome's step-by-step answer with the AI (once per set; saved with the set). */
object OutcomeSteps {
    /** The outcomes of [deckId] that don't have steps yet get them. Returns how many were made. */
    suspend fun make(deckId: String): Int {
        val deck = Store.deck(deckId) ?: return 0
        val todo = deck.objectives.filter { it.steps.isEmpty() }
        var made = 0
        for (chunk in todo.chunked(12)) {
            val items = chunk.map { o ->
                buildString {
                    append("id: ").append(o.id).append('\n')
                    append("Outcome: ").append(o.text).append('\n')
                    when {
                        o.answer.isNotBlank() -> append("Its answer: ").append(o.answer).append('\n')
                        o.explain.isNotBlank() -> append("Notes: ").append(o.explain).append('\n')
                    }
                    if (o.recap.isNotBlank()) append("Remember: ").append(o.recap).append('\n')
                    val terms = deck.termsFor(o).take(8)
                    if (terms.isNotEmpty()) append("Key terms: ").append(terms.joinToString("; ") { "${it.term}: ${it.simple.ifBlank { it.definition }}" })
                }
            }
            val text = Ai.ask(Prompts.outcomeStepsSystem(), Prompts.outcomeStepsUser(items), maxTokens = 4096, json = true)
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) continue
            val cards = JSONObject(text.substring(start, end + 1)).optJSONArray("cards") ?: continue
            val got = HashMap<String, List<String>>()
            for (i in 0 until cards.length()) {
                val c = cards.optJSONObject(i) ?: continue
                val steps = c.optJSONArray("steps") ?: continue
                val list = (0 until steps.length()).map { steps.optString(it).trim() }.filter { it.isNotEmpty() }.take(8)
                if (list.isNotEmpty()) got[c.optString("objective")] = list
            }
            if (got.isEmpty()) continue
            // Save into the freshest copy of the set.
            val fresh = Store.deck(deckId) ?: return made
            Store.save(fresh.copy(objectives = fresh.objectives.map { o -> got[o.id]?.let { o.copy(steps = it) } ?: o }))
            made += got.size
        }
        return made
    }
}

/** Until the simple steps are made: the outcome's answer (or notes) broken into its lines or sentences. */
private fun fallbackSteps(o: Objective): List<String> {
    val src = o.answer.ifBlank { o.explain }
    if (src.isBlank()) return emptyList()
    val lines = src.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotEmpty() }
        .map { it.replace(Regex("^\\d+[.)]\\s*"), "") }
    if (lines.size >= 2) return lines.take(8)
    return src.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length > 2 }.take(7)
}

/**
 * Rapid review: every learning outcome of the chosen sets (across chapters), each answered in a few very
 * simple steps, grouped by section. "Quiz me" hides the steps until you tap, to test yourself.
 */
@Composable
fun OutcomesScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    var chosen by remember { mutableStateOf(if (deckId.isNotEmpty()) setOf(deckId) else decks.map { it.id }.toSet()) }
    var hide by remember { mutableStateOf(false) }
    val revealed = remember { mutableStateMapOf<String, Boolean>() }
    val making = remember { mutableStateMapOf<String, Boolean>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var retry by remember { mutableStateOf(0) }
    val sets = decks.filter { it.id in chosen }

    // The simple steps are made once per set, as soon as you open it here.
    LaunchedEffect(chosen, retry) {
        if (!Ai.ready()) return@LaunchedEffect
        for (id in chosen) {
            val d = Store.deck(id) ?: continue
            if (d.objectives.none { it.steps.isEmpty() } || making[id] == true || errors.containsKey(id)) continue
            making[id] = true
            errors.remove(id)
            try {
                OutcomeSteps.make(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                making.remove(id)
                throw e
            } catch (e: Exception) {
                errors[id] = e.message ?: "Couldn't make the steps right now."
            }
            making.remove(id)
        }
    }

    Screen("Outcome cards", subtitle = "Rapid review") {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "Every learning outcome, answered in a few simple steps. Review a whole chapter in minutes, no dojo or reading needed.",
                    color = Soft, fontSize = 14.sp, lineHeight = 19.sp,
                )
            }
            if (decks.size > 1) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        decks.forEach { d ->
                            Chip(d.title, d.id in chosen) {
                                chosen = if (d.id in chosen) (chosen - d.id).ifEmpty { chosen } else chosen + d.id
                            }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardHigh)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("🙈 Quiz me", color = Paper, fontWeight = FontWeight.SemiBold)
                        Text("Hide the steps; tap a card when you've answered it in your head.", color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Switch(
                        checked = hide,
                        onCheckedChange = {
                            hide = it
                            revealed.clear()
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = LearnColor),
                    )
                }
            }
            for (d in sets) {
                val missing = d.objectives.count { it.steps.isEmpty() }
                item(key = "set:${d.id}") {
                    Column(Modifier.padding(top = 8.dp)) {
                        Text(d.title, color = Paper, fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${d.objectives.size} outcomes", color = Faint, fontSize = 12.sp)
                        when {
                            making[d.id] == true -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = LearnColor, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Making the simple steps for $missing outcomes…", color = Soft, fontSize = 13.sp)
                            }
                            errors[d.id] != null -> Column(Modifier.padding(top = 6.dp)) {
                                Text("⚠ " + errors[d.id], color = Bad, fontSize = 13.sp)
                                GhostButton("Try again", {
                                    errors.remove(d.id)
                                    retry++
                                }, Modifier.fillMaxWidth())
                            }
                            missing > 0 && !Ai.ready() -> Text(
                                "Add a Gemini key in Settings to get the simplest step-by-step versions. For now, each card shows the lesson's answer.",
                                color = Faint, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                for ((section, list) in d.objectives.groupBy { it.section }) {
                    if (section.isNotBlank()) item(key = "sec:${d.id}:$section") { SectionLabel(section) }
                    items(list, key = { "o:${d.id}:${it.id}" }) { o ->
                        val key = "${d.id}:${o.id}"
                        OutcomeCard(d, o, hidden = hide && revealed[key] != true) { revealed[key] = true }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun OutcomeCard(d: Deck, o: Objective, hidden: Boolean, onReveal: () -> Unit) {
    InkCard(Modifier.fillMaxWidth(), onClick = if (hidden) onReveal else null) {
        val label = d.outcomeLabel(o)
        if (label.isNotBlank()) Text(label, style = Label)
        Text(o.text, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(8.dp))
        if (hidden) {
            Text("👆 Answer it in your head, then tap to check", color = Gold, fontSize = 13.sp)
            return@InkCard
        }
        val steps = o.steps.ifEmpty { fallbackSteps(o) }
        if (steps.isEmpty()) {
            Text("No answer saved for this outcome yet: its lesson in the dojo covers it.", color = Faint, fontSize = 13.sp)
        }
        steps.forEachIndexed { i, s ->
            val last = s.startsWith("Bottom line", ignoreCase = true)
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 1.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (last) Gold else LearnColor),
                    contentAlignment = Alignment.Center,
                ) { Text(if (last) "★" else "${i + 1}", color = Ink, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                Spacer(Modifier.width(10.dp))
                RichText(s, color = if (last) Gold else Paper, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        val terms = d.termsFor(o).take(6)
        if (terms.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                terms.forEach { t ->
                    Text(
                        t.term, color = termColor(t.term), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CardHigh)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
