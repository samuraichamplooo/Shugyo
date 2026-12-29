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
import dev.shugyo.data.Trials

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
    // A built-in nursing drill (drug endings, antidotes, labs…): just its cards, no chapter options.
    val ref = remember(deckId) { dev.shugyo.data.NursingRef.deck(deckId) }
    var terms by remember { mutableStateOf(true) }
    var mixes by remember { mutableStateOf(ref == null) }
    var outcomes by remember { mutableStateOf(ref == null) }
    var questions by remember { mutableStateOf(ref == null) }
    var nursing by remember { mutableStateOf(true) }
    fun others(n: Int) = listOf(terms, mixes, outcomes, questions, nursing).count { it } - n
    var shuffle by remember { mutableStateOf(false) }
    // The full chapter, or just the essentials (each objective with the terms it uses; a question a section).
    var essentials by remember { mutableStateOf(false) }
    // How to answer, like Quizlet: flip, multiple choice, or write it. Choice can ask for the term or the meaning.
    // Any mix of 0 flip, 1 choice, 2 write: the cards take turns among the ones on.
    var modes by remember { mutableStateOf(setOf(0)) }
    fun toggleMode(m: Int) {
        modes = if (m in modes) (modes - m).ifEmpty { modes } else modes + m
    }
    var answerWith by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }
    var onlyMissed by remember { mutableStateOf<Set<String>?>(null) }
    val sets = if (ref != null) listOf(ref) else decks.filter { it.id in chosen }.sortedBy { it.created }
    val sizes = remember(sets, terms, mixes, outcomes, questions, nursing) {
        Cram.build(sets, terms, mixes, outcomes, false, 0, questions, false, nursing).size to
            Cram.build(sets, terms, mixes, outcomes, false, 0, questions, true, nursing).size
    }
    val hasNursing = sets.any { it.drugs.isNotEmpty() || it.conditions.isNotEmpty() }
    val all = remember(sets, terms, mixes, outcomes, questions, nursing, shuffle, round, essentials) {
        Cram.build(sets, terms, mixes, outcomes, shuffle, round, questions, essentials, nursing).let { list -> onlyMissed?.let { m -> list.filter { it.id in m } } ?: list }
    }
    val pile = remember(all) { mutableStateListOf<Cram.Card>().apply { addAll(all) } }
    val missed = remember(all) { mutableStateListOf<String>() }
    var flipped by remember(all) { mutableStateOf(false) }
    // Each time a question comes round again it starts fresh.
    var seen by remember(all) { mutableIntStateOf(0) }
    val qstate = remember(all, seen) { QState() }
    var result by remember(all, seen) { mutableStateOf<Boolean?>(null) }
    // A key term tapped on a card, and its set (to show what it means).
    var tapped by remember { mutableStateOf<Pair<dev.shugyo.data.Deck, Tapped>?>(null) }
    tapped?.let { (d, t) -> TermDialog(d, t) { tapped = null } }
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
            if (ref == null && decks.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    decks.sortedBy { it.created }.forEach { d ->
                        Chip(d.title.substringBefore(':').ifBlank { d.title }, d.id in chosen) {
                            onlyMissed = null
                            chosen = if (d.id in chosen) (chosen - d.id).ifEmpty { chosen } else chosen + d.id
                        }
                    }
                }
            }
            if (ref == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // About 20 seconds a card.
                Chip("📚 Full · ${sizes.first} · ~${(sizes.first + 2) / 3} min", !essentials) { onlyMissed = null; essentials = false }
                Chip("⚡ Essentials · ${sizes.second} · ~${(sizes.second + 1) / 2} min", essentials) { onlyMissed = null; essentials = true }
            }
            if (ref == null && essentials) Text(
                "Every objective and every key term, in fewer cards: each objective is a fill-in-the-blanks that blanks its own key terms; terms it doesn't cover get their own card.",
                color = Faint, fontSize = 12.sp, lineHeight = 16.sp,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // At least one kind stays on.
                if (ref == null) {
                    Chip("🃏 Terms", terms) { if (!terms || others(1) > 0) { onlyMissed = null; terms = !terms } }
                    Chip("⚖️ Mix-ups", mixes) { if (!mixes || others(1) > 0) { onlyMissed = null; mixes = !mixes } }
                    Chip("🎯 Outcomes", outcomes) { if (!outcomes || others(1) > 0) { onlyMissed = null; outcomes = !outcomes } }
                    Chip("❓ Questions", questions) { if (!questions || others(1) > 0) { onlyMissed = null; questions = !questions } }
                    if (hasNursing) Chip("💊 Drugs & diseases", nursing) { if (!nursing || others(1) > 0) { onlyMissed = null; nursing = !nursing } }
                }
                Chip("🔀 Shuffle", shuffle) { shuffle = !shuffle }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("↻ Flip", 0 in modes) { toggleMode(0); seen++ }
                Chip("🔘 Choice", 1 in modes) { toggleMode(1); seen++ }
                Chip("⌨️ Write", 2 in modes) { toggleMode(2); seen++ }
                Chip("🎲 All", modes.size == 3) { modes = if (modes.size == 3) setOf(0) else setOf(0, 1, 2); seen++ }
                if (1 in modes) {
                    Chip("Answer: term", answerWith == 0) { answerWith = 0; seen++ }
                    Chip("Answer: meaning", answerWith == 1) { answerWith = 1; seen++ }
                }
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
        // This card's way of answering: the modes that are on, in turn (cards that can't be asked that way flip).
        val mode = modes.sorted().let { list -> list[seen.mod(list.size)] }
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
                val where = whereOf(card)
                Text("❓ $where", style = Label)
                QuestionCard(card.q, qstate) { ok -> Stats.award(if (ok) 3 else 1) }
            } else if (card is Cram.InfoCard && askable(card, mode)) {
                AskInfo(card, "${card.id}:$seen", if (full) tall else 0.dp, result) { ok ->
                    if (result == null) Fx.answer(ok)
                    result = ok
                }
            } else if (card is Cram.OutcomeCard && askable(card, mode)) {
                Text("🎯 Learning objective · fill the blanks", color = LearnColor, fontWeight = FontWeight.Bold)
                OutcomeBlanksCard(card.deck, card.o, "${card.id}:$seen") { first ->
                    if (result == null) {
                        Fx.answer(first)
                        result = first
                    }
                }
            } else if (askable(card, mode)) {
                AskTerm(card, mode, answerWith, "${card.id}:$seen:$mode:$answerWith", if (full) tall else 0.dp, result) { ok ->
                    if (result == null) Fx.answer(ok)
                    result = ok
                }
            } else {
                CramCardView(card, flipped, if (full) tall else 260.dp, { t -> tapped = card.deck to t }) { flipped = !flipped }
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
                if (card is Cram.QCard || askable(card, mode)) {
                    val answered = if (card is Cram.QCard) qstate.checked else result != null
                    val right = if (card is Cram.QCard) card.q.isRight(qstate.picked) else result == true
                    BigButton(
                        if (!answered) "Answer it above" else if (right) "✓ Next" else "😕 Next (it'll come back)", {
                            pile.removeAt(0)
                            if (right) done++ else {
                                if (card.id !in missed) missed.add(card.id)
                                pile.add(minOf(4, pile.size), card)
                            }
                            seen++
                        }, Modifier.weight(1f), color = if (!answered) CardHigh else if (right) Good else Seal,
                        textColor = if (right) Ink else Paper, enabled = answered,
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
        Screen(ref?.title ?: "Cram", subtitle = if (ref != null) "Flip it, pick it or write it" else "Fast recall across chapters") { body() }
    }
}

/** The card: a question on the front, the answer on the back (tap to flip). */
@Composable
private fun CramCardView(card: Cram.Card, flipped: Boolean, minHeight: androidx.compose.ui.unit.Dp, onTap: (Tapped) -> Unit, onFlip: () -> Unit) {
    val turn by animateFloatAsState(if (flipped) 180f else 0f, tween(320), label = "flip")
    val back = turn > 90f
    val accent = when (card) {
        is Cram.TermCard -> termColor(card.term.term)
        is Cram.MixCard -> Gold
        is Cram.OutcomeCard -> LearnColor
        is Cram.QCard -> QuizColor
        is Cram.InfoCard -> if (card.drug != null) Gold else BattleColor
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
            val where = whereOf(card)
            Text(where, style = Label)
            when (card) {
                is Cram.TermCard -> {
                    val drill = dev.shugyo.data.NursingRef.drills.firstOrNull { it.id == card.deck.id }
                    if (!back) TermFront(card.term, drill?.let { "${it.back}? Say it before you flip." }) else TermBack(card.term, drill != null)
                }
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
                    LinkedText(
                        card.deck, card.o.text, Paper,
                        MaterialTheme.typography.bodyLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
                        onTap = onTap,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Answer it in your head (or out loud). Then flip. Tap a colored word to see what it means.", color = Faint, fontSize = 14.sp)
                } else {
                    LinkedText(card.deck, card.o.text, Faint, MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp), onTap = onTap)
                    val steps = card.o.steps.ifEmpty { fallbackSteps(card.o) }
                    steps.forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.size(24.dp).clip(CircleShape).background(LearnColor.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) { Text("${i + 1}", color = LearnColor, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp))
                            LinkedText(
                                card.deck, s, Paper, MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
                                preferred = card.deck.termsFor(card.o).map { it.id }, onTap = onTap,
                            )
                        }
                    }
                    if (steps.isEmpty()) Text("(No answer saved for this one yet.)", color = Faint)
                    Spacer(Modifier.height(2.dp))
                    TermChips(remember(card.id) { Cram.pertinent(card.deck, card.o) }, onTap)
                }
                is Cram.QCard -> Text(card.q.prompt, color = Paper)
                is Cram.InfoCard -> if (!back) {
                    Text(if (card.drug != null) "💊 Drug card" else "🏥 Condition", color = if (card.drug != null) Gold else BattleColor, fontWeight = FontWeight.Bold)
                    Text(card.name, color = termColor(card.name), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (card.drug != null) "Say its class, how it works, the big side effects, and what the nurse checks. Then flip."
                        else "Say what goes wrong, the signs, and the nursing priorities. Then flip.",
                        color = Faint, fontSize = 14.sp,
                    )
                } else {
                    Text(card.name, color = termColor(card.name), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    card.fields.forEach { (label, text) -> Detail(label, text, if (card.drug != null) Gold else BattleColor) }
                }
            }
            if (!back) {
                Spacer(Modifier.height(4.dp))
                Text("tap to flip ↻", color = Faint, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TermFront(t: Term, prompt: String? = null) {
    Text("🃏 Key term", color = termColor(t.term), fontWeight = FontWeight.Bold)
    Text(t.term, color = termColor(t.term), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Text(prompt ?: "What does it mean? Say it before you flip.", color = Faint, fontSize = 14.sp)
}

/** Where a card comes from: the chapter and section (a drill's own section in full). */
private fun whereOf(card: Cram.Card): String =
    if (dev.shugyo.data.NursingRef.isRef(card.deck.id)) listOf(card.deck.title, card.section).joinToString(" · ")
    else listOf(card.deck.title.substringBefore(':'), card.section.substringBefore(' ')).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun TermBack(t: Term, ref: Boolean = false) {
    Text(t.term, color = termColor(t.term), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(t.definition, color = Paper, fontSize = 18.sp, lineHeight = 26.sp)
    Text(if (ref) "📋 Typical textbook values: follow your program's and facility's" else "📖 Book definition", color = Faint, fontSize = 11.sp)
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

/** Whether a card is asked in this answer mode (otherwise it's a flip card: outcomes always are). */
private val blankable = HashMap<String, Boolean>()

private fun askable(card: Cram.Card, mode: Int): Boolean = when (card) {
    // Choice: a drug's class, or which condition matches its signs (when there are enough to choose from).
    is Cram.InfoCard -> mode == 1 && infoChoices(card) != null
    // A learning objective becomes fill-in-the-blanks (its steps with the key words blanked).
    is Cram.OutcomeCard -> (mode != 0 || card.blanks) && synchronized(blankable) {
        blankable.getOrPut(card.id + card.o.steps.size) {
            dev.shugyo.data.Cloze.forOutcome(card.deck, card.o, card.o.steps.ifEmpty { fallbackSteps(card.o) }) != null
        }
    }
    is Cram.TermCard -> mode == 2 || (mode == 1 && Cram.others(card.term, card.deck, card.section).size >= 2)
    is Cram.MixCard -> mode != 0
    else -> false
}

/**
 * A key term (or a mix-up pair) asked Quizlet-style: pick the right one of a few look-alikes, or type the
 * term from its meaning (small typos are fine; "I was right" overrides a miss).
 */
@Composable
private fun AskTerm(card: Cram.Card, mode: Int, answerWith: Int, key: String, minHeight: androidx.compose.ui.unit.Dp, result: Boolean?, onResult: (Boolean) -> Unit) {
    val asked = remember(key) {
        val rnd = kotlin.random.Random(key.hashCode())
        when (card) {
            is Cram.TermCard -> card.term to (Cram.others(card.term, card.deck, card.section) + card.term).shuffled(rnd)
            is Cram.MixCard -> (if (rnd.nextBoolean()) card.a else card.b) to listOf(card.a, card.b).shuffled(rnd)
            else -> null
        }
    } ?: return
    val (t, options) = asked
    // The meaning is shown and the term is the answer, except "Answer: meaning" in multiple choice.
    val showMeaning = mode == 2 || card is Cram.MixCard || answerWith == 0
    var picked by remember(key) { mutableIntStateOf(-1) }
    var typed by remember(key) { mutableStateOf("") }
    var hint by remember(key) { mutableStateOf(false) }
    val accent = termColor(t.term)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(Card)
            .background(accent.copy(alpha = 0.04f))
            .border(1.5.dp, accent.copy(alpha = 0.5f), shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val where = whereOf(card)
        Text(where, style = Label)
        Text(
            when {
                card is Cram.MixCard -> "⚖️ Which one is this?"
                mode == 2 -> "⌨️ Write the term"
                showMeaning -> "🔘 Which term means…"
                else -> "🔘 What does it mean?"
            },
            color = if (card is Cram.MixCard) Gold else accent, fontWeight = FontWeight.Bold,
        )
        if (showMeaning) RichText(t.definition, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 27.sp))
        else Text(t.term, color = accent, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        if (mode == 1 || (card is Cram.MixCard && mode != 2)) {
            options.forEachIndexed { i, o ->
                ChoiceRow(
                    text = if (showMeaning) o.term else o.definition,
                    multi = false, picked = i == picked, checked = result != null, right = o.id == t.id,
                ) {
                    if (result == null) {
                        picked = i
                        onResult(o.id == t.id)
                    }
                }
            }
        } else {
            if (hint && result == null) Text(Trials.letterHint(t), color = CardsColor, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 1.sp)
            val others = if (card is Cram.MixCard) listOf(card.a, card.b) else card.deck.terms
            androidx.compose.material3.OutlinedTextField(
                value = typed,
                onValueChange = { if (result == null) typed = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Type the term…", color = Faint) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done, autoCorrectEnabled = false,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    if (typed.isNotBlank() && result == null) onResult(Trials.matches(t, typed, others))
                }),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = accent, unfocusedBorderColor = Line, cursorColor = accent,
                ),
            )
            if (result == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hint) GhostButton("Hint", { hint = true }, Modifier.weight(1f))
                GhostButton("Don't know", { onResult(false) }, Modifier.weight(1f))
                BigButton("Check", { onResult(Trials.matches(t, typed, others)) }, Modifier.weight(1.4f), color = accent, textColor = Ink, enabled = typed.isNotBlank())
            }
        }
        // The answer, once it's in.
        if (result != null) {
            Spacer(Modifier.height(4.dp))
            Text(if (result) "✓ Right!" else "✗ Not quite. It's:", color = if (result) Good else Bad, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(t.term, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(t.definition, color = Soft, fontSize = 15.sp, lineHeight = 21.sp)
            if (t.mnemonic.isNotBlank()) Text("🧠 " + t.mnemonic, color = Gold, fontSize = 13.sp, lineHeight = 18.sp)
            if (card is Cram.MixCard) {
                val other = if (t.id == card.a.id) card.b else card.a
                Text("vs ${other.term}: ${other.definition}", color = Faint, fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (!result && mode == 2 && typed.isNotBlank()) GhostButton("I was right ✓", { onResult(true) }, Modifier.fillMaxWidth(), color = Good)
        }
    }
}

/** For a drug: (its class, other classes); for a condition: (its name, other conditions). Null if too few. */
private fun infoChoices(card: Cram.InfoCard): Pair<String, List<String>>? {
    fun n(x: String) = x.lowercase().trim()
    return if (card.drug != null) {
        val right = card.drug.drugClass.takeIf { it.isNotBlank() } ?: return null
        val others = card.deck.drugs.map { it.drugClass }.filter { it.isNotBlank() && n(it) != n(right) }.distinctBy { n(it) }
        if (others.size < 2) null else right to others
    } else {
        val c = card.cond ?: return null
        if (c.signs.isBlank()) return null
        val others = card.deck.conditions.filter { it.id != c.id }.map { it.name }.distinctBy { n(it) }
        if (others.size < 2) null else c.name to others
    }
}

/** A drug or condition card asked as multiple choice: the drug's class, or the condition from its signs. */
@Composable
private fun AskInfo(card: Cram.InfoCard, key: String, minHeight: androidx.compose.ui.unit.Dp, result: Boolean?, onResult: (Boolean) -> Unit) {
    val (right, others) = infoChoices(card) ?: return
    val options = remember(key) { (others.shuffled(kotlin.random.Random(key.hashCode())).take(3) + right).shuffled(kotlin.random.Random(key.hashCode() + 1)) }
    var picked by remember(key) { mutableIntStateOf(-1) }
    val accent = if (card.drug != null) Gold else BattleColor
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(Card)
            .border(1.5.dp, accent.copy(alpha = 0.5f), shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(whereOf(card), style = Label)
        if (card.drug != null) {
            Text("💊 What class is it?", color = accent, fontWeight = FontWeight.Bold)
            Text(card.name, color = termColor(card.name), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        } else {
            Text("🏥 Which condition is this?", color = accent, fontWeight = FontWeight.Bold)
            Text(card.cond!!.signs, color = Paper, fontSize = 17.sp, lineHeight = 24.sp)
        }
        options.forEachIndexed { i, o ->
            ChoiceRow(text = o, multi = false, picked = i == picked, checked = result != null, right = o == right) {
                if (result == null) {
                    picked = i
                    onResult(o == right)
                }
            }
        }
        if (result != null) {
            Text(if (result) "✓ Right!" else "✗ It's: $right", color = if (result) Good else Bad, fontWeight = FontWeight.Bold)
            Text(card.name, color = termColor(card.name), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            card.fields.forEach { (label, text) -> Detail(label, text, accent) }
        }
    }
}
