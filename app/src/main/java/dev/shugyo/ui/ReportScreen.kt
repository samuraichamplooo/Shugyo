package dev.shugyo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.build.BookText
import dev.shugyo.build.DeepCheck
import dev.shugyo.data.Srs
import dev.shugyo.data.Store
import dev.shugyo.data.objects
import dev.shugyo.data.str
import org.json.JSONObject

/** How well each objective is covered, and what the last deep check added, fixed and removed. */
@Composable
fun ReportScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val version by Store.version.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val run by BuildRunner.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val cov = remember(deck) { DeepCheck.coverage(deck) }
    val report = remember(deckId, version, run.running) { DeepCheck.loadReport(deckId) }
    val book = remember(deckId, version) { BookText.info(deckId) }
    val complete = cov.values.count { it.complete }
    val before = report?.optJSONObject("before")
    val missing = report?.optJSONObject("missing")

    Screen("Coverage report", subtitle = deck.title) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InkCard {
                    Text("$complete of ${deck.objectives.size} objectives fully covered", color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.height(8.dp))
                    Bar(if (deck.objectives.isEmpty()) 0f else complete.toFloat() / deck.objectives.size, if (complete == deck.objectives.size) Good else Gold)
                    Spacer(Modifier.height(10.dp))
                    val qs = deck.questions
                    Text(
                        "📘 ${deck.objectives.sumOf { it.lesson.size }} lesson steps · 🃏 ${Srs.cardIds(deck).size} flashcards · " +
                            "✍️ ${qs.size} questions (${qs.count { it.level == 1 }} recall, ${qs.count { it.level == 2 }} understanding, " +
                            "${qs.count { it.level == 3 }} scenario) · 🏷 ${deck.terms.size} key terms · 📊 ${deck.tables.size} tables",
                        color = Soft, fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Fully covered means a lesson of 4+ steps, an answer to its learning outcome, ${DeepCheck.TARGET_CARDS}+ fact cards, " +
                            "questions that test every part of its learning outcome (at least ${DeepCheck.TARGET_QUESTIONS}, one or more at each level, no filler), and every key term asked about.",
                        color = Faint, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (book.pages > 0) "📖 Book attached: ${book.pages} page${if (book.pages == 1) "" else "s"}, ${book.chars / 1000}k characters"
                        else "📖 No book pages attached: the check can only use the set's own notes.",
                        color = if (book.pages > 0) Good else Gold, fontSize = 13.sp,
                    )
                }
            }
            if (report == null) {
                item {
                    InkCard(border = Gold.copy(alpha = 0.45f)) {
                        Text("No deep check yet", color = Gold, fontWeight = FontWeight.Bold)
                        Text(
                            "Run it from the set's screen. It fills every objective up to the targets from the book and fact-checks every card and question.",
                            color = Soft, fontSize = 14.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        BigButton(
                            if (run.running) "Another set is being built…" else "Run deep check",
                            { BuildRunner.upgrade(context, deckId); Nav.back() },
                            Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = !run.running,
                        )
                    }
                }
            } else {
                item { LastCheck(report) }
                item {
                    BigButton(
                        if (run.running) "Another set is being built…" else "🔧 Finish & re-check",
                        { BuildRunner.upgrade(context, deckId, topUp = true); Nav.back() },
                        Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = !run.running,
                    )
                }
            }

            item { SectionLabel("By objective") }
            itemsIndexed(deck.objectives, key = { _, o -> o.id }) { i, o ->
                val c = cov[o.id] ?: return@itemsIndexed
                val was = DeepCheck.Cov.from(before?.optJSONObject(o.id))
                val added = missing?.optJSONArray(o.id)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                var open by remember { mutableStateOf(false) }
                InkCard(onClick = { Nav.go(Route.Player(deckId, i)) }, border = if (c.complete) Good.copy(alpha = 0.35f) else Gold.copy(alpha = 0.45f)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(if (c.complete) "✅" else "⚠️", fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        val label = deck.outcomeLabel(o)
                        Text((if (label.isNotEmpty()) "$label  " else "${i + 1}. ") + o.text, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("📘 ${c.steps} steps", ok(c.steps >= 4))
                        Pill("🃏 ${c.cards} cards", ok(c.cards >= DeepCheck.TARGET_CARDS))
                        Pill("✍️ ${c.questions} questions", ok(c.questions >= DeepCheck.TARGET_QUESTIONS))
                        Pill("L1 ${c.l1} · L2 ${c.l2} · L3 ${c.l3}", ok(c.l1 >= 1 && c.l2 >= 1 && c.l3 >= 1))
                        Pill("🏷 ${c.termsTested}/${c.terms} terms tested", ok(c.termsTested >= c.terms))
                        Pill(if (c.hasAnswer) "🎯 outcome answer" else "🎯 no outcome answer", ok(c.hasAnswer))
                        if (c.tables > 0) Pill("📊 ${c.tables}", Faint)
                    }
                    if (was != null && was != c) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Before the check: ${was.steps} steps, ${was.cards} cards, ${was.questions} questions",
                            color = Faint, fontSize = 12.sp,
                        )
                    }
                    if (added.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Added from the book (${added.size})" + if (open) "" else " ›",
                            color = LearnColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { open = !open },
                        )
                        if (open) added.forEach { Text("• $it", color = Soft, fontSize = 13.sp) }
                    }
                }
            }
            report?.let { r ->
                val fixed = objects(r.optJSONArray("fixed"))
                val dropped = objects(r.optJSONArray("dropped"))
                val repairs = r.optJSONArray("repairs")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                if (fixed.isNotEmpty()) {
                    item { SectionLabel("Corrected by the fact-check (${fixed.size})") }
                    itemsIndexed(fixed, key = { k, _ -> "f$k" }) { _, f -> Finding(f, Gold) }
                }
                if (dropped.isNotEmpty()) {
                    item { SectionLabel("Removed (${dropped.size})") }
                    itemsIndexed(dropped, key = { k, _ -> "d$k" }) { _, f -> Finding(f, Bad) }
                }
                if (repairs.isNotEmpty()) {
                    item { SectionLabel("Tidied") }
                    itemsIndexed(repairs, key = { k, _ -> "r$k" }) { _, t -> Text("• $t", color = Soft, fontSize = 13.sp) }
                }
            }
        }
    }
}

private fun ok(good: Boolean): Color = if (good) Good else Gold

@Composable
private fun LastCheck(r: JSONObject) {
    val whenText = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(r.optLong("time")))
    val a = r.optJSONObject("added") ?: JSONObject()
    val fixed = r.optJSONArray("fixed")?.length() ?: 0
    val dropped = r.optJSONArray("dropped")?.length() ?: 0
    val skipped = r.optJSONArray("skipped")?.length() ?: 0
    InkCard {
        Text("Last deep check · $whenText", color = Paper, fontWeight = FontWeight.Bold)
        Text(
            if (r.optBoolean("usedBook")) "Checked against ${r.optInt("bookPages")} book page(s)" else "Checked against the set's own notes (no book attached)",
            color = Faint, fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Added: +${a.optInt("steps")} lesson steps, +${a.optInt("cards")} flashcards, +${a.optInt("terms")} key terms, " +
                "+${a.optInt("tables")} tables, +${a.optInt("questions")} questions",
            color = Good, fontSize = 14.sp,
        )
        Text("Fact-check: $fixed corrected, $dropped removed", color = Soft, fontSize = 14.sp)
        if (skipped > 0) {
            Text("$skipped objective(s) couldn't be filled this time. Run the check again to retry them.", color = Gold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Finding(f: JSONObject, color: Color) {
    InkCard(padding = PaddingValues(12.dp)) {
        Text(f.str("what"), color = Paper, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(f.str("why"), color = color, fontSize = 12.sp)
    }
}
