package dev.shugyo.ui

import kotlinx.coroutines.launch
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.ai.Coach
import dev.shugyo.data.Beat
import dev.shugyo.data.TableBlock
import dev.shugyo.build.Prompts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import dev.shugyo.data.Cloze
import dev.shugyo.data.Prefs
import dev.shugyo.data.Deck
import dev.shugyo.data.Objective
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.data.Term
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Species

/** What one screen of a lesson shows. */
private sealed interface Page {
    data object Intro : Page
    data class Step(val i: Int) : Page
    data object Words : Page
    /** Answer the learning outcome yourself, then reveal the model answer. */
    data object Answer : Page
    /** Explain it to your partner in your own words; a good explanation charges the special move. */
    data object Teach : Page
    data class Check(val i: Int) : Page
    data object Done : Page
}

/**
 * One objective taught as a short, tap-through lesson: what it's about, a few small steps that build the
 * idea, the key words, a quick check, and a recap. Then on to the next objective.
 */
@Composable
fun LessonPlayer(deckId: String, index: Int) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val o = deck.objectives.getOrNull(index) ?: return
    val p = Store.progress(deck.id)
    val beats = remember(deck, o) {
        withVisuals(
            deck, o,
            o.lesson.ifEmpty {
                // Sets built before lessons existed: teach from the notes they have.
                listOfNotNull(
                    o.explain.takeIf { it.isNotBlank() }?.let { Beat("Let's break it down", it, o.terms) },
                ) + deck.termsFor(o).take(6).map { t ->
                    Beat(t.term, listOf(t.simple, t.example.takeIf { it.isNotBlank() }?.let { "For example: $it" })
                        .filterNotNull().joinToString(" ").ifBlank { t.definition }, listOf(t.id))
                }
            },
        )
    }
    val terms = remember(deck, o) { deck.termsFor(o) }
    val sensei = remember(deck.id, o.id) { Creatures.sensei(deck, o) }
    var wrong by remember(o.id) { mutableIntStateOf(0) }
    // Every key term and step tested: 7–10 rounds for a full lesson, fewer for a short one. The AI writes
    // more while you read if there aren't enough; the list is fixed once the spar starts.
    var frozen by remember(o.id) { mutableStateOf<List<dev.shugyo.data.Question>?>(null) }
    val live = remember(deck, o, beats.size) { dev.shugyo.data.LessonQs.pick(deck, o, beats.size) }
    val questions = frozen ?: live
    LaunchedEffect(deck.id, o.id) {
        dev.shugyo.build.LessonTopUp.ensure(deck.id, listOfNotNull(o.id, deck.objectives.getOrNull(index + 1)?.id))
    }
    val writing = dev.shugyo.build.LessonTopUp.busy.collectAsState().value.contains(o.id)
    val pages = remember(questions, beats.size, terms.isEmpty(), o.answer.isBlank()) {
        buildList<Page> {
            add(Page.Intro)
            beats.indices.forEach { add(Page.Step(it)) }
            if (terms.isNotEmpty()) add(Page.Words)
            if (o.answer.isNotBlank()) add(Page.Answer)
            if (questions.isNotEmpty()) add(Page.Teach)
            questions.indices.forEach { add(Page.Check(it)) }
            add(Page.Done)
        }
    }
    // Starting the spar over (after a knockout) gives it a fresh attempt: new questions states, a fresh bout.
    var attempt by remember(o.id) { mutableIntStateOf(0) }
    val states = remember(o.id, attempt, questions) { questions.associate { it.id to QState() } }
    var page by remember(o.id) { mutableIntStateOf(0) }
    var right by remember(o.id, attempt) { mutableIntStateOf(0) }
    var answered by remember(o.id, attempt) { mutableIntStateOf(0) }
    var explaining by remember(o.id) { mutableStateOf<Beat?>(null) }
    val current = pages[page.coerceIn(0, pages.size - 1)]
    LaunchedEffect(current) {
        if (frozen == null && (current == Page.Teach || current is Page.Check)) frozen = questions
    }
    // Each page its own look (colors, kanji, pattern); the spar's rounds share one, and each lesson starts
    // somewhere else in the cycle.
    val lookKey = "${deck.id}:$index"
    val look = run {
        val pos = if (current is Page.Check) pages.indexOfFirst { it is Page.Check } else page.coerceIn(0, pages.size - 1)
        (index * 3 + pos) % lessonLooks.size
    }
    LaunchedEffect(look, lookKey) { PageLook.set(lookKey, look) }
    androidx.compose.runtime.DisposableEffect(lookKey) { onDispose { PageLook.clear(lookKey) } }
    val passed = questions.isEmpty() || right * 3 >= questions.size * 2
    // The checks are a sparring match: the Sensei's HP is the checks, yours the misses you can make and still pass.
    val bout = remember(deck.id, o.id, attempt, questions.size) {
        val need = (questions.size * 2 + 2) / 3
        Bout(
            if (Creatures.hasPartner()) Creatures.partner() else null, sensei, 2, deck.outcomeLabel(o).ifEmpty { "Sensei" },
            questions.size * 10, (questions.size - need + 1) * 10, FoeKind.SENSEI,
        )
    }
    var sparring by remember(o.id, attempt) { mutableStateOf(false) }
    // Spare questions on the same objective (or its section) for bonus rounds after a miss.
    val bonusPool = remember(deck, o) {
        val ids = questions.map { it.id }.toSet()
        deck.questionsFor(o).filter { it.id !in ids }.ifEmpty {
            deck.objectives.filter { it.section == o.section && it.id != o.id }.flatMap { deck.questionsFor(it) }.filter { it.id !in ids }
        }
    }
    LaunchedEffect(current is Page.Check, attempt) {
        if (current is Page.Check && !sparring) {
            sparring = true
            bout.intro()
        }
    }

    fun finishObjective() {
        if (passed && questions.isNotEmpty()) dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.LESSON)
        if (passed && o.id !in p.learned) {
            p.learned.add(o.id)
            Store.progressChanged(deck.id)
            Stats.award(25)
            dev.shugyo.data.Goals.dojoCheck(deck.id, deck.objectives.map { it.id }, p.learned)
        }
    }

    Screen(
        "Objective ${index + 1} of ${deck.objectives.size}",
        subtitle = deck.title,
        buddy = true,
        actions = {
            TextButton(onClick = { Nav.go(Route.Lesson(deck.id, index)) }) { Text("Notes", color = LearnColor) }
        },
    ) {
        // One segment per screen of the lesson.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            pages.indices.forEach { i ->
                val c by androidx.compose.animation.animateColorAsState(
                    if (i <= page) LocalMood.current.main else CardHigh, tween(250), label = "segment",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(c),
                )
            }
        }
        AnimatedVisibility(
            visible = current is Page.Check,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column {
                BattleStage(bout, Modifier.padding(top = 6.dp))
                ItemBar(bout)
            }
        }
        // Decode the lesson's pictures up front, so a page never jumps when its picture arrives.
        LaunchedEffect(o.id) {
            preloadImages(beats.mapNotNull { b -> deck.figure(b.figure)?.let { Store.figureFile(deck.id, it) } })
        }
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                // The old page fades out quickly, then the new one slides a little and fades in:
                // the two pages never sit on top of each other.
                val dir = if (targetState > initialState) 1 else -1
                val enter = slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it / 8 } +
                    fadeIn(tween(210, delayMillis = 90, easing = LinearOutSlowInEasing))
                val exit = slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -dir * it / 8 } +
                    fadeOut(tween(90, easing = FastOutLinearInEasing))
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            modifier = Modifier.weight(1f),
            label = "lesson",
        ) { shown ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (val pg = pages[shown.coerceIn(0, pages.size - 1)]) {
                    Page.Intro -> {
                        Intro(o, deck.outcomeLabel(o), sensei, beats.size, questions.size)
                        if (writing && frozen == null) Text(
                            "✍️ Writing more questions so every key term and step gets tested…",
                            color = Faint, fontSize = 12.sp,
                        )
                    }
                    Page.Answer -> OutcomeAnswer(o, deck.outcomeLabel(o))
                    Page.Teach -> TeachCard(deck, o, bout)
                    is Page.Step -> StepCard(deck, sensei, beats[pg.i], pg.i, beats.size) { explaining = beats[pg.i] }
                    Page.Words -> {
                        Text("Key words for this one", style = MaterialTheme.typography.titleLarge, color = Paper)
                        Text("Tap a word for its definition and memory trick.", color = Faint, fontSize = 14.sp)
                        terms.forEach { TermCard(deck.id, it) }
                    }
                    is Page.Check -> {
                        Text("${sensei.name}'s challenge · round ${pg.i + 1} of ${questions.size}", color = Faint, fontSize = 12.sp)
                        val q = questions[pg.i]
                        QuestionCard(q, states.getValue(q.id)) { ok ->
                            answered++
                            if (ok) right++ else wrong++
                            val term = deck.term(q.term)?.term.orEmpty()
                            if (ok) bout.hit((bout.foeHp - 10).coerceAtLeast(0), "−10", term, strong = q.level >= 3)
                            else bout.miss((bout.myHp - 10).coerceAtLeast(0), "−10", term)
                            if (ok) p.qRight[q.id] = (p.qRight[q.id] ?: 0) + 1 else p.qWrong[q.id] = (p.qWrong[q.id] ?: 0) + 1
                            Store.progressChanged(deck.id)
                            Stats.award(if (ok) 10 else 3)
                        }
                        val st = states.getValue(q.id)
                        if (bout.myHp == 0) {
                            KnockedOut(bout, "Start the spar over") {
                                attempt++
                                page = pages.indexOfFirst { it is Page.Check }.coerceAtLeast(0)
                            }
                        } else if (st.checked && !q.isRight(st.picked) && bonusPool.isNotEmpty()) {
                            BonusRound("$attempt:${q.id}", bonusPool, 10) {
                                bout.heal(10, "🎲 Bonus won! ${bout.me.first.name} gets 10 HP back.")
                                Stats.award(5)
                            }
                        }
                    }
                    Page.Done -> DoneCard(o, sensei, passed, right, questions.size)
                }
            }
        }

        // Back and next.
        val isCheck = current is Page.Check
        val checked = (current as? Page.Check)?.let { states.getValue(questions[it.i].id).checked } ?: true
        Row(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GhostButton(
                "←", {
                    if (page > 0) page-- else if (index > 0) Nav.replace(Route.Player(deck.id, index - 1))
                },
                Modifier.weight(1f), enabled = page > 0 || index > 0,
            )
            val next = deck.objectives.getOrNull(index + 1)
            val sectionEnds = o.section.isNotBlank() && next?.section != o.section
            when {
                current == Page.Done && sectionEnds -> {
                    if (next != null) {
                        GhostButton(
                            "Skip →", {
                                finishObjective()
                                Nav.replace(Route.Player(deck.id, index + 1))
                            },
                            Modifier.weight(1.4f),
                        )
                    }
                    BigButton(
                        "⚔️ ${o.section.substringBefore(' ')} Section Trial", {
                            finishObjective()
                            Nav.replace(Route.Trial(deck.id, o.section))
                        },
                        Modifier.weight(3f), color = BattleColor, textColor = Ink,
                    )
                }
                current == Page.Done && index < deck.objectives.size - 1 -> BigButton(
                    "Next objective →", {
                        finishObjective()
                        Nav.replace(Route.Player(deck.id, index + 1))
                    },
                    Modifier.weight(3f), color = LearnColor, textColor = Ink,
                )
                current == Page.Done -> BigButton(
                    "Finish 🎉", {
                        finishObjective()
                        Nav.back()
                    },
                    Modifier.weight(3f), color = Good, textColor = Ink,
                )
                else -> BigButton(
                    when {
                        isCheck && bout.myHp == 0 -> "Knocked out"
                        isCheck && !checked -> "Answer to continue"
                        current == Page.Intro -> "Let's go →"
                        current == Page.Teach -> "On to the spar →"
                        else -> "Next →"
                    },
                    { page++ },
                    Modifier.weight(3f), color = LearnColor, textColor = Ink, enabled = checked && !(isCheck && bout.myHp == 0),
                )
            }
        }
    }

    explaining?.let { beat ->
        ModalBottomSheet(onDismissRequest = { explaining = null }, containerColor = Card) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Text(beat.title, style = MaterialTheme.typography.titleLarge, color = Paper)
                Spacer(Modifier.height(10.dp))
                ExplainPanel(
                    "${deck.id}:${o.id}:${beat.title}",
                    beat.title,
                    "Objective: ${o.text}\n\n${beat.text}\n\n" + visualContext(deck, beat) + Coach.objectiveContext(deck, o),
                )
            }
        }
    }
}

@Composable
private fun Intro(o: Objective, label: String, sensei: Species, steps: Int, checks: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CreatureView(sensei, Modifier.size(110.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("⛩ ${sensei.element.label} Dojo", color = sensei.element.main, fontWeight = FontWeight.Bold)
            Text(sensei.name, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("\"Welcome, student! Let's master this together.\"", color = Soft, fontSize = 14.sp)
        }
    }
    InkCard(Modifier.fillMaxWidth(), border = LearnColor.copy(alpha = 0.45f)) {
        Text(if (label.isNotEmpty()) "LEARNING OUTCOME $label" else "TODAY'S OBJECTIVE", style = Label)
        if (o.section.isNotBlank()) Text(o.section, color = Faint, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Text(o.text, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 29.sp)
    }
    if (o.simple.isNotBlank()) {
        InkCard(Modifier.fillMaxWidth()) {
            Text("🗣 What it's really asking", color = LearnColor, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            RichText(o.simple)
        }
    }
    Text(
        "$steps short lessons" + (if (checks > 0) ", then ${sensei.name}'s $checks-round challenge" else "") +
            ". Pass it to earn this dojo's seal.",
        color = Faint, fontSize = 14.sp,
    )
}

/** The learning outcome as a test question: try it in your head (or out loud), then reveal the model answer. */
@Composable
private fun OutcomeAnswer(o: Objective, label: String) {
    var shown by remember(o.id) { mutableStateOf(false) }
    Text("🎯 Answer the outcome", style = MaterialTheme.typography.titleLarge, color = Paper)
    Text(
        "This is what a test will ask. Answer it in your head or out loud first, then check yourself.",
        color = Faint, fontSize = 14.sp,
    )
    InkCard(Modifier.fillMaxWidth(), border = LearnColor.copy(alpha = 0.45f)) {
        if (label.isNotEmpty()) Text("LEARNING OUTCOME $label", style = Label)
        Spacer(Modifier.height(6.dp))
        Text(o.text, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp)
    }
    if (shown) {
        InkCard(Modifier.fillMaxWidth(), color = GoodDeep, border = Good.copy(alpha = 0.4f)) {
            Text("✅ A full-marks answer", color = Good, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            RichText(o.answer, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp))
        }
    } else {
        BigButton("Reveal the answer", { shown = true }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    }
}

@Composable
private fun StepCard(deck: Deck, sensei: Species, beat: Beat, i: Int, of: Int, onExplain: () -> Unit) {
    var zoom by remember(beat) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CreatureView(sensei, Modifier.size(52.dp))
        Spacer(Modifier.width(8.dp))
        Text("${sensei.name} · lesson ${i + 1} of $of", style = Label)
    }
    Text(beat.title, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 31.sp)
    // Key terms in their colors, tappable, each with a flip card of the book's meaning right below.
    TermText(deck, beat.text, beat.terms, Paper, MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 29.sp))
    deck.table(beat.table)?.let { t ->
        TableView(t)
        if (t.explain.isNotBlank() && t.explain != beat.text) Detail("🔍 How to read it", t.explain, LearnColor)
        else if (t.explain.isBlank()) SimplyExplained("tb:${deck.id}:${t.id}", "🔍 Explain this table simply") {
            Coach.explain(
                "tb:${deck.id}:${t.id}", t.title.ifBlank { "this table" }, tableText(t) +
                    "\nExplain how to read this table (what a row and a column stand for), the pattern to notice, and the one thing to remember.",
                Prompts.Style.SIMPLER,
            )
        }
    }
    val fig = deck.figure(beat.figure)
    if (fig != null) {
        val file = Store.figureFile(deck.id, fig)
        LocalImage(
            file,
            Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .clickable { zoom = true },
            contentScale = ContentScale.Fit,
        )
        if (fig.caption.isNotBlank()) Text(fig.caption, color = Faint, fontSize = 13.sp)
        if (fig.explain.isNotBlank() && fig.explain != beat.text) Detail("🔍 How to read it", fig.explain, LearnColor)
        if (fig.labels.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                fig.labels.forEach { Pill(it, NotesColor) }
            }
        }
        if (fig.explain.isBlank()) SimplyExplained("fig:${deck.id}:${fig.file}", "🔍 Explain this diagram simply") {
            Coach.figure(deck.id, fig.file, fig.caption)
        }
        if (zoom) ZoomImage(file) { zoom = false }
    }
    Spacer(Modifier.height(4.dp))
    GhostButton("🤔 Still fuzzy? Explain it another way", onExplain, Modifier.fillMaxWidth(), color = LearnColor)
}

@Composable
private fun DoneCard(o: Objective, sensei: Species, passed: Boolean, right: Int, total: Int) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(12.dp))
        if (passed) {
            // The dojo's seal, stamped like a hanko.
            Box(
                Modifier
                    .size(104.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Seal),
                contentAlignment = Alignment.Center,
            ) { Text("修", color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 54.sp) }
            Spacer(Modifier.height(8.dp))
        } else {
            CreatureView(sensei, Modifier.size(96.dp))
        }
        Text(
            if (passed) "${sensei.element.label} Dojo seal earned!" else "\"Train a little more, then return!\"",
            style = MaterialTheme.typography.headlineSmall, color = Paper, textAlign = TextAlign.Center,
        )
        if (total > 0) {
            Text("$right of $total right" + if (passed) " · +25 XP" else "", color = if (passed) Good else Soft)
        }
    }
    if (o.recap.isNotBlank() || o.simple.isNotBlank()) {
        InkCard(Modifier.fillMaxWidth(), color = if (passed) GoodDeep else CardHigh) {
            Text("🎯 Remember this", color = Gold, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            RichText(o.recap.ifBlank { o.simple }, color = Paper)
        }
    }
    if (!passed) {
        Text(
            "Go back through the steps (←) or open Notes, then try the check again later. It comes back in your practice quiz too.",
            color = Faint, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.width(1.dp))
}


/**
 * Teach your partner, two ways (your pick is remembered): fill in the blanks (instant, on the phone), or
 * explain the outcome in your own words (graded by the AI against the lesson and the book). Doing well
 * either way fills the special meter for the Sensei's spar, once.
 */
@Composable
private fun TeachCard(deck: dev.shugyo.data.Deck, o: dev.shugyo.data.Objective, bout: Bout) {
    val me = bout.me
    val settings by Prefs.settings.collectAsState()
    val puzzle = remember(deck, o) { Cloze.forObjective(deck, o) }
    val charged = remember(o.id) { mutableStateOf(false) }
    val fill = puzzle != null && settings.teachStyle == 1
    Text("🎓 Teach ${me.first.name}", style = MaterialTheme.typography.titleLarge, color = Paper)
    if (puzzle != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip("✏️ Fill the blanks", "Quick · instant check", fill, Modifier.weight(1f)) { Prefs.update { it.copy(teachStyle = 1) } }
            ModeChip("🗣 Explain it", "Your own words · AI-graded", !fill, Modifier.weight(1f)) { Prefs.update { it.copy(teachStyle = 0) } }
        }
    }
    if (fill && puzzle != null) FillBlanks(o, puzzle, bout, charged) else ExplainIt(deck, o, bout, charged)
}

@Composable
private fun ModeChip(title: String, sub: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (on) LearnColor else CardHigh)
            .border(1.dp, if (on) LearnColor else Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(title, color = if (on) Ink else Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
        Text(sub, color = if (on) Ink.copy(alpha = 0.7f) else Faint, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

/** The partner and their speech bubble, shared by both ways of teaching. */
@Composable
private fun TeachBubble(bout: Bout, cheer: Int, puzzled: Int, line: String) {
    val me = bout.me
    Row(verticalAlignment = Alignment.CenterVertically) {
        CreatureView(me.first, Modifier.size(88.dp), stage = me.second, cheerKey = cheer, hitKey = puzzled)
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                .background(Paper)
                .padding(12.dp),
        ) {
            Text(line, color = Ink, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * Fill in the blanks: the outcome's answer with its key terms taken out. Tap a blank, then a word from
 * the bank. Right ones lock in green; wrong ones turn red until you fix them. 75% or better on the first
 * check charges the special meter.
 */
@Composable
private fun FillBlanks(o: dev.shugyo.data.Objective, pz: Cloze.Puzzle, bout: Bout, charged: MutableState<Boolean>) {
    val me = bout.me
    val n = pz.answers.size
    val filled = remember(o.id, pz) { mutableStateListOf<String?>().apply { repeat(n) { add(null) } } }
    // 0 not checked yet, 1 right (locked), 2 wrong.
    val status = remember(o.id, pz) { mutableStateListOf<Int>().apply { repeat(n) { add(0) } } }
    var sel by remember(o.id, pz) { mutableIntStateOf(0) }
    var checks by remember(o.id, pz) { mutableIntStateOf(0) }
    var revealed by remember(o.id, pz) { mutableStateOf(false) }
    var cheer by remember(o.id) { mutableIntStateOf(0) }
    var puzzled by remember(o.id) { mutableIntStateOf(0) }
    val rightNow = status.count { it == 1 }
    val wrongNow = status.count { it == 2 }
    val perfect = rightNow == n

    fun nextEmpty(from: Int): Int {
        for (k in 0 until n) {
            val i = (from + k) % n
            if (filled[i] == null && status[i] != 1) return i
        }
        return -1
    }

    TeachBubble(
        bout, cheer, puzzled,
        when {
            revealed -> "There it is! Read it through once more so it sticks."
            perfect && checks == 1 -> "Every one right! ✨ I've got it now."
            perfect -> "All fixed! ✨ Now I get it."
            wrongNow > 0 -> "Close! $wrongNow to fix: tap the red ones and pick again."
            else -> "Help me fill in my notes! What goes in each blank?"
        },
    )
    Text("Outcome: ${o.text}", color = Soft, fontSize = 13.sp, lineHeight = 18.sp)
    Text("Tap a blank, then a word from the bank. Tap a filled blank to clear it.", color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
    InkCard(Modifier.fillMaxWidth()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pz.items.forEach { item ->
                when (item) {
                    is Cloze.Item.Words -> Text(item.text, color = Paper, fontSize = 15.sp, lineHeight = 26.sp)
                    is Cloze.Item.Gap -> Row(verticalAlignment = Alignment.CenterVertically) {
                        val i = item.index
                        val word = filled[i]
                        val st = status[i]
                        val edge = when {
                            st == 1 -> Good
                            st == 2 -> Bad
                            i == sel && word == null -> LearnColor
                            else -> Line
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(when (st) { 1 -> GoodDeep; 2 -> BadDeep; else -> CardHigh })
                                .border(1.5.dp, edge, RoundedCornerShape(8.dp))
                                .clickable(enabled = st != 1) {
                                    if (word != null) {
                                        filled[i] = null
                                        status[i] = 0
                                    }
                                    sel = i
                                }
                                .widthIn(min = 64.dp)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                word ?: "?",
                                color = when {
                                    word == null -> Faint
                                    st == 1 -> Good
                                    st == 2 -> Bad
                                    else -> Paper
                                },
                                fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (item.after.isNotEmpty()) Text(item.after, color = Paper, fontSize = 15.sp, lineHeight = 26.sp)
                    }
                }
            }
        }
    }
    if (!perfect) {
        Text("WORD BANK", style = Label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pz.bank.forEach { w ->
                val used = filled.any { it != null && Cloze.norm(it) == Cloze.norm(w) }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (used) CardHigh.copy(alpha = 0.4f) else CardHigh)
                        .border(1.dp, if (used) Line.copy(alpha = 0.4f) else LearnColor.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .clickable(enabled = !used) {
                            val target = if (sel in 0 until n && filled[sel] == null && status[sel] != 1) sel else nextEmpty(0)
                            if (target >= 0) {
                                filled[target] = w
                                status[target] = 0
                                dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.BLIP_ME, 0.5f)
                                sel = nextEmpty(target + 1)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(w, color = if (used) Faint.copy(alpha = 0.5f) else Paper, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
    if (charged.value && perfect) Text("⚡ Special meter charged for the spar!", color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    if (!perfect) {
        BigButton(
            "✓ Check",
            {
                checks++
                for (i in 0 until n) if (status[i] == 0 && filled[i] != null) status[i] = if (pz.isRight(i, filled[i])) 1 else 2
                val right = status.count { it == 1 }
                if (right == n || (checks == 1 && right * 4 >= n * 3)) {
                    cheer++
                    dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.WIN)
                    Fx.burst(null, Gold, big = right == n)
                    if (!charged.value) {
                        charged.value = true
                        bout.charge()
                        Stats.award(20)
                    }
                } else {
                    puzzled++
                    dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.WRONG, 0.6f)
                }
                sel = nextEmpty(0)
            },
            Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink,
            enabled = filled.all { it != null } && status.any { it == 0 },
        )
        if (checks > 0) {
            GhostButton("Show the answers", {
                for (i in 0 until n) {
                    filled[i] = pz.answers[i]
                    status[i] = 1
                }
                revealed = true
            }, Modifier.fillMaxWidth())
        }
    }
    if (perfect && !charged.value) {
        Text("Got it. The special meter only charges on a strong first try. You'll get it next time!", color = Faint, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/**
 * Explain the outcome in your own words. Explaining is one of the best ways to make something stick.
 * The AI grades it against the lesson and the book; a good one (3 of 4 or better) charges the special meter.
 */
@Composable
private fun ExplainIt(deck: dev.shugyo.data.Deck, o: dev.shugyo.data.Objective, bout: Bout, chargedState: MutableState<Boolean>) {
    val me = bout.me
    var text by remember(o.id) { mutableStateOf("") }
    var busy by remember(o.id) { mutableStateOf(false) }
    var grade by remember(o.id) { mutableStateOf<dev.shugyo.data.WrittenGrade?>(null) }
    var error by remember(o.id) { mutableStateOf("") }
    var charged by chargedState
    var cheer by remember(o.id) { mutableIntStateOf(0) }
    var puzzled by remember(o.id) { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val g = grade
    Row(verticalAlignment = Alignment.CenterVertically) {
        CreatureView(me.first, Modifier.size(88.dp), stage = me.second, cheerKey = cheer, hitKey = puzzled)
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                .background(Paper)
                .padding(12.dp),
        ) {
            Text(
                when {
                    busy -> "Hmm, let me think about that…"
                    g == null -> "Teach me! In your own words: ${o.text}"
                    g.score >= 3 -> "I get it now! ✨ " + (g.good.firstOrNull()?.let { "Especially: $it" } ?: "")
                    else -> "I'm still fuzzy on this: " + (g.missing.firstOrNull() ?: g.wrong.firstOrNull() ?: "can you say more?")
                },
                color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
    Text(
        "Explain it like you're teaching a friend. Explaining is one of the best ways to make it stick. " +
            "A good explanation fills ${me.first.name}'s special meter for the spar. Optional: you can skip it.",
        color = Faint, fontSize = 13.sp,
    )
    androidx.compose.material3.OutlinedTextField(
        value = text,
        onValueChange = { if (!busy) text = it },
        modifier = Modifier.fillMaxWidth(),
        minLines = 5,
        placeholder = { Text("Type or use your keyboard's mic…", color = Faint) },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = LearnColor, unfocusedBorderColor = Line, cursorColor = LearnColor,
        ),
    )
    if (error.isNotEmpty()) Text(error, color = Bad, fontSize = 13.sp)
    if (g != null) {
        InkCard(Modifier.fillMaxWidth(), color = if (g.score >= 3) GoodDeep else CardHigh) {
            Text("★".repeat(g.score.coerceIn(0, 4)) + "☆".repeat((4 - g.score).coerceIn(0, 4)) + "  " + g.verdict, color = if (g.score >= 3) Good else Gold, fontWeight = FontWeight.Bold)
            g.good.forEach { Text("✓ $it", color = Good, fontSize = 13.sp) }
            g.missing.forEach { Text("＋ $it", color = Gold, fontSize = 13.sp) }
            g.wrong.forEach { Text("✗ $it", color = Bad, fontSize = 13.sp) }
            if (charged) {
                Spacer(Modifier.height(6.dp))
                Text("⚡ Special meter charged for the spar!", color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
    BigButton(
        if (busy) "${me.first.name} is thinking…" else if (g == null) "🎓 Teach" else "🎓 Teach again",
        {
            busy = true
            error = ""
            scope.launch {
                try {
                    val r = dev.shugyo.data.Exam.gradeWritten(dev.shugyo.data.WrittenItem(deck.id, o.id, "Explain: " + o.text), text.trim())
                    grade = r
                    if (r.score >= 3) {
                        cheer++
                        dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.WIN)
                        Fx.burst(null, Gold, big = true)
                        if (!charged) {
                            charged = true
                            bout.charge()
                            Stats.award(20)
                        }
                    } else {
                        puzzled++
                        dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.WRONG, 0.6f)
                    }
                } catch (e: Exception) {
                    error = "Couldn't reach the AI right now (${e.message ?: "no connection"}). You can skip this and come back."
                }
                busy = false
            }
        },
        Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink, enabled = !busy && text.trim().length >= 15,
    )
}

// ---------------------------------------------------------------- tables and diagrams in the lesson

/** A table as plain text, for the AI coach. */
private fun tableText(t: TableBlock): String = buildString {
    append("Table: ").append(t.title).append('\n')
    if (t.headers.isNotEmpty()) append(t.headers.joinToString(" | ")).append('\n')
    t.rows.take(20).forEach { append(it.joinToString(" | ")).append('\n') }
    if (t.takeaway.isNotBlank()) append("Takeaway: ").append(t.takeaway).append('\n')
}

/** What a step shows (its table or diagram), for the coach's "explain it another way". */
private fun visualContext(deck: Deck, beat: Beat): String = buildString {
    deck.table(beat.table)?.let { append(tableText(it)).append('\n') }
    deck.figure(beat.figure)?.let { f ->
        append("Diagram: ").append(f.caption)
        if (f.explain.isNotBlank()) append(" — ").append(f.explain)
        if (f.labels.isNotEmpty()) append(" Labels: ").append(f.labels.joinToString(", "))
        append("\n\n")
    }
}

/**
 * Every table and diagram of the objective is in the lesson: one the lesson's steps don't already show gets
 * a step of its own, placed after the step it's most about (or just before the wrap-up).
 */
private fun withVisuals(deck: Deck, o: Objective, base: List<Beat>): List<Beat> {
    val tables = deck.tablesFor(o).filter { t -> base.none { it.table == t.id } }
    val figures = deck.figuresFor(o).filter { f -> base.none { it.figure == f.id } }
    if (tables.isEmpty() && figures.isEmpty()) return base
    val out = base.toMutableList()
    fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 3 }.toSet()
    fun place(b: Beat, about: String) {
        val w = words(about)
        val best = out.indices.maxByOrNull { i -> words(out[i].title + " " + out[i].text).count { it in w } }
        val score = best?.let { i -> words(out[i].title + " " + out[i].text).count { it in w } } ?: 0
        val at = if (best != null && score >= 2) best + 1 else (out.size - 1).coerceAtLeast(0)
        out.add(at.coerceIn(0, out.size), b)
    }
    val termNames = deck.termsFor(o).ifEmpty { deck.terms }
    for (t in tables) {
        val text = t.explain.ifBlank {
            buildString {
                if (t.headers.size >= 2) {
                    append("This table lines up **").append(t.headers.first().ifBlank { "each item" }).append("** against ")
                    append(t.headers.drop(1).filter { it.isNotBlank() }.joinToString(", ") { "**$it**" }).append(". ")
                    append("Read across a row to see everything about one ").append(t.headers.first().lowercase().ifBlank { "item" })
                    append(", or down a column to compare them. ")
                } else {
                    append("Read it row by row and look for what changes from one row to the next. ")
                }
                if (t.takeaway.isNotBlank()) append("The big idea: ").append(t.takeaway)
            }
        }
        val all = (t.title + " " + t.headers.joinToString(" ") + " " + t.rows.flatten().joinToString(" ")).lowercase()
        val used = termNames.filter { it.term.length > 2 && it.term.lowercase() in all }.take(6).map { it.id }
        place(Beat("📊 " + t.title.ifBlank { "Reading the table" }, text, used, table = t.id), t.title + " " + t.headers.joinToString(" ") + " " + t.takeaway)
    }
    for (f in figures) {
        val text = f.explain.ifBlank {
            "Take a good look at this diagram" + (if (f.caption.isNotBlank()) ": **${f.caption.trim().trimEnd('.')}**." else ".") +
                " Tap it to zoom in, and find each labeled part as you read."
        }
        val all = (f.caption + " " + f.explain + " " + f.labels.joinToString(" ")).lowercase()
        val used = termNames.filter { it.term.length > 2 && it.term.lowercase() in all }.take(6).map { it.id }
        val title = f.caption.trim().substringBefore(". ").let { c -> if (c.isNotBlank() && c.length <= 60) c else "Reading the diagram" }
        place(Beat("🖼 $title", text, used, figure = f.id), f.caption + " " + f.explain + " " + f.labels.joinToString(" "))
    }
    return out
}

/** A button that asks the coach to explain a table or diagram simply, then shows the answer in place. */
@Composable
private fun SimplyExplained(key: String, label: String, ask: suspend () -> String) {
    val scope = rememberCoroutineScope()
    var text by remember(key) { mutableStateOf(Coach.cached(key).orEmpty()) }
    var loading by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf("") }
    when {
        text.isNotBlank() -> InkCard(Modifier.fillMaxWidth(), color = CardHigh) { RichText(text, style = MaterialTheme.typography.bodyMedium) }
        loading -> CircularProgressIndicator(Modifier.size(22.dp), color = LearnColor, strokeWidth = 2.dp)
        else -> GhostButton(label, {
            loading = true
            error = ""
            scope.launch {
                try {
                    text = ask()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "Couldn't explain it right now."
                }
                loading = false
            }
        }, Modifier.fillMaxWidth(), color = LearnColor)
    }
    if (error.isNotBlank()) Text(error, color = Bad, fontSize = 13.sp)
}
