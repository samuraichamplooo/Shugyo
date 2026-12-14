package dev.shugyo.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/** Faces a fighter can pull, like in fighting games and anime: on top of (or instead of) its usual eyes. */
object Expr {
    const val NONE = 0
    /** Winding up: brows down, eyes narrowed. */
    const val FIERCE = 1
    /** Mid-attack: the same glare and a shout. */
    const val SHOUT = 2
    /** Just got hit: eyes squeezed >_<, mouth open. */
    const val HURT = 3
    /** Cheering: ^‿^ eyes and a big smile. */
    const val HAPPY = 4
    /** Knocked out: ✕ ✕ eyes. */
    const val KO = 5
    /** Dazed: spiral eyes. */
    const val DIZZY = 6
    /** Low on HP: worried brows, heavy lids. */
    const val TIRED = 7

    /** Whether the face replaces the usual eyes (rather than adding to them). */
    fun hidesEyes(e: Int) = e == HURT || e == HAPPY || e == KO || e == DIZZY

    /** How far the usual eyes close for this face. */
    fun lid(e: Int) = when (e) {
        FIERCE, SHOUT -> 0.32f
        TIRED -> 0.45f
        else -> 0f
    }
}

private val FaceInk = Color(0xFF241A1E)
private val MouthDark = Color(0xFF5A1A26)
private val Tongue = Color(0xFFFF7F96)

/**
 * Draws [expr]'s eyes, brows and mouth. [l] and [r] are the eye centres (the same point for a one-eyed
 * creature), [s] an eye's size and [mouth] where the mouth is, all in the drawing's own units.
 */
internal fun DrawScope.drawExpression(expr: Int, l: Offset, r: Offset, s: Float, mouth: Offset) {
    if (expr == Expr.NONE) return
    val w = s * 0.42f
    fun stroke(p: Path, c: Color = FaceInk, width: Float = w) =
        drawPath(p, c, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val eyes = if (l == r) listOf(l to 0f) else listOf(l to -1f, r to 1f)
    for ((e, side) in eyes) {
        // Toward the middle of the face: +1 for the left eye, -1 for the right (0 for a single eye).
        val inward = -side
        when (expr) {
            Expr.HURT -> {
                // > on the left eye, < on the right: squeezed shut (a one-eyed creature gets both).
                val pairs = if (side == 0f) listOf(Offset(e.x - s * 0.7f, e.y) to -1f, Offset(e.x + s * 0.7f, e.y) to 1f) else listOf(e to side)
                for ((c, sd) in pairs) {
                    val inw = -sd
                    val sz = if (side == 0f) s * 0.7f else s
                    stroke(Path().apply {
                        moveTo(c.x - inw * sz * 0.8f, c.y - sz * 0.85f)
                        lineTo(c.x + inw * sz * 0.6f, c.y)
                        lineTo(c.x - inw * sz * 0.8f, c.y + sz * 0.85f)
                    })
                }
            }
            Expr.HAPPY -> stroke(Path().apply {
                moveTo(e.x - s, e.y + s * 0.35f)
                quadraticBezierTo(e.x, e.y - s * 1.25f, e.x + s, e.y + s * 0.35f)
            })
            Expr.KO -> stroke(Path().apply {
                moveTo(e.x - s * 0.8f, e.y - s * 0.8f); lineTo(e.x + s * 0.8f, e.y + s * 0.8f)
                moveTo(e.x + s * 0.8f, e.y - s * 0.8f); lineTo(e.x - s * 0.8f, e.y + s * 0.8f)
            })
            Expr.DIZZY -> stroke(Path().apply {
                var a = 0f
                moveTo(e.x, e.y)
                while (a < 3.6f * Math.PI.toFloat()) {
                    val rr = s * a / (3.6f * Math.PI.toFloat())
                    lineTo(e.x + rr * cos(a), e.y + rr * sin(a))
                    a += 0.35f
                }
            }, width = w * 0.75f)
            Expr.FIERCE, Expr.SHOUT -> drawPath(Path().apply {
                // Brows slanting down toward the middle.
                val ox = if (side == 0f) -s * 1.3f else -inward * s * 1.25f
                val ix = if (side == 0f) s * 1.3f else inward * s * 0.85f
                moveTo(e.x + ox, e.y - s * 2.05f)
                lineTo(e.x + ix, e.y - s * 1.2f)
                lineTo(e.x + ix, e.y - s * 0.75f)
                lineTo(e.x + ox, e.y - s * 1.55f)
                close()
            }, FaceInk)
            Expr.TIRED -> stroke(Path().apply {
                // Worried brows: up toward the middle.
                val ox = if (side == 0f) -s else -inward * s * 1.1f
                val ix = if (side == 0f) s else inward * s * 0.8f
                moveTo(e.x + ox, e.y - s * 1.35f)
                lineTo(e.x + ix, e.y - s * 1.85f)
            }, width = w * 0.8f)
        }
    }
    // Mouths.
    when (expr) {
        Expr.HURT -> drawOval(MouthDark, Offset(mouth.x - s * 0.75f, mouth.y - s * 0.35f), Size(s * 1.5f, s * 1.1f))
        Expr.SHOUT -> {
            drawOval(MouthDark, Offset(mouth.x - s * 0.95f, mouth.y - s * 0.45f), Size(s * 1.9f, s * 1.5f))
            drawOval(Tongue, Offset(mouth.x - s * 0.55f, mouth.y + s * 0.35f), Size(s * 1.1f, s * 0.6f))
        }
        Expr.HAPPY -> {
            drawPath(Path().apply {
                moveTo(mouth.x - s * 1.05f, mouth.y - s * 0.2f)
                quadraticBezierTo(mouth.x, mouth.y + s * 1.7f, mouth.x + s * 1.05f, mouth.y - s * 0.2f)
                close()
            }, MouthDark)
            drawOval(Tongue, Offset(mouth.x - s * 0.45f, mouth.y + s * 0.4f), Size(s * 0.9f, s * 0.45f))
        }
        Expr.KO -> drawOval(MouthDark, Offset(mouth.x - s * 0.45f, mouth.y - s * 0.2f), Size(s * 0.9f, s * 0.8f))
        Expr.DIZZY -> stroke(Path().apply {
            moveTo(mouth.x - s, mouth.y)
            quadraticBezierTo(mouth.x - s * 0.5f, mouth.y - s * 0.5f, mouth.x, mouth.y)
            quadraticBezierTo(mouth.x + s * 0.5f, mouth.y + s * 0.5f, mouth.x + s, mouth.y)
        }, width = w * 0.7f)
    }
}

/** A sweat drop (hurt, tired) at [at], [s] tall. */
internal fun DrawScope.sweat(at: Offset, s: Float, alpha: Float = 1f) {
    val p = Path().apply {
        moveTo(at.x, at.y - s)
        cubicTo(at.x + s * 0.7f, at.y, at.x + s * 0.6f, at.y + s * 0.8f, at.x, at.y + s * 0.8f)
        cubicTo(at.x - s * 0.6f, at.y + s * 0.8f, at.x - s * 0.7f, at.y, at.x, at.y - s)
        close()
    }
    drawPath(p, Color(0xFF9ADCFF), alpha = alpha)
    drawOval(Color.White, Offset(at.x - s * 0.25f, at.y + s * 0.05f), Size(s * 0.22f, s * 0.35f), alpha = alpha * 0.9f)
}

/** The anime anger mark (a red cross-vein) at [at], [s] across. */
internal fun DrawScope.angerMark(at: Offset, s: Float, alpha: Float = 1f) {
    val c = Color(0xFFFF3B4E)
    for (qx in listOf(-1f, 1f)) for (qy in listOf(-1f, 1f)) {
        val p = Path().apply {
            moveTo(at.x + qx * s * 0.18f, at.y + qy * s * 0.5f)
            quadraticBezierTo(at.x + qx * s * 0.18f, at.y + qy * s * 0.18f, at.x + qx * s * 0.5f, at.y + qy * s * 0.18f)
        }
        drawPath(p, c, alpha = alpha, style = Stroke(s * 0.16f, cap = StrokeCap.Round))
    }
}
