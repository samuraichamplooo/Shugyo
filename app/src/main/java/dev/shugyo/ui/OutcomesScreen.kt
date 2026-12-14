package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import dev.shugyo.data.Cloze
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
internal fun fallbackSteps(o: Objective): List<String> {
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
    // 0 read, 1 quiz me (steps hidden until tapped), 2 fill the blanks.
    var mode by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }
    val revealed = remember { mutableStateMapOf<String, Boolean>() }
    /** Fill the blanks: outcomes you got all right the first time. */
    val perfect = remember { mutableStateMapOf<String, Boolean>() }
    val making = remember { mutableStateMapOf<String, Boolean>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    var retry by remember { mutableStateOf(0) }
    val sets = decks.filter { it.id in chosen }
    // Full screen: one card at a time, ← and → between them (✕ or back for the list).
    var full by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(enabled = full) { full = false }
    val flat = remember(sets) { sets.flatMap { d -> d.objectives.map { d to it } } }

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

    if (full && flat.isNotEmpty()) {
        val i = at.coerceIn(0, flat.size - 1)
        val (d, o) = flat[i]
        val key = "${d.id}:${o.id}"
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "✕", color = Paper, fontSize = 20.sp,
                    modifier = Modifier.clip(CircleShape).clickable { full = false }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
                Text(
                    "${i + 1} of ${flat.size} · ${d.title.substringBefore(':')} ${o.section.substringBefore(' ')}",
                    style = Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(CardHigh)) {
                Box(Modifier.fillMaxWidth((i + 1f) / flat.size).height(4.dp).clip(RoundedCornerShape(50)).background(LearnColor))
            }
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("📖 Read", mode == 0) { mode = 0 }
                Chip("🙈 Quiz me", mode == 1) { mode = 1; revealed.clear() }
                Chip("✍️ Fill", mode == 2) { mode = 2 }
            }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                val tall = maxHeight - 32.dp
                Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
                    androidx.compose.runtime.key(key, mode) {
                        if (mode == 2) OutcomeBlanksCard(d, o, "$round:$key", tall) { first -> perfect[key] = first }
                        else OutcomeCard(d, o, hidden = mode == 1 && revealed[key] != true, minHeight = tall) { revealed[key] = true }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Card).navigationBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GhostButton("← Back", { if (i > 0) at = i - 1 }, Modifier.weight(1f), enabled = i > 0)
                BigButton(
                    if (i < flat.size - 1) "Next →" else "Done ✓",
                    { if (i < flat.size - 1) at = i + 1 else full = false },
                    Modifier.weight(1.6f), color = LearnColor, textColor = Ink,
                )
            }
        }
        return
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
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardHigh)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("📖 Read", mode == 0) { mode = 0 }
                        Chip("🙈 Quiz me", mode == 1) {
                            mode = 1
                            revealed.clear()
                        }
                        Chip("✍️ Fill the blanks", mode == 2) { mode = 2 }
                        Text(
                            "⛶ Full screen", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Gold).clickable { full = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (mode) {
                            1 -> "The steps are hidden: answer each outcome in your head, then tap its card to check."
                            2 -> "Only the essentials are blanked: each outcome's key terms and the words its steps mark as key. Tap a blank, then a word."
                            else -> "Each outcome answered in a few simple steps."
                        },
                        color = Faint, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                    if (mode == 2 && perfect.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("✨ ${perfect.count { it.value }} outcomes all right first try", color = Good, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(
                                "Start over", color = LearnColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                    perfect.clear()
                                    round++
                                }.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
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
                        if (mode == 2) {
                            OutcomeBlanksCard(d, o, "$round:$key") { first -> perfect[key] = first }
                        } else {
                            OutcomeCard(d, o, hidden = mode == 1 && revealed[key] != true) { revealed[key] = true }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun OutcomeCard(d: Deck, o: Objective, hidden: Boolean, minHeight: androidx.compose.ui.unit.Dp = 0.dp, onReveal: () -> Unit) {
    var tapped by remember { mutableStateOf<Tapped?>(null) }
    tapped?.let { TermDialog(d, it) { tapped = null } }
    InkCard(Modifier.fillMaxWidth().heightIn(min = minHeight), onClick = if (hidden) onReveal else null) {
        val label = d.outcomeLabel(o)
        if (label.isNotBlank()) Text(label, style = Label)
        if (hidden) Text(o.text, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
        else LinkedText(d, o.text, Paper, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)) { tapped = it }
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
                LinkedText(
                    d, s, if (last) Gold else Paper, MaterialTheme.typography.bodyMedium, Modifier.weight(1f),
                    preferred = d.termsFor(o).map { it.id },
                ) { tapped = it }
            }
        }
        val terms = remember(d, o) { dev.shugyo.data.Cram.pertinent(d, o) }
        if (terms.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TermChips(terms) { tapped = it }
        }
    }
}

/**
 * Fill the blanks on an outcome card: its steps with only the essentials blanked, plus its key terms beside
 * their meanings. Tap a blank, then a word from the bank; Check marks them; Show answers fills the rest.
 * [onDone] hears whether every blank was right on the first check.
 */
@Composable
internal fun OutcomeBlanksCard(d: Deck, o: Objective, key: String, minHeight: androidx.compose.ui.unit.Dp = 0.dp, onDone: (Boolean) -> Unit) {
    val pz = remember(key, o.steps) { Cloze.forOutcome(d, o, o.steps.ifEmpty { fallbackSteps(o) }) }
    var tapped by remember { mutableStateOf<Tapped?>(null) }
    tapped?.let { TermDialog(d, it) { tapped = null } }
    InkCard(Modifier.fillMaxWidth().heightIn(min = minHeight)) {
        val label = d.outcomeLabel(o)
        if (label.isNotBlank()) Text(label, style = Label)
        Text(o.text, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(8.dp))
        if (pz == null) {
            Text("Not enough key terms here to blank. Read it once:", color = Faint, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            o.steps.ifEmpty { fallbackSteps(o) }.forEach { RichText("• $it", color = Paper, style = MaterialTheme.typography.bodyMedium) }
            return@InkCard
        }
        val n = pz.answers.size
        val filled = remember(key) { mutableStateListOf<String?>().apply { repeat(n) { add(null) } } }
        // 0 not checked, 1 right (locked), 2 wrong.
        val status = remember(key) { mutableStateListOf<Int>().apply { repeat(n) { add(0) } } }
        var sel by remember(key) { mutableIntStateOf(0) }
        var checks by remember(key) { mutableIntStateOf(0) }
        var shown by remember(key) { mutableStateOf(false) }
        val done = status.all { it == 1 } || shown
        fun nextEmpty(from: Int): Int {
            for (k in 0 until n) {
                val i = (from + k) % n
                if (filled[i] == null && status[i] != 1) return i
            }
            return -1
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            pz.items.forEach { item ->
                when (item) {
                    is Cloze.Item.Words -> when {
                        item.text == "¶" -> Spacer(Modifier.fillMaxWidth())
                        Regex("^\\d+\\.$").matches(item.text) -> Text(item.text, color = LearnColor, fontWeight = FontWeight.Black, fontSize = 15.sp, lineHeight = 24.sp)
                        else -> Text(item.text, color = if (item.text == "Bottom" || item.text == "line:") Gold else Paper, fontSize = 15.sp, lineHeight = 24.sp)
                    }
                    is Cloze.Item.Gap -> Row(verticalAlignment = Alignment.CenterVertically) {
                        val i = item.index
                        val st = status[i]
                        val word = if (shown && st != 1) pz.answers[i] else filled[i]
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        st == 1 -> GoodDeep
                                        shown -> CardHigh
                                        st == 2 -> BadDeep
                                        else -> CardHigh
                                    },
                                )
                                .border(
                                    1.5.dp,
                                    when {
                                        st == 1 -> Good
                                        shown -> Gold
                                        st == 2 -> Bad
                                        i == sel && word == null -> LearnColor
                                        else -> Line
                                    },
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable(enabled = st != 1 && !shown) {
                                    if (filled[i] != null) {
                                        filled[i] = null
                                        status[i] = 0
                                    }
                                    sel = i
                                }
                                .widthIn(min = 56.dp)
                                .padding(horizontal = 8.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                word ?: "?",
                                color = when {
                                    word == null -> Faint
                                    st == 1 -> Good
                                    shown -> Gold
                                    st == 2 -> Bad
                                    else -> termColor(word)
                                },
                                fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (item.after.isNotEmpty()) Text(item.after, color = Paper, fontSize = 15.sp, lineHeight = 24.sp)
                    }
                }
            }
        }
        if (!done) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                pz.bank.forEach { w ->
                    val used = filled.any { it != null && Cloze.norm(it) == Cloze.norm(w) }
                    Text(
                        w, color = if (used) Faint.copy(alpha = 0.5f) else Paper, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (used) CardHigh.copy(alpha = 0.4f) else CardHigh)
                            .border(1.dp, if (used) Line.copy(alpha = 0.4f) else LearnColor.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .clickable(enabled = !used) {
                                val target = if (sel in 0 until n && filled[sel] == null && status[sel] != 1) sel else nextEmpty(0)
                                if (target >= 0) {
                                    filled[target] = w
                                    status[target] = 0
                                    dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.BLIP_ME, 0.5f)
                                    sel = nextEmpty(target + 1)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Show answers", {
                    shown = true
                    onDone(false)
                }, Modifier.weight(1f))
                BigButton("✓ Check", {
                    checks++
                    for (i in 0 until n) if (status[i] != 1 && filled[i] != null) status[i] = if (pz.isRight(i, filled[i])) 1 else 2
                    val allRight = status.all { it == 1 }
                    if (allRight) {
                        dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.RIGHT)
                        onDone(checks == 1)
                    } else if (status.any { it == 2 }) {
                        dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.WRONG, 0.6f)
                    }
                }, Modifier.weight(1.4f), color = LearnColor, textColor = Ink, enabled = filled.any { it != null })
            }
            if (status.any { it == 2 }) Text("Red ones are off: tap one and pick again.", color = Bad, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    shown -> "Answers shown in gold. Run it again later with Start over."
                    checks == 1 -> "✨ All right, first try!"
                    else -> "✓ All right now."
                },
                color = if (shown) Gold else Good, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            // Now that it's done: review its key terms.
            Spacer(Modifier.height(8.dp))
            TermChips(remember(d, o) { dev.shugyo.data.Cram.pertinent(d, o) }) { tapped = it }
        }
    }
}
