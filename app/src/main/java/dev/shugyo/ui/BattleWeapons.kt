package dev.shugyo.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import dev.shugyo.data.Bag
import dev.shugyo.game.Sound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ================================================================ weapons from the Shop, in battle

/** How a weapon technique plays out. */
enum class Tech { IAI, CROSS, WAVE, DRAGON, FLURRY, WHIRL, VAULT, THRUST, FINISH_BLADE, FINISH_STAFF }

/** A weapon your partner can wear, and the techniques it brings ([look]: 0 katana, 1 crimson, 2 dragon, 3 twin, 4 bō). */
class Weapon(val id: String, val look: Int, val glow: Color, val techs: List<Pair<String, Tech>>, val finisher: Pair<String, Tech>)

object Weapons {
    val all = listOf(
        Weapon(
            "katana", 0, Color(0xFF9FD8FF),
            listOf("Iaijutsu Draw" to Tech.IAI, "Cross Cut" to Tech.CROSS, "Crescent Blade Wave" to Tech.WAVE),
            "Thousand Cuts" to Tech.FINISH_BLADE,
        ),
        Weapon(
            "katana_red", 1, Color(0xFFFF4D6D),
            listOf("Crimson Draw" to Tech.IAI, "Scarlet Cross" to Tech.CROSS, "Red Moon Wave" to Tech.WAVE),
            "Crimson Thousand Cuts" to Tech.FINISH_BLADE,
        ),
        Weapon(
            "katana_dragon", 2, Color(0xFFFFC53D),
            listOf("Dragon Draw" to Tech.IAI, "Dragon Fang Cross" to Tech.CROSS, "Rising Dragon Wave" to Tech.DRAGON),
            "Dragon Emperor Slash" to Tech.FINISH_BLADE,
        ),
        Weapon(
            "twin", 3, Color(0xFFC9B8FF),
            listOf("Twin Fang Flurry" to Tech.FLURRY, "Dual Cross" to Tech.CROSS, "Twin Crescent Waves" to Tech.WAVE),
            "Twin Blade Storm" to Tech.FINISH_BLADE,
        ),
        Weapon(
            "bo", 4, Color(0xFFFFD9A0),
            listOf("Bō Whirlwind" to Tech.WHIRL, "Staff Vault Slam" to Tech.VAULT, "Hundred Thrusts" to Tech.THRUST),
            "Monkey King Spin" to Tech.FINISH_STAFF,
        ),
    )
    val ids = all.map { it.id }.toSet()

    /** The weapon your partner has on, if any. */
    fun worn(): Weapon? = Bag.current.worn.firstNotNullOfOrNull { id -> all.firstOrNull { it.id == id } }
    fun of(id: String): Weapon? = all.firstOrNull { it.id == id }

    /** For the Shop: what it lets your partner do. */
    fun describe(id: String): String? = of(id)?.let { w -> "Techniques: " + w.techs.joinToString(", ") { it.first } + " · Finisher: ${w.finisher.first}" }
}

/** About half your ordinary attacks (most of the big ones) use your weapon, when you have one on. */
internal fun StageState.pickTech(w: Weapon, level: Int): Pair<String, Tech>? {
    if (Random.nextFloat() > (if (level >= 2) 0.75f else 0.5f)) return null
    val t = w.techs.filter { it.first != lastTech }.random()
    lastTech = t.first
    return t
}

private fun now() = SystemClock.uptimeMillis()

/**
 * Plays a weapon technique up to the moment of the final blow (the caller plays that impact). The weapon
 * comes off your partner's back for it and goes back on afterwards.
 */
internal suspend fun StageState.weaponAttack(scope: CoroutineScope, w: Weapon, tech: Tech, g: Geo, extra: Boolean, wait: suspend (Long) -> Unit) {
    val d = g.px
    val to = g.foe
    val home = Offset(g.me.x + g.meBox * 0.3f, g.me.y - g.meBox * 0.05f)
    val close = Offset(g.foe.x - g.foeBox * 0.42f, g.foe.y - g.foeBox * 0.02f)
    val look = w.look
    fun flinch() {
        foeHurt = 0.8f
        foeHit++
    }
    fun swing(at: Offset, dir: Int, ms: Int, delayMs: Long = 0) = shots.add(Shot(K.SWING, at, to, w.glow, now() + delayMs, ms, look * 10 + dir))
    fun spark(at: Offset, c: Color = Color.White) = shots.add(Shot(K.HITFLASH, at, at, c, now(), 220, Random.nextInt(1000)))
    fun jitter(p: Offset, x: Float, y: Float) = Offset(p.x + (Random.nextFloat() - 0.5f) * x * d, p.y + (Random.nextFloat() - 0.5f) * y * d)
    fun glint(at: Offset) {
        shots.add(Shot(K.GLINT, at, at, w.glow, now(), 420, 0))
        Sound.play(Sound.Fx.CHARGE, 0.35f, 1.8f)
    }
    bladeOut = true
    when (tech) {
        Tech.IAI -> {
            // A crouch, a glint on the blade… a blur straight through, a beat of silence, then the cut appears.
            meWind++
            glint(home)
            wait(420)
            Sound.play(Sound.Fx.WHOOSH)
            meDash.animateTo(1.35f, tween(130, easing = FastOutLinearInEasing))
            shots.add(Shot(K.LINES, to, to, Color.White, now(), 520, 0))
            wait(340)
            val a = Offset(to.x - g.foeBox * 0.6f, to.y + g.foeBox * 0.3f)
            val b = Offset(to.x + g.foeBox * 0.6f, to.y - g.foeBox * 0.3f)
            shots.add(Shot(K.SLICE, a, b, w.glow, now(), 650, 0))
            if (extra) shots.add(Shot(K.SLICE, Offset(a.x, b.y), Offset(b.x, a.y), Color.White, now() + 90, 600, 1))
            Sound.play(Sound.Fx.HIT, 0.9f, 1.6f)
            dashBack(scope, true, 320)
        }
        Tech.CROSS -> {
            Sound.play(Sound.Fx.WHOOSH, 0.7f)
            dashIn(scope, true, 190, leap = false)
            swing(close, 0, 260)
            Sound.play(Sound.Fx.WHOOSH, 0.6f, 1.3f)
            wait(120)
            flinch()
            spark(jitter(to, 20f, 20f), w.glow)
            Sound.play(Sound.Fx.HIT, 0.6f, 1.3f)
            swing(close, 1, 260)
            Sound.play(Sound.Fx.WHOOSH, 0.6f, 1.5f)
            wait(120)
            if (look == 3) {
                swing(Offset(close.x, close.y + 10 * d), 0, 240)
                wait(100)
                flinch()
            }
            shots.add(Shot(K.CROSS, to, to, w.glow, now(), 440, 1))
            dashBack(scope, true, 300)
        }
        Tech.WAVE, Tech.DRAGON -> {
            // A big swing that throws the blade's edge across the field.
            meAtk++
            swing(home, 1, 300)
            Sound.play(Sound.Fx.WHOOSH)
            wait(130)
            val dragon = tech == Tech.DRAGON
            val ms = if (dragon) 560 else 420
            shots.add(Shot(K.BLADEWAVE, home, to, w.glow, now(), ms, look * 10 + if (dragon) 1 else 0))
            val twin = look == 3 || extra
            if (twin) {
                swing(Offset(home.x, home.y + 8 * d), 0, 280, 140)
                shots.add(Shot(K.BLADEWAVE, Offset(home.x, home.y + 14 * d), Offset(to.x, to.y + 14 * d), Color.White, now() + 150, ms, look * 10 + 2))
            }
            if (dragon) Sound.play(Sound.Fx.ROAR, 0.5f, 1.3f)
            wait(ms.toLong() + if (twin) 150 else 0)
            if (dragon) shots.add(Shot(K.FLAME, to, to, Color(0xFFFF7A1A), now(), 800, 0))
        }
        Tech.FLURRY -> {
            Sound.play(Sound.Fx.WHOOSH, 0.7f)
            dashIn(scope, true, 180, leap = false)
            repeat(if (extra) 6 else 4) { i ->
                swing(jitter(close, 12f, 18f), i % 2, 210)
                spark(jitter(to, 44f, 40f), if (i % 2 == 0) w.glow else Color.White)
                flinch()
                Sound.play(Sound.Fx.HIT, 0.5f, 1.1f + i * 0.08f)
                scope.launch { knock(false, 0.15f) }
                wait(95)
            }
            shots.add(Shot(K.CROSS, to, to, w.glow, now(), 420, 1))
            dashBack(scope, true, 280)
        }
        Tech.WHIRL -> {
            Sound.play(Sound.Fx.WHOOSH, 0.7f)
            dashIn(scope, true, 220, leap = false)
            swing(close, 3, 680)
            repeat(if (extra) 4 else 3) { i ->
                Sound.play(Sound.Fx.WHOOSH, 0.5f, 1.2f + i * 0.1f)
                wait(160)
                flinch()
                spark(jitter(to, 40f, 36f), w.glow)
                Sound.play(Sound.Fx.HIT, 0.5f, 1f + i * 0.1f)
            }
            wait(100)
            dashBack(scope, true, 260)
        }
        Tech.VAULT -> {
            // Plant the staff, vault high, come down on top of it.
            Sound.play(Sound.Fx.WHOOSH)
            scope.launch {
                meLeap.animateTo(1.4f, tween(280, easing = FastOutSlowInEasing))
                meLeap.animateTo(0f, tween(200, easing = FastOutLinearInEasing))
            }
            meDash.animateTo(1f, tween(480))
            swing(Offset(close.x, close.y - 10 * d), 4, 260)
            wait(110)
            shots.add(Shot(K.CRACK, Offset(close.x, to.y + g.foeBox * 0.38f), Offset(to.x + g.foeBox * 0.6f, to.y + g.foeBox * 0.4f), w.glow, now(), 700, 0))
            scope.launch { shakeOnce(true) }
            dashBack(scope, true, 300)
        }
        Tech.THRUST -> {
            Sound.play(Sound.Fx.WHOOSH, 0.7f)
            dashIn(scope, true, 200, leap = false)
            repeat(if (extra) 7 else 5) { i ->
                val aim = jitter(to, 36f, 34f)
                shots.add(Shot(K.STAFF, Offset(close.x - 34 * d, close.y + (Random.nextFloat() - 0.5f) * 12 * d), aim, w.glow, now(), 150, i))
                spark(aim, if (i % 2 == 0) w.glow else Color.White)
                flinch()
                Sound.play(Sound.Fx.HIT, 0.45f, 1.1f + i * 0.06f)
                wait(80)
            }
            dashBack(scope, true, 280)
        }
        Tech.FINISH_BLADE -> {
            // The world goes dark; a glint; then too many cuts to count, and one last draw.
            scope.launch { dark.animateTo(0.85f, tween(260)) }
            meWind++
            glint(home)
            wait(560)
            Sound.play(Sound.Fx.SPECIAL)
            meDash.animateTo(1.35f, tween(120, easing = FastOutLinearInEasing))
            shots.add(Shot(K.LINES, to, to, Color.White, now(), 900, 0))
            val n = if (look == 3) 14 else 10
            repeat(n) { i ->
                val ang = Random.nextFloat() * PI.toFloat()
                val half = g.foeBox * (0.45f + Random.nextFloat() * 0.25f)
                val c = jitter(to, 30f, 30f)
                val a = Offset(c.x - cos(ang) * half, c.y - sin(ang) * half)
                val b = Offset(c.x + cos(ang) * half, c.y + sin(ang) * half)
                shots.add(Shot(K.SLICE, a, b, if (i % 3 == 0) Color.White else w.glow, now(), 520, i))
                flinch()
                Sound.play(Sound.Fx.HIT, 0.45f, 1.1f + (i % 6) * 0.07f)
                wait(if (look == 3) 55 else 70)
            }
            if (look == 2) {
                shots.add(Shot(K.BLADEWAVE, close, to, w.glow, now(), 520, look * 10 + 1))
                Sound.play(Sound.Fx.ROAR, 0.6f, 1.2f)
                wait(420)
            }
            wait(260)
            shots.add(Shot(K.SLICE, Offset(to.x - g.foeBox * 0.85f, to.y + 6 * d), Offset(to.x + g.foeBox * 0.85f, to.y - 6 * d), w.glow, now(), 900, 99))
            Sound.play(Sound.Fx.HIT, 1f, 1.5f)
            scope.launch { dark.animateTo(0f, tween(600)) }
            dashBack(scope, true, 420)
        }
        Tech.FINISH_STAFF -> {
            scope.launch { dark.animateTo(0.75f, tween(260)) }
            glint(home)
            wait(420)
            Sound.play(Sound.Fx.SPECIAL)
            dashIn(scope, true, 200, leap = false)
            swing(close, 3, 1100)
            repeat(7) { i ->
                Sound.play(Sound.Fx.WHOOSH, 0.5f, 1.1f + i * 0.06f)
                wait(140)
                flinch()
                spark(jitter(to, 46f, 40f), if (i % 2 == 0) w.glow else Color.White)
                Sound.play(Sound.Fx.HIT, 0.5f, 1f + i * 0.06f)
            }
            scope.launch {
                meLeap.animateTo(1.3f, tween(240, easing = FastOutSlowInEasing))
                meLeap.animateTo(0f, tween(180, easing = FastOutLinearInEasing))
            }
            wait(400)
            swing(Offset(close.x, close.y - 10 * d), 4, 260)
            shots.add(Shot(K.CRACK, Offset(close.x, to.y + g.foeBox * 0.38f), Offset(to.x + g.foeBox * 0.7f, to.y + g.foeBox * 0.4f), w.glow, now(), 800, 0))
            scope.launch { shakeOnce(true, true) }
            scope.launch { dark.animateTo(0f, tween(600)) }
            dashBack(scope, true, 320)
        }
    }
    // The weapon goes back on once your partner is home.
    scope.launch {
        delay(900)
        bladeOut = false
    }
}

// ================================================================ drawing: weapons, glow, impact frames

private fun mixO(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun easeOut(t: Float) = 1 - (1 - t) * (1 - t) * (1 - t)

/** Blade and staff drawing, the additive glow, impact frames and glints. */
internal fun DrawScope.drawFxShot(s: Shot, k: Float) {
    val d = density
    val f = s.from
    val t = s.to
    when (s.kind) {
        K.GLOW -> {
            // Light blooming out of an impact (added onto what's beneath, so it really glows).
            val rad = (34 + 46 * easeOut(k)) * d * (1 + s.seed.coerceIn(0, 3) * 0.3f)
            val a = (1 - k) * (1 - k)
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f * a), s.c.copy(alpha = 0.55f * a), Color.Transparent), t, rad),
                rad, t, blendMode = BlendMode.Plus,
            )
        }
        K.IMPACT -> {
            // An anime impact frame: the picture flips to its negative for a few frames, speed lines slam in.
            if (k > 0.6f) return
            drawRect(Color.White, blendMode = BlendMode.Difference)
            val r = Random(s.born.toInt())
            val far = size.maxDimension * 1.2f
            for (i in 0 until 22) {
                val ang = i * 6.283f / 22 + r.nextFloat() * 0.2f
                val inner = (26 + r.nextFloat() * 30) * d
                val wide = (0.03f + r.nextFloat() * 0.04f)
                val p = Path().apply {
                    moveTo(t.x + cos(ang) * inner, t.y + sin(ang) * inner)
                    lineTo(t.x + cos(ang - wide) * far, t.y + sin(ang - wide) * far)
                    lineTo(t.x + cos(ang + wide) * far, t.y + sin(ang + wide) * far)
                    close()
                }
                drawPath(p, Color.Black, alpha = 0.85f)
            }
        }
        K.GLINT -> {
            // A star of light running along the blade.
            val a = if (k < 0.3f) k / 0.3f else 1 - (k - 0.3f) / 0.7f
            val r = (6 + 18 * easeOut(k)) * d
            rotate(k * 90f, f) {
                drawLine(Color.White, Offset(f.x - r, f.y), Offset(f.x + r, f.y), 2.5f * d, cap = StrokeCap.Round, alpha = a, blendMode = BlendMode.Plus)
                drawLine(Color.White, Offset(f.x, f.y - r), Offset(f.x, f.y + r), 2.5f * d, cap = StrokeCap.Round, alpha = a, blendMode = BlendMode.Plus)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), s.c.copy(alpha = 0.5f * a), Color.Transparent), f, r), r, f, blendMode = BlendMode.Plus)
        }
        K.SWING -> drawSwing(s, k)
        K.SLICE -> {
            // A clean cut through the air: a line of light, then it splits apart.
            val grow = (k / 0.16f).coerceAtMost(1f)
            val end = mixO(f, t, easeOut(grow))
            val ang = atan2(t.y - f.y, t.x - f.x)
            val nx = -sin(ang)
            val ny = cos(ang)
            if (k < 0.4f) {
                val a = 1f
                drawLine(s.c, f, end, 12 * d, cap = StrokeCap.Round, alpha = 0.45f * a, blendMode = BlendMode.Plus)
                drawLine(Color.White, f, end, 3.2f * d, cap = StrokeCap.Round, alpha = a)
            }
            if (k > 0.25f) {
                val kk = ((k - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val off = 7 * d * easeOut(kk)
                val a = 1 - kk
                for (sgn in listOf(-1f, 1f)) {
                    val o = Offset(nx * off * sgn, ny * off * sgn)
                    drawLine(s.c, f + o, t + o, 3 * d * a, cap = StrokeCap.Round, alpha = a, blendMode = BlendMode.Plus)
                }
                // Chromatic fringes: a red and a blue ghost either side.
                drawLine(Color(0xFFFF2E5B), f + Offset(nx * 2 * d, ny * 2 * d), t + Offset(nx * 2 * d, ny * 2 * d), 1.6f * d, alpha = 0.6f * a, blendMode = BlendMode.Plus)
                drawLine(Color(0xFF2EC8FF), f - Offset(nx * 2 * d, ny * 2 * d), t - Offset(nx * 2 * d, ny * 2 * d), 1.6f * d, alpha = 0.6f * a, blendMode = BlendMode.Plus)
            }
            if (k < 0.25f) {
                val m = mixO(f, t, 0.5f)
                drawCircle(Brush.radialGradient(listOf(Color.White, s.c.copy(alpha = 0.5f), Color.Transparent), m, 30 * d), 30 * d, m, blendMode = BlendMode.Plus)
            }
        }
        K.BLADEWAVE -> {
            // The blade's edge thrown as a crescent of light (a dragon of flame for the Dragon Katana).
            val dragon = s.seed % 10 == 1
            val travel = easeOut(k.coerceAtMost(1f))
            val ang = atan2(t.y - f.y, t.x - f.x) * 180f / PI.toFloat()
            val rad = (if (dragon) 34f else 28f) * d * (0.7f + 0.5f * travel)
            val fade = if (k > 0.85f) 1 - (k - 0.85f) / 0.15f else 1f
            for (j in 3 downTo 0) {
                val tj = (travel - j * 0.07f).coerceAtLeast(0f)
                val p = mixO(f, t, tj)
                val a = fade * (if (j == 0) 1f else 0.28f / j)
                rotate(ang, p) {
                    drawArc(s.c, -70f, 140f, false, Offset(p.x - rad, p.y - rad), Size(rad * 2, rad * 2), style = Stroke(10 * d, cap = StrokeCap.Round), alpha = 0.6f * a, blendMode = BlendMode.Plus)
                    drawArc(Color.White, -55f, 110f, false, Offset(p.x - rad * 0.92f, p.y - rad * 0.92f), Size(rad * 1.84f, rad * 1.84f), style = Stroke(3 * d, cap = StrokeCap.Round), alpha = a)
                }
            }
            if (dragon) {
                val r = Random(s.seed)
                val head = mixO(f, t, travel)
                for (i in 0 until 16) {
                    val back = r.nextFloat() * 0.35f
                    val p = mixO(f, t, (travel - back).coerceAtLeast(0f))
                    val wob = sin((k * 18 + i) * 1.3f) * 14 * d
                    val c = if (i % 2 == 0) Color(0xFFFFD166) else Color(0xFFFF6A1A)
                    drawCircle(c, (7 - back * 12) * d, Offset(p.x, p.y + wob), alpha = fade * 0.8f, blendMode = BlendMode.Plus)
                }
                // The dragon's head leading the way: jaws, an eye, two horns.
                rotate(ang, head) {
                    val h = head
                    val jaw = Path().apply {
                        moveTo(h.x + rad * 1.1f, h.y)
                        lineTo(h.x + rad * 0.2f, h.y - rad * 0.45f)
                        lineTo(h.x + rad * 0.35f, h.y)
                        lineTo(h.x + rad * 0.2f, h.y + rad * 0.45f)
                        close()
                    }
                    drawPath(jaw, Color(0xFFFFB020), alpha = fade)
                    drawCircle(Color.White, 3 * d, Offset(h.x + rad * 0.45f, h.y - rad * 0.2f), alpha = fade)
                    drawLine(Color(0xFFFFE08A), Offset(h.x + rad * 0.3f, h.y - rad * 0.35f), Offset(h.x - rad * 0.2f, h.y - rad * 0.8f), 3 * d, cap = StrokeCap.Round, alpha = fade)
                    drawLine(Color(0xFFFFE08A), Offset(h.x + rad * 0.3f, h.y + rad * 0.35f), Offset(h.x - rad * 0.2f, h.y + rad * 0.8f), 3 * d, cap = StrokeCap.Round, alpha = fade)
                }
            }
        }
        K.STAFF -> {
            // A quick thrust: the staff shoots out and snaps back.
            val e = sin(k * PI.toFloat())
            val ang = atan2(t.y - f.y, t.x - f.x)
            val len = 92 * d
            val tip = mixO(f, t, 0.15f + 0.85f * e)
            val tail = Offset(tip.x - cos(ang) * len, tip.y - sin(ang) * len)
            drawLine(Color(0xFF2A1A10), tail, tip, 7 * d, cap = StrokeCap.Round)
            drawLine(Color(0xFFA8743F), tail, tip, 4.6f * d, cap = StrokeCap.Round)
            drawCircle(Color(0xFFC9D3DC), 4 * d, tip)
            drawLine(s.c, mixO(tail, tip, 0.4f), tip, 10 * d, cap = StrokeCap.Round, alpha = 0.3f * e, blendMode = BlendMode.Plus)
        }
    }
}

/** A blade (or staff) sweeping through an arc around [Shot.from], with a fan of light behind it. */
private fun DrawScope.drawSwing(s: Shot, k: Float) {
    val d = density
    val p = s.from
    val look = s.seed / 10
    val dir = s.seed % 10
    val staff = look == 4
    val (a0, a1) = when (dir) {
        0 -> -125f to 45f      // down and across
        1 -> 70f to -115f      // up and across
        3 -> 0f to 720f        // a full spin, twice
        4 -> -110f to 80f      // overhead, slammed down
        else -> -150f to 30f
    }
    val prog = if (dir == 3) k.coerceAtMost(1f) else easeOut((k / 0.55f).coerceAtMost(1f))
    val ang = a0 + (a1 - a0) * prog
    val fade = if (k > 0.7f) 1 - (k - 0.7f) / 0.3f else 1f
    val len = (if (staff) 50f else if (dir == 4) 60f else 54f) * d
    // The fan of light it leaves behind.
    val sweep = (ang - a0).let { if (dir == 3) it.coerceAtMost(260f) * (if (a1 > a0) 1 else -1) else it }
    val start = if (dir == 3) ang - sweep else a0
    if (kotlin.math.abs(sweep) > 1f) {
        val r = len * 0.72f
        // A smear that's brightest right behind the blade and fades out along the arc.
        for ((part, a) in listOf(1f to 0.1f, 0.55f to 0.16f, 0.22f to 0.3f)) {
            drawArc(
                s.c, start + sweep * (1 - part), sweep * part, false, Offset(p.x - r, p.y - r), Size(r * 2, r * 2),
                style = Stroke(len * 0.55f), alpha = a * fade, blendMode = BlendMode.Plus,
            )
        }
        val r2 = len * 0.97f
        drawArc(Color.White, start, sweep, false, Offset(p.x - r2, p.y - r2), Size(r2 * 2, r2 * 2), style = Stroke(2.2f * d, cap = StrokeCap.Round), alpha = 0.7f * fade)
        if (staff) {
            drawArc(s.c, start + 180f, sweep, false, Offset(p.x - r, p.y - r), Size(r * 2, r * 2), style = Stroke(len * 0.55f), alpha = 0.22f * fade, blendMode = BlendMode.Plus)
        }
        if (look == 2) {
            // The Dragon Katana sheds embers along its arc.
            val rr = Random(s.seed + s.born.toInt())
            for (i in 0 until 8) {
                val aa = (start + sweep * rr.nextFloat()) * PI.toFloat() / 180f
                val q = Offset(p.x + cos(aa) * len * (0.6f + rr.nextFloat() * 0.5f), p.y + sin(aa) * len * (0.6f + rr.nextFloat() * 0.5f))
                drawCircle(if (i % 2 == 0) Color(0xFFFFD166) else Color(0xFFFF6A1A), 2.6f * d, q, alpha = fade, blendMode = BlendMode.Plus)
            }
        }
    }
    val rad = ang * PI.toFloat() / 180f
    val ux = cos(rad)
    val uy = sin(rad)
    fun at(x: Float) = Offset(p.x + ux * x, p.y + uy * x)
    if (staff) {
        drawLine(Color(0xFF1B1418), at(-len), at(len), 7.5f * d, cap = StrokeCap.Round, alpha = fade)
        drawLine(Color(0xFFA8743F), at(-len), at(len), 5 * d, cap = StrokeCap.Round, alpha = fade)
        drawCircle(Color(0xFFC9D3DC), 4 * d, at(len), alpha = fade)
        drawCircle(Color(0xFFC9D3DC), 4 * d, at(-len), alpha = fade)
        return
    }
    fun blade(off: Float) {
        val r2 = (ang + off) * PI.toFloat() / 180f
        val vx = cos(r2)
        val vy = sin(r2)
        fun q(x: Float) = Offset(p.x + vx * x, p.y + vy * x)
        val hilt = when (look) {
            1 -> Color(0xFF2A0A12)
            2 -> Color(0xFFB3122E)
            else -> Color(0xFF241A30)
        }
        val steel = if (look == 2) Color(0xFFFFE7A3) else Color(0xFFDCE4EC)
        drawLine(hilt, q(-len * 0.05f), q(len * 0.24f), 6.5f * d, cap = StrokeCap.Round, alpha = fade)
        drawLine(Color(0xFF1B1418), q(len * 0.25f), q(len), 7 * d, cap = StrokeCap.Round, alpha = fade)
        drawLine(steel, q(len * 0.25f), q(len), 4.8f * d, cap = StrokeCap.Round, alpha = fade)
        drawLine(Color.White, q(len * 0.3f), q(len * 0.98f), 1.6f * d, cap = StrokeCap.Round, alpha = fade)
        drawLine(s.c, q(len * 0.3f), q(len), 10 * d, cap = StrokeCap.Round, alpha = 0.35f * fade, blendMode = BlendMode.Plus)
        drawCircle(Color(0xFFFFC53D), 4.2f * d, q(len * 0.245f), alpha = fade)
    }
    blade(0f)
    if (look == 3) blade(-28f)
}
