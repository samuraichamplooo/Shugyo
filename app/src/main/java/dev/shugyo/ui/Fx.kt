package dev.shugyo.ui

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Motion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ================================================================ moods: each way of studying has its colours

/** A screen's colours and the faint kanji drawn behind it. */
data class Mood(val main: Color, val second: Color, val glyph: String)

val LocalMood = compositionLocalOf { Mood(Seal, Gold, "修") }

fun moodFor(r: Route): Mood = when (r) {
    Route.Home -> Mood(Seal, Gold, "修")
    Route.Build, Route.Browser -> Mood(Gold, Seal, "作")
    Route.Settings -> Mood(LearnColor, NotesColor, "設")
    Route.Partner -> Mood(Gold, BattleColor, "友")
    Route.Shop -> Mood(Gold, Seal, "店")
    is Route.Podcast, is Route.Episode -> Mood(NotesColor, LearnColor, "聴")
    is Route.DeckHome -> Mood(Seal, LearnColor, "本")
    is Route.Learn -> Mood(LearnColor, NotesColor, "学")
    is Route.Lesson, is Route.Player -> Mood(LearnColor, Gold, "道")
    is Route.Cards -> Mood(CardsColor, Seal, "札")
    is Route.Quiz -> Mood(QuizColor, Gold, "問")
    is Route.Notes -> Mood(NotesColor, LearnColor, "記")
    is Route.Battle -> Mood(BattleColor, Seal, "戦")
    is Route.Codex -> Mood(BattleColor, NotesColor, "図")
    is Route.Report -> Mood(NotesColor, Gold, "査")
    is Route.ExamSetup, Route.Exam, Route.ExamResults -> Mood(Seal, Gold, "試")
    is Route.Outcomes -> Mood(LearnColor, Gold, "要")
    is Route.Reader -> Mood(NotesColor, Gold, "読")
    is Route.Cram -> Mood(Seal, Gold, "暗")
    is Route.MedMath -> Mood(Gold, LearnColor, "算")
    is Route.Nursing -> Mood(Gold, BattleColor, "看")
    is Route.Cases -> Mood(BattleColor, LearnColor, "診")
    is Route.Trial -> Mood(BattleColor, Gold, "関")
}

/**
 * Behind every screen: a terminal grid in the screen's colours with scanlines and a vignette, a slow scan
 * sweep, and the mode's kanji, very faint. Calm motion keeps it all still.
 */
@Composable
fun Backdrop(route: Route) {
    val mood = moodNow(route)
    val look = lookNow(route)
    val main by animateColorAsState(mood.main, tween(700), label = "main")
    val second by animateColorAsState(mood.second, tween(700), label = "second")
    val lively = Motion.lively
    val time = produceState(0f, lively) {
        if (!lively) return@produceState
        val start = withFrameMillis { it }
        // Slow drifting needs only ~30 updates a second, not one per screen frame.
        var last = 0L
        while (true) withFrameMillis {
            if (it - last >= 33) {
                last = it
                value = (it - start) / 1000f
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // The terminal: a faint grid, a glow in one corner, scanlines and a vignette. Drawn once (its own layer).
        androidx.compose.foundation.layout.Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cell = 28.dp.toPx()
                    val minor = Path()
                    val major = Path()
                    var i = 0
                    var x = 0f
                    while (x <= w) {
                        (if (i % 4 == 0) major else minor).apply { moveTo(x, 0f); lineTo(x, h) }
                        x += cell
                        i++
                    }
                    i = 0
                    var y = 0f
                    while (y <= h) {
                        (if (i % 4 == 0) major else minor).apply { moveTo(0f, y); lineTo(w, y) }
                        y += cell
                        i++
                    }
                    val hair = Stroke(1f)
                    val step = 3.dp.toPx()
                    onDrawBehind {
                        drawRect(Brush.radialGradient(listOf(main.copy(alpha = 0.16f), Color.Transparent), Offset(w * 0.92f, h * 0.02f), w * 0.95f))
                        drawRect(Brush.radialGradient(listOf(second.copy(alpha = 0.07f), Color.Transparent), Offset(w * 0.05f, h * 0.95f), w * 0.8f))
                        drawPath(minor, main.copy(alpha = 0.035f), style = hair)
                        drawPath(major, main.copy(alpha = 0.075f), style = hair)
                        var sy = 0f
                        while (sy < h) {
                            drawRect(Color.Black.copy(alpha = 0.22f), Offset(0f, sy), Size(w, 1f))
                            sy += step
                        }
                        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)), Offset(w / 2, h * 0.45f), maxOf(w, h) * 0.8f))
                    }
                },
        )
        // A slow scan line sweeping down the screen.
        if (lively) Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val period = 9f
            val band = 90.dp.toPx()
            val y = ((t % period) / period) * (size.height + band * 2) - band
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, main.copy(alpha = 0.07f), Color.Transparent), startY = y - band, endY = y + band),
                Offset(0f, y - band), Size(size.width, band * 2),
            )
            drawRect(main.copy(alpha = 0.10f), Offset(0f, y), Size(size.width, 1.dp.toPx()))
        }
        // A lesson page's own pattern, crossfading as the pages turn.
        AnimatedContent(
            targetState = look,
            transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(350)) },
            label = "pattern",
        ) { l -> if (l != null) PatternLayer(l.pattern, l.mood.main) else Box(Modifier.fillMaxSize()) }
        AnimatedContent(
            targetState = mood.glyph,
            transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(400)) },
            modifier = Modifier.align(Alignment.BottomEnd),
            label = "glyph",
        ) { g ->
            Text(
                g, fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 300.sp, color = main.copy(alpha = 0.05f),
                modifier = Modifier.offset(x = 48.dp, y = 60.dp),
            )
        }
    }
}

// ================================================================ effects: bursts, pops, haptics

/**
 * Effects anyone can trigger. [answer] is the one place a judged answer goes: the phone buzzes, the partner
 * cheers or flinches, a run of right answers builds a combo, and a word bubble shows.
 */
object Fx {
    internal class Burst(val at: Offset, val color: Color, val big: Boolean, val born: Long) {
        val n = if (big) 30 else 18
        private val r = Random(born.toInt())
        val angle = FloatArray(n) { (it.toFloat() / n + r.nextFloat() * 0.08f) * 2f * PI.toFloat() }
        val speed = FloatArray(n) { 0.55f + r.nextFloat() * 0.75f }
        val dot = FloatArray(n) { 2.2f + r.nextFloat() * 3f }
        val kind = IntArray(n) { r.nextInt(3) }
    }

    internal class Pop(val text: String, val color: Color, val center: Boolean, val id: Long)

    internal val bursts = mutableStateListOf<Burst>()
    internal val pops = mutableStateListOf<Pop>()
    private var nextId = 0L

    /** Counts that partners watch: each change is one cheer or one flinch. */
    var cheer by mutableIntStateOf(0)
        private set
    var oops by mutableIntStateOf(0)
        private set
    var combo by mutableIntStateOf(0)
        private set

    /** What the partner says, briefly (and a stamp so the same line twice still shows). */
    var line by mutableStateOf<Pair<Long, String>?>(null)
        private set

    internal var view: View? = null
    internal var screen = Size.Zero

    fun burst(at: Offset?, color: Color = Good, big: Boolean = false) {
        if (!Motion.lively && !big) return
        val p = at ?: Offset(screen.width / 2f, screen.height * 0.42f)
        if (p == Offset.Zero) return
        bursts.add(Burst(p, color, big, SystemClock.uptimeMillis() + bursts.size))
    }

    fun pop(text: String, color: Color = Gold, center: Boolean = false) {
        pops.add(Pop(text, color, center, nextId++))
        if (pops.size > 4) pops.removeAt(0)
    }

    fun answer(ok: Boolean, at: Offset? = null, spark: Boolean = true) {
        view?.performHapticFeedback(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
        dev.shugyo.game.Sound.play(if (ok) dev.shugyo.game.Sound.Fx.RIGHT else dev.shugyo.game.Sound.Fx.WRONG, 0.7f)
        if (ok) {
            cheer++
            combo++
            dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.RIGHT)
            dev.shugyo.data.Bag.rightAnswer()
            if (combo == 5) dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.STREAK5)
            dev.shugyo.data.Goals.answer(true, combo)
            if (spark) burst(at, if (combo >= 5) Gold else Good, big = combo >= 5 && combo % 5 == 0)
            if (combo >= 3) pop(if (combo % 5 == 0) "🔥 $combo in a row!" else "🔥 ×$combo", Seal, center = true)
            say(if (combo >= 5) streakLines.random() else rightLines.random())
        } else {
            oops++
            combo = 0
            say(wrongLines.random())
        }
    }

    fun resetCombo() {
        combo = 0
    }

    private fun say(text: String) {
        line = SystemClock.uptimeMillis() to text
    }

    // Japanese|English: the bubble shows the Japanese with its meaning underneath.
    private val rightLines = listOf(
        "すごい！|Amazing!", "やった！|You did it!", "その通り！|Exactly right!", "いいね！|Nice!",
        "正解！|Correct!", "さすが！|Knew you had it!", "よし！|Alright!", "完璧！|Perfect!",
    )
    private val streakLines = listOf("絶好調！🔥|On a roll!", "止まらない！|Unstoppable!", "天才！|Genius!", "燃えてる！|You're on fire!")
    private val wrongLines = listOf(
        "惜しい！|So close!", "どんまい！|Don't sweat it!", "次いこう！|On to the next one!",
        "大丈夫！|It's okay!", "頑張ろう！|Let's keep at it!", "覚えよう！|Let's learn this one!",
    )
}

/** Drawn over everything; touches pass straight through. */
@Composable
fun FxLayer() {
    val now = remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val busy = Fx.bursts.isNotEmpty()
    LaunchedEffect(busy) {
        while (Fx.bursts.isNotEmpty()) {
            withFrameMillis { }
            val t = SystemClock.uptimeMillis()
            now.longValue = t
            Fx.bursts.removeAll { t - it.born > 950 }
        }
    }
    LaunchedEffect(Unit) {
        dev.shugyo.data.Stats.gained.collect { xp -> Fx.pop("+$xp XP", Gold) }
    }
    LaunchedEffect(Unit) {
        dev.shugyo.data.Bag.news.collect { msg ->
            dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.COIN)
            Fx.pop(msg, Gold, center = true)
        }
    }
    LaunchedEffect(Unit) {
        dev.shugyo.data.Stats.levelUps.collect { (_, to) ->
            // Evolving takes the level and the goals (see Goals.stage); otherwise it's a level up.
            val before = dev.shugyo.data.Goals.current.shownStage
            dev.shugyo.data.Goals.checkEvolution()
            if (dev.shugyo.data.Goals.current.shownStage == before) {
                dev.shugyo.game.Sound.play(dev.shugyo.game.Sound.Fx.LEVEL)
                Fx.pop("⬆ Level $to!", Good, center = true)
            }
        }
    }
    LaunchedEffect(Unit) {
        dev.shugyo.data.Goals.evolutions.collect { (from, to) -> Evolve.start(from, to) }
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            Fx.screen = size
            val t = now.longValue
            for (b in Fx.bursts) drawBurst(b, ((t - b.born) / 900f).coerceIn(0f, 1f))
        }
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 58.dp),
        ) {
            for (p in Fx.pops) PopChip(p, Modifier.align(if (p.center) Alignment.TopCenter else Alignment.TopEnd))
        }
    }
}

private fun DrawScope.drawBurst(b: Fx.Burst, k: Float) {
    if (k >= 1f) return
    val ease = 1f - (1f - k) * (1f - k)
    val reach = (if (b.big) 150.dp else 95.dp).toPx()
    val fade = 1f - k * k
    // A ring that opens out.
    drawCircle(b.color, reach * 0.55f * ease, b.at, alpha = 0.45f * (1f - k), style = Stroke(width = (3.dp.toPx() * (1f - k)).coerceAtLeast(0.5f)))
    for (i in 0 until b.n) {
        val d = reach * b.speed[i] * ease
        val p = Offset(b.at.x + cos(b.angle[i]) * d, b.at.y + sin(b.angle[i]) * d + k * k * 40.dp.toPx())
        val c = when (b.kind[i]) { 0 -> b.color; 1 -> Gold; else -> Paper }
        val s = b.dot[i].dp.toPx() * (1f - 0.5f * k)
        if (b.kind[i] == 1) sparkle(p, s * 1.7f, c, fade) else drawCircle(c, s, p, alpha = fade)
    }
}

private fun DrawScope.sparkle(p: Offset, s: Float, c: Color, a: Float) {
    val path = Path().apply {
        moveTo(p.x, p.y - s)
        quadraticBezierTo(p.x + s * 0.18f, p.y - s * 0.18f, p.x + s, p.y)
        quadraticBezierTo(p.x + s * 0.18f, p.y + s * 0.18f, p.x, p.y + s)
        quadraticBezierTo(p.x - s * 0.18f, p.y + s * 0.18f, p.x - s, p.y)
        quadraticBezierTo(p.x - s * 0.18f, p.y - s * 0.18f, p.x, p.y - s)
        close()
    }
    drawPath(path, c, alpha = a)
}

@Composable
private fun PopChip(p: Fx.Pop, modifier: Modifier) {
    val a = remember(p.id) { Animatable(0f) }
    LaunchedEffect(p.id) {
        a.animateTo(1f, tween(1400, easing = LinearEasing))
        Fx.pops.remove(p)
    }
    val v = a.value
    Box(
        modifier
            .padding(horizontal = 16.dp)
            .graphicsLayer {
                translationY = -v * 46.dp.toPx()
                val pop = (v / 0.12f).coerceAtMost(1f)
                scaleX = 0.6f + 0.4f * pop + (if (v < 0.2f) 0.08f * sin(v / 0.2f * PI.toFloat()) else 0f)
                scaleY = scaleX
                alpha = if (v < 0.65f) pop else 1f - (v - 0.65f) / 0.35f
            }
            .clip(RoundedCornerShape(50))
            .background(p.color.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) { Text(p.text, color = Ink, fontWeight = FontWeight.Black, fontSize = 15.sp) }
}

// ================================================================ the partner along for the ride

/** Your partner, small, reacting to every answer. Nothing if you haven't picked one. */
@Composable
fun PartnerBuddy(size: Dp = 46.dp, modifier: Modifier = Modifier) {
    if (!Creatures.hasPartner()) return
    val (sp, stage) = remember { Creatures.partner() }
    var taps by remember { mutableIntStateOf(0) }
    CreatureView(
        sp,
        modifier
            .size(size)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { taps++ },
        stage = stage,
        faceLeft = true,
        cheerKey = Fx.cheer + taps,
        hitKey = Fx.oops,
    )
}

/** The partner's word bubble, under the screen's top bar on the right. */
@Composable
fun BuddyBubble(modifier: Modifier = Modifier) {
    val line = Fx.line
    var shown by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var last by remember { mutableStateOf("") }
    LaunchedEffect(line) {
        if (line == null || SystemClock.uptimeMillis() - line.first > 1500) return@LaunchedEffect
        shown = line
        last = line.second
        delay(3800)
        if (shown == line) shown = null
    }
    val k by animateFloatAsState(if (shown != null) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "bubble")
    if (shown == null && k < 0.02f) return
    val text = shown?.second ?: last
    Box(
        modifier
            .graphicsLayer {
                scaleX = 0.5f + 0.5f * k
                scaleY = 0.5f + 0.5f * k
                alpha = k
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.85f, 0f)
            }
            .widthIn(max = 180.dp)
            .clip(RoundedCornerShape(14.dp, 4.dp, 14.dp, 14.dp))
            .background(Paper)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        val ja = text.substringBefore('|')
        val en = text.substringAfter('|', "")
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f, fill = false)) {
                Text(ja, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (en.isNotEmpty()) Text(en, color = Ink.copy(alpha = 0.68f), fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 13.sp)
            }
            if (dev.shugyo.game.Speak.hasJapanese(ja)) {
                // Hear how it's said.
                SayButton(ja, Modifier.padding(start = 6.dp), compact = true)
            }
        }
    }
}

// ================================================================ small motions for any element

/** Shrinks a little while pressed and springs back. Pass the same [source] to the clickable/button. */
fun Modifier.pressBounce(source: MutableInteractionSource, amount: Float = 0.05f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 1f - amount else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "press")
    graphicsLayer {
        scaleX = s
        scaleY = s
    }
}

/** Fades and slides in on first showing, [index] steps after the first (for lists). */
fun Modifier.enter(index: Int = 0): Modifier = composed {
    if (!Motion.lively || index > 12) return@composed this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(40L * index)
        a.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 18.dp.toPx()
    }
}

/** Shakes side to side each time [key] goes up. */
fun Modifier.shakeOn(key: Int): Modifier = composed {
    val x = remember { Animatable(0f) }
    LaunchedEffect(key) {
        if (key == 0) return@LaunchedEffect
        for (v in listOf(-1f, 1f, -0.75f, 0.75f, -0.4f, 0.4f, 0f)) x.animateTo(v, tween(40))
    }
    graphicsLayer { translationX = x.value * 9.dp.toPx() }
}

/** Swells and settles each time [key] goes up. */
fun Modifier.popOn(key: Int, amount: Float = 0.06f): Modifier = composed {
    val s = remember { Animatable(0f) }
    LaunchedEffect(key) {
        if (key == 0) return@LaunchedEffect
        s.snapTo(1f)
        s.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 380f))
    }
    graphicsLayer {
        scaleX = 1f + amount * s.value
        scaleY = 1f + amount * s.value
    }
}

/** Gently floats up and down (emoji, badges). */
fun Modifier.floaty(px: Dp = 3.dp, periodMs: Int = 1800): Modifier = composed {
    if (!Motion.lively) return@composed this
    val phase = remember { Random.nextInt(0, periodMs) }
    val time = produceState(0L) {
        val start = withFrameMillis { it }
        var last = 0L
        while (true) withFrameMillis {
            if (it - last >= 33) {
                last = it
                value = it - start + phase
            }
        }
    }
    graphicsLayer {
        translationY = sin(time.value * 2f * PI.toFloat() / periodMs) * px.toPx()
    }
}
