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
