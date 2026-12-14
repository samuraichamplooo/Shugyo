package dev.shugyo.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.min

/**
 * How a creature is moving this frame. Angles are degrees; [blink] 0 open … 1 shut; [glow], [twinkle] 0…1;
 * [flicker] -1…1.
 */
class Pose(
    val blink: Float = 0f,
    val earL: Float = 0f,
    val earR: Float = 0f,
    val tail: Float = 0f,
    val wag: Float = 0f,
    val wing: Float = 0f,
    val cloth: Float = 0f,
    val glow: Float = 0f,
    val flicker: Float = 0f,
    val twinkle: Float = 0f,
    /** A face to pull ([Expr]). */
    val expr: Int = 0,
) {
    /** The same pose with [e]'s face (eyes narrowing as that face needs). */
    fun withExpr(e: Int) = Pose(
        maxOf(blink, Expr.lid(e)), earL, earR, tail, wag, wing, cloth, glow, flicker, twinkle, e,
    )
}

/** Draws the animal partners (fox, otter, tanuki, dragon, cat, dog, rabbit, eagle) from [PartnerData]. */
internal object PartnerArt {
    private class Shape(
        val kind: Char,
        val color: Color,
        val alpha: Float,
        val width: Float,
        val rot: Float,
        val px: Float,
        val py: Float,
        val part: Char,
        val ax: Float,
        val ay: Float,
        val oval: FloatArray?,
        val path: Path?,
    )

    private val cache = HashMap<Int, List<Shape>>()
    private val SilhouetteColor = Color(0xFF2E2925)

    val count get() = PartnerData.forms.size / 3

    private fun shapes(i: Int): List<Shape> = synchronized(cache) {
        cache.getOrPut(i) {
            PartnerData.forms[i].lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                runCatching {
                    val f = line.split(';', limit = 11)
                    val kind = f[0][0]
                    val color = Color(0xFF000000L or f[1].toLong(16))
                    val data = f[10]
                    Shape(
                        kind, color, f[2].toFloat(), f[3].toFloat(), f[4].toFloat(), f[5].toFloat(), f[6].toFloat(),
                        f[7][0], f[8].toFloat(), f[9].toFloat(),
                        oval = if (kind == 'e') data.split(',').map { it.toFloat() }.toFloatArray() else null,
                        path = if (kind == 'e') null else PathParser().parsePathString(data).toPath(),
                    )
                }.getOrNull()
            }.toList()
        }
    }

    /** Where a partner's head is in this drawing (just above and beside its eyes): for sweat and anger marks. */
    fun DrawScope.headSpot(index: Int, stage: Int): Offset {
        val i = index * 3 + (stage.coerceIn(1, 3) - 1)
        val a = anchor(i)
        val s = PartnerData.scale[i]
        val box = min(size.width, size.height)
        val k = box / 100f
        val ox = (size.width - box) / 2f
        val oy = (size.height - box) / 2f
        val x = a[0] + a[2] * 1.15f
        val y = a[1] - a[2] * 1.0f
        return Offset(ox + (50f + (x - 50f) * s) * k, oy + (93f + (y - 93f) * s) * k)
    }

    /** Whether partner [index] has a drawing. */
    fun has(index: Int) = index in 0 until count

    private val anchors = HashMap<Int, FloatArray>()

    /** Where a drawing's eyes are (centre x, y and how far apart), so gear fits each partner and stage. */
    private fun anchor(i: Int): FloatArray = synchronized(anchors) {
        anchors.getOrPut(i) {
            val pts = shapes(i).filter { it.part == 'E' }.mapNotNull { sh ->
                sh.oval?.let { Offset(it[0], it[1]) } ?: sh.path?.getBounds()?.center
            }
            if (pts.isEmpty()) {
                floatArrayOf(50f, 45f, 14f)
            } else {
                val xs = pts.map { it.x }
                floatArrayOf(xs.average().toFloat(), pts.map { it.y }.average().toFloat(), (xs.max() - xs.min()).coerceIn(9f, 28f))
            }
        }
    }

    fun DrawScope.drawPartner(index: Int, stage: Int, silhouette: Boolean, flash: Float, pose: Pose? = null, outfit: Set<String> = emptySet()) {
        val i = index * 3 + (stage.coerceIn(1, 3) - 1)
        val list = shapes(i)
        val s = PartnerData.scale[i]
        val box = min(size.width, size.height)
        val k = box / 100f
        val ox = (size.width - box) / 2f
        val oy = (size.height - box) / 2f
        withTransform({
            translate(ox, oy)
            scale(k, k, Offset.Zero)
            scale(s, s, Offset(50f, 93f))
        }) {
            val dressed = outfit.isNotEmpty() && !silhouette
            if (dressed) drawGear(anchor(i), outfit, behind = true)
            val expr = if (silhouette) Expr.NONE else pose?.expr ?: Expr.NONE
            val hide = Expr.hidesEyes(expr)
            for (sh in list) if (!(hide && sh.part == 'E')) drawShape(sh, silhouette, null, pose)
            if (expr != Expr.NONE) {
                val a = anchor(i)
                val half = a[2] / 2f
                drawExpression(expr, Offset(a[0] - half, a[1]), Offset(a[0] + half, a[1]), a[2] * 0.22f, Offset(a[0], a[1] + a[2] * 0.5f))
            }
            if (dressed) drawGear(anchor(i), outfit, behind = false)
            if (flash > 0f) {
                // A white flash over the solid parts when hit.
                for (sh in list) if (sh.alpha >= 0.9f) drawShape(sh, false, Color.White.copy(alpha = 0.35f * flash), pose)
            }
        }
    }

    private fun DrawScope.drawShape(sh: Shape, silhouette: Boolean, tint: Color?, pose: Pose?) {
        val faint = sh.alpha < 0.5f
        if (silhouette && faint && sh.color != Color.Black) return
        val color = tint ?: if (silhouette && sh.color != Color.Black) SilhouetteColor else sh.color
        val glowing = pose != null && sh.part == 'A'
        val alpha = if (tint != null) 1f else if (glowing) (sh.alpha * (0.7f + 0.6f * pose!!.glow)).coerceAtMost(1f) else sh.alpha
        fun draw() {
            when (sh.kind) {
                'e' -> {
                    val o = sh.oval ?: return
                    drawOval(color, Offset(o[0] - o[2], o[1] - o[3]), Size(o[2] * 2, o[3] * 2), alpha = alpha)
                }
                's' -> drawPath(
                    sh.path ?: return, color, alpha = alpha,
                    style = Stroke(width = sh.width, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                else -> drawPath(sh.path ?: return, color, alpha = alpha)
            }
        }
        val moves = pose != null && sh.part != '-'
        if (!moves && sh.rot == 0f) return draw()
        withTransform({
            if (moves) {
                val p = pose!!
                val at = Offset(sh.ax, sh.ay)
                when (sh.part) {
                    'E' -> scale(1f, 1f - 0.9f * p.blink, at)
                    'L' -> rotate(-p.earL, at)
                    'R' -> rotate(p.earR, at)
                    'T' -> rotate(p.tail, at)
                    'U' -> rotate(-p.tail, at)
                    'Q' -> rotate(p.wag, at)
                    'W' -> rotate(p.wing, at)
                    'V' -> rotate(-p.wing, at)
                    'C' -> rotate(p.cloth, at)
                    'A' -> scale(1f + 0.05f * p.glow, 1f + 0.05f * p.glow, at)
                    'F' -> scale(1f + 0.1f * p.flicker, 1f + 0.16f * p.flicker, at)
                    'S' -> scale(0.7f + 0.5f * p.twinkle, 0.7f + 0.5f * p.twinkle, at)
                }
            }
            if (sh.rot != 0f) rotate(sh.rot, Offset(sh.px, sh.py))
        }) { draw() }
    }

    // ---------------------------------------------------------------- gear (see data/Gear)

    /** Draws worn gear around the eyes at [a] (x, y, spacing): blades behind, headgear and masks in front. */
    private fun DrawScope.drawGear(a: FloatArray, outfit: Set<String>, behind: Boolean) {
        val ex = a[0]
        val ey = a[1]
        val u = a[2]
        fun p(build: Path.() -> Unit) = Path().apply(build)
        fun stroke(path: Path, c: Color, w: Float) = drawPath(path, c, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val steel = Color(0xFFB8C2CC)
        val gold = Color(0xFFFFC53D)
        val ink = Color(0xFF1B1418)
        if (behind) {
            fun blade(from: Offset, to: Offset, sheath: Color, hilt: Color, guard: Color) {
                val gx = from.x + (to.x - from.x) * 0.72f
                val gy = from.y + (to.y - from.y) * 0.72f
                val hx = to.x + (to.x - from.x) * 0.18f
                val hy = to.y + (to.y - from.y) * 0.18f
                stroke(p { moveTo(from.x, from.y); lineTo(gx, gy) }, ink, u * 0.44f)
                stroke(p { moveTo(from.x, from.y); lineTo(gx, gy) }, sheath, u * 0.32f)
                stroke(p { moveTo(gx, gy); lineTo(hx, hy) }, hilt, u * 0.28f)
                for (k in 1..4) {
                    val t = k / 5f
                    val x = gx + (hx - gx) * t
                    val y = gy + (hy - gy) * t
                    drawCircle(Color.White, u * 0.05f, Offset(x, y), alpha = 0.8f)
                }
                drawOval(guard, Offset(gx - u * 0.3f, gy - u * 0.22f), Size(u * 0.6f, u * 0.44f))
            }
            val low = Offset(ex - u * 1.3f, ey + u * 3.0f)
            val high = Offset(ex + u * 1.55f, ey - u * 0.8f)
            when {
                "katana" in outfit -> blade(low, high, Color(0xFF16121A), Color(0xFF3A2A4A), gold)
                "katana_red" in outfit -> blade(low, high, Color(0xFFB3122E), ink, gold)
                "katana_dragon" in outfit -> {
                    stroke(p { moveTo(low.x, low.y); lineTo(high.x, high.y) }, Color(0xFFFFE08A), u * 0.8f)
                    blade(low, high, gold, Color(0xFFB3122E), Color(0xFFFFF3B0))
                }
                "twin" in outfit -> {
                    blade(low, high, Color(0xFF16121A), Color(0xFF3A2A4A), gold)
                    blade(Offset(ex + u * 1.3f, ey + u * 3.0f), Offset(ex - u * 1.55f, ey - u * 0.8f), Color(0xFF16121A), Color(0xFF3A2A4A), gold)
                }
                "bo" in outfit -> {
                    val f = Offset(ex - u * 1.8f, ey + u * 3.2f)
                    val t = Offset(ex + u * 2.0f, ey - u * 2.3f)
                    stroke(p { moveTo(f.x, f.y); lineTo(t.x, t.y) }, ink, u * 0.38f)
                    stroke(p { moveTo(f.x, f.y); lineTo(t.x, t.y) }, Color(0xFF9C6B3C), u * 0.26f)
                    drawCircle(steel, u * 0.2f, t)
                    drawCircle(steel, u * 0.2f, f)
                }
            }
            return
        }
        // Face.
        val menpo = when {
            "menpo" in outfit -> Color(0xFFB3122E)
            "menpo_gold" in outfit -> Color(0xFFE0A526)
            else -> null
        }
        if (menpo != null) {
            val top = ey + u * 0.38f
            val m = p {
                moveTo(ex - u * 0.95f, top + u * 0.1f)
                quadraticBezierTo(ex, top - u * 0.2f, ex + u * 0.95f, top + u * 0.1f)
                cubicTo(ex + u * 0.95f, top + u * 0.7f, ex + u * 0.5f, top + u * 1.05f, ex, top + u * 1.05f)
                cubicTo(ex - u * 0.5f, top + u * 1.05f, ex - u * 0.95f, top + u * 0.7f, ex - u * 0.95f, top + u * 0.1f)
                close()
            }
            drawPath(m, menpo)
            stroke(m, ink, u * 0.06f)
            stroke(p { moveTo(ex, top - u * 0.05f); lineTo(ex, top + u * 0.35f) }, Color.White.copy(alpha = 0.5f), u * 0.1f)
            for (sx in listOf(-1f, 1f)) {
                drawPath(p {
                    moveTo(ex, top + u * 0.42f)
                    quadraticBezierTo(ex + sx * u * 0.45f, top + u * 0.35f, ex + sx * u * 0.7f, top + u * 0.62f)
                    quadraticBezierTo(ex + sx * u * 0.4f, top + u * 0.5f, ex, top + u * 0.55f)
                    close()
                }, ink)
                stroke(p { moveTo(ex + sx * u * 0.95f, top + u * 0.2f); lineTo(ex + sx * u * 1.35f, top - u * 0.1f) }, ink, u * 0.06f)
            }
            stroke(p { moveTo(ex - u * 0.25f, top + u * 0.8f); lineTo(ex + u * 0.25f, top + u * 0.8f) }, ink, u * 0.08f)
        } else if ("ninja_mask" in outfit) {
            val top = ey + u * 0.32f
            val m = p {
                moveTo(ex - u * 1.05f, top)
                quadraticBezierTo(ex, top - u * 0.15f, ex + u * 1.05f, top)
                cubicTo(ex + u * 1.0f, top + u * 0.85f, ex + u * 0.5f, top + u * 1.15f, ex, top + u * 1.15f)
                cubicTo(ex - u * 0.5f, top + u * 1.15f, ex - u * 1.0f, top + u * 0.85f, ex - u * 1.05f, top)
                close()
            }
            drawPath(m, Color(0xFF1E2333))
            for (k in 1..2) stroke(p { moveTo(ex - u * 0.7f, top + u * 0.3f * k); quadraticBezierTo(ex, top + u * 0.3f * k + u * 0.12f, ex + u * 0.7f, top + u * 0.3f * k) }, Color(0xFF3A4260), u * 0.06f)
        }
        // Head.
        fun band(cloth: Color, plate: Color) {
            val y = ey - u * 0.85f
            val w = u * 1.3f
            val b = p {
                moveTo(ex - w, y)
                quadraticBezierTo(ex, y - u * 0.22f, ex + w, y)
                lineTo(ex + w, y + u * 0.34f)
                quadraticBezierTo(ex, y + u * 0.12f, ex - w, y + u * 0.34f)
                close()
            }
            drawPath(b, cloth)
            for (sx in listOf(0f, 1f)) {
                drawPath(p {
                    moveTo(ex + w * 0.95f, y + u * 0.1f)
                    quadraticBezierTo(ex + w + u * 0.5f, y + u * (0.1f + sx * 0.4f), ex + w + u * (0.7f - sx * 0.1f), y + u * (0.5f + sx * 0.7f))
                    lineTo(ex + w + u * (0.45f - sx * 0.1f), y + u * (0.55f + sx * 0.7f))
                    quadraticBezierTo(ex + w + u * 0.25f, y + u * (0.3f + sx * 0.4f), ex + w * 0.95f, y + u * 0.3f)
                    close()
                }, cloth)
            }
            val pw = u * 0.5f
            val ph = u * 0.24f
            drawRoundRect(ink, Offset(ex - pw - u * 0.04f, y - ph * 0.55f - u * 0.04f), Size(pw * 2 + u * 0.08f, ph * 2 + u * 0.08f), CornerRadius(u * 0.1f))
            drawRoundRect(plate, Offset(ex - pw, y - ph * 0.55f), Size(pw * 2, ph * 2), CornerRadius(u * 0.08f))
            stroke(p {
                moveTo(ex - u * 0.18f, y + ph * 0.45f)
                quadraticBezierTo(ex - u * 0.2f, y - ph * 0.3f, ex + u * 0.02f, y - ph * 0.25f)
                quadraticBezierTo(ex + u * 0.2f, y - ph * 0.1f, ex + u * 0.05f, y + ph * 0.2f)
                lineTo(ex + u * 0.22f, y + ph * 0.6f)
            }, ink.copy(alpha = 0.7f), u * 0.05f)
        }
        when {
            "band_navy" in outfit -> band(Color(0xFF1E2A4A), steel)
            "band_black" in outfit -> band(Color(0xFF151515), Color(0xFF6B737C))
            "band_red" in outfit -> band(Color(0xFFB3122E), steel)
            "band_scholar" in outfit -> band(Color(0xFF2E6B3F), gold)
            "band_blaze" in outfit -> {
                for (k in -2..2) {
                    val x = ex + k * u * 0.45f
                    val h = u * (0.9f - kotlin.math.abs(k) * 0.15f)
                    drawPath(p { moveTo(x - u * 0.22f, ey - u * 0.9f); quadraticBezierTo(x - u * 0.1f, ey - u * 0.9f - h * 0.6f, x, ey - u * 0.9f - h); quadraticBezierTo(x + u * 0.1f, ey - u * 0.9f - h * 0.6f, x + u * 0.22f, ey - u * 0.9f); close() }, Color(0xFFFFB020), alpha = 0.9f)
                }
                band(Color(0xFFE8461E), gold)
            }
            "oni_horns" in outfit -> for (sx in listOf(-1f, 1f)) {
                drawPath(p {
                    moveTo(ex + sx * u * 0.35f, ey - u * 1.0f)
                    quadraticBezierTo(ex + sx * u * 0.5f, ey - u * 1.7f, ex + sx * u * 0.85f, ey - u * 1.95f)
                    quadraticBezierTo(ex + sx * u * 0.8f, ey - u * 1.45f, ex + sx * u * 0.75f, ey - u * 0.95f)
                    close()
                }, Color(0xFFE63946))
            }
            "fox_mask" in outfit -> {
                val c = Offset(ex + u * 1.0f, ey - u * 0.95f)
                rotate(22f, c) {
                    for (sx in listOf(-1f, 1f)) drawPath(p { moveTo(c.x + sx * u * 0.15f, c.y - u * 0.35f); lineTo(c.x + sx * u * 0.4f, c.y - u * 0.75f); lineTo(c.x + sx * u * 0.45f, c.y - u * 0.25f); close() }, Color.White)
                    drawOval(Color.White, Offset(c.x - u * 0.45f, c.y - u * 0.5f), Size(u * 0.9f, u * 1.0f))
                    drawOval(ink, Offset(c.x - u * 0.45f, c.y - u * 0.5f), Size(u * 0.9f, u * 1.0f), style = Stroke(u * 0.05f))
                    for (sx in listOf(-1f, 1f)) stroke(p { moveTo(c.x + sx * u * 0.08f, c.y - u * 0.08f); lineTo(c.x + sx * u * 0.3f, c.y - u * 0.18f) }, Color(0xFFE63946), u * 0.08f)
                    drawCircle(Color(0xFFE63946), u * 0.07f, Offset(c.x, c.y + u * 0.3f))
                }
            }
            "kasa" in outfit -> {
                val baseY = ey - u * 0.75f
                drawOval(Color.Black, Offset(ex - u * 1.8f, baseY - u * 0.05f), Size(u * 3.6f, u * 0.4f), alpha = 0.25f)
                val hat = p { moveTo(ex - u * 2.0f, baseY); lineTo(ex, ey - u * 2.1f); lineTo(ex + u * 2.0f, baseY); quadraticBezierTo(ex, baseY + u * 0.3f, ex - u * 2.0f, baseY); close() }
                drawPath(hat, Color(0xFFD9B26F))
                for (k in -3..3) stroke(p { moveTo(ex, ey - u * 2.05f); lineTo(ex + k * u * 0.55f, baseY + u * 0.08f) }, Color(0xFFA9803F), u * 0.05f)
                stroke(hat, Color(0xFF7A5A2A), u * 0.06f)
            }
            "kabuto" in outfit || "kabuto_gold" in outfit -> {
                val goldOne = "kabuto_gold" in outfit
                val shell = if (goldOne) Color(0xFF3A2A12) else Color(0xFF2B2F3A)
                val trim = if (goldOne) Color(0xFFFFE08A) else gold
                val dome = p {
                    moveTo(ex - u * 1.35f, ey - u * 0.5f)
                    cubicTo(ex - u * 1.35f, ey - u * 2.05f, ex + u * 1.35f, ey - u * 2.05f, ex + u * 1.35f, ey - u * 0.5f)
                    lineTo(ex + u * 1.65f, ey - u * 0.15f)
                    lineTo(ex + u * 1.0f, ey - u * 0.42f)
                    quadraticBezierTo(ex, ey - u * 0.8f, ex - u * 1.0f, ey - u * 0.42f)
                    lineTo(ex - u * 1.65f, ey - u * 0.15f)
                    close()
                }
                drawPath(dome, shell)
                stroke(p { moveTo(ex - u * 1.1f, ey - u * 0.55f); quadraticBezierTo(ex, ey - u * 0.95f, ex + u * 1.1f, ey - u * 0.55f) }, trim, u * 0.12f)
                for (sx in listOf(-1f, 1f)) {
                    drawPath(p {
                        moveTo(ex + sx * u * 0.12f, ey - u * 1.2f)
                        quadraticBezierTo(ex + sx * u * 0.6f, ey - u * 2.0f, ex + sx * u * 1.05f, ey - u * 2.5f)
                        quadraticBezierTo(ex + sx * u * 0.65f, ey - u * 1.7f, ex + sx * u * 0.25f, ey - u * 1.05f)
                        close()
                    }, trim)
                }
                drawCircle(Color(0xFFE63946), u * 0.2f, Offset(ex, ey - u * 1.18f))
            }
        }
    }
}
