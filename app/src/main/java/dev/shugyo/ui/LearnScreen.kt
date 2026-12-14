package dev.shugyo.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.offset
import dev.shugyo.data.Trials
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Stats
import dev.shugyo.data.Store

/**
 * The Dojo Journey: each objective is a dojo on a path, run by its own Sensei creature. Finish a dojo's
 * lesson and pass the Sensei's challenge to earn its seal.
 */
@Composable
fun LearnScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    Store.version.collectAsState().value
    Trials.version.collectAsState().value
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val p = Store.progress(deck.id)
    val learned = deck.objectives.count { it.id in p.learned }
    val next = deck.objectives.indexOfFirst { it.id !in p.learned }
    val groups = deck.sectionGroups()
    val bySection = groups.any { it.first.isNotEmpty() }
    val book = remember(deck.id) { dev.shugyo.build.BookText.info(deck.id) }

    // Sets made before sections existed: sort them into the book's sections once the book is attached.
    LaunchedEffect(deck.id) {
        if (book.pages > 0 && deck.objectives.any { it.section.isBlank() }) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.shugyo.build.BookText.outline(deck.id) }
        }
    }

    Screen("Dojo Journey", subtitle = deck.title, buddy = true) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
        ) {
            item {
                InkCard(border = LearnColor.copy(alpha = 0.35f)) {
                    Text("🏯 $learned of ${deck.objectives.size} seals earned", color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Spacer(Modifier.height(8.dp))
                    Bar(if (deck.objectives.isEmpty()) 0f else learned.toFloat() / deck.objectives.size, LearnColor)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (bySection) {
                            "Follow the book section by section. Each dojo is one of the book's learning outcomes: its Sensei " +
                                "teaches it, you answer the outcome yourself, then pass the challenge for its seal. " +
                                "Each section ends with a Section Trial."
                        } else {
                            "Each dojo is one learning objective. Its Sensei teaches it step by step, then challenges you. " +
                                "Pass the challenge to earn the dojo's seal (+25 XP)."
                        },
                        color = Faint, fontSize = 13.sp,
                    )
                    if (!bySection && book.pages == 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "📖 Attach the chapter's pages to this set (⋮ → Attach book pages) to arrange the journey by the book's sections.",
                            color = Gold, fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            for ((section, idxs) in groups) {
                if (section.isNotEmpty()) {
                    item(key = "h:$section") { SectionGate(deck, section, idxs, p) }
                }
                // The route: dojos zigzag down the page, joined by a dotted trail, to the section's Gatekeeper.
                items(idxs, key = { deck.objectives[it].id }) { i ->
                    val k = idxs.indexOf(i)
                    val prev = if (k > 0) mapX(k - 1) else null
                    val after = if (k < idxs.size - 1) mapX(k + 1) else if (section.isNotEmpty()) 0.5f else null
                    Box(Modifier.enter(k)) {
                        MapNode(deck, i, mapX(k), prev, after, next, p)
                    }
                }
                if (section.isNotEmpty()) {
                    item(key = "t:$section") { BossNode(deck, section, idxs.size, mapX(idxs.size - 1), idxs.all { deck.objectives[it].id in p.learned }) }
                }
            }
        }
        if (next >= 0) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Card)
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                val label = deck.outcomeLabel(deck.objectives[next])
                BigButton(
                    if (learned == 0) "⛩ Enter the first dojo" else "⛩ Continue: " + label.ifEmpty { "dojo ${next + 1}" },
                    { Nav.go(Route.Player(deck.id, next)) },
                    Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink,
                )
            }
        }
    }
}

/** A book section's gate: its number and title, and how many of its seals you have. */
@Composable
private fun SectionGate(deck: dev.shugyo.data.Deck, section: String, idxs: List<Int>, p: dev.shugyo.data.Progress) {
    val have = idxs.count { deck.objectives[it].id in p.learned }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⛩", fontSize = 22.sp)
            Spacer(Modifier.width(8.dp))
            Text(section.substringBefore(' '), color = Gold, fontFamily = Mincho, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Spacer(Modifier.width(10.dp))
            Text(section.substringAfter(' '), color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Bar(if (idxs.isEmpty()) 0f else have.toFloat() / idxs.size, LearnColor, Modifier.weight(1f), height = 5.dp)
            Spacer(Modifier.width(8.dp))
            Text("$have/${idxs.size} seals", color = Faint, fontSize = 12.sp)
        }
    }
}

/** The Section Trial at the end of a section. */
@Composable
private fun TrialGate(deck: dev.shugyo.data.Deck, section: String, outcomes: Int) {
    val best = Trials.best(deck.id, section)
    val terms = deck.objectives.filter { it.section == section }.flatMap { deck.termsFor(it) }.distinctBy { it.id }.size
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (best?.cleared == true) GoodDeep else CardHigh)
            .border(1.dp, (if (best?.cleared == true) Good else BattleColor).copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .clickable { Nav.go(Route.Trial(deck.id, section)) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (best?.cleared == true) "🏅" else "⚔️", fontSize = 26.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${section.substringBefore(' ')} Section Trial", color = Paper, fontWeight = FontWeight.Bold)
            Text("Recall all $terms key terms, then prove all $outcomes outcomes, or take a Quick or Half check. Misses come back until you get them.", color = Faint, fontSize = 12.sp)
            Text(
                when {
                    best == null -> "Not tried yet"
                    best.cleared -> "Cleared · best ${best.percent}%"
                    best.percent >= 0 -> "Best ${best.percent}% · clear at ${Trials.CLEAR}%"
                    else -> "${Trials.lengths[best.checkLength.coerceIn(0, Trials.FULL)]} check ${best.check}% · seal at ${Trials.CHECK_SEAL}%+"
                },
                color = if (best?.cleared == true) Good else Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
    Spacer(Modifier.height(6.dp))
}

/** One dojo on the path: its number in the book, its Sensei, and whether its seal is earned. */
@Composable
private fun DojoRow(deck: dev.shugyo.data.Deck, i: Int, first: Boolean, next: Int, done: Boolean) {
    val o = deck.objectives[i]
    val el = dev.shugyo.game.Creatures.dojoElement(o)
    val sensei = remember(deck.id, o.id) { dev.shugyo.game.Creatures.sensei(deck, o) }
    val label = deck.outcomeLabel(o)
    val left = i % 2 == 0
    Column {
        // The trail between dojos.
        if (!first) {
            Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.Center) {
                Text("· · ·", color = if (done) LearnColor else Line, fontSize = 14.sp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (i == next) CardHigh else Card)
                .clickable { Nav.go(Route.Player(deck.id, i)) }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (left) DojoBadge(i, done, el, label)
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    (if (label.isNotEmpty()) "Outcome $label · " else "") + "${el.emoji} ${sensei.name}",
                    color = el.main, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(o.text, color = Paper, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                Text(
                    (if (done) "Seal earned ✓ · " else if (i == next) "▶ Up next · " else "") +
                        (if (o.lesson.isEmpty()) "lesson coming (run the deep check)" else "${o.lesson.size} steps · ${deck.questionsFor(o).size} challenges"),
                    color = if (done) Good else Faint, fontSize = 12.sp,
                )
            }
            dev.shugyo.game.CreatureView(sensei, Modifier.size(64.dp), bob = i == next)
            if (!left) DojoBadge(i, done, el, label)
        }
    }
}

/** A dojo's number, or its seal once earned. */
@Composable
private fun DojoBadge(i: Int, done: Boolean, el: dev.shugyo.game.Element, label: String = "") {
    Box(
        Modifier
            .size(46.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (done) Seal else el.dark),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (done) "修" else label.substringAfter("· ", "").ifEmpty { "${i + 1}" },
            color = Paper, fontWeight = FontWeight.Bold, fontSize = if (done) 22.sp else 17.sp,
            fontFamily = if (done) Mincho else null,
        )
    }
}

/** One objective, taught step by step, ending with a quick check. */
@Composable
fun LessonScreen(deckId: String, index: Int) {
    val decks by Store.decks.collectAsState()
    Store.version.collectAsState().value
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val o = deck.objectives.getOrNull(index) ?: return
    val p = Store.progress(deck.id)
    val terms = remember(deck, o) { deck.termsFor(o) }
    val tables = remember(deck, o) { deck.tablesFor(o) }
    val figures = remember(deck, o) { deck.figuresFor(o) }
    val questions = remember(deck, o) { dev.shugyo.data.LessonQs.pick(deck, o, o.lesson.size) }
    val states = remember(o.id, questions) { questions.associate { it.id to QState() } }
    var right by remember(o.id) { mutableIntStateOf(0) }
    var answered by remember(o.id) { mutableIntStateOf(0) }
    val learned = o.id in p.learned
    val listState = rememberLazyListState()
    LaunchedEffect(index) { listState.scrollToItem(0) }

    fun markLearned() {
        if (o.id !in p.learned) {
            p.learned.add(o.id)
            Store.progressChanged(deck.id)
            Stats.award(25)
        }
    }

    Screen("Objective ${index + 1} of ${deck.objectives.size}", subtitle = deck.title, buddy = true) {
        Bar((index + 1f) / deck.objectives.size, LearnColor, height = 4.dp, modifier = Modifier.padding(horizontal = 16.dp))
        LazyColumn(
            Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                InkCard(border = LearnColor.copy(alpha = 0.45f)) {
                    Text("OBJECTIVE", style = Label)
                    Spacer(Modifier.height(6.dp))
                    Text(o.text, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 26.sp)
                    if (learned) {
                        Spacer(Modifier.height(10.dp))
                        Pill("✓ Learned", Good)
                    }
                }
            }
            if (o.simple.isNotBlank()) {
                item {
                    InkCard {
                        Text("🗣 In plain words", color = LearnColor, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        RichText(o.simple)
                    }
                }
            }
            if (o.explain.isNotBlank()) {
                item {
                    InkCard {
                        Text("🧩 Let's break it down", color = LearnColor, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        RichText(o.explain)
                    }
                }
            }
            item {
                ExplainPanel("${deck.id}:${o.id}", o.text, dev.shugyo.ai.Coach.objectiveContext(deck, o))
            }
            if (terms.isNotEmpty()) {
                item { SectionLabel("Key terms (${terms.size})") }
                items(terms.size) { i -> TermCard(deck.id, terms[i]) }
            }
            if (tables.isNotEmpty()) {
                item { SectionLabel("Tables") }
                items(tables.size) { i -> TableView(tables[i]) }
            }
            if (figures.isNotEmpty()) {
                item { SectionLabel("Diagrams") }
                items(figures.size) { i -> FigureCard(deck.id, figures[i]) }
            }
            if (questions.isNotEmpty()) {
                item { SectionLabel("Quick check") }
                items(questions.size) { i ->
                    val q = questions[i]
                    val st = states[q.id] ?: return@items
                    QuestionCard(q, st) { ok ->
                        answered++
                        if (ok) right++
                        if (ok) p.qRight[q.id] = (p.qRight[q.id] ?: 0) + 1 else p.qWrong[q.id] = (p.qWrong[q.id] ?: 0) + 1
                        Stats.award(if (ok) 10 else 3)
                        // Learned when most of the check is right.
                        if (answered == questions.size && right * 3 >= questions.size * 2) markLearned()
                        Store.progressChanged(deck.id)
                    }
                }
                if (answered == questions.size) {
                    item {
                        val passed = right * 3 >= questions.size * 2
                        InkCard(color = if (passed) GoodDeep else CardHigh) {
                            Text(
                                if (passed) "🎉 Objective learned! +25 XP" else "$right of ${questions.size} right. Review the notes above and try again later.",
                                color = if (passed) Good else Soft, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            } else if (!learned) {
                item {
                    GhostButton("✓ I've got this one", { markLearned() }, Modifier.fillMaxWidth(), color = Good)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GhostButton("← Back", { Nav.replace(Route.Lesson(deck.id, index - 1)) }, Modifier.weight(1f), enabled = index > 0)
            if (index < deck.objectives.size - 1) {
                BigButton("Next objective →", { Nav.replace(Route.Lesson(deck.id, index + 1)) }, Modifier.weight(2f), color = LearnColor, textColor = Ink)
            } else {
                BigButton("Finish", { Nav.back() }, Modifier.weight(2f), color = Good, textColor = Ink)
            }
        }
    }
}


// ================================================================ the journey map

/** Where the k-th dojo of a section sits across the page: a snake, left to right and back. */
private fun mapX(k: Int) = listOf(0.2f, 0.5f, 0.8f, 0.5f)[k % 4]

private val NodeRow = 124.dp
private val NodeSize = 64.dp

/**
 * Stars for a dojo: ★ its seal, ★ every one of its questions answered right at least once,
 * ★ every one of its key terms befriended in flashcards.
 */
private fun stars(deck: dev.shugyo.data.Deck, o: dev.shugyo.data.Objective, p: dev.shugyo.data.Progress): Int {
    var n = 0
    if (o.id in p.learned) n++
    val qs = deck.questionsFor(o)
    if (qs.isNotEmpty() && qs.all { (p.qRight[it.id] ?: 0) > 0 }) n++
    val ts = deck.termsFor(o)
    if (ts.isNotEmpty() && ts.all { (p.cards["t:" + it.id]?.box ?: 0) >= dev.shugyo.data.Srs.MASTERED_BOX }) n++
    return n
}

/** The dotted trail through a row: from the edge it shares with the row above, through the node, to the row below. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.trail(x: Float, prev: Float?, after: Float?, cy: Float, lit: Boolean, litAfter: Boolean) {
    val w = size.width
    val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f * density, 9f * density))
    fun seg(from: androidx.compose.ui.geometry.Offset, to: androidx.compose.ui.geometry.Offset, on: Boolean) {
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(from.x, from.y)
            quadraticBezierTo(to.x, from.y + (to.y - from.y) * 0.15f, to.x, to.y)
        }
        drawPath(path, if (on) Gold.copy(alpha = 0.85f) else Line, style = androidx.compose.ui.graphics.drawscope.Stroke(5f * density, pathEffect = dash, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
    if (prev != null) seg(androidx.compose.ui.geometry.Offset(w * (prev + x) / 2, 0f), androidx.compose.ui.geometry.Offset(w * x, cy), lit)
    if (after != null) seg(androidx.compose.ui.geometry.Offset(w * x, cy), androidx.compose.ui.geometry.Offset(w * (x + after) / 2, size.height), litAfter)
}

/** One dojo on the map: its disc (seal, number, or your partner waiting at the next one), stars and outcome. */
@Composable
private fun MapNode(deck: dev.shugyo.data.Deck, i: Int, x: Float, prev: Float?, after: Float?, next: Int, p: dev.shugyo.data.Progress) {
    val o = deck.objectives[i]
    val el = dev.shugyo.game.Creatures.dojoElement(o)
    val label = deck.outcomeLabel(o)
    val done = o.id in p.learned
    val here = i == next
    val star = stars(deck, o, p)
    val partner = remember { if (dev.shugyo.game.Creatures.hasPartner()) dev.shugyo.game.Creatures.partner() else null }
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "node").animateFloat(
        0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600)), label = "pulse",
    )
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(NodeRow),
    ) {
        val w = maxWidth
        val cy = NodeRow / 2
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            trail(x, prev, after, cy.toPx(), done || here, done)
        }
        // The disc.
        val left = w * x - NodeSize / 2
        Box(
            Modifier
                .offset(x = left, y = cy - NodeSize / 2)
                .size(NodeSize)
                .drawBehind {
                    if (here) {
                        drawCircle(Gold.copy(alpha = 0.45f * (1 - pulse)), size.width / 2 + 14.dp.toPx() * pulse)
                    }
                }
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (done) Seal else if (here) Gold else el.dark)
                .border(3.dp, Color.White.copy(alpha = if (here || done) 0.95f else 0.35f), androidx.compose.foundation.shape.CircleShape)
                .clickable { Nav.go(Route.Player(deck.id, i)) },
            contentAlignment = Alignment.Center,
        ) {
            when {
                here && partner != null -> dev.shugyo.game.CreatureView(partner.first, Modifier.size(54.dp), stage = partner.second)
                done -> Text("修", color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                else -> Text(label.substringAfter("· ", "").ifEmpty { "${i + 1}" }, color = Paper, fontWeight = FontWeight.Black, fontSize = 20.sp)
            }
        }
        // Stars under the disc.
        Row(
            Modifier
                .offset(x = left + 2.dp, y = cy + NodeSize / 2 + 2.dp)
                .width(NodeSize),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(3) { k -> Text("★", color = if (k < star) Gold else Line, fontSize = 13.sp) }
        }
        // The outcome, on the roomier side.
        val rightSide = x <= 0.5f
        val textStart = if (rightSide) left + NodeSize + 12.dp else 8.dp
        val textWidth = if (rightSide) w - textStart - 8.dp else left - 20.dp
        Column(
            Modifier
                .offset(x = textStart, y = cy - 34.dp)
                .width(textWidth)
                .clip(RoundedCornerShape(10.dp))
                .clickable { Nav.go(Route.Player(deck.id, i)) }
                .padding(4.dp),
            horizontalAlignment = if (rightSide) Alignment.Start else Alignment.End,
        ) {
            Text(
                (if (label.isNotEmpty()) "Outcome $label" else "Dojo ${i + 1}") + " " + el.emoji,
                color = el.main, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
            Text(
                o.text, color = Paper, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                textAlign = if (rightSide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
            )
            Text(
                when {
                    done -> "Seal earned"
                    here -> "▶ Up next"
                    o.lesson.isEmpty() -> "Lesson coming"
                    else -> "${o.lesson.size} steps"
                },
                color = if (done) Good else if (here) Gold else Faint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** The section's Gatekeeper at the end of the trail: tap to take the Section Trial. */
@Composable
private fun BossNode(deck: dev.shugyo.data.Deck, section: String, outcomes: Int, from: Float, ready: Boolean) {
    val best = Trials.best(deck.id, section)
    val cleared = best?.cleared == true
    val first = deck.objectives.firstOrNull { it.section == section }
    val keeper = remember(deck.id, section) { dev.shugyo.game.Creatures.gatekeeper(deck, section, first?.id.orEmpty()) }
    val terms = deck.objectives.filter { it.section == section }.flatMap { deck.termsFor(it) }.distinctBy { it.id }.size
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                trail(0.5f, from, null, size.height - 46.dp.toPx(), ready || cleared, false)
            }
            Box(
                Modifier
                    .size(92.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (cleared) GoodDeep else BattleColor.copy(alpha = 0.35f))
                    .border(4.dp, if (cleared) Good else BattleColor, androidx.compose.foundation.shape.CircleShape)
                    .clickable { Nav.go(Route.Trial(deck.id, section)) },
                contentAlignment = Alignment.Center,
            ) {
                dev.shugyo.game.CreatureView(keeper, Modifier.size(74.dp), stage = 2, faceLeft = true, fainted = false)
                if (cleared) Text("🏅", fontSize = 22.sp, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("⚔️ ${section.substringBefore(' ')} Section Trial", color = Paper, fontWeight = FontWeight.Bold)
        Text(
            when {
                best == null -> "The Gatekeeper waits · $terms key terms, $outcomes outcomes"
                best.cleared -> "Cleared · best ${best.percent}%"
                best.percent >= 0 -> "Best ${best.percent}% · clear at ${Trials.CLEAR}%"
                else -> "${Trials.lengths[best.checkLength.coerceIn(0, Trials.FULL)]} check ${best.check}% · seal at ${Trials.CHECK_SEAL}%+"
            },
            color = if (cleared) Good else Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
    }
}
