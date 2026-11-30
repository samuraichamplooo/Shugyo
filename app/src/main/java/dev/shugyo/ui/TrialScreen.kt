package dev.shugyo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.build.BookOutline
import dev.shugyo.data.Question
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.data.Term
import dev.shugyo.data.Trials
import dev.shugyo.data.shuffledChoices
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures

/** One thing to answer in a trial: a key term to recall, or a concept question. */
private sealed interface TrialItem {
    val key: String

    data class Recall(val term: Term) : TrialItem {
        override val key get() = "t:" + term.id
    }

    data class Ask(val q: Question) : TrialItem {
        override val key get() = "q:" + q.id
    }
}

/**
 * A Section Trial: the section's Gatekeeper tests every key term (typed from memory) and every concept.
 * Each right answer is a hit; anything you miss comes back at the end until you get it right, so you
 * can't clear the gate without understanding the whole section. First-try score of 80%+ earns the seal.
 */
@Composable
fun TrialScreen(deckId: String, section: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val number = BookOutline.numberOf(section).ifEmpty { section }
    val first = deck.objectives.firstOrNull { it.section == section }
    val keeper = remember(deck.id, section) {
        Creatures.forKey(deck, "gate:$section", first?.id.orEmpty()).let { it.copy(name = "Gatekeeper " + it.name) }
    }
    val partner = if (Creatures.hasPartner()) Creatures.partner() else null
    val p = Store.progress(deck.id)

    // The run: a queue (misses are added to the end again), what was right first time, what's mastered.
    val queue = remember(section) { mutableStateListOf<TrialItem>() }
    val firstTry = remember(section) { mutableStateMapOf<String, Boolean>() }
    val mastered = remember(section) { mutableStateMapOf<String, Boolean>() }
    var started by remember(section) { mutableStateOf(false) }
    var at by remember(section) { mutableIntStateOf(0) }
    var hits by remember(section) { mutableIntStateOf(0) }
    var hurt by remember(section) { mutableIntStateOf(0) }
    var unique by remember(section) { mutableIntStateOf(0) }
    var termCount by remember(section) { mutableIntStateOf(0) }
    var saved by remember(section) { mutableStateOf(false) }
    val best = remember(section, saved) { Trials.best(deck.id, section) }

    fun start() {
        val plan = Trials.plan(deck, section)
        queue.clear()
        queue.addAll(plan.terms.map { TrialItem.Recall(it) })
        queue.addAll(plan.questions.map { TrialItem.Ask(it) })
        firstTry.clear()
        mastered.clear()
        unique = queue.size
        termCount = plan.terms.size
        at = 0
        hits = 0
        hurt = 0
        saved = false
        started = true
    }

    fun answered(item: TrialItem, ok: Boolean) {
        if (item.key !in firstTry) firstTry[item.key] = ok
        if (item is TrialItem.Ask) {
            val id = item.q.id
            if (ok) p.qRight[id] = (p.qRight[id] ?: 0) + 1 else p.qWrong[id] = (p.qWrong[id] ?: 0) + 1
            Store.progressChanged(deck.id)
        }
        if (ok) {
            mastered[item.key] = true
            hits++
        } else {
            hurt++
            // It comes back at the end (a question with its choices reshuffled).
            queue.add(if (item is TrialItem.Ask) TrialItem.Ask(item.q.shuffledChoices()) else item)
        }
    }

    val done = started && at >= queue.size
    val score = if (unique == 0) 0 else firstTry.values.count { it } * 100 / unique
    if (done && !saved) {
        saved = true
        Trials.save(deck.id, section, score)
        Stats.award(firstTry.values.count { it } * 4 + if (score >= Trials.CLEAR) 60 else 0)
    }
    val hp by animateFloatAsState(if (unique == 0) 1f else 1f - mastered.size.toFloat() / unique, tween(500), label = "hp")

    Screen("Section Trial · $number", subtitle = section.substringAfter(' ')) {
        // The duel.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (partner != null) CreatureView(partner.first, Modifier.size(64.dp), stage = partner.second, attackKey = hits, hitKey = hurt)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(keeper.name, color = Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Bar(hp, if (hp < 0.25f) Bad else BattleColor, height = 8.dp)
                if (started && !done) {
                    Text(
                        "${mastered.size} of $unique down" + if (queue.size > unique) " · ${queue.size - at} to go" else "",
                        color = Faint, fontSize = 11.sp,
                    )
                }
            }
            CreatureView(keeper, Modifier.size(70.dp), stage = 2, faceLeft = true, hitKey = hits, attackKey = hurt, fainted = done)
        }

        when {
            !started -> TrialIntro(deck.objectives.count { it.section == section }, Trials.plan(deck, section), best, Modifier.weight(1f)) { start() }
            done -> TrialDone(score, firstTry, queue.distinctBy { it.key }, best, Modifier.weight(1f), onAgain = { start() }) { Nav.back() }
            else -> {
                AnimatedContent(
                    targetState = at,
                    transitionSpec = {
                        val enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 8 } +
                            fadeIn(tween(200, delayMillis = 80, easing = LinearOutSlowInEasing))
                        val exit = slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 8 } +
                            fadeOut(tween(80, easing = FastOutLinearInEasing))
                        (enter togetherWith exit).using(SizeTransform(clip = false))
                    },
                    modifier = Modifier.weight(1f),
                    label = "trial",
                ) { i ->
                    val item = queue.getOrNull(i)
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val retry = item != null && item.key in firstTry
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(if (item is TrialItem.Recall) "Part 1 · Key-term recall" else "Part 2 · Concept check", if (item is TrialItem.Recall) CardsColor else QuizColor)
                            if (retry) Pill("Again: you missed this one", Gold)
                        }
                        when (item) {
                            is TrialItem.Recall -> RecallCard(item.term, deck.terms, onAnswer = { ok -> answered(item, ok) }) { at++ }
                            is TrialItem.Ask -> AskCard(item.q, onAnswer = { ok -> answered(item, ok) }) { at++ }
                            null -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrialIntro(objectives: Int, plan: Trials.Plan, best: Trials.Best?, modifier: Modifier, onStart: () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InkCard(Modifier.fillMaxWidth(), border = BattleColor.copy(alpha = 0.45f)) {
            Text("Prove you know this whole section", color = Paper, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            Text("⚔️ Part 1 · Key-term recall: ${plan.terms.size} terms. You see the definition and type the term from memory (small typos are fine).", color = Soft, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Text("⚔️ Part 2 · Concept check: ${plan.questions.size} questions covering all $objectives objectives and every key term, from recall to scenarios.", color = Soft, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Text("Anything you miss comes back at the end until you get it right. Score ${Trials.CLEAR}%+ on the first try to earn the section's seal.", color = Faint, fontSize = 13.sp)
            best?.let {
                Spacer(Modifier.height(8.dp))
                Text(if (it.cleared) "🏅 Cleared · best ${it.percent}%" else "Best so far: ${it.percent}%", color = if (it.cleared) Good else Gold, fontSize = 13.sp)
            }
        }
        BigButton("⚔️ Begin the trial", onStart, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink, enabled = plan.terms.isNotEmpty() || plan.questions.isNotEmpty())
        if (plan.terms.isEmpty() && plan.questions.isEmpty()) {
            Text("This section has no key terms or questions yet. Run the deep check on the set first.", color = Faint, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RecallCard(t: Term, all: List<Term>, onAnswer: (Boolean) -> Unit, onNext: () -> Unit) {
    var typed by remember(t.id) { mutableStateOf("") }
    var result by remember(t.id) { mutableStateOf<Boolean?>(null) }
    fun check(gaveUp: Boolean = false) {
        if (result != null) return
        val ok = !gaveUp && Trials.matches(t, typed, all)
        result = ok
        onAnswer(ok)
    }
    InkCard(Modifier.fillMaxWidth()) {
        Text("Which key term is this?", color = Faint, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        RichText(t.definition, color = Paper)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = typed,
            onValueChange = { if (result == null) typed = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Type the term…", color = Faint) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { if (typed.isNotBlank()) check() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = CardsColor, unfocusedBorderColor = Line, cursorColor = CardsColor,
            ),
        )
        when (result) {
            true -> {
                Spacer(Modifier.height(10.dp))
                Text("✓ ${t.term}", color = Good, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (t.example.isNotBlank()) Text(t.example, color = Soft, fontSize = 14.sp)
            }
            false -> {
                Spacer(Modifier.height(10.dp))
                Text("It's: ${t.term}", color = Bad, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (t.simple.isNotBlank()) Detail("In plain words", t.simple, CardsColor)
                if (t.mnemonic.isNotBlank()) Detail("Remember it", t.mnemonic, Gold)
                Text("It'll come back at the end.", color = Faint, fontSize = 12.sp)
            }
            null -> {}
        }
    }
    if (result == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Show me", { check(gaveUp = true) }, Modifier.weight(1f))
            BigButton("Check", { check() }, Modifier.weight(2f), color = CardsColor, textColor = Ink, enabled = typed.isNotBlank())
        }
    } else {
        BigButton("Next →", onNext, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink)
    }
}

@Composable
private fun AskCard(q: Question, onAnswer: (Boolean) -> Unit, onNext: () -> Unit) {
    val st = remember(q) { QState() }
    QuestionCard(q, st) { ok -> onAnswer(ok) }
    if (st.checked) BigButton("Next →", onNext, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink)
}

@Composable
private fun TrialDone(
    score: Int,
    firstTry: Map<String, Boolean>,
    items: List<TrialItem>,
    best: Trials.Best?,
    modifier: Modifier,
    onAgain: () -> Unit,
    onLeave: () -> Unit,
) {
    val cleared = score >= Trials.CLEAR
    val missed = items.filter { firstTry[it.key] == false }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InkCard(Modifier.fillMaxWidth(), border = (if (cleared) Good else Gold).copy(alpha = 0.5f)) {
            Text(if (cleared) "🏅 Section cleared!" else "Gate passed. The seal needs ${Trials.CLEAR}%.", color = if (cleared) Good else Paper, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$score%", color = Paper, fontWeight = FontWeight.Black, fontSize = 42.sp)
                Spacer(Modifier.width(8.dp))
                Text("right on the first try", color = Faint, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            Text("You got every one right in the end. That's the whole section.", color = Soft, fontSize = 14.sp)
            best?.let { if (it.percent > score) Text("Your best: ${it.percent}%", color = Faint, fontSize = 13.sp) }
        }
        if (missed.isNotEmpty()) {
            SectionLabel("Took more than one try (${missed.size})")
            missed.forEach { it ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Card, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    when (it) {
                        is TrialItem.Recall -> Column {
                            Text(it.term.term, color = Paper, fontWeight = FontWeight.SemiBold)
                            Text(it.term.definition, color = Faint, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        is TrialItem.Ask -> Column {
                            Text(it.q.prompt, color = Paper, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text("✓ " + it.q.answer.mapNotNull { a -> it.q.choices.getOrNull(a) }.joinToString(" · "), color = Good, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Back to the journey", onLeave, Modifier.weight(1f))
            BigButton("Try again", onAgain, Modifier.weight(1f), color = BattleColor, textColor = Ink)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}
