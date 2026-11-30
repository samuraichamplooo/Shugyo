package dev.shugyo.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
)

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

    /** Whether partner [index] has a drawing. */
    fun has(index: Int) = index in 0 until count

    fun DrawScope.drawPartner(index: Int, stage: Int, silhouette: Boolean, flash: Float, pose: Pose? = null) {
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
            for (sh in list) drawShape(sh, silhouette, null, pose)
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
}
