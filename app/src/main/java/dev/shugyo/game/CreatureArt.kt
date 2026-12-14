package dev.shugyo.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private val Ink = Color(0xFF2B2024)
private val Blush = Color(0xFFFF7FA0)
private val Band = Color(0xFFE63946)
private val BandDark = Color(0xFFC1121F)
private val Shade = Color(0xFF2E2925)

/**
 * A creature, drawn by the app (no pictures needed). It breathes, blinks, twitches its ears and sways its tail
 * (partners also flap wings, flutter ribbons and flicker flames). [hitKey] and [attackKey] play a shake or a
 * lunge each time they change; [cheerKey] makes it hop for joy; [fainted] tips it over and fades it.
 * [bob] false keeps it still (long lists).
 */
@Composable
fun CreatureView(
    species: Species,
    modifier: Modifier = Modifier,
    stage: Int = 1,
    silhouette: Boolean = false,
    faceLeft: Boolean = false,
    hitKey: Int = 0,
    attackKey: Int = 0,
    fainted: Boolean = false,
    bob: Boolean = true,
    cheerKey: Int = 0,
    shiny: Boolean = false,
    /** How hard it lunges when attacking (1 normal, 2 a special move). */
    power: Float = 1f,
    /** How hard a hit rocks it (1 normal). */
    hurt: Float = 1f,
    /** Each change: it crouches, winding up an attack (released by [attackKey]). */
    windKey: Int = 0,
    /** Paralyzed: it trembles. */
    tremble: Boolean = false,
    /** Asleep: eyes shut, slow and tilted. */
    sleepy: Boolean = false,
    /** Dazed: it wobbles. */
    woozy: Boolean = false,
    /** A pulsing color over it (poison, a burn, rage); Unspecified for none. */
    tint: Color = Color.Unspecified,
    /** Gear to show on a partner (null: your partner wears what you've put on it in the Shop). */
    outfit: Set<String>? = null,
    /** Low on HP: a worried, sweaty face. */
    low: Boolean = false,
) {
    val partnerNo = species.key.removePrefix("starter:").takeIf { species.key.startsWith("starter:") }?.toIntOrNull()
    val worn = when {
        outfit != null -> outfit
        partnerNo != null && partnerNo == dev.shugyo.data.Prefs.current.partner ->
            dev.shugyo.data.Bag.state.collectAsState().value.worn
        else -> emptySet()
    }
    val lively = bob && !silhouette && Motion.lively
    val life = if (lively) rememberLife(cheerKey, hitKey) else null
    val idle = rememberInfiniteTransition(label = "idle")
    val lift = if (bob) idle.animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "lift") else null
    val shake = remember { Animatable(0f) }
    val lunge = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val faint = remember { Animatable(0f) }
    val wind = remember { Animatable(0f) }
    // Faces for the moment, and the body's recoil from a hit.
    var hurtFace by remember { mutableStateOf(false) }
    var fierceFace by remember { mutableStateOf(false) }
    var shoutFace by remember { mutableStateOf(false) }
    var happyFace by remember { mutableStateOf(false) }
    val recoil = remember { Animatable(0f) }
    val hurtNow = androidx.compose.runtime.rememberUpdatedState(hurt)
    val powerNow = androidx.compose.runtime.rememberUpdatedState(power)
    LaunchedEffect(hitKey) {
        if (hitKey == 0) return@LaunchedEffect
        flash.snapTo(1f)
        val a = hurtNow.value.coerceIn(0.3f, 2.5f)
        // A hard hit rocks it longer.
        val steps = if (a > 1.4f) listOf(-1f, 1f, -0.85f, 0.85f, -0.6f, 0.6f, -0.35f, 0.2f, 0f) else listOf(-1f, 1f, -0.7f, 0.7f, -0.3f, 0f)
        for (v in steps) shake.animateTo(v * a, tween(if (a > 1.4f) 40 else 45))
        flash.animateTo(0f, tween(250))
    }
    LaunchedEffect(hitKey) {
        if (hitKey == 0) return@LaunchedEffect
        // Struck: eyes squeezed shut, mouth open, knocked back and squashed, then it springs back.
        hurtFace = true
        fierceFace = false
        shoutFace = false
        val a = hurtNow.value.coerceIn(0.6f, 1.8f)
        launch {
            recoil.snapTo(0f)
            recoil.animateTo(a, tween(70, easing = FastOutLinearInEasing))
            recoil.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 240f))
        }
        delay(if (a > 1.3f) 800 else 560)
        hurtFace = false
    }
    LaunchedEffect(cheerKey) {
        if (cheerKey == 0) return@LaunchedEffect
        happyFace = true
        delay(950)
        happyFace = false
    }
    LaunchedEffect(windKey) {
        if (windKey == 0) return@LaunchedEffect
        fierceFace = true
        launch {
            delay(1300)
            if (!shoutFace) fierceFace = false
        }
        wind.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        // No attack came (a glower, a lean-in): straighten up again.
        delay(650)
        wind.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 300f))
    }
    LaunchedEffect(attackKey) {
        if (attackKey == 0) return@LaunchedEffect
        launch { wind.animateTo(0f, tween(90)) }
        // A battle cry as it lunges, the glare held a moment after.
        launch {
            fierceFace = true
            shoutFace = true
            delay(430)
            shoutFace = false
            delay(260)
            fierceFace = false
        }
        val p = powerNow.value.coerceIn(0.5f, 2.5f)
        lunge.animateTo(p, tween(if (p > 1.3f) 110 else 140))
        if (p > 1.3f) delay(70)
        lunge.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 380f))
    }
    val dir = if (faceLeft) -1f else 1f
    val tremor = if (tremble && lively) idle.animateFloat(-1f, 1f, infiniteRepeatable(tween(45, easing = LinearEasing), RepeatMode.Reverse), label = "tremor") else null
    val wobble = if (woozy && lively) idle.animateFloat(-1f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "wobble") else null
    val tinted = tint != Color.Unspecified
    LaunchedEffect(fainted) { faint.animateTo(if (fainted) 1f else 0f, tween(500)) }

    Canvas(
        modifier.graphicsLayer {
            if (shiny || tinted) compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            val w = size.width
            val hop = life?.hop?.value ?: 0f
            val squash = life?.squash?.value ?: 0f
            val breathe = life?.breathe?.value ?: 0f
            val wob = wobble?.value ?: 0f
            val wv = wind.value
            val ln = lunge.value
            val rc = recoil.value
            translationX = shake.value * w * 0.06f + ln * w * 0.14f * dir - wv * w * 0.07f * dir +
                (tremor?.value ?: 0f) * w * 0.016f + wob * w * 0.035f - rc * w * 0.05f * dir
            translationY = (if (lift != null && !fainted) -lift.value * w * (if (sleepy) 0.012f else 0.025f) else 0f) +
                faint.value * w * 0.12f - hop * w * 0.16f + wv * w * 0.03f
            // Leaning into the lunge, thrown back by a hit.
            rotationZ = faint.value * 80f * dir + wob * 9f + (if (sleepy && !fainted) 9f * dir else 0f) - wv * 6f * dir +
                ln * 9f * dir - rc * 11f * dir + (if (low && !fainted) -3f * dir else 0f)
            alpha = 1f - faint.value * 0.6f
            transformOrigin = TransformOrigin(0.5f, 0.93f)
            // Stretched along the lunge, squashed by the impact.
            scaleY = 1f + breathe * 0.028f + hop * 0.07f - squash * 0.12f - wv * 0.13f - ln * 0.06f - rc * 0.09f - (if (low) 0.02f else 0f)
            scaleX = 1f - breathe * 0.012f - hop * 0.04f + squash * 0.1f + wv * 0.09f + ln * 0.1f + rc * 0.06f
        },
    ) {
        val mirror = faceLeft
        val pose = life?.pose().let { p ->
            // Asleep: eyes shut.
            if (sleepy && !silhouette) {
                Pose(blink = 1f, earL = p?.earL ?: 0f, earR = p?.earR ?: 0f, tail = (p?.tail ?: 0f) * 0.3f, wing = 0f, cloth = p?.cloth ?: 0f, glow = p?.glow ?: 0f)
            } else {
                p
            }
        }
        val partner = partnerNo
        val expr = when {
            silhouette -> Expr.NONE
            fainted -> Expr.KO
            hurtFace -> Expr.HURT
            shoutFace -> Expr.SHOUT
            fierceFace -> Expr.FIERCE
            happyFace -> Expr.HAPPY
            woozy -> Expr.DIZZY
            sleepy -> Expr.NONE
            low -> Expr.TIRED
            else -> Expr.NONE
        }
        val faced = if (expr == Expr.NONE) pose else (pose ?: Pose()).withExpr(expr)
        val draw: DrawScope.() -> Unit = {
            if (partner != null && PartnerArt.has(partner)) {
                with(PartnerArt) { drawPartner(partner, stage, silhouette, flash.value, faced, worn) }
            } else {
                drawCreature(species, stage, silhouette, flash.value, faced)
            }
            // Sweat when hurt or worn out, an anger mark when it glares.
            if (expr == Expr.HURT || expr == Expr.TIRED || expr == Expr.FIERCE || expr == Expr.SHOUT) {
                val head = if (partner != null && PartnerArt.has(partner)) with(PartnerArt) { headSpot(partner, stage) }
                else Offset(size.width * 0.74f, size.height * 0.24f)
                val u = size.width * 0.06f
                when (expr) {
                    Expr.HURT -> {
                        sweat(head, u * 1.1f)
                        sweat(Offset(head.x + u * 1.4f, head.y + u * 1.3f), u * 0.75f, 0.85f)
                    }
                    Expr.TIRED -> sweat(Offset(head.x, head.y + u * 0.6f), u * 0.9f, 0.9f)
                    else -> angerMark(head, u * 1.5f)
                }
            }
        }
        if (mirror) {
            withTransform({ scale(-1f, 1f, center) }) { draw() }
        } else {
            draw()
        }
        if (tinted && !silhouette) {
            val pulse = lift?.value ?: 0.5f
            drawRect(tint.copy(alpha = (0.22f + 0.2f * pulse) * tint.alpha), blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop)
        }
        if (shiny && !silhouette) {
            // Gold over the creature itself, and a few twinkles around it.
            drawRect(Color(0xFFFFD84D).copy(alpha = 0.42f), blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop)
            val tw = life?.twinkle?.value ?: 1f
            for ((i, at) in listOf(Offset(0.14f, 0.22f), Offset(0.86f, 0.3f), Offset(0.78f, 0.82f)).withIndex()) {
                val a = if (i % 2 == 0) tw else 1 - tw
                val c = Offset(at.x * size.width, at.y * size.height)
                val r = size.width * 0.07f * (0.6f + 0.4f * a)
                drawLine(Color(0xFFFFF3B0), Offset(c.x - r, c.y), Offset(c.x + r, c.y), size.width * 0.018f, alpha = 0.4f + 0.6f * a)
                drawLine(Color(0xFFFFF3B0), Offset(c.x, c.y - r), Offset(c.x, c.y + r), size.width * 0.018f, alpha = 0.4f + 0.6f * a)
            }
        }
    }
}

/** Whether creatures move about (off in Calm motion, see Settings). */
object Motion {
    var lively by mutableStateOf(true)
}

/** The idle motion of one creature. Values are read while drawing, so only the drawing repeats each frame. */
private class Life(
    val breathe: State<Float>,
    val sway: State<Float>,
    val quick: State<Float>,
    val flap: State<Float>,
    val flutter: State<Float>,
    val flick: State<Float>,
    val glow: State<Float>,
    val twinkle: State<Float>,
    val blink: Animatable<Float, AnimationVector1D>,
    val wince: Animatable<Float, AnimationVector1D>,
    val earL: Animatable<Float, AnimationVector1D>,
    val earR: Animatable<Float, AnimationVector1D>,
    val perk: Animatable<Float, AnimationVector1D>,
    val wagAmp: Animatable<Float, AnimationVector1D>,
    val joy: Animatable<Float, AnimationVector1D>,
    val hop: Animatable<Float, AnimationVector1D>,
    val squash: Animatable<Float, AnimationVector1D>,
) {
    fun pose(): Pose {
        val excited = maxOf(wagAmp.value, joy.value)
        return Pose(
            blink = maxOf(blink.value, wince.value),
            earL = earL.value + perk.value,
            earR = earR.value + perk.value,
            tail = sway.value * (7f + 9f * joy.value),
            wag = sway.value * 5f + quick.value * 16f * excited,
            wing = flap.value * (5f + 12f * joy.value),
            cloth = flutter.value * 5f,
            glow = glow.value,
            flicker = flick.value,
            twinkle = twinkle.value,
        )
    }
}

@Composable
private fun rememberLife(cheerKey: Int, hitKey: Int): Life {
    val t = rememberInfiniteTransition(label = "life")
    // Each creature starts at its own point in the cycle, so two on screen don't move in step.
    val phase = remember { Random.nextInt(0, 10_000) }
    fun spec(ms: Int, easing: Easing = FastOutSlowInEasing) =
        infiniteRepeatable<Float>(tween(ms, easing = easing), RepeatMode.Reverse, StartOffset(phase % (ms * 2), StartOffsetType.FastForward))
    val breathe = t.animateFloat(0f, 1f, spec(1700), label = "breathe")
    val sway = t.animateFloat(-1f, 1f, spec(1400), label = "sway")
    val quick = t.animateFloat(-1f, 1f, spec(140, LinearEasing), label = "quick")
    val flap = t.animateFloat(-1f, 1f, spec(950), label = "flap")
    val flutter = t.animateFloat(-1f, 1f, spec(520), label = "flutter")
    val flick = t.animateFloat(-1f, 1f, spec(210, LinearEasing), label = "flick")
    val glow = t.animateFloat(0f, 1f, spec(1500), label = "glow")
    val twinkle = t.animateFloat(0f, 1f, spec(900), label = "twinkle")
    val life = remember {
        Life(
            breathe, sway, quick, flap, flutter, flick, glow, twinkle,
            Animatable(0f), Animatable(0f), Animatable(0f), Animatable(0f), Animatable(0f), Animatable(0f),
            Animatable(0f), Animatable(0f), Animatable(0f),
        )
    }
    // Blink every few seconds, sometimes twice.
    LaunchedEffect(Unit) {
        delay(Random.nextLong(300, 2500))
        while (true) {
            life.blink.animateTo(1f, tween(70))
            life.blink.animateTo(0f, tween(120))
            if (Random.nextInt(4) == 0) {
                delay(110)
                life.blink.animateTo(1f, tween(70))
                life.blink.animateTo(0f, tween(120))
            }
            delay(Random.nextLong(2200, 5600))
        }
    }
    // An ear flick now and then.
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2800, 7000))
            val ear = if (Random.nextBoolean()) life.earL else life.earR
            ear.animateTo(16f, tween(70))
            ear.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = 420f))
        }
    }
    // A happy tail wag (or wing ruffle) every so often.
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(5000, 11000))
            life.wagAmp.animateTo(1f, tween(200))
            delay(Random.nextLong(700, 1500))
            life.wagAmp.animateTo(0f, tween(500))
        }
    }
    // Cheering: a hop with a squash on landing, ears up, tail going.
    LaunchedEffect(cheerKey) {
        if (cheerKey == 0) return@LaunchedEffect
        launch {
            life.perk.animateTo(-12f, tween(90))
            life.perk.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 300f))
        }
        launch {
            life.joy.animateTo(1f, tween(120))
            delay(900)
            life.joy.animateTo(0f, tween(600))
        }
        for (height in listOf(1f, 0.45f)) {
            life.hop.animateTo(height, tween(170, easing = FastOutSlowInEasing))
            life.hop.animateTo(0f, tween(170, easing = FastOutLinearInEasing))
            life.squash.animateTo(1f, tween(60))
            life.squash.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 500f))
        }
    }
    // Ouch: a wince.
    LaunchedEffect(hitKey) {
        if (hitKey == 0) return@LaunchedEffect
        life.wince.snapTo(1f)
        delay(260)
        life.wince.animateTo(0f, tween(160))
    }
    return life
}

/** Draws [sp] in a 100×100 box scaled to fit, standing on the bottom. */
fun DrawScope.drawCreature(sp: Species, stage: Int, silhouette: Boolean, flash: Float = 0f, pose: Pose? = null) {
    if (sp.form != Forms.BLOB) {
        drawMonster(sp, stage, silhouette, flash, pose)
        return
    }
    val box = min(size.width, size.height)
    val ox = (size.width - box) / 2f
    val oy = (size.height - box) / 2f
    val s = if (stage <= 1) 0.86f else 1f
    val k = box / 100f
    fun X(v: Float) = ox + (50f + (v - 50f) * s) * k
    fun Y(v: Float) = oy + (92f + (v - 92f) * s) * k
    fun R(v: Float) = v * s * k

    val el = sp.element
    val main = if (silhouette) Shade else el.main
    val dark = if (silhouette) Shade else el.dark
    val light = if (silhouette) Shade else el.light
    val accent = if (silhouette) Shade else el.accent

    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, c: Color, a: Float = 1f) =
        drawOval(c, Offset(X(cx) - R(rx), Y(cy) - R(ry)), Size(R(rx) * 2, R(ry) * 2), alpha = a)

    fun path(build: Path.() -> Unit) = Path().apply(build)
    fun Path.m(x: Float, y: Float) = moveTo(X(x), Y(y))
    fun Path.l(x: Float, y: Float) = lineTo(X(x), Y(y))
    fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = cubicTo(X(x1), Y(y1), X(x2), Y(y2), X(x), Y(y))
    fun Path.q(x1: Float, y1: Float, x: Float, y: Float) = quadraticBezierTo(X(x1), Y(y1), X(x), Y(y))
    fun fill(p: Path, c: Color, a: Float = 1f) = drawPath(p, c, alpha = a)
    fun line(p: Path, c: Color, w: Float) =
        drawPath(p, c, style = Stroke(width = R(w), cap = StrokeCap.Round, join = StrokeJoin.Round))

    val cx = 50f
    val (cy, rx, ry) = when (sp.body) {
        1 -> Triple(60f, 24f, 30f)
        2 -> Triple(66f, 32f, 22f)
        3 -> Triple(62f, 26f, 27f)
        else -> Triple(62f, 27f, 26f)
    }
    val top = cy - ry
    val bot = cy + ry

    // Ground shadow, and a glow once fully evolved.
    drawOval(Color.Black, Offset(X(24f), Y(88f)), Size(R(52f), R(8f)), alpha = 0.22f)
    if (stage >= 3 && !silhouette) {
        oval(cx, cy, rx + 12, ry + 12, accent, 0.16f)
        oval(cx, cy, rx + 6, ry + 6, accent, 0.18f)
    }

    // Tail (behind the body).
    withTransform({ if (pose != null) rotate(pose.tail * 1.3f + pose.wag * 0.6f, Offset(X(cx + rx - 6), Y(cy + 10))) }) {
    when (sp.tail) {
        1 -> {
            oval(cx + rx + 1, cy + 9, 8.5f, 8.5f, main)
            oval(cx + rx + 2, cy + 8, 4.5f, 4.5f, light)
        }
        2 -> {
            fill(path { m(cx + rx - 8, cy + 14); c(cx + rx + 10, cy + 12, cx + rx + 18, cy - 2, cx + rx + 14, cy - 18); c(cx + rx + 8, cy - 6, cx + rx, cy - 2, cx + rx - 8, cy + 2); close() }, accent)
            fill(path { m(cx + rx - 4, cy + 10); c(cx + rx + 6, cy + 8, cx + rx + 11, cy - 1, cx + rx + 10, cy - 9); c(cx + rx + 5, cy - 2, cx + rx, cy + 1, cx + rx - 5, cy + 4); close() }, light)
        }
        3 -> {
            fill(path { m(cx + rx - 6, cy + 12); c(cx + rx + 4, cy - 4, cx + rx + 16, cy - 8, cx + rx + 20, cy - 6); c(cx + rx + 18, cy + 6, cx + rx + 8, cy + 14, cx + rx - 6, cy + 12); close() }, accent)
            line(path { m(cx + rx - 4, cy + 11); l(cx + rx + 17, cy - 5) }, dark, 1.2f)
        }
        4 -> fill(path { m(cx + rx - 8, cy + 2); l(cx + rx + 14, cy - 12); l(cx + rx + 10, cy + 16); close() }, dark)
    }
    }

    // Ears, horns and the like.
    for (sx in listOf(-1f, 1f)) withTransform({
        if (pose != null) rotate(if (sx < 0) -pose.earL else pose.earR, Offset(X(cx + sx * rx * 0.45f), Y(top + 8)))
    }) {
        when (sp.ears) {
            0 -> {
                oval(cx + sx * rx * 0.62f, top + 7, 8.5f, 8.5f, main)
                oval(cx + sx * rx * 0.62f, top + 7, 4.5f, 4.5f, light)
            }
            1 -> {
                fill(path { m(cx + sx * rx * 0.78f, top + 14); l(cx + sx * rx * 0.62f, top - 13); l(cx + sx * rx * 0.12f, top + 5); close() }, main)
                fill(path { m(cx + sx * rx * 0.66f, top + 10); l(cx + sx * rx * 0.58f, top - 6); l(cx + sx * rx * 0.3f, top + 6); close() }, light)
            }
            2 -> fill(path { m(cx + sx * 6, top + 5); c(cx + sx * 10, top - 6, cx + sx * 20, top - 12, cx + sx * 24, top - 14); c(cx + sx * 21, top - 6, cx + sx * 17, top + 2, cx + sx * 15, top + 8); close() }, accent)
            3 -> {
                line(path { m(cx + sx * 7, top + 3); q(cx + sx * 10, top - 10, cx + sx * 17, top - 15) }, dark, 2.2f)
                oval(cx + sx * 17, top - 15, 4f, 4f, accent)
            }
            5 -> {
                fill(path { m(cx + sx * 5, top + 6); c(cx + sx * 4, top - 14, cx + sx * 10, top - 26, cx + sx * 15, top - 24); c(cx + sx * 19, top - 20, cx + sx * 16, top - 4, cx + sx * 15, top + 6); close() }, main)
                fill(path { m(cx + sx * 8, top + 3); c(cx + sx * 8, top - 10, cx + sx * 11, top - 19, cx + sx * 13.5f, top - 18); c(cx + sx * 15, top - 12, cx + sx * 13, top - 2, cx + sx * 12.5f, top + 4); close() }, light)
            }
        }
    }
    if (sp.ears == 4) {
        val stem = if (silhouette) Shade else Color(0xFF2E7D45)
        line(path { m(cx, top + 3); l(cx, top - 8) }, stem, 2.2f)
        fill(path { m(cx, top - 8); c(cx - 4, top - 16, cx - 14, top - 16, cx - 16, top - 11); c(cx - 10, top - 6, cx - 4, top - 6, cx, top - 8); close() }, if (silhouette) Shade else Color(0xFF59C173))
        fill(path { m(cx, top - 8); c(cx + 4, top - 18, cx + 13, top - 19, cx + 15, top - 15); c(cx + 10, top - 9, cx + 4, top - 8, cx, top - 8); close() }, if (silhouette) Shade else Color(0xFF7ED98F))
    }

    // Feet and body.
    oval(cx - 12, bot - 1, 8f, 4.5f, dark)
    oval(cx + 12, bot - 1, 8f, 4.5f, dark)
    if (sp.body == 3) {
        fill(path { m(cx, top); c(cx + 16, top, cx + rx - 4, cy - 6, cx + rx, cy + 8); c(cx + rx + 2, bot - 4, cx + 12, bot, cx, bot); c(cx - 12, bot, cx - rx - 2, bot - 4, cx - rx, cy + 8); c(cx - rx + 4, cy - 6, cx - 16, top, cx, top); close() }, main)
    } else {
        oval(cx, cy, rx, ry, main)
    }
    if (silhouette) return
    oval(cx, cy + ry * 0.32f, rx * 0.56f, ry * 0.5f, light)

    // Markings.
    when (sp.pattern) {
        1 -> {
            oval(cx - rx * 0.62f, cy - ry * 0.2f, 3.2f, 3.2f, dark, 0.35f)
            oval(cx - rx * 0.75f, cy + ry * 0.05f, 2.4f, 2.4f, dark, 0.35f)
            oval(cx + rx * 0.66f, cy - ry * 0.12f, 3f, 3f, dark, 0.35f)
        }
        2 -> for (dx in listOf(-7f, 0f, 7f)) line(path { m(cx + dx - 3, top + 2.5f); q(cx + dx, top + 8, cx + dx + 3, top + 2.5f) }, dark, 2f)
        3 -> fill(path { m(cx, top + 5); l(cx + 4, top + 10); l(cx, top + 15); l(cx - 4, top + 10); close() }, accent)
    }

    // The dojo headband (partners wear one).
    if (sp.headband) {
        val y1 = cy - ry * 0.66f
        val y2 = cy - ry * 0.46f
        fun hx(y: Float) = rx * sqrt(max(0f, 1f - ((y - cy) / ry) * ((y - cy) / ry)))
        val a = hx(y1)
        val b = hx(y2)
        fill(path { m(cx - a, y1); q(cx, y1 - 4, cx + a, y1); l(cx + b, y2); q(cx, y2 - 4, cx - b, y2); close() }, Band)
        val kx = cx + b - 1
        val ky = (y1 + y2) / 2
        fill(path { m(kx, ky - 1); q(kx + 9, ky - 8, kx + 14, ky - 5); q(kx + 8, ky, kx + 1, ky + 2); close() }, Band)
        fill(path { m(kx, ky + 1); q(kx + 8, ky + 3, kx + 11, ky + 10); q(kx + 5, ky + 7, kx, ky + 3); close() }, BandDark)
    }

    // Face.
    val fy = cy - ry * 0.08f
    oval(cx - 17, fy + 7, 4f, 2.6f, Blush, 0.55f)
    oval(cx + 17, fy + 7, 4f, 2.6f, Blush, 0.55f)
    val expr = if (silhouette) Expr.NONE else pose?.expr ?: Expr.NONE
    if (!Expr.hidesEyes(expr)) for (sx in listOf(-1f, 1f)) {
        val ex = cx + sx * 9.5f
        withTransform({ if (pose != null) scale(1f, 1f - 0.9f * pose.blink, Offset(X(ex), Y(fy))) }) {
        when (sp.eyes) {
            2 -> line(path { m(ex - 4, fy + 1.5f); q(ex, fy - 4, ex + 4, fy + 1.5f) }, Ink, 2.4f)
            3 -> {
                oval(ex, fy, 5f, 6f, Ink)
                oval(ex + 1.5f, fy - 2, 1.9f, 1.9f, Color.White)
                oval(ex - 1.5f, fy + 2.2f, 1f, 1f, Color.White)
            }
            else -> {
                oval(ex, fy, 4f, 5f, Ink)
                oval(ex + 1.3f, fy - 1.7f, 1.5f, 1.5f, Color.White)
            }
        }
        if (sp.eyes == 1) {
            fill(path { m(ex - sx * 5, fy - 8.5f); l(ex + sx * 3.5f, fy - 6); l(ex + sx * 3.2f, fy - 4.6f); l(ex - sx * 5.2f, fy - 7); close() }, Ink)
        }
        }
    }
    val my = fy + 8.5f
    when (sp.mouth) {
        1 -> {
            line(path { m(cx - 4, my); q(cx, my + 4, cx + 4, my) }, Ink, 1.8f)
            fill(path { m(cx + 1.2f, my + 1.3f); l(cx + 3, my + 0.8f); l(cx + 2.2f, my + 3.4f); close() }, Color.White)
        }
        2 -> {
            oval(cx, my + 1.2f, 3f, 3.2f, Ink)
            oval(cx, my + 2.6f, 1.8f, 1.3f, Blush)
        }
        else -> line(path { m(cx - 3.5f, my); q(cx, my + 3.5f, cx + 3.5f, my) }, Ink, 1.8f)
    }
    if (expr != Expr.NONE) drawExpression(expr, Offset(X(cx - 9.5f), Y(fy)), Offset(X(cx + 9.5f), Y(fy)), R(4.6f), Offset(X(cx), Y(my + 1f)))

    // Evolved forms: a chest gem, then a crown.
    if (stage >= 2) {
        val gy = cy + ry * 0.14f
        fill(path { m(cx, gy); l(cx + 3, gy + 4); l(cx, gy + 8); l(cx - 3, gy + 4); close() }, accent)
    }
    if (stage >= 3) {
        for (dx in listOf(-8f, 0f, 8f)) {
            val h = if (dx == 0f) 10f else 7f
            fill(path { m(cx + dx - 3, top + 1); l(cx + dx, top - h); l(cx + dx + 3, top + 1); close() }, accent)
        }
    }
    if (flash > 0f) oval(cx, cy, rx, ry, Color.White, 0.55f * flash)
}
