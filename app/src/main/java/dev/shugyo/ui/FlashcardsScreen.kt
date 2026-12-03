package dev.shugyo.ui

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.LaunchedEffect
import dev.shugyo.data.Prefs
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Deck
import dev.shugyo.data.Srs
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Species

/** The kinds of flashcard (by the letter their ids start with), as the filter chips name them. */
private val cardKinds = listOf('t' to "Key terms", 'l' to "Concepts", 'o' to "Outcomes", 'c' to "Facts", 'f' to "Diagrams")

/**
 * Flashcards. "Today" is spaced repetition: due cards first, then today's new ones. "All" and each book
 * section (13.1, 13.2…) show every card there straight away, nothing to unlock: the outcome, the lesson's
 * concepts, then the key terms, facts and diagrams, in the book's order (or shuffled).
 */
@Composable
fun FlashcardsScreen(deckId: String, all: Boolean, starredOnly: Boolean) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val p = Store.progress(deck.id)
    val settings by Prefs.settings.collectAsState()
    val kinds = settings.cardKinds.ifEmpty { "tlocf" }
    var scope by remember { mutableStateOf(if (starredOnly) "starred" else if (all) "all" else "today") }
    var shuffle by remember { mutableStateOf(true) }
    var definitionFirst by remember { mutableStateOf(false) }
    val order = remember(deck) { Srs.inBookOrder(deck) }
    val objectiveOf = remember(order) { order.toMap() }
    fun sectionOf(id: String) = deck.objective(objectiveOf[id].orEmpty())?.section?.substringBefore(' ').orEmpty()
    fun kindOk(id: String) = id.firstOrNull()?.let { it in kinds } ?: false
    val sections = remember(deck) { deck.objectives.map { it.section.substringBefore(' ') }.filter { it.isNotBlank() }.distinct() }
    val counts = remember(order, kinds) { order.filter { kindOk(it.first) }.groupingBy { sectionOf(it.first) }.eachCount() }
    val present = remember(order) { order.mapNotNull { it.first.firstOrNull() }.toSet() }
    val queue = remember(scope, kinds, shuffle) {
        mutableStateListOf<String>().apply {
            val inOrder = order.map { it.first }.filter(::kindOk)
            val ids = when {
                scope == "starred" -> inOrder.filter { it in p.starred }
                scope == "today" ->
                    Srs.dueCards(deck, p).filter(::kindOk).shuffled() + Srs.newCards(deck, p).filter(::kindOk).take(Srs.newLeftToday(p))
                scope == "all" -> inOrder
                else -> inOrder.filter { sectionOf(it) == scope.removePrefix("s:") }
            }
            addAll(if (shuffle && scope != "today") ids.shuffled() else ids)
        }
    }
    // Cards in their learning steps, waiting out their minutes (card → when it's back). When one is due it
    // joins the queue right after the card you're on.
    val waiting = remember(scope, kinds, shuffle) {
        mutableStateMapOf<String, Long>().apply {
            if (scope == "today") putAll(Srs.learningSoon(deck, p).filterKeys { kindOk(it) && it !in queue })
        }
    }
    var clock by remember { mutableLongStateOf(Srs.now()) }
    LaunchedEffect(waiting.size, scope, kinds, shuffle) {
        while (waiting.isNotEmpty()) {
            clock = Srs.now()
            val ready = waiting.filterValues { it <= clock }.entries.sortedBy { it.value }.map { it.key }
            for (id in ready) {
                waiting.remove(id)
                if (id !in queue) queue.add(if (queue.isEmpty()) 0 else 1, id)
            }
            kotlinx.coroutines.delay(1000)
        }
    }
    val bout = remember(deck.id) {
        Bout(
            if (Creatures.hasPartner()) Creatures.partner() else null, Creatures.forKey(deck, "wild", ""), 1, "",
            BOND_HP, 50, FoeKind.WILD, BOND_HP, befriends = true,
        )
    }
    var done by remember(scope, kinds, shuffle) { mutableIntStateOf(0) }
    var known by remember(scope, kinds, shuffle) { mutableIntStateOf(0) }
    var xp by remember(scope, kinds, shuffle) { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var cheer by remember { mutableStateOf("") }
    var happy by remember { mutableIntStateOf(0) }
    var startle by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(cheer) {
        if (cheer.isNotEmpty()) {
            kotlinx.coroutines.delay(2600)
            cheer = ""
        }
    }
    val total = done + queue.size + waiting.size

    Screen(
        "Wild Encounters", subtitle = deck.title, buddy = true,
        actions = {
            Text(
                if (definitionFirst) "Def → Term" else "Term → Def",
                color = CardsColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        definitionFirst = !definitionFirst
                        flipped = false
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
    ) {
        CardFilters(
            scopes = buildList {
                add("today" to "Today")
                add("all" to "All")
                if (p.starred.isNotEmpty() || scope == "starred") add("starred" to "★ Starred")
                sections.forEach { add("s:$it" to "$it · ${counts[it] ?: 0}") }
            },
            scope = scope,
            onScope = { k ->
                scope = k
                shuffle = !k.startsWith("s:")
                flipped = false
            },
            kinds = cardKinds.filter { it.first in present },
            on = kinds,
            onKind = { c ->
                val next = if (c in kinds) kinds.replace(c.toString(), "") else kinds + c
                if (next.isNotEmpty()) Prefs.update { it.copy(cardKinds = next) }
                flipped = false
            },
            shuffle = if (scope == "today") null else shuffle,
            onShuffle = {
                shuffle = !shuffle
                flipped = false
            },
        )
        if (queue.isEmpty() && waiting.isNotEmpty()) {
            // Everything left is waiting out a learning step: count down to the next one.
            val (nextId, at) = waiting.entries.minBy { it.value }.toPair()
            val secs = ((at - clock) / 1000).coerceAtLeast(0)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("⏳", fontSize = 52.sp, modifier = Modifier.floaty())
                Text("Next card back in %d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.headlineSmall, color = Paper)
                Spacer(Modifier.height(8.dp))
                Text(
                    "${waiting.size} card" + (if (waiting.size == 1) " is" else "s are") + " in their learning steps. " +
                        "Seeing them again after a short gap, once you've half-forgotten, is what makes them stick.",
                    color = Faint, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                BigButton("Show it now", {
                    waiting.remove(nextId)
                    queue.add(nextId)
                }, Modifier.fillMaxWidth(), color = CardsColor, textColor = Ink)
                Spacer(Modifier.height(10.dp))
                GhostButton("Done for now", { Nav.back() }, Modifier.fillMaxWidth())
            }
            return@Screen
        }
        if (queue.isEmpty()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (done > 0) {
                    Text("🎉", fontSize = 56.sp)
                    Text("Session complete!", style = MaterialTheme.typography.headlineSmall, color = Paper)
                    Spacer(Modifier.height(8.dp))
                    Text("$done cards · $known known · +$xp XP", color = Soft)
                } else if (scope == "today") {
                    Text("🌸", fontSize = 56.sp)
                    Text("All caught up", style = MaterialTheme.typography.headlineSmall, color = Paper)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (deck.terms.isEmpty()) "This set has no key terms yet." else "No cards are due right now. Pick a section above, or review everything now.",
                        color = Faint, textAlign = TextAlign.Center,
                    )
                } else {
                    Text("🃏", fontSize = 56.sp)
                    Text("No cards here", style = MaterialTheme.typography.headlineSmall, color = Paper)
                    Spacer(Modifier.height(8.dp))
                    Text("Try turning on more card types above.", color = Faint, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                if (deck.terms.isNotEmpty() && scope != "all") {
                    BigButton("Review all ${order.count { kindOk(it.first) }} cards", {
                        scope = "all"
                        shuffle = true
                        flipped = false
                    }, Modifier.fillMaxWidth(), color = CardsColor, textColor = Ink)
                    Spacer(Modifier.height(10.dp))
                }
                GhostButton("Done", { Nav.back() }, Modifier.fillMaxWidth())
            }
            return@Screen
        }

        val cardId = queue.first()
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${done + 1} / $total", color = Faint, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("+$xp XP", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Bar(done.toFloat() / total.coerceAtLeast(1), CardsColor, height = 6.dp)
        }
        // The card's creature on the battle stage: knowing the card lands a hit, and a full bond befriends it.
        val box = p.cards[cardId]?.box ?: 0
        val onStage = remember { mutableStateOf("") }
        LaunchedEffect(cardId) {
            if (onStage.value == cardId) return@LaunchedEffect
            val firstOne = onStage.value.isEmpty()
            onStage.value = cardId
            if (bout.myHp == 0) {
                bout.revive()
                bout.say(Who.SYS, "${bout.me.first.name} ate an onigiri! 🍙 Back to full HP.")
            }
            val c = creatureFor(deck, cardId)
            if (firstOne) {
                bout.newFoe(c, bondHp(box), 1, bond(box), BOND_HP)
                bout.intro()
            } else {
                bout.newFoe(
                    c, bondHp(box), 1, bond(box), BOND_HP,
                    line = when {
                        box >= Srs.MASTERED_BOX -> "Your friend ${c.name} wants to spar!"
                        box > 0 -> "${c.name} is back! ${c.element.emoji}"
                        else -> "A wild ${c.name} appeared! ${c.element.emoji}"
                    },
                )
            }
        }
        BattleStage(bout, Modifier.padding(top = 6.dp), height = 196.dp)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            val tag = deck.objective(objectiveOf[cardId].orEmpty())?.let { deck.outcomeLabel(it) }.orEmpty()
            FlipCard(deck, cardId, tag, flipped, definitionFirst) { flipped = !flipped }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(12.dp),
        ) {
            if (!flipped) {
                BigButton("Show answer", { flipped = true }, Modifier.fillMaxWidth(), color = CardsColor, textColor = Ink)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(Srs.Grade.AGAIN, "Again", Bad),
                        Triple(Srs.Grade.HARD, "Hard", Gold),
                        Triple(Srs.Grade.GOOD, "Good", Good),
                        Triple(Srs.Grade.EASY, "Easy", LearnColor),
                    ).forEach { (g, label, color) ->
                        GradeButton(label, Srs.nextLabel(p.cards[cardId], g), color, Modifier.weight(1f)) {
                            val backIn = Srs.nextLabel(p.cards[cardId], g)
                            val next = Srs.grade(p.cards[cardId], g)
                            val learning = next.step >= 0
                            val wasNew = cardId !in p.cards
                            val before = p.cards[cardId]?.box ?: 0
                            p.cards[cardId] = next
                            if (cardId.startsWith("t:")) p.seen.add(cardId.removePrefix("t:"))
                            if (g == Srs.Grade.AGAIN) startle++ else happy++
                            Fx.answer(g != Srs.Grade.AGAIN, spark = false)
                            dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.CARD)
                            val term = if (cardId.startsWith("t:")) deck.term(cardId.removePrefix("t:"))?.term.orEmpty() else ""
                            if (g == Srs.Grade.AGAIN) {
                                bout.miss((bout.myHp - 10).coerceAtLeast(0), "−10", term)
                            } else {
                                val was = bout.foeHp
                                val now = bondHp(next.box, ending = true)
                                val back = "⏱ $backIn"
                                bout.hit(now, if (learning) back else if (now == was) "Graze!" else "−${was - now}", term, strong = g == Srs.Grade.EASY)
                                bout.retitle(bond(next.box))
                            }
                            if (before < Srs.MASTERED_BOX && next.box >= Srs.MASTERED_BOX) {
                                if (cardId.startsWith("t:")) p.friends.add(cardId.removePrefix("t:"))
                                cheer = "🤝 You befriended ${bout.foe.name}!"
                                Stats.award(10)
                                xp += 10
                            }
                            if (wasNew) Srs.noteNewSeen(p)
                            Store.progressChanged(deck.id)
                            val gained = if (g == Srs.Grade.AGAIN) 1 else if (g == Srs.Grade.HARD) 2 else 3
                            Stats.award(gained)
                            xp += gained
                            queue.removeAt(0)
                            when {
                                // In its learning steps: it waits out its minutes, then comes back.
                                learning -> waiting[cardId] = next.dueAt
                                // No learning steps: see it again in a few cards.
                                g == Srs.Grade.AGAIN -> queue.add(minOf(3, queue.size), cardId)
                                else -> {
                                    done++
                                    if (g != Srs.Grade.HARD) known++
                                }
                            }
                            flipped = false
                        }
                    }
                }
            }
        }
    }
}

/** The creature a flashcard belongs to: a term's own creature, or one from its dojo. */
private fun creatureFor(deck: Deck, cardId: String): Species {
    val id = cardId.substringAfter(':')
    return when {
        cardId.startsWith("t:") -> deck.term(id)?.let { Creatures.forTerm(deck, it) }
        cardId.startsWith("c:") -> deck.card(id)?.let { Creatures.forKey(deck, cardId, it.objective) }
        cardId.startsWith("f:") -> deck.figure(id)?.let { Creatures.forKey(deck, cardId, it.objective) }
        cardId.startsWith("o:") -> Creatures.forKey(deck, cardId, id)
        cardId.startsWith("l:") -> Creatures.forKey(deck, cardId, id.substringBeforeLast(':'))
        else -> null
    } ?: Creatures.forKey(deck, cardId, "")
}

@Composable
private fun GradeButton(label: String, sub: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.18f), contentColor = color),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(sub, fontSize = 11.sp, color = color.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun FlipCard(deck: Deck, cardId: String, tag: String, flipped: Boolean, definitionFirst: Boolean, onTap: () -> Unit) {
    val rotation by animateFloatAsState(if (flipped) 180f else 0f, tween(380), label = "flip")
    val showBack = rotation > 90f
    val shape = RoundedCornerShape(24.dp)
    val p = Store.progress(deck.id)
    var starred by remember(cardId) { mutableStateOf(cardId in p.starred) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 14f * density
            }
            .clip(shape)
            .background(if (showBack) CardHigh else Card)
            .border(1.5.dp, if (showBack) CardsColor.copy(alpha = 0.5f) else Hairline, shape)
            .clickable(onClick = onTap),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationY = if (showBack) 180f else 0f }
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val term = if (cardId.startsWith("t:")) deck.term(cardId.removePrefix("t:")) else null
            val fig = if (cardId.startsWith("f:")) deck.figures.firstOrNull { it.id == cardId.removePrefix("f:") } else null
            val fact = if (cardId.startsWith("c:")) deck.card(cardId.removePrefix("c:")) else null
            val outcome = if (cardId.startsWith("o:")) deck.objective(cardId.removePrefix("o:")) else null
            val concept = if (cardId.startsWith("l:")) {
                val rest = cardId.removePrefix("l:")
                deck.objective(rest.substringBeforeLast(':'))?.lesson?.getOrNull(rest.substringAfterLast(':').toIntOrNull() ?: -1)
            } else null
            when {
                outcome != null && !showBack -> {
                    Text("LEARNING OUTCOME", style = Label)
                    Spacer(Modifier.height(12.dp))
                    RichText(
                        outcome.text, color = Paper,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 21.sp, lineHeight = 30.sp, textAlign = TextAlign.Center),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Answer it from memory, then flip.", color = Faint, fontSize = 13.sp)
                }
                outcome != null -> {
                    RichText(outcome.text, color = Faint, style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center))
                    Spacer(Modifier.height(14.dp))
                    RichText(
                        outcome.answer.ifBlank { outcome.recap.ifBlank { outcome.explain } }, color = Paper,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp),
                    )
                }
                concept != null && !showBack -> {
                    Text("CONCEPT", style = Label)
                    Spacer(Modifier.height(12.dp))
                    Text(concept.title, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 26.sp, textAlign = TextAlign.Center, lineHeight = 34.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("What's the idea? Say it, then flip.", color = Faint, fontSize = 13.sp)
                }
                concept != null -> {
                    Text(concept.title, color = CardsColor, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    RichText(concept.text, color = Paper, style = MaterialTheme.typography.bodyLarge)
                    concept.figure.takeIf { it.isNotBlank() }?.let { deck.figure(it) }?.let { fig ->
                        Spacer(Modifier.height(12.dp))
                        LocalImage(
                            Store.figureFile(deck.id, fig),
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    val names = concept.terms.mapNotNull { deck.term(it)?.term }
                    if (names.isNotEmpty()) Back("🏷 Key terms", names.joinToString(" · "), NotesColor)
                }
                term != null && !showBack && !definitionFirst -> {
                    Text("TERM", style = Label)
                    Spacer(Modifier.height(12.dp))
                    Text(term.term, color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 30.sp, textAlign = TextAlign.Center, lineHeight = 38.sp)
                }
                term != null && !showBack -> {
                    Text("WHAT TERM IS THIS?", style = Label)
                    Spacer(Modifier.height(12.dp))
                    RichText(term.definition.ifBlank { term.simple }, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center))
                }
                term != null -> {
                    if (definitionFirst) {
                        Text(term.term, color = CardsColor, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 26.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                    }
                    if (!definitionFirst && term.definition.isNotBlank()) {
                        RichText(term.definition, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center))
                    }
                    if (term.simple.isNotBlank()) Back("🗣 In plain words", term.simple, LearnColor)
                    if (term.mnemonic.isNotBlank()) Back("🧠 Memory trick", term.mnemonic, Gold)
                    if (term.example.isNotBlank()) Back("💡 Example", term.example, NotesColor)
                }
                fact != null && !showBack -> {
                    Text("QUESTION", style = Label)
                    Spacer(Modifier.height(12.dp))
                    RichText(
                        fact.front, color = Paper,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 22.sp, lineHeight = 31.sp, textAlign = TextAlign.Center),
                    )
                }
                fact != null -> {
                    RichText(fact.front, color = Faint, style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center))
                    Spacer(Modifier.height(14.dp))
                    RichText(
                        fact.back, color = Paper,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 29.sp, textAlign = TextAlign.Center),
                    )
                }
                fig != null && !showBack -> {
                    Text("WHAT DOES THIS SHOW?", style = Label)
                    Spacer(Modifier.height(12.dp))
                    LocalImage(
                        Store.figureFile(deck.id, fig),
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White),
                        contentScale = ContentScale.Fit,
                    )
                }
                fig != null -> {
                    if (fig.caption.isNotBlank()) {
                        Text(fig.caption, color = CardsColor, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                    }
                    RichText(fig.explain, color = Paper, style = MaterialTheme.typography.bodyLarge)
                    if (fig.labels.isNotEmpty()) Back("🏷 Labels", fig.labels.joinToString(" · "), NotesColor)
                }
                else -> Text("This card is missing.", color = Faint)
            }
        }
        if (tag.isNotEmpty()) {
            Text(
                tag, color = CardsColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .graphicsLayer { rotationY = if (showBack) 180f else 0f }
                    .padding(16.dp),
            )
        }
        Text(
            if (starred) "★" else "☆", color = if (starred) Gold else Faint, fontSize = 24.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer { rotationY = if (showBack) 180f else 0f }
                .clip(RoundedCornerShape(50))
                .clickable {
                    starred = !starred
                    if (starred) p.starred.add(cardId) else p.starred.remove(cardId)
                    Store.progressChanged(deck.id)
                }
                .padding(14.dp),
        )
    }
}

@Composable
private fun Back(label: String, text: String, color: Color) {
    Spacer(Modifier.height(16.dp))
    Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(4.dp))
    RichText(text, color = Soft, style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center))
}

/** Which cards: Today / All / Starred / a book section, and which kinds; plus shuffle (null: not offered). */
@Composable
private fun CardFilters(
    scopes: List<Pair<String, String>>,
    scope: String,
    onScope: (String) -> Unit,
    kinds: List<Pair<Char, String>>,
    on: String,
    onKind: (Char) -> Unit,
    shuffle: Boolean?,
    onShuffle: () -> Unit,
) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            scopes.forEach { (key, label) -> FilterChip(label, key == scope, CardsColor) { onScope(key) } }
        }
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            kinds.forEach { (c, label) -> FilterChip(label, c in on, LearnColor) { onKind(c) } }
            if (shuffle != null) FilterChip("🔀 Shuffle", shuffle, Gold, onShuffle)
        }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = if (on) Ink else Soft,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) color else CardHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/** A creature's HP is how far its bond has to go: full when new, empty when befriended. */
private const val BOND_HP = Srs.MASTERED_BOX * 10

/** HP for a card in [box]; a friend you're reviewing still takes one hit ([ending]: after grading, 0 when full). */
private fun bondHp(box: Int, ending: Boolean = false): Int {
    val left = (Srs.MASTERED_BOX - box).coerceAtLeast(0) * 10
    return if (left == 0 && !ending) 10 else left
}

private fun bond(box: Int) = "Bond " + "♥".repeat(minOf(box, Srs.MASTERED_BOX)) + "♡".repeat((Srs.MASTERED_BOX - box).coerceAtLeast(0))
