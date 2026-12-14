package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.ai.Ai
import dev.shugyo.build.Gists
import dev.shugyo.data.Deck
import dev.shugyo.data.SpeedRead
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.data.Term
import dev.shugyo.data.TermSpots
import dev.shugyo.data.shuffledChoices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where you stopped reading each set. */
private object ReadSpot {
    private fun file(deckId: String) = File(Store.dir(deckId), "speedread.txt")
    fun get(deckId: String) = runCatching { file(deckId).readText().trim().toInt() }.getOrDefault(0)
    fun set(deckId: String, i: Int) = runCatching { file(deckId).writeText(i.toString()) }
}

/**
 * Speed Read: the book you scanned, section by section, nothing left out, made quick to get through. The
 * sentences that carry the facts are bright and the rest is dimmed (tap a paragraph to brighten it), key
 * terms are colored and tappable for the book's definition, a one-line "In short" sits over longer
 * paragraphs, and each section ends with a few questions on it.
 */
@Composable
fun SpeedReadScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val withBook = remember(decks) { decks.filter { SpeedRead.has(it.id) } }
    var chosen by remember { mutableStateOf(deckId.ifEmpty { withBook.lastOrNull()?.id.orEmpty() }) }
    val deck = decks.firstOrNull { it.id == chosen }

    Screen("Speed Read", subtitle = deck?.title ?: "The book, fast") {
        if (withBook.size > 1) {
            FlowRow(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                withBook.forEach { d -> Chip(d.title.substringBefore(':').ifBlank { d.title }, d.id == chosen) { chosen = d.id } }
            }
        }
        if (deck == null) {
            Text(
                "No scanned pages yet. Sets built from book scans keep their pages; build one from the Moodle book to read it here.",
                color = Soft, modifier = Modifier.padding(16.dp),
            )
            return@Screen
        }
        Reader(deck)
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Reader(deck: Deck) {
    val book by produceState<SpeedRead.Book?>(null, deck.id, deck.terms.size) {
        value = withContext(Dispatchers.Default) { SpeedRead.book(deck) }
    }
    val b = book
    if (b == null) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LearnColor) }
        return
    }
    if (b.parts.isEmpty()) {
        Text("This set's pages came out empty.", color = Soft, modifier = Modifier.padding(16.dp))
        return
    }
    val known = remember(b, deck) { deck.copy(terms = deck.terms + b.glossary.keys.mapIndexed { i, k -> Term("g$i", k, b.glossary.getValue(k), "", "", "", "") }) }
    var at by remember(deck.id) { mutableIntStateOf(ReadSpot.get(deck.id).coerceIn(0, b.parts.size - 1)) }
    val part = b.parts[at.coerceIn(0, b.parts.size - 1)]
    var bright by remember { mutableStateOf(false) }
    var showGists by remember { mutableStateOf(true) }
    var gistTick by remember { mutableIntStateOf(0) }
    var making by remember { mutableStateOf(false) }
    val gists = remember(deck.id, gistTick) { Gists.saved(deck.id) }
    var term by remember { mutableStateOf<Term?>(null) }
    val list = rememberLazyListState()

    LaunchedEffect(deck.id, at) {
        ReadSpot.set(deck.id, at)
        list.scrollToItem(0)
        term = null
        // The "In short" lines for this section, then the next one (so it's ready when you get there).
        if (Ai.ready()) {
            making = true
            for (p in listOfNotNull(part, b.parts.getOrNull(at + 1))) {
                runCatching { Gists.make(deck.id, p) }
                gistTick++
            }
            making = false
        }
    }

    // Header: where you are, and how to read.
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Section ${at + 1} of ${b.parts.size} · ~${part.minutes} min",
                style = Label, modifier = Modifier.weight(1f),
            )
            if (making) CircularProgressIndicator(Modifier.size(14.dp), color = Gold, strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            b.parts.indices.forEach { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (i <= at) LearnColor else CardHigh)
                        .clickable { at = i },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Every line bright", color = Soft, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(bright, { bright = it }, colors = SwitchDefaults.colors(checkedTrackColor = LearnColor))
        }
        if (Ai.ready()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("💡 \"In short\" lines", color = Soft, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Switch(showGists, { showGists = it }, colors = SwitchDefaults.colors(checkedTrackColor = Gold))
        }
    }

    Box(Modifier.weight(1f)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title:$at") {
                Text(
                    listOf(part.number, part.title).filter { it.isNotBlank() }.joinToString("  ").ifBlank { deck.title },
                    color = Paper, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp,
                )
            }
            items(part.blocks, key = { "$at:${it.id}" }) { bl ->
                when (bl) {
                    is SpeedRead.Heading -> Text(bl.text, color = LearnColor, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
                    is SpeedRead.Para -> ReadPara(bl, known, bright, if (showGists) gists[Gists.key(bl)] else null) { term = it }
                    is SpeedRead.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        bl.items.forEach { item ->
                            ReadPara(SpeedRead.Para("x", listOf(SpeedRead.Sentence("•  $item", true))), known, true, null) { term = it }
                        }
                    }
                    is SpeedRead.Fig -> FigureBlock(deck, bl.caption)
                    is SpeedRead.Table -> {
                        val head = bl.rows.firstOrNull().orEmpty()
                        TableView(dev.shugyo.data.TableBlock(bl.id, bl.title, head, bl.rows.drop(1), "", ""))
                    }
                }
            }
            item(key = "check:$at") { SectionCheck(deck, part, at) }
            item(key = "nav:$at") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("← Back", { if (at > 0) at-- }, Modifier.weight(1f), enabled = at > 0)
                    if (at < b.parts.size - 1) {
                        BigButton("Next section →", {
                            Stats.award(5)
                            at++
                        }, Modifier.weight(2f), color = LearnColor, textColor = Ink)
                    } else {
                        BigButton("Done ✓", {
                            Stats.award(10)
                            Nav.back()
                        }, Modifier.weight(2f), color = Good, textColor = Ink)
                    }
                }
            }
        }
        // The tapped key term and what the book says it means.
        term?.let { t ->
            val gloss = b.glossary[t.term]
            InkCard(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(12.dp),
                color = CardHigh, border = termColor(t.term).copy(alpha = 0.6f), onClick = { term = null },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.term, color = termColor(t.term), fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    Text("✕", color = Faint, fontSize = 16.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(gloss ?: t.definition, color = Paper, fontSize = 15.sp, lineHeight = 21.sp)
                if (t.mnemonic.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("🧠 " + t.mnemonic, color = Gold, fontSize = 13.sp, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(if (gloss != null) "📖 The book's glossary" else "📖 Book definition", color = Faint, fontSize = 11.sp)
            }
        }
    }
}

/** One paragraph: fact sentences bright, the rest dimmed until tapped; key terms colored and tappable. */
@Composable
private fun ReadPara(p: SpeedRead.Para, known: Deck, allBright: Boolean, gist: String?, onTerm: (Term) -> Unit) {
    var open by remember(p.id) { mutableStateOf(false) }
    val full = allBright || open
    val text = remember(p, known, full) {
        buildAnnotatedString {
            p.sentences.forEachIndexed { i, s ->
                if (i > 0) append(' ')
                val lit = full || s.key
                val base = if (lit) Paper else Faint.copy(alpha = 0.8f)
                for (piece in TermSpots.find(s.text, known).pieces) {
                    val key = piece.key
                    val t = key?.let { k -> known.terms.firstOrNull { it.id == k } }
                    if (t == null) {
                        withStyle(SpanStyle(color = base)) { append(piece.text) }
                        continue
                    }
                    val c = termColor(piece.name).let { if (lit) it else it.copy(alpha = 0.6f) }
                    withLink(
                        LinkAnnotation.Clickable(
                            key,
                            TextLinkStyles(SpanStyle(color = c, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)),
                        ) { onTerm(t) },
                    ) { append(piece.text) }
                }
            }
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { open = !open },
    ) {
        if (gist != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Gold.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) { RichText("💡 $gist", color = Color(0xFFF6DFA8), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp)) }
            Spacer(Modifier.height(5.dp))
        }
        Text(text, fontSize = 17.sp, lineHeight = 26.sp)
    }
}

/** A figure the book had here: its picture when the set kept it, and its caption. */
@Composable
private fun FigureBlock(deck: Deck, caption: String) {
    val norm = remember(caption) { TermSpots.norm(caption).take(40) }
    val fig = remember(deck, norm) { deck.figures.firstOrNull { TermSpots.norm(it.caption).take(40) == norm && norm.length >= 10 } }
    InkCard(Modifier.fillMaxWidth(), color = CardHigh) {
        if (fig != null) {
            LocalImage(
                Store.figureFile(deck.id, fig),
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.height(6.dp))
        }
        Text("🖼 $caption", color = Soft, fontSize = 13.sp, lineHeight = 18.sp)
        if (fig != null && fig.explain.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            RichText("🔍 " + fig.explain, color = Paper, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A few questions on the section just read, so it sticks. */
@Composable
private fun SectionCheck(deck: Deck, part: SpeedRead.Part, at: Int) {
    val qs = remember(deck, part.number) {
        if (part.number.isBlank()) emptyList() else {
            val objs = deck.objectives.filter { it.section.substringBefore(' ') == part.number }
            val pool = objs.flatMap { deck.questionsFor(it) }.shuffled()
            (1..3).mapNotNull { l -> pool.firstOrNull { it.level == l } }.let { picked ->
                (picked + pool.filter { it !in picked }).take(4)
            }.map { it.shuffledChoices() }
        }
    }
    if (qs.isEmpty()) return
    val states = remember(deck.id, at) { qs.associate { it.id to QState() } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(4.dp))
        Text("🎯 Did it stick?", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("A few questions on this section, before you move on.", color = Faint, fontSize = 13.sp)
        qs.forEach { q -> QuestionCard(q, states.getValue(q.id)) { ok -> Stats.award(if (ok) 5 else 1) } }
    }
}
