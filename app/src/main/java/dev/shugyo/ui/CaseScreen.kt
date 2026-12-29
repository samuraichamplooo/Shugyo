package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.build.CaseMaker
import dev.shugyo.data.Cases
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import kotlinx.coroutines.launch

/** A set's Next-Gen NCLEX case studies ([caseId] "" for the list, else that case). */
@Composable
fun CaseScreen(deckId: String, caseId: String) {
    if (caseId.isEmpty()) CaseList(deckId)
    else {
        val c = remember(deckId, caseId) { Cases.load(deckId).firstOrNull { it.id == caseId } }
        if (c == null) CaseList(deckId) else PlayCase(deckId, c)
    }
}

// ================================================================ the list

@Composable
private fun CaseList(deckId: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId }
    var cases by remember { mutableStateOf(Cases.load(deckId)) }
    var section by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Screen("Case studies", subtitle = deck?.title ?: "Next-Gen NCLEX") {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                InkCard(Modifier.fillMaxWidth(), border = BattleColor.copy(alpha = 0.5f)) {
                    Text("🩺 Next-Gen NCLEX case studies", color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        "One client, their chart (nurses' notes, vitals, labs, orders), and 6 questions that walk through clinical judgment: recognize cues → analyze → prioritize → plan → act → evaluate. Highlight, matrix, drop-down, select-all and bowtie items, with partial credit like the real exam.",
                        color = Soft, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                }
            }
            if (deck != null) item {
                val sections = deck.objectives.map { it.section }.filter { it.isNotBlank() }.distinct()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sections.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Whole set", section.isEmpty()) { section = "" }
                        sections.forEach { s -> Chip(s.take(40), section == s) { section = s } }
                    }
                    if (making) Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = BattleColor, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Writing a case study… (about a minute)", color = Soft)
                    } else BigButton("✨ Make a case study", {
                        error = null
                        making = true
                        scope.launch {
                            try {
                                val c = CaseMaker.make(deckId, section)
                                cases = Cases.load(deckId)
                                Nav.go(Route.Cases(deckId, c.id))
                            } catch (e: Exception) {
                                error = e.message ?: "Couldn't make one right now. Try again."
                            }
                            making = false
                        }
                    }, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink)
                    error?.let { Text("⚠ $it", color = Bad, fontSize = 13.sp) }
                }
            }
            items(cases.reversed(), key = { it.id }) { c ->
                InkCard(Modifier.fillMaxWidth(), onClick = { Nav.go(Route.Cases(deckId, c.id)) }, padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title, color = Paper, fontWeight = FontWeight.Bold)
                            if (c.client.isNotBlank()) Text(c.client, color = Faint, fontSize = 12.sp)
                            if (c.section.isNotBlank()) Text(c.section, color = Faint, fontSize = 11.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (c.best >= 0) "${c.best}/${c.max}" else "new", color = if (c.best >= 0) Gold else BattleColor, fontWeight = FontWeight.Bold)
                            Text(
                                "🗑", fontSize = 16.sp,
                                modifier = Modifier.clip(CircleShape).clickable {
                                    Cases.remove(deckId, c.id)
                                    cases = Cases.load(deckId)
                                }.padding(6.dp),
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ================================================================ playing a case

@Composable
private fun PlayCase(deckId: String, c: Cases.Case) {
    var at by remember { mutableIntStateOf(0) }
    val scores = remember { mutableStateListOf<Int>() }
    Screen(c.title, subtitle = c.client) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Chart(c.chart)
            if (at < c.items.size) {
                key(at) {
                    ItemPlayer(c.items[at], at, c.items.size) { s ->
                        scores.add(s)
                        Stats.award(s * 3)
                        at++
                        if (at == c.items.size) Cases.scored(deckId, c.id, scores.sum())
                    }
                }
            } else {
                val total = scores.sum()
                val pct = if (c.max == 0) 0 else total * 100 / c.max
                Text("$total / ${c.max}", color = if (pct >= 80) Good else if (pct >= 60) Gold else Bad, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = Mincho)
                Text(
                    when {
                        pct >= 80 -> "Strong clinical judgment. 🩺"
                        pct >= 60 -> "Solid. Read the rationales on the ones you missed."
                        else -> "Go back over the rationales: that's where NGN skills are built."
                    },
                    color = Soft,
                )
                c.items.forEachIndexed { i, item ->
                    Row {
                        Text("${i + 1}. ${item.step}", color = Soft, modifier = Modifier.weight(1f))
                        Text("${scores.getOrElse(i) { 0 }}/${item.max}", color = Gold, fontWeight = FontWeight.Bold)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Try it again", {
                        scores.clear()
                        at = 0
                    }, Modifier.weight(1f))
                    BigButton("More cases", { Nav.back() }, Modifier.weight(1f), color = BattleColor, textColor = Ink)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** The client's chart: one tab at a time. */
@Composable
private fun Chart(tabs: List<Cases.Tab>) {
    if (tabs.isEmpty()) return
    var tab by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(true) }
    InkCard(Modifier.fillMaxWidth(), border = LearnColor.copy(alpha = 0.4f), padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("📋 Client chart", color = LearnColor, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (open) "Hide ▲" else "Show ▼", color = Faint, fontSize = 12.sp, modifier = Modifier.clickable { open = !open }.padding(4.dp))
        }
        if (open) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, t -> Chip(t.name, i == tab) { tab = i } }
            }
            Spacer(Modifier.height(6.dp))
            Text(tabs[tab.coerceIn(0, tabs.size - 1)].text, color = Paper, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()))
        }
    }
}

@Composable
private fun ItemPlayer(item: Cases.Item, index: Int, total: Int, onNext: (Int) -> Unit) {
    var submitted by remember { mutableStateOf(false) }
    var score by remember { mutableIntStateOf(0) }
    // Answers, by kind.
    var picked by remember { mutableStateOf(setOf<Int>()) }
    val chosen = remember { mutableStateListOf<Int>().apply { repeat(maxOf(item.rows.size, item.blanks.size)) { add(-1) } } }
    var cond by remember { mutableIntStateOf(-1) }
    var acts by remember { mutableStateOf(setOf<Int>()) }
    var mons by remember { mutableStateOf(setOf<Int>()) }

    Text("Item ${index + 1} of $total · ${item.step}", style = Label)
    Text(item.prompt, color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
    when (item.kind) {
        "highlight" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item.segments.forEachIndexed { i, s ->
                val on = i in picked
                val edge = when {
                    !submitted -> if (on) Gold else Line
                    s.key -> Good
                    on -> Bad
                    else -> Line
                }
                Text(
                    s.text, color = Paper, fontSize = 15.sp, lineHeight = 21.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (on) Gold.copy(alpha = 0.28f) else CardHigh)
                        .border(1.5.dp, edge, RoundedCornerShape(8.dp))
                        .clickable(enabled = !submitted) { picked = if (on) picked - i else picked + i }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }
        "matrix" -> Matrix(item, chosen, submitted)
        "dropdown" -> Dropdowns(item, chosen, submitted)
        "sata", "mc" -> item.choices.forEachIndexed { i, ch ->
            ChoiceRow(text = ch, multi = item.kind == "sata", picked = i in picked, checked = submitted, right = i in item.answers) {
                if (!submitted) picked = if (item.kind == "mc") setOf(i) else if (i in picked) picked - i else picked + i
            }
        }
        "bowtie" -> {
            BowtieHeader()
            PickList("🛠 Actions to take (choose 2)", item.actions!!, acts, 2, submitted, LearnColor) { acts = it }
            PickList("🎯 Condition most likely (choose 1)", item.condition!!, if (cond >= 0) setOf(cond) else emptySet(), 1, submitted, Gold) { cond = it.firstOrNull() ?: -1 }
            PickList("📈 Parameters to monitor (choose 2)", item.monitor!!, mons, 2, submitted, Good) { mons = it }
        }
    }
    val ready = when (item.kind) {
        "highlight", "sata", "mc" -> picked.isNotEmpty()
        "matrix" -> chosen.take(item.rows.size).none { it < 0 }
        "dropdown" -> chosen.take(item.blanks.size).none { it < 0 }
        "bowtie" -> cond >= 0 && acts.size == 2 && mons.size == 2
        else -> true
    }
    if (!submitted) {
        BigButton("Submit", {
            score = when (item.kind) {
                "highlight" -> Cases.scoreHighlight(item, picked)
                "matrix" -> Cases.scoreMatrix(item, chosen.take(item.rows.size))
                "dropdown" -> Cases.scoreDropdown(item, chosen.take(item.blanks.size))
                "sata" -> Cases.scoreSata(item, picked)
                "mc" -> if (picked.firstOrNull() in item.answers) 1 else 0
                "bowtie" -> Cases.scoreBowtie(item, cond, acts, mons)
                else -> 0
            }
            submitted = true
            Fx.answer(score == item.max)
        }, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink, enabled = ready)
    } else {
        Text(
            "Score: $score / ${item.max}" + if (score == item.max) "  ✓" else "",
            color = if (score == item.max) Good else if (score > 0) Gold else Bad, fontWeight = FontWeight.Bold, fontSize = 17.sp,
        )
        if (item.kind == "highlight" || item.kind == "sata") Text("Partial credit: +1 for each right pick, −1 for each wrong one.", color = Faint, fontSize = 12.sp)
        if (item.rationale.isNotBlank()) Text(
            "💡 ${item.rationale}", color = Paper, fontSize = 14.sp, lineHeight = 20.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BattleColor.copy(alpha = 0.12f)).padding(12.dp),
        )
        BigButton(if (index + 1 < total) "Next item ▶" else "See my score ▶", { onNext(score) }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    }
}

/** Rows of findings, a radio button under each column. */
@Composable
private fun Matrix(item: Cases.Item, chosen: MutableList<Int>, submitted: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            item.columns.forEach { c -> Text(c, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(72.dp)) }
        }
        item.rows.forEachIndexed { r, row ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardHigh).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.text, color = Paper, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                item.columns.indices.forEach { c ->
                    val on = chosen[r] == c
                    val col = when {
                        !submitted -> if (on) Gold else Faint
                        c == row.answer -> Good
                        on -> Bad
                        else -> Line
                    }
                    Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .border(2.dp, col, CircleShape)
                                .background(if (on || (submitted && c == row.answer)) col.copy(alpha = 0.45f) else Color.Transparent)
                                .clickable(enabled = !submitted) { chosen[r] = c },
                        )
                    }
                }
            }
        }
    }
}

/** The sentence with its drop-down blanks. */
@Composable
private fun Dropdowns(item: Cases.Item, chosen: MutableList<Int>, submitted: Boolean) {
    val marks = Regex("\\{(\\d+)\\}").findAll(item.text).toList()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var at = 0
        for (m in marks) {
            item.text.substring(at, m.range.first).split(' ').filter { it.isNotBlank() }.forEach { Text(it, color = Paper, fontSize = 16.sp, lineHeight = 28.sp) }
            val b = (m.groupValues[1].toInt() - 1).coerceIn(0, item.blanks.size - 1)
            DropBlank(item.blanks[b], chosen[b], submitted) { chosen[b] = it }
            at = m.range.last + 1
        }
        item.text.substring(at).split(' ').filter { it.isNotBlank() }.forEach { Text(it, color = Paper, fontSize = 16.sp, lineHeight = 28.sp) }
    }
}

@Composable
private fun DropBlank(b: Cases.Blank, value: Int, submitted: Boolean, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val col = when {
        !submitted -> if (value >= 0) Gold else LearnColor
        value == b.answer -> Good
        else -> Bad
    }
    Box {
        Text(
            (if (value >= 0) b.options[value] else "Select…") + " ▾", color = Paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(col.copy(alpha = 0.18f))
                .border(1.5.dp, col, RoundedCornerShape(8.dp))
                .clickable(enabled = !submitted) { open = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            b.options.forEachIndexed { i, o ->
                DropdownMenuItem(text = { Text(o) }, onClick = {
                    onPick(i)
                    open = false
                })
            }
        }
    }
    if (submitted && value != b.answer) Text("→ ${b.options[b.answer]}", color = Good, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun BowtieHeader() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        listOf("Actions ×2" to LearnColor, "◀ Condition ▶" to Gold, "Monitor ×2" to Good).forEach { (t, c) ->
            Text(t, color = c, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun PickList(title: String, p: Cases.Pick, picked: Set<Int>, max: Int, submitted: Boolean, color: Color, onChange: (Set<Int>) -> Unit) {
    Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    p.options.forEachIndexed { i, o ->
        ChoiceRow(text = o, multi = max > 1, picked = i in picked, checked = submitted, right = i in p.answers) {
            if (!submitted) onChange(
                when {
                    i in picked -> picked - i
                    max == 1 -> setOf(i)
                    picked.size < max -> picked + i
                    else -> picked
                },
            )
        }
    }
}
