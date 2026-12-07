package dev.shugyo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.shugyo.game.Element
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.launch

/**
 * Status conditions, like the games. On your partner they sap the special meter (and in quizzes and
 * flashcards, HP too); on a foe they leave it open (your hits charge the meter twice as fast) and, where
 * the battle decides HP, can stop its attacks.
 */
enum class Status(val code: String, val word: String, val noun: String, val emoji: String, val color: Color, val deep: Color) {
    NONE("", "", "", "", Color.Transparent, Color.Transparent),
    POISON("PSN", "was poisoned", "poison", "☠️", Color(0xFFB45CFF), Color(0xFF5B1C99)),
    PARALYZE("PAR", "is paralyzed", "paralysis", "⚡", Color(0xFFFFD43B), Color(0xFF7A5C00)),
    SLEEP("SLP", "fell asleep", "sleep", "💤", Color(0xFFA9C1D9), Color(0xFF3E5468)),
    DAZE("DZD", "is dazed", "daze", "💫", Color(0xFFFF7EB6), Color(0xFF962A62)),
    BURN("BRN", "was burned", "burn", "🔥", Color(0xFFFF7A2F), Color(0xFF9A3200)),
}

/** The status an element's attacks leave behind. */
fun statusFor(e: Element): Status = when (e) {
    Element.EMBER -> Status.BURN
    Element.TIDE -> Status.DAZE
    Element.LEAF -> Status.POISON
    Element.SPARK -> Status.PARALYZE
    Element.STONE -> Status.DAZE
    Element.MIST -> Status.SLEEP
    Element.BLOOM -> Status.SLEEP
    Element.FROST -> Status.PARALYZE
}

/** The color washed over a fighter with this status (poison, a burn), or null. */
fun statusTint(s: Status): Color? = when (s) {
    Status.POISON, Status.BURN -> s.color
    else -> null
}

/** What a foe manages on its turn, given its status. */
enum class FoeTurn { ATTACK, STUCK, ASLEEP, SELF_HIT }

/** A status's little badge on a nameplate (PSN, PAR, SLP, DZD, BRN). */
@Composable
internal fun StatusBadge(s: Status) {
    if (s == Status.NONE) return
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(s.deep)
            .border(1.dp, s.color, RoundedCornerShape(4.dp))
            .padding(horizontal = 3.dp),
    ) {
        Text(s.code, color = Color.White, fontWeight = FontWeight.Black, fontSize = 8.5.sp, lineHeight = 10.sp)
    }
}

/** The status playing out on a fighter: bubbles, sparks, Zzz, circling stars or flames. Fills the creature's box. */
@Composable
internal fun StatusOverlay(status: Status, modifier: Modifier) {
    if (status == Status.NONE) return
    val tr = rememberInfiniteTransition(label = "status")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "t")
    val flick by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(160, easing = LinearEasing)), label = "flick")
    Canvas(modifier.zIndex(2f)) {
        val w = size.width
        val h = size.height
        val d = density
        when (status) {
            Status.POISON -> for (i in 0 until 6) {
                val k = (t + i / 6f) % 1f
                val x = w * (0.22f + 0.56f * ((i * 37) % 10) / 10f) + sin((k * 6 + i) * 1.3f) * 4 * d
                val y = h * (0.85f - 0.75f * k)
                val r = (3.5f + (i % 3) * 1.6f) * d * (0.6f + k * 0.6f)
                val a = if (k > 0.75f) (1 - k) / 0.25f else 1f
                drawCircle(status.color, r, Offset(x, y), alpha = 0.75f * a)
                drawCircle(Color.White, r * 0.35f, Offset(x - r * 0.3f, y - r * 0.3f), alpha = 0.7f * a)
            }
            Status.PARALYZE -> {
                // Sparks that jump to new spots several times a second.
                val r = Random((flick * 6).toInt() + (t * 15).toInt() * 7)
                for (i in 0 until 3) {
                    val cx = w * (0.15f + r.nextFloat() * 0.7f)
                    val cy = h * (0.2f + r.nextFloat() * 0.6f)
                    zigzag(Offset(cx, cy), 14 * d, r.nextFloat() * 6.28f, status.color, 2.4f * d)
                }
            }
            Status.SLEEP -> for (i in 0 until 3) {
                val k = (t + i / 3f) % 1f
                val x = w * (0.62f + 0.3f * k)
                val y = h * (0.22f - 0.3f * k)
                val z = (6f + 5f * k) * d
                val a = if (k < 0.15f) k / 0.15f else if (k > 0.8f) (1 - k) / 0.2f else 1f
                val p = Path().apply {
                    moveTo(x - z / 2, y - z / 2)
                    lineTo(x + z / 2, y - z / 2)
                    lineTo(x - z / 2, y + z / 2)
                    lineTo(x + z / 2, y + z / 2)
                }
                drawPath(p, Color(0xFF26344A), alpha = a, style = Stroke(3.6f * d, cap = StrokeCap.Round))
                drawPath(p, Color.White, alpha = a, style = Stroke(2f * d, cap = StrokeCap.Round))
            }
            Status.DAZE -> for (i in 0 until 3) {
                val ang = (t * 2 * PI + i * 2 * PI / 3).toFloat()
                val c = Offset(w * 0.5f + cos(ang) * w * 0.28f, h * 0.08f + sin(ang) * h * 0.06f)
                val front = sin(ang) > 0
                val col = if (i % 2 == 0) Color(0xFFFFE066) else status.color
                drawPath(starPath(c, (if (front) 7f else 5f) * d), col, alpha = if (front) 1f else 0.6f)
            }
            Status.BURN -> for (i in 0 until 5) {
                val k = (t * 1.6f + i / 5f) % 1f
                val x = w * (0.2f + 0.15f * i) + sin((t * 12 + i) * 2f) * 3 * d
                val y = h * (0.9f - 0.45f * k)
                val r = 6 * d * (1 - k)
                drawCircle(Color(0xFFFFD166), r, Offset(x, y), alpha = 0.9f * (1 - k))
                drawCircle(status.color, r * 1.5f, Offset(x, y + r * 0.4f), alpha = 0.45f * (1 - k))
            }
            Status.NONE -> {}
        }
    }
}

private fun DrawScope.zigzag(c: Offset, len: Float, ang: Float, col: Color, stroke: Float) {
    val dx = cos(ang)
    val dy = sin(ang)
    val p = Path().apply {
        moveTo(c.x - dx * len, c.y - dy * len)
        lineTo(c.x - dx * len * 0.3f - dy * len * 0.35f, c.y - dy * len * 0.3f + dx * len * 0.35f)
        lineTo(c.x + dx * len * 0.3f + dy * len * 0.35f, c.y + dy * len * 0.3f - dx * len * 0.35f)
        lineTo(c.x + dx * len, c.y + dy * len)
    }
    drawPath(p, Color.White, style = Stroke(stroke * 1.8f, cap = StrokeCap.Round), alpha = 0.6f)
    drawPath(p, col, style = Stroke(stroke, cap = StrokeCap.Round))
}

internal fun starPath(c: Offset, r: Float): Path = Path().apply {
    for (i in 0 until 10) {
        val rr = if (i % 2 == 0) r else r * 0.45f
        val a = (-PI / 2 + i * PI / 5).toFloat()
        val p = Offset(c.x + cos(a) * rr, c.y + sin(a) * rr)
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

/**
 * A glowing aura behind a fighter: [power] 0 is gone, 1 is blazing. Licks of flame rise from it. The
 * foe's menace (dark and red, stronger as it gets angry) and your partner's charge-up both use it.
 */
@Composable
internal fun Aura(color: Color, power: Float, modifier: Modifier) {
    if (power <= 0.01f) return
    val tr = rememberInfiniteTransition(label = "aura")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "t")
    val pulse by tr.animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val c = Offset(w / 2, h * 0.6f)
        val rad = w * 0.62f * pulse * (0.75f + 0.25f * power)
        drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = 0.55f * power), color.copy(alpha = 0.18f * power), Color.Transparent), c, rad),
            rad, c,
        )
        for (i in 0 until 9) {
            val k = (t + i / 9f) % 1f
            val x = w * (0.12f + 0.76f * ((i * 53) % 9) / 8f)
            val y = h * (0.95f - 0.95f * k)
            val r = w * 0.05f * (1 - k) * (0.6f + power * 0.6f)
            drawCircle(color, r, Offset(x, y), alpha = 0.7f * power * (1 - k))
        }
    }
}

/** A comic speech bubble over a fighter: a battle cry, a groan, a laugh. Pops in and fades. */
@Composable
internal fun Shout(e: Pair<Long, String>?, me: Boolean, modifier: Modifier) {
    if (e == null) return
    val a = remember(e.first) { Animatable(0f) }
    LaunchedEffect(e.first) { a.animateTo(1f, tween(1300, easing = LinearEasing)) }
    val v = a.value
    if (v >= 1f) return
    Box(
        modifier
            .zIndex(5f)
            .graphicsLayer {
                val pop = (v / 0.12f).coerceAtMost(1f)
                val s = if (v < 0.12f) pop * 1.25f else if (v < 0.2f) 1.25f - (v - 0.12f) / 0.08f * 0.25f else 1f
                scaleX = s
                scaleY = s
                rotationZ = if (me) -6f else 6f
                alpha = if (v > 0.85f) 1 - (v - 0.85f) / 0.15f else 1f
                translationY = -v * 6.dp.toPx()
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (me) Color.White else Color(0xFF2A0A12))
            .border(2.dp, if (me) Color(0xFF2A0A12) else Color(0xFFFF4D6D), RoundedCornerShape(12.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            e.second, color = if (me) Color(0xFF2A0A12) else Color.White,
            fontWeight = FontWeight.Black, fontSize = 13.sp, lineHeight = 15.sp, maxLines = 1,
        )
    }
}

// ================================================================ small icons

/** A modern microphone: rounded capsule, cradle and stand, drawn in [c]. */
internal fun DrawScope.micGlyph(c: Color) {
    val w = size.width
    val h = size.height
    val cx = w / 2
    val st = w * 0.11f
    drawRoundRect(c, Offset(cx - w * 0.17f, h * 0.06f), androidx.compose.ui.geometry.Size(w * 0.34f, h * 0.5f), androidx.compose.ui.geometry.CornerRadius(w * 0.17f))
    drawArc(c, 0f, 180f, false, Offset(cx - w * 0.3f, h * 0.24f), androidx.compose.ui.geometry.Size(w * 0.6f, h * 0.48f), style = Stroke(st, cap = StrokeCap.Round))
    drawLine(c, Offset(cx, h * 0.73f), Offset(cx, h * 0.9f), st, cap = StrokeCap.Round)
    drawLine(c, Offset(cx - w * 0.17f, h * 0.92f), Offset(cx + w * 0.17f, h * 0.92f), st, cap = StrokeCap.Round)
}

/** A line-style speaker, with sound waves, or crossed out when [muted]. */
internal fun DrawScope.speakerGlyph(c: Color, muted: Boolean) {
    val w = size.width
    val h = size.height
    val st = w * 0.1f
    val body = Path().apply {
        moveTo(w * 0.08f, h * 0.38f)
        lineTo(w * 0.26f, h * 0.38f)
        lineTo(w * 0.48f, h * 0.18f)
        lineTo(w * 0.48f, h * 0.82f)
        lineTo(w * 0.26f, h * 0.62f)
        lineTo(w * 0.08f, h * 0.62f)
        close()
    }
    drawPath(body, c)
    if (muted) {
        drawLine(c, Offset(w * 0.64f, h * 0.36f), Offset(w * 0.92f, h * 0.64f), st, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.92f, h * 0.36f), Offset(w * 0.64f, h * 0.64f), st, cap = StrokeCap.Round)
    } else {
        for (r in listOf(0.2f, 0.36f)) {
            drawArc(
                c, -48f, 96f, false, Offset(w * 0.48f - w * r, h * 0.5f - w * r),
                androidx.compose.ui.geometry.Size(w * r * 2, w * r * 2), style = Stroke(st, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * "Say it": a small pill with a microphone and あ. Tap it to hear the Japanese in [text] spoken slowly.
 */
@Composable
internal fun SayButton(text: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val bump = remember { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.foundation.layout.Row(
        modifier
            .graphicsLayer {
                val k = bump.value
                val s = 1f + 0.14f * sin(k * PI.toFloat())
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFF5A6E), Color(0xFFA34BFF))))
            .clickable {
                dev.shugyo.game.Speak.say(text)
                scope.launch {
                    bump.snapTo(0f)
                    bump.animateTo(1f, tween(420))
                }
            }
            .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = if (compact) 3.dp else 5.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(if (compact) 12.dp else 14.dp)) { micGlyph(Color.White) }
        androidx.compose.foundation.layout.Spacer(Modifier.width(3.dp))
        Text("あ", color = Color.White, fontWeight = FontWeight.Black, fontSize = if (compact) 11.sp else 12.sp, lineHeight = 13.sp)
    }
}
