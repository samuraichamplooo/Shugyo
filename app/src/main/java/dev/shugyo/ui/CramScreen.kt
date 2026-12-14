package dev.shugyo.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Cram
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.data.Term

/**
 * Cram: one card at a time across the chapters you pick. Say the answer, flip, then "Again" (it comes back
 * a few cards later) or "Got it" (off the pile). The pile shrinks to what you don't know yet.
 */
@Composable
fun CramScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val start = remember(decks) {
        when {
            deckId.isNotEmpty() -> setOf(deckId)
            else -> {
                // The subject you built most recently (your next exam, most likely).
                val subject = decks.maxByOrNull { it.created }?.subject.orEmpty()
                decks.filter { subject.isBlank() || it.subject == subject }.map { it.id }.toSet()
            }
        }
    }
    var chosen by remember(start) { mutableStateOf(start) }
    var terms by remember { mutableStateOf(true) }
    var mixes by remember { mutableStateOf(true) }
    var outcomes by remember { mutableStateOf(true) }
    var questions by remember { mutableStateOf(true) }
    fun others(n: Int) = listOf(terms, mixes, outcomes, questions).count { it } - n
    var shuffle by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var onlyMissed by remember { mutableStateOf<Set<String>?>(null) }
    val sets = decks.filter { it.id in chosen }.sortedBy { it.created }
    val all = remember(sets, terms, mixes, outcomes, questions, shuffle, round) {
        Cram.build(sets, terms, mixes, outcomes, shuffle, round, questions).let { list -> onlyMissed?.let { m -> list.filter { it.id in m } } ?: list }
    }
    val pile = remember(all) { mutableStateListOf<Cram.Card>().apply { addAll(all) } }
    val missed = remember(all) { mutableStateListOf<String>() }
    var flipped by remember(all) { mutableStateOf(false) }
    // Each time a question comes round again it starts fresh.
    var seen by remember(all) { mutableIntStateOf(0) }
    val qstate = remember(all, seen) { QState() }
    var done by remember(all) { mutableIntStateOf(0) }

    // Full screen: just the card and the buttons (back or ✕ brings the options back).
    var full by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = full) { full = false }

    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (full) {
            val total = all.size.coerceAtLeast(1)
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "✕", color = Paper, fontSize = 20.sp,
                    modifier = Modifier.clip(CircleShape).clickable { full = false }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
                Text("${pile.size} left · $done known", style = Label, modifier = Modifier.weight(1f))
                if (missed.isNotEmpty()) Text("${missed.size} to review", color = Bad, fontSize = 12.sp)
            }
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(CardHigh)) {
                Box(Modifier.fillMaxWidth(done.toFloat() / total).height(4.dp).clip(RoundedCornerShape(50)).background(Good))
            }
        }
        if (!full) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (decks.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    decks.sortedBy { it.created }.forEach { d ->
                        Chip(d.title.substringBefore(':').ifBlank { d.title }, d.id in chosen) {
                            onlyMissed = null
                            chosen = if (d.id in chosen) (chosen - d.id).ifEmpty { chosen } else chosen + d.id
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // At least one kind stays on.
                Chip("🃏 Terms", terms) { if (!terms || others(1) > 0) { onlyMissed = null; terms = !terms } }
                Chip("⚖️ Mix-ups", mixes) { if (!mixes || others(1) > 0) { onlyMissed = null; mixes = !mixes } }
                Chip("🎯 Outcomes", outcomes) { if (!outcomes || others(1) > 0) { onlyMissed = null; outcomes = !outcomes } }
                Chip("❓ Questions", questions) { if (!questions || others(1) > 0) { onlyMissed = null; questions = !questions } }
                Chip("🔀 Shuffle", shuffle) { shuffle = !shuffle }
            }
            // How far through the pile.
            val total = all.size.coerceAtLeast(1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${pile.size} left · $done known", style = Label, modifier = Modifier.weight(1f))
                if (missed.isNotEmpty()) Text("${missed.size} to review  ", color = Bad, fontSize = 12.sp)
                Text(
                    "⛶ Full screen", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Gold).clickable { full = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(CardHigh)) {
                Box(Modifier.fillMaxWidth(done.toFloat() / total).height(5.dp).clip(RoundedCornerShape(50)).background(Good))
            }
        }

        val card = pile.firstOrNull()
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
        val tall = maxHeight - 32.dp
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (card == null) {
                Spacer(Modifier.height(24.dp))
                Text(if (all.isEmpty()) "Nothing to cram here yet." else "🎉 Pile cleared!", color = Paper, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = Mincho)
                if (all.isNotEmpty()) Text(
                    "${all.size} cards, ${missed.size} needed another look. Run the ones you missed again now, and once more before the exam.",
                    color = Soft, fontSize = 15.sp, lineHeight = 21.sp,
                )
                if (missed.isNotEmpty()) BigButton("🔁 Again with the ${missed.size} I missed", {
                    onlyMissed = missed.toSet()
                    round++
                }, Modifier.fillMaxWidth(), color = Seal, textColor = Paper)
                GhostButton("Start the whole pile over", {
                    onlyMissed = null
                    round++
                }, Modifier.fillMaxWidth(), color = LearnColor)
                return@Column
            }
            if (card is Cram.QCard) {
                val where = listOf(card.deck.title.substringBefore(':'), card.section.substringBefore(' ')).filter { it.isNotBlank() }.joinToString(" · ")
                Text("❓ $where", style = Label)
                QuestionCard(card.q, qstate) { ok -> Stats.award(if (ok) 3 else 1) }
            } else {
                CramCardView(card, flipped, if (full) tall else 260.dp) { flipped = !flipped }
            }
        }

        }

        // Grade it.
        if (card != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Card)
                    .navigationBarsPadding()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (card is Cram.QCard) {
                    val right = card.q.isRight(qstate.picked)
                    BigButton(
                        if (!qstate.checked) "Answer it above" else if (right) "✓ Next" else "😕 Next (it'll come back)", {
                            pile.removeAt(0)
                            if (right) done++ else {
                                if (card.id !in missed) missed.add(card.id)
                                pile.add(minOf(4, pile.size), card)
                            }
                            seen++
                        }, Modifier.weight(1f), color = if (!qstate.checked) CardHigh else if (right) Good else Seal,
                        textColor = if (right) Ink else Paper, enabled = qstate.checked,
                    )
                } else if (!flipped) {
                    BigButton("Show answer", { flipped = true }, Modifier.weight(1f), color = LearnColor, textColor = Ink)
                } else {
                    BigButton("😕 Again", {
                        if (card.id !in missed) missed.add(card.id)
                        pile.removeAt(0)
                        pile.add(minOf(4, pile.size), card)
                        flipped = false
                        seen++
                    }, Modifier.weight(1f), color = Seal, textColor = Paper)
                    BigButton("✓ Got it", {
                        pile.removeAt(0)
                        done++
                        Stats.award(2)
                        flipped = false
                        seen++
                    }, Modifier.weight(1f), color = Good, textColor = Ink)
                }
            }
        }
    }
    if (full) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) { body() }
    } else {
        Screen("Cram", subtitle = "Fast recall across chapters") { body() }
    }
}

/** The card: a question on the front, the answer on the back (tap to flip). */
@Composable
private fun CramCardView(card: Cram.Card, flipped: Boolean, minHeight: androidx.compose.ui.unit.Dp, onFlip: () -> Unit) {
    val turn by animateFloatAsState(if (flipped) 180f else 0f, tween(320), label = "flip")
    val back = turn > 90f
    val accent = when (card) {
        is Cram.TermCard -> termColor(card.term.term)
        is Cram.MixCard -> Gold
        is Cram.OutcomeCard -> LearnColor
        is Cram.QCard -> QuizColor
    }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer {
                rotationY = turn
                cameraDistance = 16f * density
            }
            .clip(shape)
            .background(Card)
            .background(accent.copy(alpha = if (back) 0.08f else 0.04f))
            .border(1.5.dp, accent.copy(alpha = 0.5f), shape)
            .clickable(onClick = onFlip)
            .animateContentSize(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { if (back) rotationY = 180f }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val where = listOf(card.deck.title.substringBefore(':'), card.section.substringBefore(' ')).filter { it.isNotBlank() }.joinToString(" · ")
            Text(where, style = Label)
            when (card) {
                is Cram.TermCard -> if (!back) TermFront(card.term) else TermBack(card.term)
                is Cram.MixCard -> if (!back) {
                    Text("⚖️ Don't mix these up", color = Gold, fontWeight = FontWeight.Bold)
                    Text(card.a.term, color = termColor(card.a.term), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("vs", color = Faint, fontSize = 14.sp)
                    Text(card.b.term, color = termColor(card.b.term), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("Say what each one is, and how they differ. Then flip.", color = Faint, fontSize = 14.sp)
                } else {
                    MixSide(card.a)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    MixSide(card.b)
                }
                is Cram.OutcomeCard -> if (!back) {
                    Text("🎯 Learning outcome", color = LearnColor, fontWeight = FontWeight.Bold)
                    Text(card.o.text, color = Paper, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Answer it in your head (or out loud). Then flip.", color = Faint, fontSize = 14.sp)
                } else {
                    Text(card.o.text, color = Faint, fontSize = 14.sp, lineHeight = 19.sp)
                    val steps = card.o.steps.ifEmpty { fallbackSteps(card.o) }
                    steps.forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.size(24.dp).clip(CircleShape).background(LearnColor.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) { Text("${i + 1}", color = LearnColor, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp))
                            RichText(s, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp))
                        }
                    }
                    if (steps.isEmpty()) Text("(No answer saved for this one yet.)", color = Faint)
                }
                is Cram.QCard -> Text(card.q.prompt, color = Paper)
            }
            if (!back) {
                Spacer(Modifier.height(4.dp))
                Text("tap to flip ↻", color = Faint, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TermFront(t: Term) {
    Text("🃏 Key term", color = termColor(t.term), fontWeight = FontWeight.Bold)
    Text(t.term, color = termColor(t.term), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Text("What does it mean? Say it before you flip.", color = Faint, fontSize = 14.sp)
}

@Composable
private fun TermBack(t: Term) {
    Text(t.term, color = termColor(t.term), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(t.definition, color = Paper, fontSize = 18.sp, lineHeight = 26.sp)
    Text("📖 Book definition", color = Faint, fontSize = 11.sp)
    if (t.mnemonic.isNotBlank()) Detail("🧠 Memory trick", t.mnemonic, Gold)
    if (t.example.isNotBlank()) Detail("💡 Example", t.example, LearnColor)
}

@Composable
private fun MixSide(t: Term) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(t.term, color = termColor(t.term), fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(t.definition, color = Paper, fontSize = 16.sp, lineHeight = 23.sp)
        if (t.mnemonic.isNotBlank()) Text("🧠 " + t.mnemonic, color = Gold, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
