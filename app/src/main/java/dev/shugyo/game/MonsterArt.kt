package dev.shugyo.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val MInk = Color(0xFF2B2024)
private val MBlush = Color(0xFFFF7FA0)
private val MShade = Color(0xFF2E2925)
private val Ivory = Color(0xFFFFF1D6)
private val Gold = Color(0xFFFFC53D)
private val Rope = Color(0xFFC9A15A)

/** The body types beyond the round blob: each creature's [Species.form]. */
object Forms {
    const val BLOB = 0
    const val SERPENT = 1
    const val BIRD = 2
    const val GHOST = 3
    const val GOLEM = 4
    const val BEETLE = 5
    const val JELLY = 6
    const val ONI = 7
    const val MUSHROOM = 8
    const val CRYSTAL = 9
    const val BEAST = 10
    const val COUNT = 11
}

/**
 * Draws a creature that isn't the round blob: a coiled serpent, a winged bird, a ghost, a stone golem,
 * a horned beetle, a jellyfish, a club-wielding oni, a mushroom, a crystal spirit or a maned lion-dog.
 * Same 100×100 layout as the blob (standing on y≈90), same flat style. Senseis wear a headband,
 * gatekeepers a sacred rope, the Shihan a kabuto helmet ([Species.gear]).
 */
internal fun DrawScope.drawMonster(sp: Species, stage: Int, silhouette: Boolean, flash: Float, pose: Pose?) {
    val box = min(size.width, size.height)
    val ox = (size.width - box) / 2f
    val oy = (size.height - box) / 2f
    val s = if (stage <= 1) 0.86f else 1f
    val k = box / 100f
    fun X(v: Float) = ox + (50f + (v - 50f) * s) * k
    fun Y(v: Float) = oy + (92f + (v - 92f) * s) * k
    fun R(v: Float) = v * s * k

    val el = sp.element
    fun tone(c: Color) = when (sp.tone) {
        1 -> lerp(c, el.dark, 0.3f)
        2 -> lerp(c, Color.White, 0.16f)
        3 -> lerp(c, el.accent, 0.35f)
        else -> c
    }
    val main = if (silhouette) MShade else tone(el.main)
    val dark = if (silhouette) MShade else tone(el.dark)
    val light = if (silhouette) MShade else el.light
    val accent = if (silhouette) MShade else el.accent

    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, c: Color, a: Float = 1f) =
        drawOval(c, Offset(X(cx) - R(rx), Y(cy) - R(ry)), Size(R(rx) * 2, R(ry) * 2), alpha = a)
    fun rect(x1: Float, y1: Float, x2: Float, y2: Float, c: Color, r: Float = 4f, a: Float = 1f) =
        drawRoundRect(c, Offset(X(x1), Y(y1)), Size(X(x2) - X(x1), Y(y2) - Y(y1)), CornerRadius(R(r), R(r)), alpha = a)
    fun path(build: Path.() -> Unit) = Path().apply(build)
    fun Path.m(x: Float, y: Float) = moveTo(X(x), Y(y))
    fun Path.l(x: Float, y: Float) = lineTo(X(x), Y(y))
    fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = cubicTo(X(x1), Y(y1), X(x2), Y(y2), X(x), Y(y))
    fun Path.q(x1: Float, y1: Float, x: Float, y: Float) = quadraticBezierTo(X(x1), Y(y1), X(x), Y(y))
    fun fill(p: Path, c: Color, a: Float = 1f) = drawPath(p, c, alpha = a)
    fun line(p: Path, c: Color, w: Float, a: Float = 1f) =
        drawPath(p, c, alpha = a, style = Stroke(width = R(w), cap = StrokeCap.Round, join = StrokeJoin.Round))
    fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Color, a: Float = 1f) =
        fill(path { m(x1, y1); l(x2, y2); l(x3, y3); close() }, c, a)

    val blink = pose?.blink ?: 0f

    val expr = pose?.expr ?: Expr.NONE
    /** Eyes and mouth: [gap] between the eyes, [sc] their size. */
    fun usualFace(fx: Float, fy: Float, gap: Float, sc: Float, mouth: Boolean, my: Float) {
        if (sp.eyes == 5) {
            // One big eye.
            withTransform({ scale(1f, 1f - 0.9f * blink, Offset(X(fx), Y(fy))) }) {
                oval(fx, fy, 7.5f * sc, 7f * sc, Color.White)
                oval(fx, fy, 4.4f * sc, 4.4f * sc, accent)
                oval(fx, fy, 2.2f * sc, 2.6f * sc, MInk)
                oval(fx + 1.4f * sc, fy - 1.6f * sc, 1.1f * sc, 1.1f * sc, Color.White)
            }
            tri(fx - 8f * sc, fy - 9f * sc, fx + 8f * sc, fy - 6f * sc, fx + 8f * sc, fy - 4.5f * sc, MInk)
        } else {
            for (sx in listOf(-1f, 1f)) {
                val ex = fx + sx * gap
                withTransform({ scale(1f, 1f - 0.9f * blink, Offset(X(ex), Y(fy))) }) {
                    when (sp.eyes) {
                        2 -> line(path { m(ex - 4 * sc, fy + 1.5f * sc); q(ex, fy - 4 * sc, ex + 4 * sc, fy + 1.5f * sc) }, MInk, 2.4f * sc)
                        3 -> {
                            oval(ex, fy, 5f * sc, 6f * sc, MInk)
                            oval(ex + 1.5f * sc, fy - 2 * sc, 1.9f * sc, 1.9f * sc, Color.White)
                        }
                        4 -> {
                            // Angry, glowing.
                            oval(ex, fy, 4.6f * sc, 3.4f * sc, MInk)
                            oval(ex - sx * 0.6f * sc, fy, 2.2f * sc, 2.2f * sc, accent)
                            oval(ex - sx * 0.6f * sc, fy - 0.6f * sc, 0.9f * sc, 0.9f * sc, Color.White)
                        }
                        7 -> {
                            // Slit pupils.
                            oval(ex, fy, 4.4f * sc, 5f * sc, Color(0xFFFFE066))
                            oval(ex, fy, 1.1f * sc, 4.2f * sc, MInk)
                        }
                        else -> {
                            oval(ex, fy, 4f * sc, 5f * sc, MInk)
                            oval(ex + 1.3f * sc, fy - 1.7f * sc, 1.5f * sc, 1.5f * sc, Color.White)
                        }
                    }
                }
                if (sp.eyes == 1 || sp.eyes == 4 || sp.eyes == 7) {
                    // Brows slanting down to the middle: a scowl.
                    fill(path { m(ex - sx * (-5f) * sc, fy - 8.5f * sc); l(ex - sx * 3.5f * sc, fy - 5.4f * sc); l(ex - sx * 3.2f * sc, fy - 4f * sc); l(ex - sx * (-5.2f) * sc, fy - 7f * sc); close() }, MInk)
                }
            }
            if (sp.eyes == 6) {
                // A third eye on the brow.
                withTransform({ scale(1f, 1f - 0.9f * blink, Offset(X(fx), Y(fy - 9 * sc))) }) {
                    oval(fx, fy - 9f * sc, 2.6f * sc, 3.4f * sc, MInk)
                    oval(fx, fy - 9f * sc, 1.2f * sc, 1.2f * sc, accent)
                }
            }
        }
        if (!mouth) return
        when (sp.mouth) {
            1 -> {
                line(path { m(fx - 4 * sc, my); q(fx, my + 4 * sc, fx + 4 * sc, my) }, MInk, 1.8f * sc)
                tri(fx + 1.2f * sc, my + 1.3f * sc, fx + 3 * sc, my + 0.8f * sc, fx + 2.2f * sc, my + 3.4f * sc, Color.White)
            }
            2 -> oval(fx, my + 1.2f * sc, 3f * sc, 3.2f * sc, MInk)
            3 -> {
                // A jagged grin.
                fill(path { m(fx - 6 * sc, my - 1 * sc); q(fx, my + 6 * sc, fx + 6 * sc, my - 1 * sc); close() }, MInk)
                for (i in 0 until 4) {
                    val x = fx - 4.5f * sc + i * 3f * sc
                    tri(x, my - 0.4f * sc, x + 3f * sc, my - 0.4f * sc, x + 1.5f * sc, my + 2.4f * sc, Color.White)
                }
            }
            4 -> {
                // Tusks.
                line(path { m(fx - 4 * sc, my + 1 * sc); l(fx + 4 * sc, my + 1 * sc) }, MInk, 1.8f * sc)
                tri(fx - 4.5f * sc, my + 1.2f * sc, fx - 2.2f * sc, my + 1.2f * sc, fx - 3.6f * sc, my - 4f * sc, Ivory)
                tri(fx + 4.5f * sc, my + 1.2f * sc, fx + 2.2f * sc, my + 1.2f * sc, fx + 3.6f * sc, my - 4f * sc, Ivory)
            }
            else -> line(path { m(fx - 3.5f * sc, my); q(fx, my + 3.5f * sc, fx + 3.5f * sc, my) }, MInk, 1.8f * sc)
        }
        if (sp.eyes == 2 || sp.eyes == 3) {
            oval(fx - gap - 4 * sc, fy + 6 * sc, 3f * sc, 2f * sc, MBlush, 0.5f)
            oval(fx + gap + 4 * sc, fy + 6 * sc, 3f * sc, 2f * sc, MBlush, 0.5f)
        }
    }

    /** The face for the moment (hurt, shouting, cheering…) over or instead of its usual one. */
    fun face(fx: Float, fy: Float, gap: Float, sc: Float, mouth: Boolean = true, my: Float = fy + 9f * sc) {
        if (silhouette) return
        val one = sp.eyes == 5
        val l = Offset(X(if (one) fx else fx - gap), Y(fy))
        val r = Offset(X(if (one) fx else fx + gap), Y(fy))
        val es = R(4.5f * sc * (if (one) 1.4f else 1f))
        if (Expr.hidesEyes(expr)) {
            drawExpression(expr, l, r, es, Offset(X(fx), Y(my + 1f * sc)))
            return
        }
        usualFace(fx, fy, gap, sc, mouth, my)
        if (expr != Expr.NONE) drawExpression(expr, l, r, es, Offset(X(fx), Y(my + 1f * sc)))
    }

    fun horns(hx: Float, hy: Float, hr: Float) {
        val c = if (silhouette) MShade else Ivory
        when (sp.horns) {
            1 -> fill(path { m(hx - 3.5f, hy - hr * 0.7f); q(hx - 1, hy - hr - 12, hx + 1, hy - hr - 15); q(hx + 2, hy - hr - 6, hx + 3.5f, hy - hr * 0.7f); close() }, c)
            2 -> for (sx in listOf(-1f, 1f)) {
                fill(path { m(hx + sx * hr * 0.35f, hy - hr * 0.75f); q(hx + sx * hr * 0.55f, hy - hr - 10, hx + sx * hr * 0.95f, hy - hr - 12); q(hx + sx * hr * 0.8f, hy - hr - 2, hx + sx * hr * 0.72f, hy - hr * 0.55f); close() }, c)
            }
            3 -> for (sx in listOf(-1f, 1f)) {
                val b = if (silhouette) MShade else Color(0xFF8B6B4A)
                line(path { m(hx + sx * hr * 0.4f, hy - hr * 0.8f); q(hx + sx * hr * 0.6f, hy - hr - 8, hx + sx * hr * 1.2f, hy - hr - 12) }, b, 2.4f)
                line(path { m(hx + sx * hr * 0.62f, hy - hr - 5); l(hx + sx * hr * 0.4f, hy - hr - 12) }, b, 2f)
                line(path { m(hx + sx * hr * 0.92f, hy - hr - 9); l(hx + sx * hr * 1.0f, hy - hr - 16) }, b, 2f)
            }
        }
    }

    /** Senseis' headband, gatekeepers' sacred rope, the Shihan's kabuto. */
    fun gear(hx: Float, hy: Float, hr: Float, chestY: Float, chestW: Float) {
        if (silhouette) return
        when (sp.gear) {
            1 -> {
                val y = hy - hr * 0.42f
                rect(hx - hr * 0.98f, y - 2.6f, hx + hr * 0.98f, y + 2.6f, Color.White, 2f)
                oval(hx, y, 2.2f, 2.2f, Color(0xFFE63946))
                fill(path { m(hx + hr * 0.9f, y); q(hx + hr + 8, y - 6, hx + hr + 12, y - 2); q(hx + hr + 6, y + 1, hx + hr * 0.9f, y + 2); close() }, Color.White)
                fill(path { m(hx + hr * 0.9f, y + 1); q(hx + hr + 7, y + 4, hx + hr + 9, y + 10); q(hx + hr + 3, y + 7, hx + hr * 0.9f, y + 3); close() }, Color(0xFFE8E2D6))
            }
            2 -> {
                // Twisted rope with zigzag paper streamers.
                line(path { m(50 - chestW, chestY); q(50f, chestY + 6, 50 + chestW, chestY) }, Rope, 4f)
                for (i in 0 until 5) {
                    val t = i / 4f
                    val x = 50 - chestW + t * chestW * 2
                    val y = chestY + 6 * 4 * t * (1 - t)
                    line(path { m(x - 1.5f, y - 1.5f); l(x + 1.5f, y + 1.5f) }, Color(0xFF8E6A2E), 1.2f)
                }
                for (dx in listOf(-chestW * 0.5f, chestW * 0.5f)) {
                    val x = 50 + dx
                    val y = chestY + 4.5f
                    fill(path { m(x - 2, y); l(x + 2, y); l(x + 2, y + 4); l(x - 1, y + 4); l(x - 1, y + 8); l(x + 3, y + 8); l(x + 3, y + 12); l(x - 2, y + 12); close() }, Color.White)
                }
            }
            3 -> {
                // Kabuto: a dark helmet with a golden crest.
                fill(path { m(hx - hr * 1.12f, hy - hr * 0.15f); c(hx - hr * 1.1f, hy - hr * 1.35f, hx + hr * 1.1f, hy - hr * 1.35f, hx + hr * 1.12f, hy - hr * 0.15f); l(hx + hr * 0.9f, hy - hr * 0.3f); q(hx, hy - hr * 0.55f, hx - hr * 0.9f, hy - hr * 0.3f); close() }, Color(0xFF2B2F3A))
                line(path { m(hx - hr * 1.05f, hy - hr * 0.2f); q(hx, hy - hr * 0.5f, hx + hr * 1.05f, hy - hr * 0.2f) }, Gold, 1.6f)
                for (sx in listOf(-1f, 1f)) {
                    fill(path { m(hx + sx * 2, hy - hr * 0.95f); q(hx + sx * hr * 0.5f, hy - hr - 14, hx + sx * hr * 0.9f, hy - hr - 18); q(hx + sx * hr * 0.55f, hy - hr - 6, hx + sx * 4, hy - hr * 0.8f); close() }, Gold)
                }
                oval(hx, hy - hr * 0.92f, 3.2f, 3.2f, Color(0xFFE63946))
            }
        }
    }

    val floats = sp.form == Forms.GHOST || sp.form == Forms.JELLY || sp.form == Forms.CRYSTAL
    val hover = if (floats) ((pose?.glow ?: 0.5f) - 0.5f) * 5f else 0f
    drawOval(Color.Black, Offset(X(if (floats) 32f else 24f), Y(88f)), Size(R(if (floats) 36f else 52f), R(if (floats) 6f else 8f)), alpha = if (floats) 0.14f else 0.22f)

    val layered = flash > 0f && !silhouette
    if (layered) drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint()) }
    withTransform({ translate(0f, R(hover)) }) {
        // Fully evolved: a glow behind.
        if (stage >= 3 && !silhouette) {
            oval(50f, 58f, 38f, 36f, accent, 0.12f)
            oval(50f, 58f, 30f, 28f, accent, 0.14f)
        }
        var head = Triple(50f, 40f, 14f)
        var chest = 64f to 18f
        when (sp.form) {
            Forms.SERPENT -> {
                withTransform({ if (pose != null) rotate(pose.tail * 0.4f, Offset(X(84f), Y(78f))) }) {
                    line(path { m(76f, 80f); q(94f, 80f, 90f, 66f) }, main, 7f)
                    tri(86f, 66f, 94f, 66f, 91f, 56f, accent)
                }
                oval(52f, 80f, 30f, 10f, dark)
                oval(52f, 78f, 26f, 8f, main)
                val neck = path { m(62f, 76f); c(78f, 64f, 70f, 50f, 56f, 44f); c(46f, 38f, 42f, 34f, 46f, 26f) }
                line(neck, dark, 15f)
                line(neck, main, 12f)
                line(path { m(58f, 74f); c(72f, 64f, 64f, 52f, 52f, 46f) }, light, 4f, 0.8f)
                for ((x, y) in listOf(71f to 60f, 67f to 50f, 59f to 42f)) tri(x - 3, y + 2, x + 3, y - 1, x + 5, y - 7, accent)
                withTransform({ if (pose != null) rotate(pose.tail * 0.25f, Offset(X(48f), Y(34f))) }) {
                    for (sx in listOf(-1f, 1f)) tri(46f + sx * 10, 24f, 46f + sx * 19, 16f, 46f + sx * 14, 30f, accent)
                    oval(46f, 27f, 15f, 12f, main)
                    oval(46f, 33f, 9f, 5f, light)
                    head = Triple(46f, 27f, 13f)
                    horns(46f, 27f, 13f)
                    face(46f, 25f, 6.5f, 0.85f, my = 33f)
                }
                chest = 74f to 14f
            }
            Forms.BIRD -> {
                for (i in -2..2) {
                    val c = if (i % 2 == 0) dark else accent
                    fill(path { m(48f, 74f); l(46f + i * 7f, 92f); l(52f + i * 7f, 92f); l(52f, 74f); close() }, c)
                }
                val flap = pose?.wing ?: 0f
                for (sx in listOf(-1f, 1f)) withTransform({ rotate(-sx * flap * 1.6f, Offset(X(50f + sx * 14f), Y(52f))) }) {
                    val w = path {
                        m(50f + sx * 14f, 48f); c(50f + sx * 32f, 34f, 50f + sx * 44f, 46f, 50f + sx * 47f, 62f)
                        l(50f + sx * 39f, 60f); l(50f + sx * 41f, 69f); l(50f + sx * 31f, 64f); l(50f + sx * 30f, 73f); l(50f + sx * 20f, 64f); close()
                    }
                    fill(w, dark)
                    fill(path { m(50f + sx * 16f, 50f); c(50f + sx * 30f, 40f, 50f + sx * 38f, 48f, 50f + sx * 40f, 56f); l(50f + sx * 22f, 58f); close() }, main)
                }
                oval(50f, 62f, 19f, 22f, main)
                oval(50f, 68f, 12f, 14f, light)
                for (sx in listOf(-1f, 1f)) {
                    line(path { m(50f + sx * 7f, 82f); l(50f + sx * 8f, 89f) }, accent, 2.2f)
                    line(path { m(50f + sx * 8f, 89f); l(50f + sx * 11f, 91f) }, accent, 1.8f)
                }
                for ((x, h) in listOf(44f to 9f, 50f to 13f, 56f to 9f)) tri(x - 3, 28f, x, 28f - h, x + 3, 28f, accent)
                oval(50f, 38f, 14f, 13f, main)
                head = Triple(50f, 38f, 13f)
                horns(50f, 38f, 13f)
                face(50f, 35f, 6f, 0.85f, mouth = false)
                tri(45.5f, 40f, 54.5f, 40f, 50f, 48f, if (silhouette) MShade else Color(0xFFFFB347))
                chest = 60f to 16f
            }
            Forms.GHOST -> {
                val wisp = pose?.flicker ?: 0f
                fill(path { m(50f, 12f + wisp); q(56f, 20f, 52f, 26f); q(50f, 28f, 46f, 26f); q(44f, 20f, 50f, 12f + wisp); close() }, accent, 0.9f)
                val body = path {
                    m(50f, 24f); c(70f, 24f, 76f, 42f, 74f, 60f); l(74f, 78f)
                    q(68f, 72f, 62f, 82f); q(56f, 72f, 50f, 84f); q(44f, 72f, 38f, 82f); q(32f, 72f, 26f, 78f)
                    l(26f, 60f); c(24f, 42f, 30f, 24f, 50f, 24f); close()
                }
                fill(body, main, 0.92f)
                oval(50f, 48f, 15f, 15f, light, 0.35f)
                val sway = pose?.cloth ?: 0f
                oval(23f, 56f + sway * 0.4f, 6f, 4f, main, 0.92f)
                oval(77f, 56f - sway * 0.4f, 6f, 4f, main, 0.92f)
                head = Triple(50f, 42f, 18f)
                face(50f, 44f, 8f, 1f)
                chest = 62f to 18f
            }
            Forms.GOLEM -> {
                rect(36f, 76f, 46f, 90f, dark, 3f)
                rect(54f, 76f, 64f, 90f, dark, 3f)
                for (sx in listOf(-1f, 1f)) {
                    oval(50f + sx * 28f, 58f, 11f, 13f, dark)
                    oval(50f + sx * 30f, 73f, 9f, 8f, main)
                    tri(50f + sx * 22f, 46f, 50f + sx * 30f, 34f, 50f + sx * 34f, 48f, accent)
                }
                rect(30f, 44f, 70f, 80f, main, 7f)
                rect(38f, 54f, 62f, 72f, light, 4f, 0.55f)
                line(path { m(40f, 50f); l(46f, 58f); l(42f, 64f) }, accent, 1.6f)
                line(path { m(61f, 52f); l(56f, 60f); l(59f, 66f) }, accent, 1.6f)
                rect(38f, 24f, 62f, 46f, main, 6f)
                rect(38f, 24f, 62f, 30f, dark, 4f, 0.5f)
                head = Triple(50f, 35f, 12f)
                horns(50f, 35f, 12f)
                face(50f, 35f, 6f, 0.8f)
                chest = 58f to 20f
            }
            Forms.BEETLE -> {
                for (sx in listOf(-1f, 1f)) for (i in 0 until 3) {
                    line(path { m(50f + sx * 24f, 56f + i * 9f); l(50f + sx * 34f, 60f + i * 10f); l(50f + sx * 36f, 70f + i * 8f) }, dark, 2.4f)
                }
                oval(50f, 63f, 27f, 22f, main)
                line(path { m(50f, 44f); l(50f, 85f) }, dark, 1.8f)
                oval(40f, 55f, 8f, 5f, light, 0.45f)
                oval(60f, 55f, 8f, 5f, light, 0.45f)
                if (sp.pattern != 0) for ((x, y) in listOf(38f to 68f, 62f to 66f, 44f to 76f, 57f to 77f)) oval(x, y, 3f, 3f, dark, 0.45f)
                if (sp.horns != 0 || sp.ears % 2 == 0) {
                    fill(path { m(45f, 36f); c(43f, 22f, 50f, 10f, 59f, 6f); c(56f, 16f, 55f, 26f, 55f, 36f); close() }, accent)
                } else {
                    for (sx in listOf(-1f, 1f)) fill(path { m(50f + sx * 4f, 48f); q(50f + sx * 14f, 50f, 50f + sx * 8f, 58f); q(50f + sx * 9f, 52f, 50f + sx * 2f, 50f); close() }, dark)
                }
                for (sx in listOf(-1f, 1f)) line(path { m(50f + sx * 5f, 33f); q(50f + sx * 10f, 24f, 50f + sx * 16f, 22f) }, dark, 1.4f)
                oval(50f, 41f, 13f, 10f, dark)
                head = Triple(50f, 41f, 12f)
                if (!silhouette) {
                    for (sx in listOf(-1f, 1f)) {
                        oval(50f + sx * 6f, 40f, 4f, 4.5f, accent)
                        oval(50f + sx * 6f + 1.2f, 38.5f, 1.4f, 1.4f, Color.White)
                    }
                }
                chest = 70f to 22f
            }
            Forms.JELLY -> {
                val sway = pose?.cloth ?: 0f
                for (i in 0 until 5) {
                    val x = 30f + i * 10f
                    val w = sway * (if (i % 2 == 0) 1f else -1f)
                    line(path { m(x, 56f); q(x - 5f + w, 66f, x + w * 0.5f, 74f); q(x + 5f - w, 82f, x + w, 90f) }, if (i % 2 == 0) main else accent, 3f, 0.9f)
                }
                val bell = path {
                    m(24f, 56f); c(24f, 26f, 76f, 26f, 76f, 56f)
                    q(71f, 61f, 66f, 56f); q(61f, 61f, 56f, 56f); q(50f, 61f, 45f, 56f); q(39f, 61f, 34f, 56f); q(29f, 61f, 24f, 56f); close()
                }
                fill(bell, main, 0.9f)
                oval(50f, 42f, 15f, 9f, light, 0.45f)
                oval(38f, 38f, 2.4f, 2.4f, accent, 0.8f)
                oval(62f, 36f, 2f, 2f, accent, 0.8f)
                head = Triple(50f, 44f, 22f)
                horns(50f, 40f, 16f)
                face(50f, 47f, 8f, 0.9f)
                chest = 56f to 20f
            }
            Forms.ONI -> {
                for (sx in listOf(-1f, 1f)) {
                    line(path { m(50f + sx * 8f, 74f); l(50f + sx * 10f, 88f) }, dark, 8f)
                    oval(50f + sx * 11f, 89f, 6f, 3f, dark)
                }
                line(path { m(34f, 54f); q(24f, 62f, 25f, 74f) }, main, 9f)
                oval(25f, 76f, 6f, 5.5f, main)
                // The club, raised.
                withTransform({ if (pose != null) rotate(pose.tail * 0.3f, Offset(X(70f), Y(52f))) }) {
                    line(path { m(66f, 54f); l(76f, 42f) }, main, 9f)
                    withTransform({ rotate(28f, Offset(X(80f), Y(28f))) }) {
                        rect(76f, 8f, 85f, 44f, if (silhouette) MShade else Color(0xFF3A2E2A), 4f)
                        if (!silhouette) for (y in listOf(14f, 22f, 30f)) {
                            oval(78.5f, y, 1.3f, 1.3f, Ivory)
                            oval(82.5f, y + 3f, 1.3f, 1.3f, Ivory)
                        }
                    }
                    oval(77f, 41f, 6f, 5.5f, main)
                }
                oval(50f, 62f, 19f, 18f, main)
                oval(50f, 66f, 11f, 10f, light, 0.8f)
                if (!silhouette) {
                    rect(34f, 72f, 66f, 80f, Color(0xFFF4B942), 3f)
                    for (x in listOf(40f, 48f, 56f, 62f)) line(path { m(x, 72.5f); l(x - 2f, 79.5f) }, MInk, 1.6f)
                }
                fill(path { m(36f, 30f); l(40f, 20f); l(44f, 27f); l(48f, 17f); l(52f, 26f); l(57f, 18f); l(60f, 27f); l(64f, 21f); l(64f, 32f); close() }, dark)
                oval(50f, 37f, 15f, 14f, main)
                head = Triple(50f, 37f, 14f)
                if (sp.horns == 0) horns(50f, 37f, 14f) // twin horns are the oni's own
                for (sx in listOf(-1f, 1f)) {
                    fill(path { m(50f + sx * 6f, 26f); q(50f + sx * 9f, 16f, 50f + sx * 14f, 13f); q(50f + sx * 12f, 21f, 50f + sx * 11f, 27f); close() }, if (silhouette) MShade else Ivory)
                }
                face(50f, 37f, 6.5f, 0.9f)
                chest = 58f to 16f
            }
            Forms.MUSHROOM -> {
                for (sx in listOf(-1f, 1f)) oval(50f + sx * 9f, 87f, 6f, 3.5f, dark)
                rect(37f, 46f, 63f, 87f, light, 9f)
                for (sx in listOf(-1f, 1f)) line(path { m(50f + sx * 13f, 62f); l(50f + sx * 20f, 68f) }, light, 4f)
                fill(path { m(14f, 50f); c(14f, 18f, 86f, 18f, 86f, 50f); q(50f, 58f, 14f, 50f); close() }, main)
                if (!silhouette) {
                    for ((x, y, r) in listOf(Triple(32f, 36f, 5f), Triple(50f, 28f, 6f), Triple(68f, 36f, 5f), Triple(42f, 44f, 3f), Triple(60f, 45f, 3.5f))) oval(x, y, r, r * 0.85f, Color.White, 0.85f)
                    val tw = pose?.twinkle ?: 0f
                    for (i in 0 until 3) oval(30f + i * 20f, 18f - tw * 6f - i * 2f, 1.3f, 1.3f, accent, 0.4f + 0.5f * (1 - tw))
                }
                line(path { m(20f, 51f); q(50f, 57f, 80f, 51f) }, dark, 1.4f, 0.6f)
                head = Triple(50f, 38f, 30f)
                face(50f, 63f, 6f, 0.85f)
                chest = 76f to 13f
            }
            Forms.CRYSTAL -> {
                val spin = (pose?.glow ?: 0f) * 2f * PI.toFloat()
                for (i in 0 until 3) {
                    val a = spin + i * 2.094f
                    val sx = 50f + cos(a) * 33f
                    val sy = 56f + sin(a) * 9f
                    if (sin(a) < 0) fill(path { m(sx, sy - 6f); l(sx + 3.5f, sy); l(sx, sy + 6f); l(sx - 3.5f, sy); close() }, accent, 0.75f)
                }
                fill(path { m(50f, 20f); l(71f, 50f); l(50f, 86f); l(29f, 50f); close() }, main)
                fill(path { m(50f, 20f); l(29f, 50f); l(50f, 86f); close() }, dark, 0.55f)
                fill(path { m(50f, 20f); l(58f, 50f); l(50f, 86f); l(44f, 50f); close() }, light, 0.45f)
                line(path { m(29f, 50f); l(71f, 50f) }, light, 1f, 0.6f)
                for (i in 0 until 3) {
                    val a = spin + i * 2.094f
                    val sx = 50f + cos(a) * 33f
                    val sy = 56f + sin(a) * 9f
                    if (sin(a) >= 0) fill(path { m(sx, sy - 6f); l(sx + 3.5f, sy); l(sx, sy + 6f); l(sx - 3.5f, sy); close() }, accent)
                }
                head = Triple(50f, 46f, 14f)
                horns(50f, 32f, 10f)
                face(50f, 48f, 6f, 0.85f)
                chest = 66f to 12f
            }
            Forms.BEAST -> {
                withTransform({ if (pose != null) rotate(pose.tail, Offset(X(68f), Y(76f))) }) {
                    line(path { m(66f, 78f); q(86f, 78f, 82f, 60f) }, main, 6f)
                    oval(82f, 58f, 6f, 6f, dark)
                }
                oval(50f, 72f, 22f, 15f, main)
                for (sx in listOf(-1f, 1f)) {
                    line(path { m(50f + sx * 9f, 66f); l(50f + sx * 9f, 86f) }, main, 10f)
                    oval(50f + sx * 9f, 88f, 6f, 3.5f, light)
                }
                val maneC = if (silhouette) MShade else if (sp.tone % 2 == 0) dark else accent
                for (i in 0 until 14) {
                    val a = i * 2f * PI.toFloat() / 14
                    val a1 = a - 0.22f
                    val a2 = a + 0.22f
                    tri(50f + cos(a1) * 15f, 42f + sin(a1) * 15f, 50f + cos(a) * 27f, 42f + sin(a) * 25f, 50f + cos(a2) * 15f, 42f + sin(a2) * 15f, maneC)
                }
                for (sx in listOf(-1f, 1f)) withTransform({
                    if (pose != null) rotate(if (sx < 0) -pose.earL else pose.earR, Offset(X(50f + sx * 10f), Y(30f)))
                }) {
                    tri(50f + sx * 5f, 30f, 50f + sx * 13f, 17f, 50f + sx * 16f, 32f, main)
                    tri(50f + sx * 8f, 29f, 50f + sx * 12.5f, 21f, 50f + sx * 14f, 30f, light)
                }
                oval(50f, 42f, 16f, 15f, main)
                oval(50f, 50f, 8.5f, 6f, light)
                oval(50f, 46.5f, 3f, 2f, MInk)
                head = Triple(50f, 42f, 15f)
                horns(50f, 40f, 14f)
                face(50f, 39f, 7f, 0.9f, my = 52f)
                chest = 66f to 16f
            }
        }
        gear(head.first, head.second, head.third, chest.first, chest.second)
        if (stage >= 2 && !silhouette) {
            val gy = chest.first
            fill(path { m(50f, gy - 4f); l(53f, gy); l(50f, gy + 4f); l(47f, gy); close() }, accent)
        }
    }
    if (layered) {
        drawRect(Color.White.copy(alpha = 0.55f * flash), blendMode = BlendMode.SrcAtop)
        drawIntoCanvas { it.restore() }
    }
}
