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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.BookMeaning
import dev.shugyo.data.Deck
import dev.shugyo.data.TermSpots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A key word in a step and what the book says it means. */
private data class TermNote(val key: String, val name: String, val meaning: String, val source: String)

/**
 * A lesson step's text with every key word in its own color and tappable: the words it marks bold and every
 * key term of the set it names. Right under it, a flip card for each one: the word on the front (say what it
 * means first), the book's definition on the back. Tapping the word in the text flips its card.
 */
@Composable
fun TermText(deck: Deck, text: String, preferred: List<String>, color: Color, style: TextStyle) {
    val found = remember(deck.id, deck.terms, text, preferred) { TermSpots.find(text, deck, preferred) }
    val loose = remember(found) { found.spots.filter { it.term == null || it.term.definition.isBlank() } }
    // Bold words that aren't key terms: what the reading (or the notes) says they mean.
    val book by produceState(emptyMap<String, BookMeaning.Meaning>(), deck.id, loose) {
        if (loose.isNotEmpty()) value = withContext(Dispatchers.IO) {
            loose.mapNotNull { s -> BookMeaning.find(deck, s.name, text)?.let { s.key to it } }.toMap()
        }
    }
    val notes = remember(found, book) {
        found.spots.mapNotNull { s ->
            val t = s.term
            if (t != null && t.definition.isNotBlank()) TermNote(s.key, t.term, t.definition.trim(), "📖 Book definition")
            else book[s.key]?.let { TermNote(s.key, s.name, it.text, if (it.fromReading) "📖 From your reading" else "📖 From your notes") }
        }
    }
    var open by remember(text) { mutableStateOf(emptySet<String>()) }
    val light = onLight(color)
    val linked = notes.map { it.key }.toSet()
    val shown = remember(found, linked, light) {
        buildAnnotatedString {
            for (p in found.pieces) {
                val key = p.key
                if (key == null) {
                    append(p.text)
                    continue
                }
                val c = termColor(p.name, light)
                if (key in linked) {
                    withLink(
                        LinkAnnotation.Clickable(
                            key,
                            TextLinkStyles(SpanStyle(color = c, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)),
                        ) { open = open + key },
                    ) { append(p.text) }
                } else {
                    withStyle(SpanStyle(color = c, fontWeight = FontWeight.Bold)) { append(p.text) }
                }
            }
        }
    }
    Text(shown, color = color, style = style)
    if (notes.isNotEmpty()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🔑 KEY TERMS HERE · SAY IT, THEN FLIP", style = Label)
            notes.forEach { n ->
                FlipTerm(n, n.key in open) { open = if (n.key in open) open - n.key else open + n.key }
            }
        }
    }
}

/** A flip card: the term on the front, the book's meaning on the back. */
@Composable
private fun FlipTerm(n: TermNote, flipped: Boolean, onFlip: () -> Unit) {
    val turn by animateFloatAsState(if (flipped) 180f else 0f, tween(380), label = "flip")
    val back = turn > 90f
    val c = termColor(n.name)
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                rotationY = turn
                cameraDistance = 14f * density
            }
            .clip(shape)
            .background(CardHigh)
            .background(c.copy(alpha = if (back) 0.12f else 0.05f))
            .border(1.dp, c.copy(alpha = if (back) 0.7f else 0.35f), shape)
            .clickable(onClick = onFlip)
            .animateContentSize(tween(220)),
    ) {
        if (!back) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(50)).background(c))
                Spacer(Modifier.width(10.dp))
                Text(n.name, color = c, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text("↻ flip", color = Faint, fontSize = 12.sp)
            }
        } else {
            // Drawn mirrored, so it reads the right way round once the card has turned.
            Column(
                Modifier
                    .graphicsLayer { rotationY = 180f }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(n.name, color = c, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.height(3.dp))
                Text(n.meaning, color = Paper, fontSize = 15.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(4.dp))
                Text(n.source, color = Faint, fontSize = 11.sp)
            }
        }
    }
}

// ================================================================ tappable key terms anywhere

/** A key word that was tapped: one of the set's key terms, or a bold word to look up in the book. */
data class Tapped(val name: String, val term: dev.shugyo.data.Term?)

/**
 * Text with its key words colored and tappable (key terms by any name, and **bold** words); [onTap] says
 * which. Taps elsewhere on the text pass through to whatever is underneath (a card that flips, say).
 */
@Composable
fun LinkedText(
    deck: Deck,
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    preferred: List<String> = emptyList(),
    onTap: (Tapped) -> Unit,
) {
    val found = remember(deck.id, deck.terms, text, preferred) { TermSpots.find(text, deck, preferred) }
    val light = onLight(color)
    val tap = androidx.compose.runtime.rememberUpdatedState(onTap)
    val shown = remember(found, light) {
        val spots = found.spots.associateBy { it.key }
        buildAnnotatedString {
            for (p in found.pieces) {
                val key = p.key
                if (key == null) {
                    append(p.text)
                    continue
                }
                val c = termColor(p.name, light)
                val spot = spots[key]
                withLink(
                    LinkAnnotation.Clickable(
                        key,
                        TextLinkStyles(SpanStyle(color = c, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)),
                    ) { tap.value(Tapped(spot?.term?.term ?: p.text, spot?.term)) },
                ) { append(p.text) }
            }
        }
    }
    Text(shown, color = color, style = style, modifier = modifier)
}

/** A row of an objective's key terms as small colored chips; tap one to see what it means. */
@Composable
fun TermChips(terms: List<dev.shugyo.data.Term>, onTap: (Tapped) -> Unit) {
    if (terms.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("🔑 KEY TERMS · TAP TO REVIEW", style = Label)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            terms.forEach { t ->
                val c = termColor(t.term)
                Text(
                    t.term, color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CardHigh)
                        .border(1.dp, c.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable { onTap(Tapped(t.term, t)) }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** What a tapped key word means: the book's definition (or its reading), the memory trick and an example. */
@Composable
fun TermDialog(deck: Deck, tap: Tapped, onClose: () -> Unit) {
    val t = tap.term
    // (searched yet, what the reading says)
    val search by produceState<Pair<Boolean, BookMeaning.Meaning?>>(false to null, deck.id, tap.name) {
        value = if (t == null || t.definition.isBlank()) true to withContext(Dispatchers.IO) { BookMeaning.find(deck, tap.name) } else true to null
    }
    val looked = search.second
    val meaning = t?.definition?.takeIf { it.isNotBlank() } ?: looked?.text
    val c = termColor(tap.name)
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Card)
                .border(1.5.dp, c.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                .clickable(onClick = onClose)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tap.name, color = c, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Text(
                meaning ?: if (search.first) "No definition for this one in your reading or notes." else "Looking it up in your reading…",
                color = if (meaning != null) Paper else Faint, fontSize = 17.sp, lineHeight = 24.sp,
            )
            Text(
                when {
                    t?.definition?.isNotBlank() == true -> "📖 Book definition"
                    looked?.fromReading == true -> "📖 From your reading"
                    looked != null -> "📖 From your notes"
                    else -> ""
                },
                color = Faint, fontSize = 11.sp,
            )
            if (t != null && t.mnemonic.isNotBlank()) Text("🧠 " + t.mnemonic, color = Gold, fontSize = 14.sp, lineHeight = 19.sp)
            if (t != null && t.example.isNotBlank()) Text("💡 " + t.example, color = LearnColor, fontSize = 14.sp, lineHeight = 19.sp)
            Text("tap to close", color = Faint, fontSize = 12.sp, modifier = Modifier.align(Alignment.End))
        }
    }
}
