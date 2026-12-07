package dev.shugyo.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import dev.shugyo.data.Goals
import dev.shugyo.game.Element
import dev.shugyo.game.Sound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ================================================================ ordinary attacks

/** How an ordinary attack is delivered: picked at random each time, so fights stay unpredictable. */
enum class Style(val suffix: String) {
    SHOT(""), TACKLE("Tackle"), FLURRY("Flurry"), BOMB("Bomb"), RAY("Ray"), CRESCENT("Crescent"), TWISTER("Twister"), SLAM("Slam"),
}

private fun prefix(e: Element) = when (e) {
    Element.EMBER -> "Flame"
    Element.TIDE -> "Aqua"
    Element.LEAF -> "Vine"
    Element.SPARK -> "Volt"
    Element.STONE -> "Rock"
    Element.MIST -> "Phantom"
    Element.BLOOM -> "Petal"
    Element.FROST -> "Frost"
}

/** The attack's name: "Volt Twister", "Frost Slam"… (or the element's own move, or a partner's signature). */
fun moveName(e: Element, style: Style, signature: String? = null): String =
    if (style == Style.SHOT) signature ?: e.move else "${prefix(e)} ${style.suffix}"

/** A different style from last time; strong hits favor the flashier ones. */
internal fun StageState.pickStyle(me: Boolean, strong: Boolean): Style {
    val last = if (me) lastMeStyle else lastFoeStyle
    val pool = Style.entries.filter { it != last } + (if (strong) listOf(Style.FLURRY, Style.SLAM, Style.TWISTER) else emptyList())
    val st = pool.random()
    if (me) lastMeStyle = st else lastFoeStyle = st
    return st
}

/** Where a fighter's box goes when it dashes in (up against the other one). */
internal fun Geo.dashTo(mine: Boolean): Offset =
    if (mine) {
        Offset(foe.x - foeBox * 0.5f - meBox / 2 - meX, foe.y + foeBox * 0.05f - meBox * 0.55f - meY)
    } else {
        Offset(me.x + meBox * 0.5f - foeBox / 2 - foeX, me.y - meBox * 0.05f - foeBox * 0.55f - foeY)
    }

internal suspend fun StageState.dashIn(scope: CoroutineScope, me: Boolean, ms: Int, leap: Boolean) {
    val d = if (me) meDash else foeDash
    if (leap) {
        val l = if (me) meLeap else foeLeap
        scope.launch {
            l.animateTo(1f, tween(ms / 2, easing = FastOutSlowInEasing))
            l.animateTo(0f, tween(ms / 2, easing = FastOutLinearInEasing))
        }
    }
    d.animateTo(1f, tween(ms, easing = if (leap) LinearEasing else FastOutLinearInEasing))
}

internal fun StageState.dashBack(scope: CoroutineScope, me: Boolean, after: Long = 220) {
    val d = if (me) meDash else foeDash
    scope.launch {
        delay(after)
        d.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 200f))
    }
}

private fun now() = SystemClock.uptimeMillis()

/**
 * Plays an ordinary attack from one fighter to the other in [style], returning the moment it lands
 * (the caller plays the impact). Body attacks dash in and come home afterwards on their own.
 */
internal suspend fun StageState.attack(scope: CoroutineScope, me: Boolean, e: Element, style: Style, g: Geo, extra: Boolean, wait: suspend (Long) -> Unit) {
    val from = if (me) g.me else g.foe
    val to = if (me) g.foe else g.me
    val c = e.main
    val seed = (now() % 10_000).toInt()
    fun lunge() = if (me) meAtk++ else foeAtk++
    fun flinch() = if (me) foeHit++ else meHit++
    when (style) {
        Style.SHOT -> {
            lunge()
            val (v, travel) = volley(e, from, to, now(), g.px)
            shots.addAll(v)
            if (extra) shots.addAll(volley(e, from, to, now() + 120, g.px).first)
            wait(travel.toLong() + if (extra) 60 else 0)
        }
        Style.TACKLE -> {
            Sound.play(Sound.Fx.WHOOSH, 0.6f)
            dashIn(scope, me, 230, leap = false)
            dashBack(scope, me)
        }
        Style.FLURRY -> {
            dashIn(scope, me, 200, leap = false)
            repeat(if (extra) 4 else 2) { i ->
                val p = Offset(to.x + (Random.nextFloat() - 0.5f) * 40 * g.px, to.y + (Random.nextFloat() - 0.5f) * 36 * g.px)
                shots.add(Shot(K.HITFLASH, p, p, c, now(), 220, seed + i))
                flinch()
                Sound.play(Sound.Fx.HIT, 0.5f, 1f + i * 0.08f)
                wait(110)
            }
            dashBack(scope, me, 260)
        }
        Style.BOMB -> {
            lunge()
            shots.add(Shot(K.LOB, from, to, c, now(), 620, seed))
            wait(620)
        }
        Style.RAY -> {
            lunge()
            Sound.play(Sound.Fx.CHARGE, 0.4f)
            shots.add(Shot(K.RAY, from, to, c, now(), 460, seed))
            wait(200)
        }
        Style.CRESCENT -> {
            lunge()
            Sound.play(Sound.Fx.WHOOSH, 0.5f)
            shots.add(Shot(K.CRESCENT, from, to, c, now(), 360, seed))
            if (extra) shots.add(Shot(K.CRESCENT, from, to, Color.White, now() + 110, 360, seed + 1))
            wait(if (extra) 470 else 360)
        }
        Style.TWISTER -> {
            lunge()
            shots.add(Shot(K.TWISTER, from, to, c, now(), 760, seed))
            wait(520)
        }
        Style.SLAM -> {
            Sound.play(Sound.Fx.WHOOSH, 0.6f)
            dashIn(scope, me, 360, leap = true)
            dashBack(scope, me, 260)
        }
    }
}

// ================================================================ supers

/** How a super move plays out. Inspired by energy-wave anime fights and monster-battle games. */
enum class SuperKind { CANNON, BARRAGE, SKY_ORB, RUSH, THUNDER, QUAKE, STORM, DISC, NOVA, WAVE }

/**
 * A partner's super: its name, how it plays, and what unlocks it ([stage] to reach, plus an optional
 * [goal] from [Goals], e.g. "land 15 in a row").
 */
class Super(val name: String, val kind: SuperKind, val stage: Int, val goal: String = "")

object Supers {
    private val table = listOf(
        // 0 Fox (Ember)
        listOf(
            Super("Foxfire Barrage", SuperKind.BARRAGE, 1), Super("Kitsune Cannon", SuperKind.CANNON, 1),
            Super("Nine-Tail Nova", SuperKind.NOVA, 2, "streak10"), Super("Phantom Fox Rush", SuperKind.RUSH, 3, "boss1"),
        ),
        // 1 Otter (Tide)
        listOf(
            Super("Bubble Barrage", SuperKind.BARRAGE, 1), Super("Tidal Cannon", SuperKind.CANNON, 1),
            Super("Whirlpool Storm", SuperKind.STORM, 2, "streak10"), Super("Tsunami Crash", SuperKind.WAVE, 3, "boss1"),
        ),
        // 2 Tanuki (Leaf)
        listOf(
            Super("Leaf Storm", SuperKind.STORM, 1), Super("Shape-Shift Rush", SuperKind.RUSH, 1),
            Super("Teapot Sky Bomb", SuperKind.SKY_ORB, 2, "streak10"), Super("Root Quake", SuperKind.QUAKE, 3, "boss1"),
        ),
        // 3 Dragon (Ember)
        listOf(
            Super("Dragon Fang Cannon", SuperKind.CANNON, 1), Super("Blaze Barrage", SuperKind.BARRAGE, 1),
            Super("Crimson Meteor", SuperKind.SKY_ORB, 2, "streak10"), Super("Inferno Nova", SuperKind.NOVA, 3, "boss1"),
        ),
        // 4 Cat (Mist)
        listOf(
            Super("Shadow Claw Rush", SuperKind.RUSH, 1), Super("Shuriken Discs", SuperKind.DISC, 1),
            Super("Phantom Barrage", SuperKind.BARRAGE, 2, "streak10"), Super("Moonless Storm", SuperKind.STORM, 3, "boss1"),
        ),
        // 5 Dog (Stone)
        listOf(
            Super("Gale Fang Rush", SuperKind.RUSH, 1), Super("Boulder Barrage", SuperKind.BARRAGE, 1),
            Super("Guardian Quake", SuperKind.QUAKE, 2, "streak10"), Super("Howling Cannon", SuperKind.CANNON, 3, "boss1"),
        ),
        // 6 Rabbit (Frost)
        listOf(
            Super("Frost Disc", SuperKind.DISC, 1), Super("Moonbeam Cannon", SuperKind.CANNON, 1),
            Super("Blizzard Storm", SuperKind.STORM, 2, "streak10"), Super("Full Moon Orb", SuperKind.SKY_ORB, 3, "boss1"),
        ),
        // 7 Eagle (Spark)
        listOf(
            Super("Spark Barrage", SuperKind.BARRAGE, 1), Super("Falcon Dive Rush", SuperKind.RUSH, 1),
            Super("Thunderstorm Wings", SuperKind.THUNDER, 2, "streak10"), Super("Lightning Cannon", SuperKind.CANNON, 3, "boss1"),
        ),
    )

    fun all(partner: Int): List<Super> = table[partner.coerceIn(0, table.size - 1)]

    /** Supers ready to use: the stage is reached and the goal met. */
    fun unlocked(partner: Int, stage: Int): List<Super> = all(partner).filter { it.stage <= stage && Goals.met(it.goal) }

    /** The newest super this stage brings (for the evolution scene). */
    fun newest(partner: Int, stage: Int): Super = all(partner).last { it.stage <= stage }
}

/** The partner index of a bout's partner ("starter:3" is 3). */
internal fun partnerIndex(b: Bout): Int = b.me.first.key.removePrefix("starter:").toIntOrNull() ?: 0

/** A super that wasn't used last time. */
internal fun StageState.pickSuper(b: Bout): Super {
    val list = Supers.unlocked(partnerIndex(b), b.me.second).ifEmpty { Supers.all(partnerIndex(b)).take(1) }
    val sup = list.filter { it.name != lastSuper }.ifEmpty { list }.random()
    lastSuper = sup.name
    return sup
}

/**
 * Plays a super after its cut-in, up to the moment of the final blow (the caller plays that impact).
 * Many of them land smaller hits on the way.
 */
internal suspend fun StageState.superMove(scope: CoroutineScope, sup: Super, b: Bout, g: Geo, wait: suspend (Long) -> Unit) {
    val e = b.me.first.element
    val c = e.main
    val from = g.me
    val to = g.foe
    val seed = (now() % 10_000).toInt()
    fun flinch() {
        foeHurt = 0.8f
        foeHit++
    }
    when (sup.kind) {
        SuperKind.CANNON -> {
            // Hands forward, energy gathering… then the wave.
            val front = Offset(from.x + g.meBox * 0.38f, from.y - g.meBox * 0.05f)
            meWind++
            scope.launch { meGlow.animateTo(1f, tween(300)) }
            shots.add(Shot(K.CHARGE, front, front, c, now(), 1200, seed))
            Sound.play(Sound.Fx.CHARGE)
            wait(600)
            Sound.play(Sound.Fx.CHARGE, 0.8f, 1.4f)
            wait(600)
            mePower = 1.2f
            meAtk++
            Sound.play(Sound.Fx.SPECIAL)
            Sound.play(Sound.Fx.WHOOSH)
            shots.add(Shot(K.MEGABEAM, front, Offset(g.w + 60 * g.px, to.y), c, now(), 1150, seed))
            scope.launch { repeat(6) { shakeOnce(true) } }
            wait(240)
            scope.launch {
                repeat(4) {
                    flinch()
                    Sound.play(Sound.Fx.HIT, 0.5f)
                    delay(170)
                }
            }
            wait(760)
            scope.launch { meGlow.animateTo(0f, tween(400)) }
        }
        SuperKind.BARRAGE -> {
            // A storm of energy blasts, then a big one.
            scope.launch { meGlow.animateTo(0.8f, tween(200)) }
            repeat(12) { i ->
                if (i % 2 == 0) meAtk++
                val t = Offset(to.x + (Random.nextFloat() - 0.5f) * 50 * g.px, to.y + (Random.nextFloat() - 0.5f) * 44 * g.px)
                shots.add(Shot(K.ORB, from, t, if (i % 3 == 0) Color.White else c, now(), 300, seed + i))
                scope.launch {
                    delay(300)
                    shots.add(Shot(K.BURST, t, t, c, now(), 300, 0))
                    if (i % 2 == 0) flinch()
                    Sound.play(Sound.Fx.HIT, 0.4f, 0.9f + i * 0.04f)
                }
                wait(85)
            }
            wait(300)
            mePower = 1.6f
            meAtk++
            shots.add(Shot(K.BIGORB, from, to, c, now(), 380, 1))
            Sound.play(Sound.Fx.WHOOSH)
            wait(380)
            scope.launch { meGlow.animateTo(0f, tween(300)) }
        }
        SuperKind.SKY_ORB -> {
            // A giant sphere gathers overhead, then comes down.
            val above = Offset(from.x + 10 * g.px, g.h * 0.12f)
            meCheer++
            scope.launch { meGlow.animateTo(1f, tween(400)) }
            shots.add(Shot(K.BIGORB, above, above, c, now(), 1350, 0))
            Sound.play(Sound.Fx.CHARGE)
            wait(700)
            Sound.play(Sound.Fx.CHARGE, 0.8f, 1.3f)
            wait(650)
            meAtk++
            Sound.play(Sound.Fx.WHOOSH)
            shots.add(Shot(K.BIGORB, above, to, c, now(), 650, 1))
            wait(650)
            shots.add(Shot(K.DOME, to, to, c, now(), 900, seed))
            scope.launch { meGlow.animateTo(0f, tween(400)) }
        }
        SuperKind.RUSH -> {
            // Faster than the eye: in, a flurry of blows, an uppercut.
            Sound.play(Sound.Fx.WHOOSH)
            dashIn(scope, true, 170, leap = false)
            repeat(6) { i ->
                val p = Offset(to.x + (Random.nextFloat() - 0.5f) * 50 * g.px, to.y + (Random.nextFloat() - 0.5f) * 44 * g.px)
                shots.add(Shot(K.HITFLASH, p, p, if (i % 2 == 0) Color.White else c, now(), 220, seed + i))
                flinch()
                Sound.play(Sound.Fx.HIT, 0.55f, 1f + i * 0.06f)
                scope.launch { knock(false, 0.2f) }
                wait(105)
            }
            scope.launch {
                meLeap.animateTo(0.6f, tween(120))
                meLeap.animateTo(0f, tween(260))
            }
            scope.launch {
                foeLift.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
                delay(300)
                foeLift.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 220f))
            }
            shots.add(Shot(K.CROSS, to, to, Color.White, now(), 380, 0))
            dashBack(scope, true, 380)
            wait(120)
        }
        SuperKind.THUNDER -> {
            // The sky goes dark; lightning answers.
            scope.launch { dark.animateTo(0.85f, tween(300)) }
            Sound.play(Sound.Fx.ROAR, 0.5f)
            wait(550)
            repeat(3) { i ->
                val x = to.x + (i - 1) * 26 * g.px
                shots.add(Shot(K.SKYBOLT, Offset(x, 0f), Offset(x, to.y), Color(0xFFFFF59D), now(), 340, seed + i))
                scope.launch { flashOnce(Color.White) }
                Sound.play(Sound.Fx.ZAP)
                flinch()
                wait(240)
            }
            shots.add(Shot(K.SKYBOLT, Offset(to.x, 0f), to, c, now(), 520, seed + 9))
            Sound.play(Sound.Fx.ZAP, 1f, 0.7f)
            wait(160)
            scope.launch {
                delay(500)
                dark.animateTo(0f, tween(600))
            }
        }
        SuperKind.QUAKE -> {
            // A stomp that splits the ground; rock erupts under the foe.
            scope.launch {
                meLeap.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
                meLeap.animateTo(0f, tween(140, easing = FastOutLinearInEasing))
            }
            wait(340)
            Sound.play(Sound.Fx.SMASH)
            val a = Offset(from.x, g.meY + g.meBox * 0.93f)
            val z = Offset(to.x, g.foeY + g.foeBox * 0.93f)
            shots.add(Shot(K.CRACK, a, z, Color(0xFF2A1A12), now(), 1000, seed))
            scope.launch {
                repeat(5) {
                    shakeY.animateTo(1.6f, tween(40))
                    shakeY.animateTo(-1.6f, tween(40))
                }
                shakeY.animateTo(0f, tween(40))
            }
            scope.launch { repeat(3) { shakeOnce(true) } }
            wait(480)
            shots.add(Shot(K.SPIKES, z, z, Color(0xFF8B6B4A), now(), 700, seed))
            Sound.play(Sound.Fx.SMASH, 0.8f)
            scope.launch {
                foeLift.animateTo(0.8f, tween(150))
                delay(200)
                foeLift.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 220f))
            }
            wait(200)
        }
        SuperKind.STORM -> {
            // A whirlwind of the element (embers, bubbles, leaves, snow, petals…) around the foe.
            meAtk++
            shots.add(Shot(K.VORTEX, to, to, c, now(), 1450, e.ordinal))
            scope.launch {
                repeat(6) {
                    Sound.play(Sound.Fx.WHOOSH, 0.45f, 0.9f + it * 0.05f)
                    flinch()
                    delay(220)
                }
            }
            wait(1350)
        }
        SuperKind.DISC -> {
            // Spinning discs that slice through.
            meAtk++
            shots.add(Shot(K.DISC, from, to, c, now(), 560, 0))
            Sound.play(Sound.Fx.WHOOSH)
            wait(160)
            meAtk++
            shots.add(Shot(K.DISC, from, to, Color.White, now(), 560, 1))
            Sound.play(Sound.Fx.WHOOSH, 0.8f, 1.2f)
            wait(320)
            flinch()
            shots.add(Shot(K.CROSS, to, to, c, now(), 320, 0))
            wait(240)
        }
        SuperKind.NOVA -> {
            // Power builds until it bursts out across the whole stage.
            meWind++
            scope.launch { meGlow.animateTo(1f, tween(600)) }
            shots.add(Shot(K.CHARGE, from, from, c, now(), 900, seed))
            Sound.play(Sound.Fx.CHARGE)
            wait(900)
            scope.launch { flashOnce(Color.White) }
            Sound.play(Sound.Fx.SMASH)
            Sound.play(Sound.Fx.SPECIAL)
            shots.add(Shot(K.NOVA, from, from, c, now(), 950, seed))
            scope.launch { repeat(3) { shakeOnce(true, true) } }
            wait(380)
            scope.launch { meGlow.animateTo(0f, tween(500)) }
        }
        SuperKind.WAVE -> {
            // A towering wave sweeps the stage.
            val ground = g.h * 0.95f
            shots.add(Shot(K.WAVE, Offset(0f, ground), Offset(g.w, ground), c, now(), 1150, seed))
            Sound.play(Sound.Fx.WHOOSH)
            scope.launch {
                delay(300)
                Sound.play(Sound.Fx.WHOOSH, 0.9f, 0.7f)
            }
            scope.launch { repeat(4) { shakeOnce(true) } }
            wait(640)
        }
    }
}

// ================================================================ drawing

private fun mix(a: Offset, b: Offset, k: Float) = Offset(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)

private fun arc(a: Offset, b: Offset, lift: Float, k: Float): Offset {
    val m = Offset((a.x + b.x) / 2, minOf(a.y, b.y) - lift)
    val u = 1 - k
    return Offset(u * u * a.x + 2 * u * k * m.x + k * k * b.x, u * u * a.y + 2 * u * k * m.y + k * k * b.y)
}

internal fun DrawScope.drawMoveShot(s: Shot, k: Float) {
    val d = density
    val f = s.from
    val t = s.to
    val r = Random(s.seed)
    when (s.kind) {
        K.LOB -> {
            // A bomb lobbed high, a fizzing trail, a pop where it lands.
            if (k < 0.85f) {
                val kk = k / 0.85f
                for (j in 4 downTo 1) {
                    val p = arc(f, t, 110 * d, (kk - j * 0.04f).coerceAtLeast(0f))
                    drawCircle(s.c, 5 * d, p, alpha = 0.3f * (1 - j / 5f))
                }
                val p = arc(f, t, 110 * d, kk)
                drawCircle(Color(0xFF2A1A12), 9 * d, p)
                drawCircle(s.c, 6 * d, p)
                drawCircle(Color.White, 2.5f * d, Offset(p.x - 2 * d, p.y - 2 * d))
            } else {
                val kk = (k - 0.85f) / 0.15f
                drawCircle(s.c, 30 * d * kk, t, alpha = 0.6f * (1 - kk))
                drawCircle(Color.White, 16 * d * kk, t, alpha = 0.8f * (1 - kk))
            }
        }
        K.RAY -> {
            // A thin, piercing ray.
            val grow = (k / 0.35f).coerceAtMost(1f)
            val end = mix(f, t, grow)
            val a = if (k > 0.65f) 1 - (k - 0.65f) / 0.35f else 1f
            drawLine(s.c, f, end, 12 * d, cap = StrokeCap.Round, alpha = 0.35f * a)
            drawLine(s.c, f, end, 6 * d, cap = StrokeCap.Round, alpha = 0.8f * a)
            drawLine(Color.White, f, end, 2.4f * d, cap = StrokeCap.Round, alpha = a)
        }
        K.CRESCENT -> {
            // A crescent of energy, spinning as it flies.
            val p = mix(f, t, k)
            val rad = 18 * d
            rotate(-k * 540f + (if (s.seed % 2 == 0) 0f else 40f), p) {
                drawArc(s.c, -60f, 200f, false, Offset(p.x - rad, p.y - rad), Size(rad * 2, rad * 2), style = Stroke(7 * d, cap = StrokeCap.Round), alpha = 0.85f)
                drawArc(Color.White, -40f, 160f, false, Offset(p.x - rad * 0.8f, p.y - rad * 0.8f), Size(rad * 1.6f, rad * 1.6f), style = Stroke(2.5f * d, cap = StrokeCap.Round))
            }
        }
        K.TWISTER -> {
            // A little tornado that travels, then spins on the target.
            val travel = (k / 0.65f).coerceAtMost(1f)
            val p = mix(f, t, travel)
            val a = if (k > 0.8f) 1 - (k - 0.8f) / 0.2f else 1f
            for (i in 0 until 7) {
                val y = p.y + 22 * d - i * 7 * d
                val w = (6 + i * 3.2f) * d
                val sw = sin(k * 30 + i) * 4 * d
                drawOval(s.c, Offset(p.x - w + sw, y - 2.5f * d), Size(w * 2, 5 * d), alpha = 0.6f * a, style = Stroke(2.2f * d))
            }
        }
        K.HITFLASH -> {
            // A punch landing: a white star and a ring.
            val sc = if (k < 0.3f) k / 0.3f else 1f
            val a = 1 - k
            drawPath(starPath(t, 16 * d * sc), Color.White, alpha = a)
            drawPath(starPath(t, 10 * d * sc), s.c, alpha = a)
            drawCircle(Color.White, 22 * d * k, t, alpha = 0.6f * a, style = Stroke(2.5f * d))
        }
        K.CHARGE -> {
            // Energy streaming in and a ball of light growing.
            for (i in 0 until 16) {
                val ang = r.nextFloat() * 6.283f
                val off = (r.nextFloat() * 0.6f)
                val kk = ((k + off) % 1f)
                val dist = (70 * (1 - kk) + 6) * d
                val p = Offset(t.x + cos(ang) * dist, t.y + sin(ang) * dist)
                drawCircle(if (i % 3 == 0) Color.White else s.c, 2.6f * d, p, alpha = 0.9f * kk)
            }
            val rad = (6 + 16 * k) * d * (0.9f + 0.1f * sin(k * 60))
            drawCircle(Brush.radialGradient(listOf(Color.White, s.c, Color.Transparent), t, rad * 2.2f), rad * 2.2f, t, alpha = 0.8f)
            drawCircle(Color.White, rad * 0.6f, t)
        }
        K.MEGABEAM -> {
            // The wave: a thick beam with a white-hot core, wobbling, reaching past the foe.
            val grow = (k / 0.2f).coerceAtMost(1f)
            val end = mix(f, t, grow)
            val a = if (k > 0.75f) 1 - (k - 0.75f) / 0.25f else 1f
            val wob = 1f + 0.12f * sin(k * 70)
            drawLine(s.c, f, end, 54 * d * wob * a, cap = StrokeCap.Round, alpha = 0.28f)
            drawLine(s.c, f, end, 34 * d * wob * a, cap = StrokeCap.Round, alpha = 0.75f)
            drawLine(Color.White, f, end, 14 * d * wob * a, cap = StrokeCap.Round, alpha = 0.95f)
            drawCircle(Color.White, 22 * d * wob * a, f, alpha = 0.9f)
            drawCircle(s.c, 32 * d * wob * a, f, alpha = 0.4f)
            // Sparks peeling off the edges.
            for (i in 0 until 10) {
                val kk = (r.nextFloat() + k * 3) % 1f
                val p = mix(f, end, kk)
                val off = (r.nextFloat() - 0.5f) * 60 * d
                drawCircle(Color.White, 2.2f * d, Offset(p.x, p.y + off), alpha = 0.8f * a)
            }
        }
        K.BIGORB -> {
            if (s.seed == 0) {
                // Gathering overhead: energy rises in from everywhere, the sphere swells.
                for (i in 0 until 22) {
                    val sx = r.nextFloat() * size.width
                    val sy = size.height * (0.6f + r.nextFloat() * 0.4f)
                    val kk = ((k * 1.6f + r.nextFloat()) % 1f)
                    val p = mix(Offset(sx, sy), t, kk)
                    drawCircle(if (i % 2 == 0) Color.White else s.c, 2.4f * d, p, alpha = 0.8f * (1 - kk * 0.5f))
                }
                val rad = (10 + 34 * k) * d
                drawCircle(Brush.radialGradient(listOf(Color.White, s.c, s.c.copy(alpha = 0.2f), Color.Transparent), t, rad * 1.7f), rad * 1.7f, t)
                drawCircle(Color.White, rad * 0.45f, t, alpha = 0.9f)
            } else {
                // Hurled: a big sphere flying in.
                val p = mix(f, t, k * k)
                val rad = 36 * d
                drawCircle(Brush.radialGradient(listOf(Color.White, s.c, s.c.copy(alpha = 0.2f), Color.Transparent), p, rad * 1.6f), rad * 1.6f, p)
                drawCircle(Color.White, rad * 0.45f, p, alpha = 0.9f)
            }
        }
        K.DOME -> {
            // A dome of light swelling over the foe.
            val rad = (20 + 120 * (1 - (1 - k) * (1 - k))) * d
            val a = 1 - k
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), s.c.copy(alpha = 0.6f * a), Color.Transparent), t, rad), rad, t)
            drawCircle(Color.White, rad, t, alpha = 0.7f * a, style = Stroke(4 * d))
        }
        K.SKYBOLT -> {
            // Lightning from the top of the stage, branching.
            val a = if (k > 0.5f) 1 - (k - 0.5f) / 0.5f else 1f
            val p = Path().apply {
                moveTo(f.x, f.y)
                val n = 7
                for (i in 1..n) {
                    val y = f.y + (t.y - f.y) * i / n
                    val x = if (i == n) t.x else f.x + (r.nextFloat() - 0.5f) * 40 * d
                    lineTo(x, y)
                }
            }
            drawPath(p, s.c, alpha = 0.45f * a, style = Stroke(16 * d, cap = StrokeCap.Round))
            drawPath(p, Color.White, alpha = a, style = Stroke(5 * d, cap = StrokeCap.Round))
            drawCircle(Color.White, 26 * d * a, t, alpha = 0.6f * a)
        }
        K.CRACK -> {
            // The ground splitting from one fighter to the other.
            val grow = (k / 0.45f).coerceAtMost(1f)
            val a = if (k > 0.7f) 1 - (k - 0.7f) / 0.3f else 1f
            val p = Path().apply {
                moveTo(f.x, f.y)
                val n = 9
                for (i in 1..n) {
                    val kk = i / n.toFloat() * grow
                    val q = mix(f, t, kk)
                    lineTo(q.x + (r.nextFloat() - 0.5f) * 14 * d, q.y + (r.nextFloat() - 0.5f) * 10 * d)
                }
            }
            drawPath(p, Color(0xFFFFB347), alpha = 0.5f * a, style = Stroke(7 * d, cap = StrokeCap.Round))
            drawPath(p, s.c, alpha = a, style = Stroke(3 * d, cap = StrokeCap.Round))
        }
        K.SPIKES -> {
            // Rock spikes bursting up.
            val up = if (k < 0.3f) k / 0.3f else 1f
            val a = if (k > 0.7f) 1 - (k - 0.7f) / 0.3f else 1f
            for (i in -2..2) {
                val x = t.x + i * 14 * d
                val h = (40 + (2 - abs(i)) * 18) * d * up
                val p = Path().apply {
                    moveTo(x - 8 * d, t.y)
                    lineTo(x, t.y - h)
                    lineTo(x + 8 * d, t.y)
                    close()
                }
                drawPath(p, s.c, alpha = a)
                drawPath(p, Color(0xFF4A3426), alpha = a, style = Stroke(1.5f * d))
            }
        }
        K.VORTEX -> {
            // A whirlwind of the element around the foe.
            val a = if (k < 0.1f) k / 0.1f else if (k > 0.85f) 1 - (k - 0.85f) / 0.15f else 1f
            val el = Element.entries.getOrElse(s.seed) { Element.LEAF }
            for (i in 0 until 34) {
                val ph = r.nextFloat()
                val ang = (k * 9f + ph * 6.283f)
                val hgt = ((ph + k * 1.4f) % 1f)
                val rx = (34 + hgt * 26) * d
                val p = Offset(t.x + cos(ang) * rx, t.y + 30 * d - hgt * 90 * d + sin(ang) * 8 * d)
                val front = sin(ang) > 0
                val al = a * (if (front) 1f else 0.5f)
                when (el) {
                    Element.EMBER -> {
                        drawCircle(Color(0xFFFFD166), 3.5f * d, p, alpha = al)
                        drawCircle(s.c, 5.5f * d, p, alpha = 0.4f * al)
                    }
                    Element.TIDE -> {
                        drawCircle(s.c, 4 * d, p, alpha = 0.7f * al, style = Stroke(1.5f * d))
                        drawCircle(Color.White, 1.2f * d, Offset(p.x - d, p.y - d), alpha = al)
                    }
                    Element.FROST -> drawPath(starPath(p, 4 * d), Color.White, alpha = al)
                    Element.SPARK -> drawLine(Color(0xFFFFF59D), p, Offset(p.x + 6 * d, p.y - 6 * d), 2 * d, alpha = al)
                    Element.STONE -> drawRect(s.c, Offset(p.x - 3 * d, p.y - 3 * d), Size(6 * d, 6 * d), alpha = al)
                    else -> rotate(ang * 57f, p) {
                        drawOval(if (i % 3 == 0) Color.White else s.c, Offset(p.x - 5 * d, p.y - 2.2f * d), Size(10 * d, 4.4f * d), alpha = al)
                    }
                }
            }
            drawOval(s.c, Offset(t.x - 50 * d, t.y + 24 * d), Size(100 * d, 18 * d), alpha = 0.3f * a, style = Stroke(3 * d))
        }
        K.DISC -> {
            // A spinning disc on a curve, slicing through and on past the target.
            val up = if (s.seed == 0) 1f else -1f
            val end = Offset(t.x + (t.x - f.x) * 0.35f, t.y + (t.y - f.y) * 0.35f)
            val p = arc(f, end, up * 60 * d, k)
            val rad = 14 * d
            drawCircle(s.c, rad, p, alpha = 0.35f)
            rotate(k * 1440f, p) {
                drawOval(s.c, Offset(p.x - rad, p.y - rad * 0.45f), Size(rad * 2, rad * 0.9f))
                drawOval(Color.White, Offset(p.x - rad * 0.6f, p.y - rad * 0.2f), Size(rad * 1.2f, rad * 0.4f))
                for (j in 0 until 4) {
                    rotate(j * 90f, p) { drawLine(Color.White, Offset(p.x + rad * 0.7f, p.y), Offset(p.x + rad * 1.15f, p.y), 2 * d) }
                }
            }
        }
        K.NOVA -> {
            // A ring of power racing out across the whole stage, a star at the heart.
            val reach = size.maxDimension * 1.15f
            val rad = reach * (1 - (1 - k) * (1 - k))
            val a = 1 - k
            drawCircle(Brush.radialGradient(listOf(Color.Transparent, s.c.copy(alpha = 0.5f * a), Color.White.copy(alpha = 0.85f * a)), f, rad.coerceAtLeast(1f)), rad, f)
            drawCircle(Color.White, rad, f, alpha = a, style = Stroke(8 * d * a + 1))
            if (k < 0.5f) {
                val sk = k / 0.5f
                drawPath(starPath(f, 60 * d * sk), Color.White, alpha = 1 - sk)
            }
        }
        K.WAVE -> {
            // A towering wave sweeping left to right.
            val front = -size.width * 0.3f + (size.width * 1.6f) * k
            val top = size.height * 0.08f
            val ground = f.y
            val a = if (k > 0.85f) 1 - (k - 0.85f) / 0.15f else 1f
            val p = Path().apply {
                moveTo(front - size.width * 0.9f, ground)
                lineTo(front - size.width * 0.9f, top + size.height * 0.35f)
                cubicTo(front - size.width * 0.4f, top + size.height * 0.2f, front - size.width * 0.12f, top - 10 * d, front + 10 * d, top + 20 * d)
                cubicTo(front - 6 * d, top + 40 * d, front + 30 * d, ground - size.height * 0.3f, front + 6 * d, ground)
                close()
            }
            drawPath(p, Brush.verticalGradient(listOf(Color.White, s.c, s.c.copy(alpha = 0.7f)), top, ground), alpha = 0.85f * a)
            for (i in 0 until 12) {
                val x = front - r.nextFloat() * size.width * 0.35f
                val y = top + 10 * d + r.nextFloat() * 40 * d
                drawCircle(Color.White, (2 + r.nextFloat() * 4) * d, Offset(x, y), alpha = 0.9f * a)
            }
        }
    }
}
