package dev.shugyo.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.build.NursingCards
import dev.shugyo.data.Store
import kotlinx.coroutines.launch

/** One card's worth: a drug or a condition, as a name, a line under it, and its labeled parts. */
private class Info(val id: String, val name: String, val sub: String, val group: String, val fields: List<Pair<String, String>>)

/**
 * A set's drug cards ([kind] "drugs") or condition cards ("conditions"): searchable, grouped by drug class
 * or book section, each opening to the parts a nurse needs. Sets built before these existed can make them
 * from their saved reading.
 */
@Composable
fun NursingCardsScreen(deckId: String, kind: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId }
    val drugs = kind != "conditions"
    var query by remember { mutableStateOf("") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    var all by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Screen(if (drugs) "Drug cards" else "Conditions", subtitle = deck?.title ?: "") {
        if (deck == null) return@Screen
        val list = remember(deck, drugs) {
            if (drugs) deck.drugs.map { d ->
                Info(d.id, d.name, listOf(d.brand.takeIf { it.isNotBlank() }?.let { "($it)" }, d.drugClass).filterNotNull().filter { it.isNotBlank() }.joinToString("  ·  "), d.drugClass.ifBlank { "Other" }, d.fields())
            } else deck.conditions.map { c ->
                val sec = deck.objective(c.objective)?.section.orEmpty()
                Info(c.id, c.name, c.signs.take(90), sec.ifBlank { "Conditions" }, c.fields())
            }
        }
        val shown = list.filter { query.isBlank() || it.name.contains(query, true) || it.sub.contains(query, true) || it.fields.any { f -> f.second.contains(query, true) } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) {
                item {
                    InkCard(Modifier.fillMaxWidth(), border = Gold.copy(alpha = 0.5f)) {
                        Text(if (drugs) "💊 No drug cards yet" else "🏥 No condition cards yet", color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(
                            "Shugyō can read this set's saved pages and make a card for every drug (class, how it works, side effects, nursing actions, teaching, labs, antidote) and every disease (what goes wrong, signs, tests, treatment, nursing actions, complications).",
                            color = Soft, fontSize = 14.sp, lineHeight = 20.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (making != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.padding(end = 8.dp).height(16.dp), color = Gold, strokeWidth = 2.dp)
                            Text(making.orEmpty(), color = Soft, fontSize = 13.sp)
                        } else BigButton("Make drug & disease cards", {
                            error = null
                            making = "Starting…"
                            scope.launch {
                                try {
                                    val (dn, cn) = NursingCards.make(deck.id) { making = it }
                                    if (dn + cn == 0) error = "This reading doesn't teach drugs or diseases, so there are no cards to make."
                                } catch (e: Exception) {
                                    error = e.message ?: "Couldn't make them right now. Try again."
                                }
                                making = null
                            }
                        }, Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = NursingCards.hasReading(deck.id))
                        if (!NursingCards.hasReading(deck.id)) Text("This set has no saved pages: rebuild it from its pages first.", color = Faint, fontSize = 12.sp)
                        error?.let { Text("⚠ $it", color = Bad, fontSize = 13.sp) }
                    }
                }
            } else {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(if (drugs) "Search a drug, class or side effect" else "Search a disease or sign", color = Faint) },
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = Gold, unfocusedBorderColor = Line, cursorColor = Gold),
                    )
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(if (all) "Close all" else "Open all", all) {
                            all = !all
                            open.clear()
                        }
                        Chip("🔥 Cram these", false) { Nav.go(Route.Cram(deck.id)) }
                    }
                }
                item {
                    Text(
                        "Tap a card to open it. Try saying its parts out loud before you open it: that's what makes it stick.",
                        color = Faint, fontSize = 12.sp,
                    )
                }
                for ((group, items) in shown.groupBy { it.group }) {
                    item(key = "g:$group") { SectionLabel(group) }
                    items(items, key = { it.id }) { info ->
                        val isOpen = open[info.id] ?: all
                        InfoCardView(info, isOpen) { open[info.id] = !isOpen }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun InfoCardView(info: Info, isOpen: Boolean, onToggle: () -> Unit) {
    val c = termColor(info.name)
    InkCard(Modifier.fillMaxWidth().animateContentSize(), onClick = onToggle, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(info.name, color = c, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (info.sub.isNotBlank()) Text(info.sub, color = Faint, fontSize = 12.sp, maxLines = if (isOpen) 3 else 1)
            }
            Text(if (isOpen) "▲" else "▼", color = Faint, fontSize = 12.sp)
        }
        if (isOpen) {
            Spacer(Modifier.height(6.dp))
            info.fields.forEach { (label, text) ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardHigh)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Text(label, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    // Several items separated by "; " read best as a list.
                    val parts = text.split("; ").map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size > 1) parts.forEach { Text("• $it", color = Paper, fontSize = 14.sp, lineHeight = 19.sp) }
                    else Text(text, color = Paper, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}
