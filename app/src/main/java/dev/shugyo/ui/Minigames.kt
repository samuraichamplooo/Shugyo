package dev.shugyo.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Deck
import dev.shugyo.data.Question
import dev.shugyo.data.Term
import dev.shugyo.data.Trials
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Sound
import dev.shugyo.game.Species
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// ================================================================ what the games are about

/** One thing to recognize: an [answer] (a key term) and its [clue] (what it means). */
class Clue(val answer: String, val clue: String)

/** The material for a game: clues from the key terms (or, short of those, the questions). */
class GameKit(val clues: List<Clue>) {
    val usable get() = clues.size >= 3
    fun pick(not: Clue? = null): Clue = clues.filter { it !== not }.ifEmpty { clues }.random()
    fun decoys(c: Clue, n: Int): List<String> = clues.filter { it.answer != c.answer }.shuffled().take(n).map { it.answer }

    companion object {
        private fun cut(s: String, n: Int): String {
            val t = s.replace(Regex("\\s+"), " ").trim()
            if (t.length <= n) return t
            return t.take(n).substringBeforeLast(' ').ifBlank { t.take(n) } + "…"
        }

        fun of(terms: List<Term>, questions: List<Question>): GameKit {
            val list = terms.map { t -> Clue(Trials.mainName(t), cut(t.simple.ifBlank { t.definition }, 120)) }
                .filter { it.answer.isNotBlank() && it.clue.isNotBlank() }
                .distinctBy { it.answer.lowercase() }
                .toMutableList()
            if (list.size < 5) {
                for (q in questions) {
                    if (q.isMulti || q.answer.size != 1) continue
                    val a = q.choices.getOrNull(q.answer.first()) ?: continue
                    if (a.length > 40 || list.any { it.answer.equals(a, true) }) continue
                    list.add(Clue(a, cut(q.prompt, 120)))
                }
            }
            return GameKit(list)
        }

        /** For a lesson, a section or the whole set. */
        fun forScope(deck: Deck, objectiveId: String? = null, section: String? = null): GameKit {
            val objectives = when {
                objectiveId != null -> deck.objectives.filter { it.id == objectiveId }
                section != null -> deck.objectives.filter { it.section == section }
                else -> deck.objectives
            }
            var terms = objectives.flatMap { deck.termsFor(it) }
            var qs = objectives.flatMap { deck.questionsFor(it) }
            // A lesson with only a couple of terms borrows from its section.
            if (terms.size < 4 && objectiveId != null) {
                val sec = objectives.firstOrNull()?.section
                val more = deck.objectives.filter { it.section == sec }
                terms = (terms + more.flatMap { deck.termsFor(it) }).distinctBy { it.id }
                qs = (qs + more.flatMap { deck.questionsFor(it) }).distinctBy { it.id }
            }
            if (terms.size < 4) terms = deck.terms
            return of(terms, qs)
        }
    }
}

/** Your best score in each minigame, per study set. */
object ArcadeScores {
    private val sp get() = dev.shugyo.App.instance.getSharedPreferences("arcade", android.content.Context.MODE_PRIVATE)
    fun best(deckId: String, game: Game) = sp.getInt("$deckId:${game.name}", 0)
    fun wins(deckId: String, game: Game) = sp.getInt("$deckId:${game.name}:wins", 0)

    /** Saves a result; true if it's a new best. */
    fun save(deckId: String, game: Game, score: Int, won: Boolean): Boolean {
        val old = best(deckId, game)
        sp.edit().apply {
            if (score > old) putInt("$deckId:${game.name}", score)
            if (won) putInt("$deckId:${game.name}:wins", wins(deckId, game) + 1)
        }.apply()
        return score > old
    }
}

/** The minigames, inspired by old-school party games. */
enum class Game(val title: String, val emoji: String, val how: String, val goal: Int, val seconds: Int, val hearts: Int) {
    SLASH("Term Slash", "🗡️", "Term orbs fly up. Swipe through the ones that match the clue at the top. Slice a wrong one and you lose a heart.", 6, 50, 3),
    RAIN("Orb Rain", "🌧️", "Drag your partner left and right to catch the falling term that matches the clue. Dodge the wrong ones and the bombs.", 6, 50, 3),
    POTATO("Hot Potato", "💣", "The bomb is lit! Is the statement right? Swipe or tap True / False to throw the bomb back. Wrong answers burn the fuse faster. Don't be holding it when it blows!", 2, 0, 2),
    TAIL("Tail Chase", "🐍", "Swipe to steer. Eat the term that matches the clue and grow. Wrong terms, walls and your own tail cost a heart.", 5, 70, 3),
    SUMO("Sumo Roll", "🥋", "Drag anywhere to roll onto the pad with the right term. Wrong pads zap you. The Sensei will try to bump you out of the ring, so knock it out first for a bonus point!", 5, 70, 3),
}

/** A game's running score: points toward the goal, hearts, the current clue, and how it ended. */
class GameCtl(val goal: Int, hearts: Int) {
    var score by mutableIntStateOf(0)
    var hearts by mutableIntStateOf(hearts)
    var clue by mutableStateOf<Clue?>(null)
    var won by mutableStateOf<Boolean?>(null)
    var flash by mutableStateOf<Pair<Long, Boolean>?>(null)

    fun point() {
        if (won != null) return
        score++
        flash = now() to true
        Sound.play(Sound.Fx.RIGHT, 0.8f)
        Fx.view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (score >= goal) won = true
    }

    fun hurt() {
        if (won != null) return
        hearts--
        flash = now() to false
        Sound.play(Sound.Fx.HURT, 0.8f)
        Fx.view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
        if (hearts <= 0) won = false
    }
}

private fun now() = android.os.SystemClock.uptimeMillis()

// ================================================================ the shell

/**
 * A minigame from start to finish: how to play, 3-2-1-GO, the game with its hearts, score and timer,
 * then the result. [onDone] gets whether you won and your score.
 */
@Composable
fun MiniGame(
    game: Game,
    kit: GameKit,
    foe: Species?,
    modifier: Modifier = Modifier,
    again: Boolean = false,
    /** A surprise round in a spar or trial: a shorter goal and clock. */
    quick: Boolean = false,
    onDone: (Boolean, Int) -> Unit,
) {
    val goal = if (!quick) game.goal else if (game == Game.POTATO) 1 else game.goal - 2
    val maxHearts = if (quick && game == Game.POTATO) 1 else game.hearts
    val seconds = if (quick) (game.seconds * 3) / 4 else game.seconds
    var phase by remember(game) { mutableIntStateOf(0) } // 0 how-to, 1 countdown, 2 play, 3 result
    var run by remember(game) { mutableIntStateOf(0) }
    val ctl = remember(game, run) { GameCtl(goal, maxHearts).also { it.clue = kit.pick() } }
    androidx.compose.runtime.DisposableEffect(Unit) {
        Sound.battleStart("battle")
        onDispose { Sound.battleEnd() }
    }
    val partner = remember { if (Creatures.hasPartner()) Creatures.partner() else (Creatures.starters[0].species to 1) }
    val sensei = foe ?: Creatures.starters[3].species
    var count by remember(run) { mutableIntStateOf(3) }
    var left by remember(run) { mutableIntStateOf(seconds) }
    LaunchedEffect(phase, run) {
        if (phase == 1) {
            for (c in 3 downTo 1) {
                count = c
                Sound.play(Sound.Fx.BLIP_FOE, 0.8f, 1.3f)
                delay(600)
            }
            count = 0
            Sound.play(Sound.Fx.VS)
            delay(400)
            phase = 2
        }
        if (phase == 2 && seconds > 0) {
            while (ctl.won == null && left > 0) {
                delay(1000)
                if (ctl.won == null) left--
                if (left in 1..5) Sound.play(Sound.Fx.BLIP_FOE, 0.6f, 1.7f)
            }
            if (ctl.won == null) ctl.won = false
        }
    }
    LaunchedEffect(ctl.won) {
        val w = ctl.won ?: return@LaunchedEffect
        delay(700)
        Sound.play(if (w) Sound.Fx.WIN else Sound.Fx.KO)
        phase = 3
    }
    Column(modifier.fillMaxSize()) {
        if (phase == 2 || phase == 1) {
            // Hearts, score, time, and the clue.
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("❤️".repeat(ctl.hearts.coerceAtLeast(0)) + "🖤".repeat((maxHearts - ctl.hearts).coerceAtLeast(0)), fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                Text("${game.emoji} ${ctl.score}/$goal", color = Gold, fontWeight = FontWeight.Black, fontSize = 16.sp)
                if (seconds > 0) {
                    Spacer(Modifier.width(12.dp))
                    Text("⏱ ${left}s", color = if (left <= 10) Bad else Paper, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
            if (seconds > 0) Bar(left.toFloat() / seconds, if (left <= 10) Bad else Good, Modifier.padding(horizontal = 12.dp), height = 4.dp)
            if (game != Game.POTATO) ClueBanner(ctl)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF14101C))) {
            when (phase) {
                0 -> HowTo(game, goal, seconds, maxHearts, quick) { phase = 1 }
                1, 2 -> {
                    val playing = phase == 2 && ctl.won == null
                    key(run) {
                        when (game) {
                            Game.SLASH -> TermSlash(kit, ctl, playing)
                            Game.RAIN -> OrbRain(kit, ctl, playing, partner)
                            Game.POTATO -> HotPotato(kit, ctl, playing, partner, sensei)
                            Game.TAIL -> TailChase(kit, ctl, playing, partner.first.element.main)
                            Game.SUMO -> SumoRoll(kit, ctl, playing, partner, sensei)
                        }
                    }
                    if (phase == 1) Countdown(count)
                    HitFlash(ctl)
                }
                else -> Result(game, ctl, goal, again, onAgain = {
                    run++
                    left = seconds
                    phase = 1
                }) { onDone(ctl.won == true, ctl.score) }
            }
        }
    }
}

@Composable
private fun ClueBanner(ctl: GameCtl) {
    val c = ctl.clue ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Paper)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text("FIND THE TERM FOR", color = Ink.copy(alpha = 0.55f), fontSize = 10.sp, fontWeight = FontWeight.Black, lineHeight = 12.sp)
        Text(c.clue, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp, maxLines = 4)
    }
}

@Composable
private fun HowTo(game: Game, goal: Int, seconds: Int, hearts: Int, quick: Boolean, onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (quick) {
            Text("⚡ SURPRISE ROUND!", color = Gold, fontWeight = FontWeight.Black, fontSize = 16.sp, letterSpacing = 2.sp)
            Text("Win to fill your special meter", color = Soft, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }
        Text(game.emoji, fontSize = 64.sp, modifier = Modifier.floaty())
        Spacer(Modifier.height(8.dp))
        Text(game.title, color = Paper, fontWeight = FontWeight.Black, fontSize = 28.sp)
        Spacer(Modifier.height(10.dp))
        Text(game.how, color = Soft, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            "Goal: $goal " + (if (game == Game.POTATO) (if (goal == 1) "round" else "rounds") else "points") + (if (seconds > 0) " in $seconds s" else "") +
                " · $hearts " + (if (hearts == 1) "heart" else "hearts"),
            color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        BigButton("▶ Start", onStart, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
    }
}

@Composable
private fun Countdown(n: Int) {
    val a = remember(n) { Animatable(0f) }
    LaunchedEffect(n) { a.animateTo(1f, tween(550)) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Text(
            if (n > 0) "$n" else "GO!", color = if (n > 0) Paper else Gold, fontWeight = FontWeight.Black, fontSize = 84.sp,
            modifier = Modifier.graphicsLayer {
                val s = 1.6f - 0.6f * a.value
                scaleX = s
                scaleY = s
                alpha = 1f - 0.5f * a.value
            },
        )
    }
}

/** A quick green or red wash when you score or get hurt. */
@Composable
private fun HitFlash(ctl: GameCtl) {
    val f = ctl.flash ?: return
    val a = remember(f.first) { Animatable(1f) }
    LaunchedEffect(f.first) { a.animateTo(0f, tween(350)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = a.value * 0.35f }.background(if (f.second) Good else Bad))
}

@Composable
private fun Result(game: Game, ctl: GameCtl, goal: Int, again: Boolean, onAgain: () -> Unit, onDone: () -> Unit) {
    val won = ctl.won == true
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (won) "🏆" else "💥", fontSize = 64.sp, modifier = Modifier.popOn(ctl.score))
        Text(if (won) "You win!" else "So close!", color = if (won) Gold else Paper, fontWeight = FontWeight.Black, fontSize = 30.sp)
        Spacer(Modifier.height(6.dp))
        Text("${game.title}: ${ctl.score}/$goal", color = Soft, fontSize = 16.sp)
        Spacer(Modifier.height(24.dp))
        if (again) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Play again", onAgain, Modifier.weight(1f))
                BigButton("Done", onDone, Modifier.weight(1f), color = Gold, textColor = Ink)
            }
        } else {
            BigButton("Continue →", onDone, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
        }
    }
}

// ================================================================ drawing helpers

private fun label(tm: TextMeasurer, s: String, maxW: Float, sp: Float, color: Color = Color.White, lines: Int = 3): TextLayoutResult =
    tm.measure(
        text = s,
        style = TextStyle(color = color, fontSize = sp.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = (sp * 1.15f).sp),
        maxLines = lines,
        constraints = Constraints(maxWidth = maxW.roundToInt().coerceAtLeast(1)),
    )

private fun DrawScope.textAt(t: TextLayoutResult, c: Offset) {
    drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - t.size.height / 2f))
}

private fun DrawScope.orb(c: Offset, r: Float, col: Color) {
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), col, col.copy(alpha = 0.85f)), Offset(c.x - r * 0.35f, c.y - r * 0.35f), r * 1.5f), r, c)
    drawCircle(Color.White.copy(alpha = 0.8f), r, c, style = Stroke(r * 0.07f))
}

private fun DrawScope.bomb(c: Offset, r: Float, fuse: Float, t: Long) {
    drawCircle(Color(0xFF1B1820), r, c)
    drawCircle(Color.White.copy(alpha = 0.25f), r * 0.3f, Offset(c.x - r * 0.35f, c.y - r * 0.35f))
    val top = Offset(c.x + r * 0.5f, c.y - r * 0.85f)
    val end = Offset(top.x + r * 0.5f * fuse, top.y - r * 0.6f * fuse)
    drawLine(Color(0xFFC9A15A), top, end, r * 0.14f, cap = StrokeCap.Round)
    val flick = 0.7f + 0.3f * sin(t / 40f)
    drawCircle(Color(0xFFFFD166), r * 0.28f * flick, end)
    drawCircle(Color(0xFFFF5A1F), r * 0.16f * flick, end)
}

private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val col: Color, val born: Long)

private fun MutableList<Spark>.burst(c: Offset, col: Color, n: Int = 14, speed: Float = 600f) {
    val t = now()
    repeat(n) {
        val a = Random.nextFloat() * 6.283f
        val v = speed * (0.4f + Random.nextFloat() * 0.6f)
        add(Spark(c.x, c.y, cos(a) * v, sin(a) * v, col, t))
    }
}

private fun MutableList<Spark>.step(dt: Float) {
    val t = now()
    removeAll { t - it.born > 600 }
    for (s in this) {
        s.x += s.vx * dt
        s.y += s.vy * dt
        s.vy += 900f * dt
    }
}

private fun DrawScope.drawSparks(list: List<Spark>) {
    val t = now()
    for (s in list) {
        val k = ((t - s.born) / 600f).coerceIn(0f, 1f)
        drawCircle(s.col, 5f * density * (1 - k), Offset(s.x, s.y), alpha = 1 - k)
    }
}

/** Runs [step] every frame (with seconds since the last one) while [playing]; returns a tick to redraw on. */
@Composable
private fun frames(playing: Boolean, step: (Float) -> Unit): Long {
    var tick by remember { mutableLongStateOf(0L) }
    val latest by rememberUpdatedState(step)
    LaunchedEffect(playing) {
        var last = 0L
        while (true) {
            withFrameMillis { t ->
                val dt = if (last == 0L) 0f else ((t - last) / 1000f).coerceAtMost(0.05f)
                last = t
                if (playing) latest(dt)
                tick = t
            }
        }
    }
    return tick
}

// ================================================================ Term Slash

private class Flyer(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val answer: String, val text: TextLayoutResult, var cut: Long = 0, var correct: Boolean = false)

@Composable
private fun TermSlash(kit: GameKit, ctl: GameCtl, playing: Boolean) {
    val tm = rememberTextMeasurer()
    val d = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val r = min(w, h) * 0.12f
        val flyers = remember { mutableListOf<Flyer>() }
        val sparks = remember { mutableListOf<Spark>() }
        val trail = remember { mutableListOf<Pair<Offset, Long>>() }
        var spawnIn by remember { mutableStateOf(0.3f) }
        var sinceRight by remember { mutableStateOf(0f) }
        fun spawn() {
            val c = ctl.clue ?: return
            val right = sinceRight > 2.2f || Random.nextFloat() < 0.38f
            val ans = if (right) c.answer else kit.decoys(c, 1).firstOrNull() ?: c.answer
            if (ans == c.answer) sinceRight = 0f
            val x = w * (0.15f + Random.nextFloat() * 0.7f)
            val vy = -h * (1.15f + Random.nextFloat() * 0.25f)
            val vx = (w / 2 - x) * (0.25f + Random.nextFloat() * 0.4f)
            flyers.add(Flyer(x, h + r, vx, vy, r, ans, label(tm, ans, r * 1.7f, 12f, termColor(ans, light = true))))
        }
        val tick = frames(playing) { dt ->
            spawnIn -= dt
            sinceRight += dt
            if (spawnIn <= 0f) {
                spawn()
                if (Random.nextFloat() < 0.35f) spawn()
                spawnIn = 0.85f + Random.nextFloat() * 0.4f
            }
            val g = h * 1.25f
            for (f in flyers) {
                f.vy += g * dt
                f.x += f.vx * dt
                f.y += f.vy * dt
            }
            flyers.removeAll { (it.y > h + it.r * 2 && it.vy > 0) || (it.cut > 0 && now() - it.cut > 500) }
            sparks.step(dt)
            val t = now()
            trail.removeAll { t - it.second > 160 }
        }
        fun slice(a: Offset, b: Offset) {
            val c = ctl.clue ?: return
            for (f in flyers) {
                if (f.cut > 0) continue
                if (segDist(Offset(f.x, f.y), a, b) < f.r) {
                    f.cut = now()
                    f.correct = f.answer == c.answer
                    if (f.correct) {
                        sparks.burst(Offset(f.x, f.y), Gold, 18)
                        Sound.play(Sound.Fx.SMASH, 0.5f)
                        ctl.point()
                        ctl.clue = kit.pick(c)
                        // A new clue: what's still flying puffs away.
                        for (o in flyers) if (o.cut == 0L) {
                            o.cut = now()
                            sparks.burst(Offset(o.x, o.y), Color.White, 6, 260f)
                        }
                    } else {
                        sparks.burst(Offset(f.x, f.y), Bad, 12)
                        ctl.hurt()
                    }
                    break
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    detectDragGestures(
                        onDragStart = { p -> trail.clear(); trail.add(p to now()) },
                        onDrag = { change, _ ->
                            change.consume()
                            val p = change.position
                            val prev = trail.lastOrNull()?.first ?: p
                            trail.add(p to now())
                            slice(prev, p)
                        },
                    )
                },
        ) {
            tick
            for (f in flyers) {
                val c = Offset(f.x, f.y)
                if (f.cut > 0) {
                    // Two halves flying apart.
                    val k = ((now() - f.cut) / 500f).coerceIn(0f, 1f)
                    val col = if (f.correct) Gold else Bad
                    drawCircle(col, f.r * (1 - k * 0.5f), Offset(c.x - f.r * k, c.y + f.r * k * 0.5f), alpha = 1 - k)
                    drawCircle(col, f.r * (1 - k * 0.5f), Offset(c.x + f.r * k, c.y + f.r * k * 0.3f), alpha = 1 - k)
                } else {
                    orb(c, f.r, termColor(f.answer))
                    textAt(f.text, c)
                }
            }
            if (trail.size > 1) {
                for (i in 1 until trail.size) {
                    val a = trail[i - 1].first
                    val b = trail[i].first
                    val k = i / trail.size.toFloat()
                    drawLine(Color.White, a, b, 7 * d * k, cap = StrokeCap.Round, alpha = 0.9f * k)
                }
            }
            drawSparks(sparks)
        }
    }
}

private fun segDist(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l = dx * dx + dy * dy
    if (l < 1e-3f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

// ================================================================ Orb Rain

private class Drop(var x: Float, var y: Float, val v: Float, val answer: String, val text: TextLayoutResult?, val bomb: Boolean, var gone: Long = 0, var good: Boolean = false)

@Composable
private fun OrbRain(kit: GameKit, ctl: GameCtl, playing: Boolean, partner: Pair<Species, Int>) {
    val tm = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val catcher = min(w, h) * 0.24f
        val drops = remember { mutableListOf<Drop>() }
        val sparks = remember { mutableListOf<Spark>() }
        var x by remember { mutableStateOf(w / 2) }
        var target by remember { mutableStateOf(w / 2) }
        var spawnIn by remember { mutableStateOf(0.2f) }
        var sinceRight by remember { mutableStateOf(0f) }
        var speedUp by remember { mutableStateOf(1f) }
        val pillW = min(w * 0.42f, 190f * LocalDensity.current.density)
        val tick = frames(playing) { dt ->
            x += (target - x) * min(1f, dt * 14f)
            spawnIn -= dt
            sinceRight += dt
            if (spawnIn <= 0f) {
                val c = ctl.clue
                if (c != null) {
                    val bomb = Random.nextFloat() < 0.22f
                    val right = !bomb && (sinceRight > 2.4f || Random.nextFloat() < 0.4f)
                    val ans = if (bomb) "" else if (right) c.answer else kit.decoys(c, 1).firstOrNull() ?: c.answer
                    if (ans == c.answer) sinceRight = 0f
                    val px = pillW / 2 + Random.nextFloat() * (w - pillW)
                    drops.add(Drop(px, -40f, h / 3.6f * speedUp * (0.85f + Random.nextFloat() * 0.3f), ans, if (bomb) null else label(tm, ans, pillW - 16f, 13f, termColor(ans, light = true), 2), bomb))
                }
                spawnIn = 0.75f + Random.nextFloat() * 0.35f
            }
            val catchY = h - catcher * 0.9f
            for (dr in drops) {
                if (dr.gone > 0) continue
                dr.y += dr.v * dt
                if (dr.y > catchY && dr.y < catchY + catcher * 0.5f && abs(dr.x - x) < catcher * 0.55f + (if (dr.bomb) 0f else pillW * 0.25f)) {
                    dr.gone = now()
                    val c = ctl.clue
                    when {
                        dr.bomb -> {
                            sparks.burst(Offset(dr.x, dr.y), Color(0xFFFF7A2F), 20)
                            Sound.play(Sound.Fx.SMASH, 0.7f)
                            ctl.hurt()
                        }
                        c != null && dr.answer == c.answer -> {
                            dr.good = true
                            sparks.burst(Offset(dr.x, dr.y), Gold, 16)
                            ctl.point()
                            speedUp = (speedUp + 0.06f).coerceAtMost(1.5f)
                            ctl.clue = kit.pick(c)
                            for (o in drops) if (o.gone == 0L && !o.bomb) o.gone = now()
                        }
                        else -> {
                            sparks.burst(Offset(dr.x, dr.y), Bad, 12)
                            ctl.hurt()
                        }
                    }
                }
            }
            drops.removeAll { it.y > h + 60 || (it.gone > 0 && now() - it.gone > 300) }
            sparks.step(dt)
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    detectDragGestures(onDragStart = { p -> target = p.x }) { change, _ ->
                        change.consume()
                        target = change.position.x.coerceIn(catcher / 2, w - catcher / 2)
                    }
                },
        ) {
            tick
            for (dr in drops) {
                val a = if (dr.gone > 0) (1 - (now() - dr.gone) / 300f).coerceIn(0f, 1f) else 1f
                if (dr.bomb) {
                    bomb(Offset(dr.x, dr.y), 18f * density, 1f, now())
                } else {
                    val t = dr.text ?: continue
                    val pw = max(t.size.width + 20f, 60f)
                    val ph = t.size.height + 14f
                    drawRoundRect(Paper, Offset(dr.x - pw / 2, dr.y - ph / 2), Size(pw, ph), CornerRadius(ph / 2), alpha = a)
                    drawRoundRect(termColor(dr.answer), Offset(dr.x - pw / 2, dr.y - ph / 2), Size(pw, ph), CornerRadius(ph / 2), alpha = a, style = Stroke(3f * density))
                    if (a > 0.5f) textAt(t, Offset(dr.x, dr.y))
                }
            }
            drawSparks(sparks)
        }
        // Your partner, catching.
        val dp = with(LocalDensity.current) { catcher.toDp() }
        CreatureView(
            partner.first,
            Modifier
                .offset { IntOffset((x - catcher / 2).roundToInt(), (h - catcher).roundToInt()) }
                .size(dp),
            stage = partner.second, hitKey = ctl.hearts, cheerKey = ctl.score,
        )
    }
}

// ================================================================ Hot Potato

@Composable
private fun HotPotato(kit: GameKit, ctl: GameCtl, playing: Boolean, partner: Pair<Species, Int>, foe: Species) {
    var mine by remember { mutableStateOf(true) }
    var flying by remember { mutableStateOf(0f) } // 0 at its holder; >0 in the air (seconds left)
    var fuse by remember { mutableStateOf(16f) }
    var fuseMax by remember { mutableStateOf(16f) }
    var thinking by remember { mutableStateOf(0f) }
    var passes by remember { mutableIntStateOf(0) }
    var boom by remember { mutableLongStateOf(0L) }
    var statement by remember { mutableStateOf<Pair<Clue, Boolean>?>(null) }
    var told by remember { mutableStateOf("") }
    var shake by remember { mutableIntStateOf(0) }
    fun newStatement() {
        val c = kit.pick(statement?.first)
        val truth = Random.nextBoolean()
        statement = if (truth) c to true else Clue(kit.decoys(c, 1).firstOrNull() ?: c.answer, c.clue).let { it to (it.answer == c.answer) }
    }
    fun newRound() {
        fuseMax = 13f + Random.nextFloat() * 6f
        fuse = fuseMax
        mine = true
        flying = 0f
        passes = 0
        boom = 0
        newStatement()
    }
    if (statement == null) newRound()
    val tick = frames(playing) { dt ->
        if (boom > 0) {
            if (now() - boom > 1400) newRound()
            return@frames
        }
        fuse -= dt
        if (flying > 0f) {
            flying -= dt
            if (flying <= 0f) {
                flying = 0f
                if (!mine) thinking = 0.9f + Random.nextFloat() * 1.4f
            }
        } else if (!mine) {
            thinking -= dt
            if (thinking <= 0f) {
                // The Sensei fumbles now and then once the fuse is short.
                if (passes >= 3 && fuse < fuseMax * 0.45f && Random.nextFloat() < 0.25f) {
                    fuse = 0f
                } else {
                    mine = true
                    flying = 0.5f
                    Sound.play(Sound.Fx.WHOOSH, 0.6f)
                    newStatement()
                }
            }
        }
        if (fuse <= 0f) {
            boom = now()
            Sound.play(Sound.Fx.SMASH)
            Sound.play(Sound.Fx.KO, 0.6f)
            // In mid-air, it counts against whoever it's flying to.
            if (mine) ctl.hurt() else ctl.point()
        }
    }
    fun answer(says: Boolean) {
        val st = statement ?: return
        if (!playing || !mine || flying > 0f || boom > 0) return
        if (says == st.second) {
            mine = false
            flying = 0.5f
            passes++
            told = ""
            Sound.play(Sound.Fx.WHOOSH)
            Sound.play(Sound.Fx.RIGHT, 0.6f)
        } else {
            fuse -= 3f
            shake++
            Sound.play(Sound.Fx.WRONG)
            told = if (st.second) "✗ That one was TRUE" else "✗ That was FALSE: the clue means something else"
            newStatement()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val box = min(w * 0.3f, h * 0.24f)
        val me = Offset(w * 0.2f, h * 0.2f)
        val them = Offset(w * 0.8f, h * 0.2f)
        Canvas(Modifier.fillMaxSize()) {
            tick
            if (boom > 0) {
                val k = ((now() - boom) / 700f).coerceIn(0f, 1f)
                val at = if (mine) me else them
                drawCircle(Color(0xFFFFD166), box * 1.4f * k, at, alpha = 1 - k)
                drawCircle(Color(0xFFFF5A1F), box * 0.9f * k, at, alpha = 1 - k)
            } else {
                val k = if (flying > 0f) 1 - flying / 0.5f else 1f
                val from = if (mine) them else me
                val to = if (mine) me else them
                val x = from.x + (to.x - from.x) * k
                val y = from.y + (to.y - from.y) * k - sin(k * Math.PI.toFloat()) * h * 0.12f + box * 0.35f
                bomb(Offset(x, y), box * 0.24f, (fuse / fuseMax).coerceIn(0f, 1f), now())
            }
            // The fuse, as a bar across the middle.
            val f = (fuse / fuseMax).coerceIn(0f, 1f)
            drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(w * 0.1f, h * 0.44f), Size(w * 0.8f, 8f * density), CornerRadius(4f * density))
            drawRoundRect(if (f < 0.3f) Bad else Color(0xFFFFB020), Offset(w * 0.1f, h * 0.44f), Size(w * 0.8f * f, 8f * density), CornerRadius(4f * density))
        }
        val bd = with(LocalDensity.current) { box.toDp() }
        CreatureView(partner.first, Modifier.offset { IntOffset((me.x - box / 2).roundToInt(), (me.y - box / 2).roundToInt()) }.size(bd), stage = partner.second, hitKey = ctl.hearts + shake, cheerKey = ctl.score + passes)
        CreatureView(foe, Modifier.offset { IntOffset((them.x - box / 2).roundToInt(), (them.y - box / 2).roundToInt()) }.size(bd), faceLeft = true, hitKey = ctl.score, cheerKey = passes)
        if (!mine && flying <= 0f && boom == 0L) Text("🤔", fontSize = 26.sp, modifier = Modifier.offset { IntOffset((them.x).roundToInt(), (them.y - box * 0.8f).roundToInt()) })
        // The statement, and True / False.
        val st = statement
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (told.isNotEmpty()) Text(told, color = Bad, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            if (st != null) {
                var drag by remember { mutableStateOf(0f) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = drag
                            rotationZ = drag / 40f
                        }
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (mine && flying <= 0f) Paper else Paper.copy(alpha = 0.45f))
                        .pointerInput(st) {
                            detectDragGestures(
                                onDragEnd = {
                                    if (abs(drag) > size.width * 0.22f) answer(drag > 0)
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { change, amount ->
                                change.consume()
                                drag += amount.x
                            }
                        }
                        .padding(14.dp),
                ) {
                    Text(st.first.answer, color = termColor(st.first.answer, light = true), fontWeight = FontWeight.Black, fontSize = 20.sp, lineHeight = 24.sp)
                    Text("means…", color = Ink.copy(alpha = 0.55f), fontSize = 12.sp)
                    Text(st.first.clue, color = Ink, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 4)
                    Text("← false · swipe · true →", color = Ink.copy(alpha = 0.45f), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("✗ False", { answer(false) }, Modifier.weight(1f), color = Bad, textColor = Ink, enabled = mine && flying <= 0f && boom == 0L)
                    BigButton("✓ True", { answer(true) }, Modifier.weight(1f), color = Good, textColor = Ink, enabled = mine && flying <= 0f && boom == 0L)
                }
            }
        }
    }
}

// ================================================================ Tail Chase

private class Token(val cx: Int, val cy: Int, val answer: String, val text: TextLayoutResult)

@Composable
private fun TailChase(kit: GameKit, ctl: GameCtl, playing: Boolean, color: Color) {
    val tm = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val cols = 10
        val cell = w / cols
        val rows = (h / cell).toInt().coerceAtLeast(8)
        val oy = (h - rows * cell) / 2
        val snake = remember { ArrayDeque<Pair<Int, Int>>() }
        val tokens = remember { mutableListOf<Token>() }
        val sparks = remember { mutableListOf<Spark>() }
        var dir by remember { mutableStateOf(0 to -1) }
        var nextDir by remember { mutableStateOf(0 to -1) }
        var acc by remember { mutableStateOf(0f) }
        var grow by remember { mutableIntStateOf(0) }
        var hurtAt by remember { mutableLongStateOf(0L) }
        fun reset() {
            snake.clear()
            for (i in 0 until 3) snake.addLast(cols / 2 to rows / 2 + i)
            dir = 0 to -1
            nextDir = dir
        }
        fun place() {
            val c = ctl.clue ?: return
            tokens.clear()
            val answers = (listOf(c.answer) + kit.decoys(c, 2)).shuffled()
            val head = snake.firstOrNull() ?: (cols / 2 to rows / 2)
            for (a in answers) {
                var tries = 0
                while (tries++ < 200) {
                    val x = Random.nextInt(1, cols - 1)
                    val y = Random.nextInt(1, rows - 1)
                    if (snake.any { it.first == x && it.second == y }) continue
                    if (abs(x - head.first) + abs(y - head.second) < 4) continue
                    if (tokens.any { abs(it.cx - x) < 3 && abs(it.cy - y) < 2 }) continue
                    tokens.add(Token(x, y, a, label(tm, a, cell * 3.2f, 10f, termColor(a), 2)))
                    break
                }
            }
        }
        if (snake.isEmpty()) {
            reset()
            place()
        }
        val tick = frames(playing) { dt ->
            acc += dt
            val step = (0.24f - ctl.score * 0.012f).coerceAtLeast(0.15f)
            sparks.step(dt)
            if (acc < step) return@frames
            acc = 0f
            if (nextDir.first != -dir.first || nextDir.second != -dir.second) dir = nextDir
            val head = snake.first()
            val nx = head.first + dir.first
            val ny = head.second + dir.second
            if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || snake.any { it.first == nx && it.second == ny }) {
                hurtAt = now()
                ctl.hurt()
                reset()
                return@frames
            }
            snake.addFirst(nx to ny)
            val hit = tokens.firstOrNull { it.cx == nx && it.cy == ny }
            if (hit != null) {
                val c = ctl.clue
                val at = Offset((nx + 0.5f) * cell, oy + (ny + 0.5f) * cell)
                if (c != null && hit.answer == c.answer) {
                    sparks.burst(at, Gold, 16, 400f)
                    grow += 2
                    ctl.point()
                    ctl.clue = kit.pick(c)
                    place()
                } else {
                    sparks.burst(at, Bad, 12, 400f)
                    tokens.remove(hit)
                    hurtAt = now()
                    ctl.hurt()
                    if (snake.size > 3) snake.removeLast()
                }
            }
            if (grow > 0) grow-- else snake.removeLast()
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    var total = Offset.Zero
                    detectDragGestures(onDragStart = { total = Offset.Zero }) { change, amount ->
                        change.consume()
                        total += amount
                        if (hypot(total.x, total.y) > 24f) {
                            nextDir = if (abs(total.x) > abs(total.y)) (if (total.x > 0) 1 else -1) to 0 else 0 to (if (total.y > 0) 1 else -1)
                            total = Offset.Zero
                        }
                    }
                },
        ) {
            tick
            drawRect(Color.White.copy(alpha = 0.04f), Offset(0f, oy), Size(w, rows * cell))
            for (i in 0..cols) drawLine(Color.White.copy(alpha = 0.04f), Offset(i * cell, oy), Offset(i * cell, oy + rows * cell))
            for (t in tokens) {
                val c = Offset((t.cx + 0.5f) * cell, oy + (t.cy + 0.5f) * cell)
                orb(c, cell * 0.38f, termColor(t.answer))
                val tw = t.text.size.width + 12f
                val th = t.text.size.height + 6f
                val ty = c.y + cell * 0.45f + th / 2
                drawRoundRect(Color.Black.copy(alpha = 0.6f), Offset(c.x - tw / 2, ty - th / 2), Size(tw, th), CornerRadius(th / 2))
                textAt(t.text, Offset(c.x, ty))
            }
            val hurt = now() - hurtAt < 300
            snake.forEachIndexed { i, s ->
                val k = 1f - i / (snake.size + 4f)
                val c = Offset((s.first + 0.5f) * cell, oy + (s.second + 0.5f) * cell)
                drawRoundRect(if (hurt) Bad else color.copy(alpha = 0.5f + 0.5f * k), Offset(c.x - cell * 0.44f, c.y - cell * 0.44f), Size(cell * 0.88f, cell * 0.88f), CornerRadius(cell * 0.3f))
                if (i == 0) {
                    val ex = dir.second * cell * 0.16f
                    val ey = dir.first * cell * 0.16f
                    for (sgn in listOf(-1f, 1f)) {
                        val e = Offset(c.x + dir.first * cell * 0.15f + ex * sgn, c.y + dir.second * cell * 0.15f + ey * sgn)
                        drawCircle(Color.White, cell * 0.11f, e)
                        drawCircle(Ink, cell * 0.06f, e)
                    }
                }
            }
            drawSparks(sparks)
        }
    }
}

// ================================================================ Sumo Roll

private class Ball(var x: Float, var y: Float, val r: Float, val mass: Float) {
    var vx = 0f
    var vy = 0f
}

private class Pad(val x: Float, val y: Float, val answer: String, val text: TextLayoutResult)

@Composable
private fun SumoRoll(kit: GameKit, ctl: GameCtl, playing: Boolean, partner: Pair<Species, Int>, foe: Species) {
    val tm = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val cx = w / 2
        val cy = h * 0.52f
        val ring = min(w, h) * 0.44f
        val me = remember { Ball(cx, cy + ring * 0.3f, ring * 0.12f, 1f) }
        val them = remember { Ball(cx, cy - ring * 0.4f, ring * 0.14f, 1.5f) }
        val pads = remember { mutableListOf<Pad>() }
        val sparks = remember { mutableListOf<Spark>() }
        var stick by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
        var stunned by remember { mutableStateOf(0f) }
        var foeDash by remember { mutableStateOf(2.5f) }
        var padWait by remember { mutableStateOf(0f) }
        var ringOut by remember { mutableStateOf("") }
        var ringOutAt by remember { mutableLongStateOf(0L) }
        fun place() {
            val c = ctl.clue ?: return
            pads.clear()
            val answers = (listOf(c.answer) + kit.decoys(c, 2)).shuffled()
            val rot = Random.nextFloat() * 6.283f
            answers.forEachIndexed { i, a ->
                val ang = rot + i * 2.094f
                pads.add(Pad(cx + cos(ang) * ring * 0.58f, cy + sin(ang) * ring * 0.58f, a, label(tm, a, ring * 0.62f, 11f, termColor(a), 2)))
            }
        }
        if (pads.isEmpty()) place()
        val padR = ring * 0.22f
        val tick = frames(playing) { dt ->
            sparks.step(dt)
            stunned = (stunned - dt).coerceAtLeast(0f)
            // You: a drag is a joystick.
            stick?.let { (a, b) ->
                if (stunned <= 0f) {
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val len = hypot(dx, dy).coerceAtLeast(1f)
                    val k = (len / (ring * 0.35f)).coerceAtMost(1f)
                    me.vx += dx / len * k * ring * 2.6f * dt
                    me.vy += dy / len * k * ring * 2.6f * dt
                }
            }
            // The Sensei: rolls at you, and lunges now and then.
            val fx = me.x - them.x
            val fy = me.y - them.y
            val fl = hypot(fx, fy).coerceAtLeast(1f)
            them.vx += fx / fl * ring * 1.15f * dt
            them.vy += fy / fl * ring * 1.15f * dt
            foeDash -= dt
            if (foeDash <= 0f) {
                them.vx += fx / fl * ring * 1.4f
                them.vy += fy / fl * ring * 1.4f
                foeDash = 2.2f + Random.nextFloat() * 1.6f
                Sound.play(Sound.Fx.WHOOSH, 0.5f)
            }
            for (b in listOf(me, them)) {
                val f = exp(-1.7f * dt)
                b.vx *= f
                b.vy *= f
                b.x += b.vx * dt
                b.y += b.vy * dt
            }
            // Bump.
            val dx = them.x - me.x
            val dy = them.y - me.y
            val dist = hypot(dx, dy)
            val minD = me.r + them.r
            if (dist < minD && dist > 0.01f) {
                val nx = dx / dist
                val ny = dy / dist
                val rel = (me.vx - them.vx) * nx + (me.vy - them.vy) * ny
                if (rel > 0) {
                    val j = (1.25f * rel) / (1 / me.mass + 1 / them.mass)
                    me.vx -= j / me.mass * nx
                    me.vy -= j / me.mass * ny
                    them.vx += j / them.mass * nx
                    them.vy += j / them.mass * ny
                    if (rel > ring * 0.5f) Sound.play(Sound.Fx.HIT, 0.6f)
                }
                val push = (minD - dist) / 2
                me.x -= nx * push
                me.y -= ny * push
                them.x += nx * push
                them.y += ny * push
            }
            // Out of the ring.
            if (hypot(me.x - cx, me.y - cy) > ring) {
                sparks.burst(Offset(me.x, me.y), Bad, 16)
                ringOut = "Ring out!"
                ringOutAt = now()
                ctl.hurt()
                me.x = cx; me.y = cy; me.vx = 0f; me.vy = 0f
                them.x = cx; them.y = cy - ring * 0.6f; them.vx = 0f; them.vy = 0f
            }
            if (hypot(them.x - cx, them.y - cy) > ring) {
                sparks.burst(Offset(them.x, them.y), Gold, 20)
                ringOut = "Knocked it out!"
                ringOutAt = now()
                ctl.point()
                them.x = cx; them.y = cy - ring * 0.6f; them.vx = 0f; them.vy = 0f
            }
            // The answer pads.
            padWait = (padWait - dt).coerceAtLeast(0f)
            if (padWait <= 0f) {
                val c = ctl.clue
                val on = pads.firstOrNull { hypot(it.x - me.x, it.y - me.y) < padR * 0.75f }
                if (on != null && c != null) {
                    if (on.answer == c.answer) {
                        sparks.burst(Offset(on.x, on.y), Gold, 20)
                        // A shockwave shoves the Sensei away.
                        val ax = them.x - on.x
                        val ay = them.y - on.y
                        val al = hypot(ax, ay).coerceAtLeast(1f)
                        them.vx += ax / al * ring * 1.6f
                        them.vy += ay / al * ring * 1.6f
                        ctl.point()
                        ctl.clue = kit.pick(c)
                        place()
                        padWait = 0.6f
                    } else {
                        // A zap: it throws you back toward the middle (not out of the ring) and costs a heart.
                        sparks.burst(Offset(on.x, on.y), Bad, 12)
                        Sound.play(Sound.Fx.ZAP, 0.7f)
                        val ax = cx - on.x
                        val ay = cy - on.y
                        val al = hypot(ax, ay).coerceAtLeast(1f)
                        me.vx = ax / al * ring * 1.2f
                        me.vy = ay / al * ring * 1.2f
                        stunned = 0.6f
                        padWait = 1f
                        ctl.hurt()
                    }
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    detectDragGestures(
                        onDragStart = { p -> stick = p to p },
                        onDragEnd = { stick = null },
                        onDragCancel = { stick = null },
                    ) { change, _ ->
                        change.consume()
                        stick = stick?.let { it.first to change.position }
                    }
                },
        ) {
            tick
            // The ring: a straw-rope circle on sand.
            drawCircle(Color(0xFFD9B26F), ring, Offset(cx, cy))
            drawCircle(Color(0xFFC49A55), ring * 0.98f, Offset(cx, cy), style = Stroke(ring * 0.05f))
            drawCircle(Color(0xFFE9CC8E), ring * 0.8f, Offset(cx, cy), alpha = 0.4f)
            for (p in pads) {
                val c = Offset(p.x, p.y)
                drawCircle(Color(0xFF6C4BD8), padR, c, alpha = 0.85f)
                drawCircle(Color.White, padR, c, alpha = 0.7f, style = Stroke(3f * density))
                textAt(p.text, c)
            }
            stick?.let { (a, b) ->
                drawCircle(Color.White.copy(alpha = 0.15f), ring * 0.35f, a)
                val dx = b.x - a.x
                val dy = b.y - a.y
                val l = hypot(dx, dy).coerceAtLeast(1f)
                val k = min(l, ring * 0.35f)
                drawCircle(Color.White.copy(alpha = 0.5f), ring * 0.1f, Offset(a.x + dx / l * k, a.y + dy / l * k))
            }
            for (b in listOf(them, me)) drawOval(Color.Black.copy(alpha = 0.25f), Offset(b.x - b.r, b.y + b.r * 0.55f), Size(b.r * 2, b.r * 0.7f))
            drawSparks(sparks)
        }
        val density = LocalDensity.current
        CreatureView(
            foe,
            Modifier.offset { tick; IntOffset((them.x - them.r * 1.3f).roundToInt(), (them.y - them.r * 1.9f).roundToInt()) }.size(with(density) { (them.r * 2.6f).toDp() }),
            faceLeft = true, hitKey = ctl.score,
        )
        CreatureView(
            partner.first,
            Modifier.offset { tick; IntOffset((me.x - me.r * 1.3f).roundToInt(), (me.y - me.r * 1.9f).roundToInt()) }.size(with(density) { (me.r * 2.6f).toDp() }),
            stage = partner.second, hitKey = ctl.hearts, cheerKey = ctl.score, tremble = stunned > 0f,
        )
        if (ringOut.isNotEmpty() && now() - ringOutAt < 1200) {
            Text(
                ringOut, color = if (ringOut.startsWith("Ring")) Bad else Gold, fontWeight = FontWeight.Black, fontSize = 26.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            )
        }
    }
}
