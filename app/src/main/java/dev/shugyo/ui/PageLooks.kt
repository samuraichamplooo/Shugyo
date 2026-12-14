package dev.shugyo.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// ================================================================ a look for every lesson page

/** Traditional Japanese patterns drawn faintly behind a lesson page. */
enum class Pattern { WAVES, HEMP, ENSO, BAMBOO, MOUNTAINS, SHELL, SAKURA, CLOUDS, DOTS, LATTICE }

class Look(val mood: Mood, val pattern: Pattern)

private val Sakura = Color(0xFFFF9EC7)
private val Sky = Color(0xFF7FE0FF)
private val Ember = Color(0xFFFFA65C)
private val Jade = Color(0xFF6FF0C8)

/** Ten looks: colors, a kanji and a pattern each. Consecutive lesson pages never share one. */
val lessonLooks = listOf(
    Look(Mood(LearnColor, Gold, "道"), Pattern.WAVES),
    Look(Mood(NotesColor, LearnColor, "学"), Pattern.HEMP),
    Look(Mood(Seal, Gold, "心"), Pattern.ENSO),
    Look(Mood(Good, NotesColor, "竹"), Pattern.BAMBOO),
    Look(Mood(BattleColor, LearnColor, "山"), Pattern.MOUNTAINS),
    Look(Mood(Gold, Seal, "知"), Pattern.SHELL),
    Look(Mood(Sakura, Gold, "花"), Pattern.SAKURA),
    Look(Mood(Sky, BattleColor, "雲"), Pattern.CLOUDS),
    Look(Mood(Ember, NotesColor, "火"), Pattern.DOTS),
    Look(Mood(Jade, Gold, "風"), Pattern.LATTICE),
)

/** The look the lesson on screen asked for (-1: none), and which lesson asked. */
object PageLook {
    var index by mutableIntStateOf(-1)
        private set
    private var owner by mutableStateOf("")

    fun set(who: String, look: Int) {
        owner = who
        index = look
    }

    /** Only the lesson that set the look clears it (the next lesson may already have set its own). */
    fun clear(who: String) {
        if (owner == who) index = -1
    }
}

/** The colors for a screen, taking the lesson page's own look into account. */
fun moodNow(r: Route): Mood {
    val i = PageLook.index
    return if (r is Route.Player && i >= 0) lessonLooks[i % lessonLooks.size].mood else moodFor(r)
}

fun lookNow(r: Route): Look? {
    val i = PageLook.index
    return if (r is Route.Player && i >= 0) lessonLooks[i % lessonLooks.size] else null
}

/**
 * The pattern, drawn once (it doesn't move) and faded toward the middle of the screen, where the reading is.
 */
@Composable
fun PatternLayer(pattern: Pattern, color: Color) {
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithCache {
                val fade = Brush.verticalGradient(
                    0f to Color.White, 0.22f to Color.White.copy(alpha = 0.55f), 0.45f to Color.White.copy(alpha = 0.22f),
                    0.7f to Color.White.copy(alpha = 0.35f), 1f to Color.White,
                )
                onDrawBehind {
                    drawPattern(pattern, color)
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            },
    )
}

private fun DrawScope.drawPattern(p: Pattern, c: Color) {
    val w = size.width
    val h = size.height
    val line = Stroke(width = 1.2f * density)
    when (p) {
        Pattern.WAVES -> {
            // Seigaiha: rows of fanned waves, each row tucked over the one behind it.
            val r = w / 9f
            var row = 0
            var y = -r
            while (y < h + r) {
                var x = if (row % 2 == 0) 0f else r
                while (x < w + 2 * r) {
                    drawCircle(Color.Black, r, Offset(x, y), blendMode = BlendMode.Clear)
                    for (k in 1..4) drawCircle(c, r * k / 4f, Offset(x, y), alpha = 0.10f, style = line)
                    x += 2 * r
                }
                y += r / 2f
                row++
            }
        }
        Pattern.HEMP -> {
            // Asanoha: a triangle grid with each triangle's center joined to its corners.
            val s = w / 5f
            val th = s * sqrt(3f) / 2f
            val path = Path()
            var j = 0
            var y0 = 0f
            while (y0 < h) {
                val y1 = y0 + th
                val shift = if (j % 2 == 0) 0f else -s / 2f
                var x = shift - s
                while (x < w + s) {
                    val up = listOf(Offset(x, y1), Offset(x + s, y1), Offset(x + s / 2f, y0))
                    val down = listOf(Offset(x + s / 2f, y0), Offset(x + s * 1.5f, y0), Offset(x + s, y1))
                    for (tri in listOf(up, down)) {
                        val cx = (tri[0].x + tri[1].x + tri[2].x) / 3f
                        val cy = (tri[0].y + tri[1].y + tri[2].y) / 3f
                        path.moveTo(tri[0].x, tri[0].y); path.lineTo(tri[1].x, tri[1].y); path.lineTo(tri[2].x, tri[2].y); path.close()
                        tri.forEach { v -> path.moveTo(cx, cy); path.lineTo(v.x, v.y) }
                    }
                    x += s
                }
                y0 = y1
                j++
            }
            drawPath(path, c, alpha = 0.09f, style = line)
        }
        Pattern.ENSO -> {
            // Brush circles: open rings, thick to thin.
            fun enso(cx: Float, cy: Float, r: Float, start: Float, a: Float) {
                for (k in 0 until 14) {
                    val sweep = 300f / 14f
                    val wdt = (r * 0.16f) * (1f - k / 16f)
                    drawArc(
                        c, start + k * sweep, sweep + 1f, false, Offset(cx - r, cy - r), Size(2 * r, 2 * r),
                        alpha = a, style = Stroke(wdt, cap = StrokeCap.Round),
                    )
                }
            }
            enso(w * 0.82f, h * 0.12f, w * 0.42f, 120f, 0.12f)
            enso(w * 0.12f, h * 0.86f, w * 0.34f, 300f, 0.10f)
            enso(w * 0.95f, h * 0.62f, w * 0.16f, 40f, 0.08f)
        }
        Pattern.BAMBOO -> {
            val rnd = Random(7)
            val stalks = listOf(0.06f, 0.2f, 0.78f, 0.93f)
            for (fx in stalks) {
                val sw = w * (0.035f + rnd.nextFloat() * 0.02f)
                val x = w * fx
                var y = -rnd.nextFloat() * 80f
                while (y < h) {
                    val seg = w * (0.28f + rnd.nextFloat() * 0.12f)
                    drawRoundRect(
                        c, Offset(x - sw / 2f, y + 3f * density), Size(sw, seg - 6f * density),
                        androidx.compose.ui.geometry.CornerRadius(sw / 2f), alpha = 0.10f,
                    )
                    y += seg
                }
                // A few leaves off each stalk.
                repeat(3) {
                    val ly = h * rnd.nextFloat()
                    val dir = if (fx < 0.5f) 1f else -1f
                    rotate(dir * (20f + rnd.nextFloat() * 25f), Offset(x, ly)) {
                        drawOval(c, Offset(if (dir > 0) x else x - w * 0.22f, ly - 6f * density), Size(w * 0.22f, 12f * density), alpha = 0.09f)
                    }
                }
            }
        }
        Pattern.MOUNTAINS -> {
            drawCircle(c, w * 0.16f, Offset(w * 0.78f, h * 0.12f), alpha = 0.10f)
            val ridges = listOf(0.70f to 0.06f, 0.78f to 0.08f, 0.87f to 0.11f)
            ridges.forEachIndexed { i, (base, a) ->
                val rnd = Random(i * 31 + 5)
                val path = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    lineTo(0f, h * base)
                    while (x < w) {
                        val peak = w * (0.18f + rnd.nextFloat() * 0.2f)
                        lineTo(x + peak / 2f, h * base - w * (0.08f + rnd.nextFloat() * 0.16f))
                        lineTo(x + peak, h * base + rnd.nextFloat() * 10f)
                        x += peak
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(path, c, alpha = a, style = Fill)
            }
        }
        Pattern.SHELL -> {
            // Kikkō: tortoise-shell hexagons with a smaller one inside.
            val r = w / 8f
            val path = Path()
            fun hex(cx: Float, cy: Float, rr: Float) {
                for (k in 0..6) {
                    val a = (PI / 3 * k).toFloat()
                    val px = cx + rr * cos(a)
                    val py = cy + rr * sin(a)
                    if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
            }
            var i = 0
            var cx = 0f
            while (cx < w + r) {
                var cy = if (i % 2 == 0) 0f else r * sqrt(3f) / 2f
                while (cy < h + r) {
                    hex(cx, cy, r)
                    hex(cx, cy, r * 0.72f)
                    cy += r * sqrt(3f)
                }
                cx += r * 1.5f
                i++
            }
            drawPath(path, c, alpha = 0.09f, style = line)
        }
        Pattern.SAKURA -> {
            val rnd = Random(11)
            repeat(22) {
                val cx = w * rnd.nextFloat()
                val cy = h * rnd.nextFloat()
                val r = w * (0.025f + rnd.nextFloat() * 0.035f)
                val turn = rnd.nextFloat() * 72f
                val a = 0.08f + rnd.nextFloat() * 0.07f
                for (k in 0 until 5) {
                    rotate(turn + k * 72f, Offset(cx, cy)) {
                        drawOval(c, Offset(cx - r * 0.42f, cy - r * 1.15f), Size(r * 0.84f, r * 1.15f), alpha = a)
                    }
                }
                drawCircle(Gold, r * 0.18f, Offset(cx, cy), alpha = a * 1.5f)
            }
        }
        Pattern.CLOUDS -> {
            // Bands of scalloped clouds.
            val rnd = Random(3)
            listOf(0.08f, 0.2f, 0.74f, 0.9f).forEach { fy ->
                var x = -rnd.nextFloat() * w * 0.3f
                val y = h * fy
                val path = Path()
                while (x < w * 1.1f) {
                    val r = w * (0.04f + rnd.nextFloat() * 0.04f)
                    path.addOval(androidx.compose.ui.geometry.Rect(Offset(x + r, y - r * 0.4f), r))
                    x += r * 1.5f
                }
                drawPath(path, c, alpha = 0.07f, style = Fill)
                drawPath(path, c, alpha = 0.10f, style = line)
            }
        }
        Pattern.DOTS -> {
            // Same-komon: fine dots in fanned rows.
            val step = 15f * density
            val dot = 1.4f * density
            var row = 0
            var y = 0f
            while (y < h) {
                var x = if (row % 2 == 0) 0f else step / 2f
                while (x < w) {
                    drawCircle(c, dot, Offset(x, y + 3f * sin(x / (w / 6f) * PI.toFloat()) * density), alpha = 0.16f)
                    x += step
                }
                y += step * 0.75f
                row++
            }
        }
        Pattern.LATTICE -> {
            // Higaki: a woven diamond lattice.
            val s = w / 6f
            val path = Path()
            var k = -h
            while (k < w + h) {
                path.moveTo(k, 0f); path.lineTo(k + h, h)
                path.moveTo(k + h, 0f); path.lineTo(k, h)
                k += s
            }
            drawPath(path, c, alpha = 0.09f, style = line)
            // A knot where the slats cross: x − y = n·s − h meets x + y = m·s.
            var n = 0
            while (n * s - h < w + h) {
                var m = 0
                while (m * s < w + h + h) {
                    val a = n * s - h
                    val b = m * s
                    val x = (a + b) / 2f
                    val y = (b - a) / 2f
                    if (x in -s..(w + s) && y in -s..(h + s)) drawCircle(c, 2.4f * density, Offset(x, y), alpha = 0.15f)
                    m++
                }
                n++
            }
        }
    }
}
