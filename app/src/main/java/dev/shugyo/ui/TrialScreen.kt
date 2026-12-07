package dev.shugyo.ui

import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import dev.shugyo.data.Prefs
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

    data class Recall(val r: Trials.Recall) : TrialItem {
        override val key get() = "t:" + r.term.id
    }

    data class Ask(val q: Question) : TrialItem {
        override val key get() = "q:" + q.id
    }

    /** A surprise minigame round partway through: it doesn't count toward the score. */
    data class Play(val game: Game) : TrialItem {
        override val key get() = "g:" + game.name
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
        Creatures.gatekeeper(deck, section, first?.id.orEmpty()).let { it.copy(name = "Gatekeeper " + it.name) }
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
    var runId by remember(section) { mutableIntStateOf(0) }
    // The Gatekeeper's HP is the whole section; yours is the misses you can make and still earn the seal.
    val bout = remember(section, runId) {
        val need = (unique * 8 + 9) / 10
        Bout(partner, keeper, 2, "Gatekeeper · $number", unique * 10, (unique - need + 1) * 10, FoeKind.GATEKEEPER)
    }
    LaunchedEffect(runId) { if (runId > 0) bout.intro() }

    val settings = Prefs.settings.collectAsState().value
    val style = settings.trialStyle
    val length = settings.trialLength.coerceIn(0, Trials.FULL)
    // Pressure mode: each item's time, and when it came up.
    var shownAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(at, runId) { shownAt = android.os.SystemClock.uptimeMillis() }
    fun secondsFor(item: TrialItem): Int = if (!settings.pressure) 0 else when (item) {
        is TrialItem.Recall -> Pressure.seconds(item.r.term.definition + item.r.term.term, item.r.choices, item.r.format == Trials.Format.TYPE)
        is TrialItem.Ask -> Pressure.seconds(item.q.prompt, item.q.choices, false)
        is TrialItem.Play -> 0
    }
    val kit = remember(deck.id, section) { GameKit.forScope(deck, section = section) }
    fun start() {
        val plan = Trials.plan(deck, section, style, length, p)
        queue.clear()
        queue.addAll(plan.recalls.map { TrialItem.Recall(it) })
        queue.addAll(plan.questions.map { TrialItem.Ask(it) })
        firstTry.clear()
        mastered.clear()
        unique = queue.size
        termCount = plan.recalls.size
        // A surprise round somewhere in the middle of a longer trial.
        if (kit.usable && unique >= 6) queue.add(kotlin.random.Random.nextInt(unique / 3, unique * 2 / 3 + 1), TrialItem.Play(Game.entries.random()))
        at = 0
        hits = 0
        hurt = 0
        saved = false
        started = true
        runId++
    }

    fun answered(item: TrialItem, ok: Boolean) {
        val swift = ok && Pressure.swift(android.os.SystemClock.uptimeMillis() - shownAt, secondsFor(item))
        if (swift) Fx.pop("⚡ Swift strike!", Gold, center = true)
        if (item.key !in firstTry) firstTry[item.key] = ok
        if (item is TrialItem.Ask) {
            val id = item.q.id
            if (ok) p.qRight[id] = (p.qRight[id] ?: 0) + 1 else p.qWrong[id] = (p.qWrong[id] ?: 0) + 1
            Store.progressChanged(deck.id)
        }
        val term = when (item) {
            is TrialItem.Recall -> item.r.term.term
            is TrialItem.Ask -> deck.term(item.q.term)?.term.orEmpty()
            is TrialItem.Play -> ""
        }
        if (ok) {
            mastered[item.key] = true
            hits++
            bout.hit((unique - mastered.size) * 10, "−10", term, strong = swift)
        } else {
            bout.miss((bout.myHp - 10).coerceAtLeast(0), "−10", term)
            hurt++
            // It comes back at the end: a question with its choices reshuffled, a key term in a harder format.
            queue.add(
                when (item) {
                    is TrialItem.Ask -> TrialItem.Ask(item.q.shuffledChoices())
                    is TrialItem.Recall -> TrialItem.Recall(Trials.retry(item.r, deck.terms, section, style))
                    is TrialItem.Play -> item
                }
            )
        }
    }

    val done = started && at >= queue.size
    val score = if (unique == 0) 0 else firstTry.values.count { it } * 100 / unique
    if (done && !saved) {
        saved = true
        dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.TRIAL)
        Trials.save(deck.id, section, score, length)
        if (Trials.earnsSeal(score, length)) dev.shugyo.data.Goals.trialCleared()
        Stats.award(firstTry.values.count { it } * 4 + if (score >= Trials.CLEAR && length == Trials.FULL) 60 else 0)
    }
    val hp by animateFloatAsState(if (unique == 0) 1f else 1f - mastered.size.toFloat() / unique, tween(500), label = "hp")

    Screen("Section Trial · $number", subtitle = section.substringAfter(' ')) {
        // The duel: the battle stage while the trial runs.
        val playing = started && !done && queue.getOrNull(at) is TrialItem.Play
        if (playing) Unit else if (started && !done) BattleStage(bout, height = 204.dp) else Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (partner != null) CreatureView(partner.first, Modifier.size(64.dp), stage = partner.second, attackKey = hits, hitKey = hurt, cheerKey = hits)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(keeper.name, color = Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Bar(hp, if (hp < 0.25f) Bad else BattleColor, height = 8.dp)
                if (started && !done) {
                    Text(
                        "${mastered.size} of $unique down" + if (queue.count { it !is TrialItem.Play } > unique) " · ${queue.size - at} to go" else "",
                        color = Faint, fontSize = 11.sp,
                    )
                }
            }
            CreatureView(keeper, Modifier.size(70.dp), stage = 2, faceLeft = true, hitKey = hits, attackKey = hurt, fainted = done)
        }

        when {
            !started -> {
                val previews = remember(section, style) { Trials.lengths.indices.map { Trials.plan(deck, section, style, it, p) } }
                TrialIntro(deck.objectives.count { it.section == section }, previews, length, style, best, Modifier.weight(1f)) { start() }
            }
            done -> TrialDone(score, length, firstTry, queue.distinctBy { it.key }, best, Modifier.weight(1f), onAgain = { start() }) { Nav.back() }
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
                    if (item is TrialItem.Play) {
                        MiniGame(item.game, kit, keeper, Modifier.fillMaxSize().padding(horizontal = 8.dp), quick = true) { won, _ ->
                            if (won) {
                                bout.charge()
                                Fx.pop("🕹 Surprise round won! Special meter full", Gold, center = true)
                                Stats.award(15)
                            } else {
                                Stats.award(5)
                            }
                            at++
                        }
                        return@AnimatedContent
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val retry = item != null && item.key in firstTry
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(if (item is TrialItem.Recall) "Part 1 · Key terms" else "Part 2 · Concept check", if (item is TrialItem.Recall) CardsColor else QuizColor)
                            if (retry) Pill("Again: you missed this one", Gold)
                        }
                        when (item) {
                            is TrialItem.Recall -> RecallCard(item.r, deck.terms, style, secondsFor(item), onAnswer = { ok -> answered(item, ok) }) { at++ }
                            is TrialItem.Ask -> AskCard(item.q, secondsFor(item), onAnswer = { ok -> answered(item, ok) }) { at++ }
                            is TrialItem.Play, null -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrialIntro(objectives: Int, previews: List<Trials.Plan>, length: Int, style: Int, best: Trials.Best?, modifier: Modifier, onStart: () -> Unit) {
    val plan = previews[length]
    val allTerms = previews[Trials.FULL].recalls.size
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InkCard(Modifier.fillMaxWidth(), border = BattleColor.copy(alpha = 0.45f)) {
            Text(
                when (length) {
                    Trials.QUICK -> "Check your learning outcomes"
                    Trials.HALF -> "A solid review of this section"
                    else -> "Prove you know this whole section"
                },
                color = Paper, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                (if (length == Trials.FULL) "⚔️ Part 1 · Key terms: all ${plan.recalls.size}. " else "⚔️ Part 1 · Key terms: ${plan.recalls.size} of $allTerms, weakest first. ") + when (style) {
                    Trials.TYPE_ALL -> "You type every term from its definition (small typos are fine; tap Hint if you're stuck)."
                    Trials.CHOICE -> "Pick the term for a definition, or the definition for a term."
                    else -> "A mix: pick the term, pick its meaning, true or false, and type some with a letter hint."
                },
                color = Soft, fontSize = 14.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "⚔️ Part 2 · Concept check: ${plan.questions.size} questions " + when (length) {
                    Trials.QUICK -> "— one for each of the $objectives learning outcomes, ones you've missed before first."
                    Trials.HALF -> "— two for each of the $objectives learning outcomes (understanding and applying), ones you've missed before first."
                    else -> "covering all $objectives learning outcomes and every key term, from recall to scenarios."
                },
                color = Soft, fontSize = 14.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Anything you miss comes back at the end until you get it right" +
                    (if (style == Trials.CHOICE) "" else ", and a missed term comes back as one you type") +
                    ". " + if (length == Trials.FULL) "Score ${Trials.CLEAR}%+ on the first try to earn the section's seal." else "Score ${Trials.CHECK_SEAL}%+ on the first try to earn the section's seal (${Trials.CLEAR}%+ on the Full trial).",
                color = Faint, fontSize = 13.sp,
            )
            best?.let {
                Spacer(Modifier.height(8.dp))
                if (it.percent >= 0) Text(if (it.cleared) "🏅 Cleared · best ${it.percent}%" else "Best Full trial: ${it.percent}%", color = if (it.cleared) Good else Gold, fontSize = 13.sp)
                if (it.check >= 0) Text("Last ${Trials.lengths[it.checkLength.coerceIn(0, Trials.FULL)]} check: ${it.check}%", color = Faint, fontSize = 13.sp)
            }
        }
        Text("Length", color = Faint, fontSize = 13.sp)
        Chips(Trials.lengths.mapIndexed { n, l -> "$l · ${previews[n].recalls.size + previews[n].questions.size}" }, length, BattleColor) { n ->
            Prefs.update { it.copy(trialLength = n) }
        }
        Text("Key-term style", color = Faint, fontSize = 13.sp)
        Chips(Trials.styles, style, CardsColor) { n -> Prefs.update { it.copy(trialStyle = n) } }
        PressureToggle()
        BigButton("⚔️ Begin the trial", onStart, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink, enabled = plan.recalls.isNotEmpty() || plan.questions.isNotEmpty())
        if (plan.recalls.isEmpty() && plan.questions.isEmpty()) {
            Text("This section has no key terms or questions yet. Run the deep check on the set first.", color = Faint, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Chips(labels: List<String>, selected: Int, color: androidx.compose.ui.graphics.Color, onPick: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { n, label ->
            val on = n == selected
            Box(
                Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(if (on) color else CardHigh)
                    .clickable { onPick(n) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) { Text(label, color = if (on) Ink else Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun RecallCard(r: Trials.Recall, all: List<Term>, style: Int, timer: Int, onAnswer: (Boolean) -> Unit, onNext: () -> Unit) {
    val t = r.term
    var result by remember(r) { mutableStateOf<Boolean?>(null) }
    var picked by remember(r) { mutableIntStateOf(-1) }
    var late by remember(r) { mutableStateOf(false) }
    fun answer(ok: Boolean) {
        if (result != null) return
        result = ok
        Fx.answer(ok, spark = r.format == Trials.Format.TYPE)
        onAnswer(ok)
    }
    if (timer > 0) {
        PressureBar(r, timer, result != null) {
            // Time's up: a choice you'd already picked still counts; nothing picked is a miss.
            if (picked >= 0 && r.format != Trials.Format.TYPE) answer(picked == r.answer) else {
                late = true
                answer(false)
            }
        }
        if (late) Text("⏰ Time's up! The Gatekeeper strikes.", color = Bad, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    InkCard(Modifier.fillMaxWidth()) {
        when (r.format) {
            Trials.Format.PICK_TERM -> {
                Text("Which key term is this?", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                RichText(t.definition, color = Paper)
            }
            Trials.Format.PICK_MEANING -> {
                Text("What does this key term mean?", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Text(t.term, color = termColor(t.term), fontWeight = FontWeight.Bold, fontSize = 22.sp)
            }
            Trials.Format.TRUE_FALSE -> {
                Text("True or false?", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                RichText(t.definition, color = Paper)
                Spacer(Modifier.height(8.dp))
                Text("This describes: ${r.shown?.term.orEmpty()}", color = CardsColor, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Trials.Format.TYPE -> TypeIt(r, all, style, result, noHints = timer > 0) { ok -> answer(ok) }
        }
        if (r.format != Trials.Format.TYPE) {
            Spacer(Modifier.height(12.dp))
            // Tap to pick (tap again to change your mind), then Check: a stray tap never costs you.
            r.choices.forEachIndexed { i, text ->
                ChoiceRow(text = text, multi = false, picked = i == picked, checked = result != null, right = i == r.answer) {
                    if (result == null) picked = i
                }
                Spacer(Modifier.height(8.dp))
            }
            if (result == null) {
                BigButton(
                    if (picked < 0) "Pick an answer" else "Check", { if (picked >= 0) answer(picked == r.answer) },
                    Modifier.fillMaxWidth(), color = CardsColor, textColor = Ink, enabled = picked >= 0,
                )
            }
        }
        when (result) {
            true -> {
                Spacer(Modifier.height(6.dp))
                Text("✓ ${t.term}", color = Good, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (r.format != Trials.Format.PICK_TERM && r.format != Trials.Format.TYPE) RichText(t.definition, color = Soft)
                if (t.example.isNotBlank()) Text(t.example, color = Soft, fontSize = 14.sp)
            }
            false -> {
                Spacer(Modifier.height(6.dp))
                Text("It's: ${t.term}", color = Bad, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (r.format == Trials.Format.PICK_MEANING || r.format == Trials.Format.TRUE_FALSE) RichText(t.definition, color = Soft)
                if (r.format == Trials.Format.TRUE_FALSE && r.shown != null && r.shown.id != t.id) {
                    Detail("${r.shown.term} is different", r.shown.definition, Gold)
                }
                if (t.simple.isNotBlank()) Detail("In plain words", t.simple, CardsColor)
                if (t.mnemonic.isNotBlank()) Detail("Remember it", t.mnemonic, Gold)
                Text(if (style == Trials.CHOICE) "It'll come back at the end." else "It'll come back at the end, to type.", color = Faint, fontSize = 12.sp)
            }
            null -> {}
        }
    }
    if (result != null) BigButton("Next →", onNext, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink)
}

/** Type the term from its definition. Mixed style shows a letter hint; Type-everything has a Hint button. */
@Composable
private fun TypeIt(r: Trials.Recall, all: List<Term>, style: Int, result: Boolean?, noHints: Boolean = false, onAnswer: (Boolean) -> Unit) {
    val t = r.term
    var typed by remember(r) { mutableStateOf("") }
    var hint by remember(r) { mutableStateOf(r.hint && !noHints) }
    Text("Type the key term", color = Faint, fontSize = 13.sp)
    Spacer(Modifier.height(8.dp))
    RichText(t.definition, color = Paper)
    if (hint) {
        Spacer(Modifier.height(8.dp))
        Text(Trials.letterHint(t), color = CardsColor, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 1.sp)
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = typed,
        onValueChange = { if (result == null) typed = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text("Type the term…", color = Faint) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { if (typed.isNotBlank()) onAnswer(Trials.matches(t, typed, all)) }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = CardsColor, unfocusedBorderColor = Line, cursorColor = CardsColor,
        ),
    )
    if (result == null) {
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!hint && !noHints) GhostButton("Hint", { hint = true }, Modifier.weight(1f))
            GhostButton("Show me", { onAnswer(false) }, Modifier.weight(1f))
            BigButton("Check", { onAnswer(Trials.matches(t, typed, all)) }, Modifier.weight(1.6f), color = CardsColor, textColor = Ink, enabled = typed.isNotBlank())
        }
    }
}

@Composable
private fun AskCard(q: Question, timer: Int, onAnswer: (Boolean) -> Unit, onNext: () -> Unit) {
    val st = remember(q) { QState() }
    var late by remember(q) { mutableStateOf(false) }
    if (timer > 0) {
        PressureBar(q, timer, st.checked) {
            if (!st.checked) {
                late = true
                st.checked = true
                Fx.answer(false, spark = false)
                onAnswer(false)
            }
        }
        if (late) Text("⏰ Time's up! The Gatekeeper strikes.", color = Bad, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    QuestionCard(q, st) { ok -> onAnswer(ok) }
    if (st.checked) BigButton("Next →", onNext, Modifier.fillMaxWidth(), color = BattleColor, textColor = Ink)
}

@Composable
private fun TrialDone(
    score: Int,
    length: Int,
    firstTry: Map<String, Boolean>,
    items: List<TrialItem>,
    best: Trials.Best?,
    modifier: Modifier,
    onAgain: () -> Unit,
    onLeave: () -> Unit,
) {
    val full = length == Trials.FULL
    val passed = score >= Trials.CLEAR
    val cleared = Trials.earnsSeal(score, length)
    val name = Trials.lengths[length.coerceIn(0, Trials.FULL)]
    val missed = items.filter { firstTry[it.key] == false }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InkCard(Modifier.fillMaxWidth(), border = (if (cleared) Good else Gold).copy(alpha = 0.5f)) {
            Text(
                when {
                    cleared -> "🏅 Section cleared! The seal is yours."
                    full -> "Gate passed. The seal needs ${Trials.CLEAR}%."
                    passed -> "✅ $name trial passed. ${Trials.CHECK_SEAL}%+ earns the seal."
                    else -> "$name trial done. Aim for ${Trials.CHECK_SEAL}%+ for the seal."
                },
                color = if (passed) Good else Paper, fontWeight = FontWeight.Bold, fontSize = 19.sp,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$score%", color = Paper, fontWeight = FontWeight.Black, fontSize = 42.sp)
                Spacer(Modifier.width(8.dp))
                Text("right on the first try", color = Faint, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            Text(
                if (full) "You got every one right in the end. That's the whole section."
                else "You got every one right in the end. The seal: ${Trials.CHECK_SEAL}%+ on a ${name.lowercase()} trial, or ${Trials.CLEAR}%+ on the Full one.",
                color = Soft, fontSize = 14.sp,
            )
            if (full) best?.let { if (it.percent > score) Text("Your best: ${it.percent}%", color = Faint, fontSize = 13.sp) }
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
                            Text(it.r.term.term, color = termColor(it.r.term.term), fontWeight = FontWeight.SemiBold)
                            Text(it.r.term.definition, color = Faint, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        is TrialItem.Ask -> Column {
                            Text(it.q.prompt, color = Paper, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text("✓ " + it.q.answer.mapNotNull { a -> it.q.choices.getOrNull(a) }.joinToString(" · "), color = Good, fontSize = 13.sp)
                        }
                        is TrialItem.Play -> {}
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
