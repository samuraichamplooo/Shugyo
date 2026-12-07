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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import dev.shugyo.data.Store
import kotlinx.coroutines.launch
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

/** One thing to recall: an [answer] (a key term), its [clue] (what it means), and how much you need it ([weight]). */
class Clue(val answer: String, val clue: String, val weight: Float = 1f)

/** The material for a game: clues from the key terms (or, short of those, the questions), weighted toward your weak spots. */
class GameKit(val clues: List<Clue>) {
    val usable get() = clues.size >= 3
    private val recent = ArrayDeque<String>()

    /** A term to play, favoring the ones you find hardest and not repeating the last few. */
    fun pick(not: Clue? = null, from: List<Clue> = clues): Clue {
        val base = from.filter { it !== not }.ifEmpty { from }
        val pool = base.filter { it.answer !in recent }.ifEmpty { base }
        var r = Random.nextFloat() * pool.sumOf { it.weight.toDouble() }.toFloat()
        var c = pool.last()
        for (x in pool) {
            r -= x.weight
            if (r <= 0f) {
                c = x
                break
            }
        }
        recent.addLast(c.answer)
        while (recent.size > (clues.size - 2).coerceIn(0, 4)) recent.removeFirst()
        return c
    }

    fun decoys(c: Clue, n: Int): List<String> = clues.filter { !it.answer.equals(c.answer, true) }.shuffled().take(n).map { it.answer }

    /** [n] different terms for one round, favoring the hard ones. */
    fun deal(n: Int): List<Clue> {
        val left = clues.toMutableList()
        val out = ArrayList<Clue>()
        repeat(min(n, clues.size)) {
            val c = pick(from = left)
            left.remove(c)
            out.add(c)
        }
        return out
    }

    /** Just the terms short enough to spell out (all of them if too few are). */
    fun spellable(): GameKit = GameKit(clues.filter { it.answer.count(Char::isLetterOrDigit) in 2..22 }.let { if (it.size >= 3) it else clues })

    companion object {
        private fun cut(s: String, n: Int): String {
            val t = s.replace(Regex("\\s+"), " ").replace("**", "").trim()
            if (t.length <= n) return t
            return t.take(n).substringBeforeLast(' ').ifBlank { t.take(n) } + "…"
        }

        fun of(terms: List<Term>, questions: List<Question>, weight: (Term) -> Float = { 1f }): GameKit {
            val list = terms.map { t -> Clue(Trials.mainName(t), cut(t.simple.ifBlank { t.definition }, 130), weight(t)) }
                .filter { it.answer.isNotBlank() && it.clue.isNotBlank() }
                .distinctBy { it.answer.lowercase() }
                .toMutableList()
            if (list.size < 5) {
                for (q in questions) {
                    if (q.isMulti || q.answer.size != 1) continue
                    val a = q.choices.getOrNull(q.answer.first()) ?: continue
                    if (a.length > 40 || list.any { it.answer.equals(a, true) }) continue
                    list.add(Clue(a, cut(q.prompt, 130)))
                }
            }
            return GameKit(list)
        }

        /** For a lesson, a section or the whole set. Terms you've missed or haven't learned yet come up more. */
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
            val p = Store.progress(deck.id)
            val missed = deck.questions.groupBy { it.term }.mapValues { (_, list) -> list.sumOf { p.qWrong[it.id] ?: 0 } }
            return of(terms, qs) { t ->
                val cs = p.cards["t:${t.id}"]
                var w = if (cs == null) 1.6f else 1f + cs.lapses * 0.8f + (if (cs.box <= 1) 1f else 0f) - (if (cs.box >= 4) 0.5f else 0f)
                w += (missed[t.id] ?: 0) * 0.6f
                w.coerceIn(0.4f, 6f)
            }
        }
    }
}

/** Your best score and stars in each minigame, per study set. */
object ArcadeScores {
    private val sp get() = dev.shugyo.App.instance.getSharedPreferences("arcade2", android.content.Context.MODE_PRIVATE)
    fun best(deckId: String, game: Game) = sp.getInt("$deckId:${game.name}", 0)
    fun stars(deckId: String, game: Game) = sp.getInt("$deckId:${game.name}:stars", 0)

    /** Saves a result; true if it's a new best score. */
    fun save(deckId: String, game: Game, score: Int, stars: Int): Boolean {
        val old = best(deckId, game)
        sp.edit().apply {
            if (score > old) putInt("$deckId:${game.name}", score)
            if (stars > stars(deckId, game)) putInt("$deckId:${game.name}:stars", stars)
        }.apply()
        return score > old
    }
}

/** The minigames: recall first (you produce the answer), then the fun. */
enum class Game(
    val title: String,
    val emoji: String,
    val how: String,
    val goal: Int,
    val seconds: Int,
    val hearts: Int,
    val quickGoal: Int,
    val quickSeconds: Int,
) {
    SPELL(
        "Blade Spell", "🗡️",
        "Read the clue, then spell its term: slice the tiles in order as they fly up. Stuck? Hints show up (first letters, then the right tile glows), but the fewer you use, the more you score. A wrong slice costs a heart.",
        5, 100, 4, 2, 60,
    ),
    RUN(
        "Ninja Run", "🏃",
        "Swipe ← → to switch lanes, ↑ to jump logs, ↓ to slide under banners. Each gate's doors show only first letters at first: recall the term from the clue and get in its lane before the words appear for triple points. Run through the right door!",
        6, 0, 3, 3, 0,
    ),
    MEMORY(
        "Memory Flip Duel", "🃏",
        "You and the Sensei take turns flipping two cards. Match a term with its meaning to win the pair and strike the Sensei, then go again. Remember where everything is: the Sensei does!",
        6, 0, 0, 4, 0,
    ),
}

/** Floating "+300 ×2" text when something happens. */
class Popup(val at: Long, val text: String, val label: String, val good: Boolean)

/** A game's running state: points, combo, hearts, the clue being asked, and how it ended. */
class GameCtl(val goal: Int, val maxHearts: Int, private val autoWin: Boolean = true) {
    var points by mutableIntStateOf(0)
    var solved by mutableIntStateOf(0)
    var combo by mutableIntStateOf(0)
    var bestCombo by mutableIntStateOf(0)
    var hearts by mutableIntStateOf(maxHearts)
    /** Slips and hints: fewer means more stars. */
    var flaws = 0
    var clue by mutableStateOf<Clue?>(null)
    /** A new clue is up: play waits while you read it. */
    var reading by mutableStateOf(false)
    var askId by mutableIntStateOf(0)
    var readMs = 3000L
    var won by mutableStateOf<Boolean?>(null)
    var flash by mutableStateOf<Pair<Long, Boolean>?>(null)
    var shake by mutableIntStateOf(0)
    var popup by mutableStateOf<Popup?>(null)
    /** A game can rate itself (the duel goes by its margin). */
    var stars: Int? = null
    /** Terms to look at again: ones you slipped on or needed hints for. */
    val review = LinkedHashMap<String, Clue>()
    val mult get() = when {
        combo >= 10 -> 4
        combo >= 6 -> 3
        combo >= 3 -> 2
        else -> 1
    }

    /** Puts up a new clue. Play pauses while you read it (longer clues get longer). */
    fun ask(c: Clue) {
        clue = c
        readMs = (1500L + c.clue.length * 45L).coerceIn(2500L, 7500L)
        askId++
        reading = true
    }

    /** You recalled a term, using [hints] (0 = from memory alone). */
    fun solve(c: Clue, hints: Int = 0, bonus: Int = 0, label: String = "") {
        if (won != null) return
        solved++
        val before = mult
        if (hints == 0) combo++
        bestCombo = max(bestCombo, combo)
        if (hints > 0) review[c.answer] = c
        val got = ((when (hints) {
            0 -> 100
            1 -> 60
            else -> 30
        }) + bonus) * mult
        points += got
        popup = Popup(now(), "+$got" + if (mult > 1) " ×$mult" else "", label, true)
        flash = now() to true
        Sound.play(Sound.Fx.RIGHT, 0.8f)
        if (mult > before) Sound.play(Sound.Fx.CHARGE, 0.6f, 1f + mult * 0.15f)
        Fx.view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (autoWin && solved >= goal) won = true
    }

    /** A little something on the side (coins, a correct tile). */
    fun bit(pts: Int) {
        if (won == null) points += pts * mult
    }

    fun hinted() {
        flaws++
    }

    /** A mistake: the combo breaks; [heart] says whether it costs one. [c] goes on the review list. */
    fun slip(c: Clue?, heart: Boolean = true, label: String = "") {
        if (won != null) return
        combo = 0
        flaws++
        c?.let { review[it.answer] = it }
        flash = now() to false
        shake++
        if (label.isNotEmpty()) popup = Popup(now(), label, "", false)
        Sound.play(Sound.Fx.HURT, 0.8f)
        Fx.view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
        if (heart && maxHearts > 0) {
            hearts--
            if (hearts <= 0) won = false
        }
    }

    fun starCount(): Int = stars ?: if (won != true) 0 else when {
        flaws == 0 -> 3
        flaws <= 2 -> 2
        else -> 1
    }
}

private fun now() = android.os.SystemClock.uptimeMillis()

// ================================================================ the shell

/**
 * A minigame from start to finish: how to play, 3-2-1-GO, the game (each clue opens with time to read it),
 * then the result with stars and the terms worth reviewing.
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
    /** Whether you won, your points and your stars (0–3). */
    onDone: (Boolean, Int, Int) -> Unit,
) {
    val goal = if (quick) game.quickGoal else game.goal
    val seconds = if (quick) game.quickSeconds else game.seconds
    var phase by remember(game) { mutableIntStateOf(0) } // 0 how-to, 1 countdown, 2 play, 3 result
    var run by remember(game) { mutableIntStateOf(0) }
    val ctl = remember(game, run) { GameCtl(goal, game.hearts, autoWin = game != Game.MEMORY) }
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
                delay(550)
            }
            count = 0
            Sound.play(Sound.Fx.VS)
            delay(380)
            phase = 2
        }
        if (phase == 2 && seconds > 0) {
            // The clock only runs while you're playing, not while you read a clue.
            while (ctl.won == null && left > 0) {
                delay(1000)
                if (ctl.won == null && !ctl.reading) {
                    left--
                    if (left in 1..5) Sound.play(Sound.Fx.BLIP_FOE, 0.6f, 1.7f)
                }
            }
            if (ctl.won == null) ctl.won = false
        }
    }
    LaunchedEffect(ctl.won) {
        val w = ctl.won ?: return@LaunchedEffect
        delay(900)
        Sound.play(if (w) Sound.Fx.WIN else Sound.Fx.KO)
        phase = 3
    }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(ctl.shake) {
        if (ctl.shake == 0) return@LaunchedEffect
        shake.snapTo(1f)
        shake.animateTo(0f, tween(320))
    }
    Column(modifier.fillMaxSize()) {
        if (phase == 1 || phase == 2) {
            Hud(game, ctl, goal, seconds, left)
            if (game != Game.MEMORY) ClueBanner(ctl)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(8.dp)
                .graphicsLayer { translationX = sin(shake.value * 28f) * 10f * density * shake.value }
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1E1830), Color(0xFF110D1A)))),
        ) {
            when (phase) {
                0 -> HowTo(game, goal, seconds, quick) { phase = 1 }
                1, 2 -> {
                    val active = phase == 2 && ctl.won == null && !ctl.reading
                    key(run) {
                        when (game) {
                            Game.SPELL -> BladeSpell(kit, ctl, active)
                            Game.RUN -> NinjaRun(kit, ctl, active, partner)
                            Game.MEMORY -> MemoryDuel(kit, ctl, active, partner, sensei, goal)
                        }
                    }
                    HitFlash(ctl)
                    PopupLayer(ctl)
                    if (phase == 1) Countdown(count)
                    if (phase == 2 && ctl.reading && ctl.won == null) ReadCard(ctl)
                }
                else -> Result(game, ctl, again, onAgain = {
                    run++
                    left = seconds
                    phase = 1
                }) { onDone(ctl.won == true, ctl.points, ctl.starCount()) }
            }
        }
    }
}

@Composable
private fun Hud(game: Game, ctl: GameCtl, goal: Int, seconds: Int, left: Int) {
    val shown by androidx.compose.animation.core.animateIntAsState(ctl.points, tween(450), label = "points")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ctl.maxHearts > 0) {
            Text("❤️".repeat(ctl.hearts.coerceAtLeast(0)) + "🖤".repeat((ctl.maxHearts - ctl.hearts).coerceAtLeast(0)), fontSize = 15.sp)
            Spacer(Modifier.width(8.dp))
        }
        if (ctl.combo >= 2) ComboBadge(ctl)
        Spacer(Modifier.weight(1f))
        Text("%,d".format(shown), color = Gold, fontWeight = FontWeight.Black, fontSize = 18.sp)
        if (game != Game.MEMORY) {
            Spacer(Modifier.width(10.dp))
            Text("${game.emoji} ${ctl.solved}/$goal", color = Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        if (seconds > 0) {
            Spacer(Modifier.width(10.dp))
            Text("⏱ ${left}s", color = if (left <= 10) Bad else Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
    if (seconds > 0) Bar(left.toFloat() / seconds, if (left <= 10) Bad else Good, Modifier.padding(horizontal = 12.dp), height = 4.dp)
}

@Composable
private fun ComboBadge(ctl: GameCtl) {
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(ctl.combo) {
        pulse.snapTo(1.35f)
        pulse.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 500f))
    }
    val hot = ctl.mult >= 3
    Box(
        Modifier
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(if (hot) listOf(Color(0xFFFF5A1F), Color(0xFFFFB020)) else listOf(Color(0xFF6C4BD8), Color(0xFFB06BFF))))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text((if (hot) "🔥 " else "⚡ ") + "${ctl.combo} combo" + if (ctl.mult > 1) " ×${ctl.mult}" else "", color = Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp)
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
        Text("THE CLUE", color = Ink.copy(alpha = 0.55f), fontSize = 10.sp, fontWeight = FontWeight.Black, lineHeight = 12.sp)
        Text(c.clue, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp, maxLines = 4)
    }
}

/** Time to read a new clue before play goes on. Tap when you're ready. */
@Composable
private fun ReadCard(ctl: GameCtl) {
    val c = ctl.clue ?: return
    val prog = remember(ctl.askId) { Animatable(0f) }
    val enter = remember(ctl.askId) { Animatable(0f) }
    LaunchedEffect(ctl.askId) {
        launch { enter.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 300f)) }
        prog.animateTo(1f, tween(ctl.readMs.toInt(), easing = LinearEasing))
        ctl.reading = false
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { ctl.reading = false },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(20.dp)
                .graphicsLayer {
                    val s = 0.85f + 0.15f * enter.value
                    scaleX = s
                    scaleY = s
                    alpha = enter.value.coerceIn(0f, 1f)
                }
                .clip(RoundedCornerShape(20.dp))
                .background(Paper)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("📜 READ THE CLUE", color = Ink.copy(alpha = 0.6f), fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(10.dp))
            Text(c.clue, color = Ink, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Bar(prog.value, Gold, Modifier.fillMaxWidth(), height = 6.dp)
            Spacer(Modifier.height(8.dp))
            Text("Think of the term… tap when you're ready", color = Ink.copy(alpha = 0.5f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun HowTo(game: Game, goal: Int, seconds: Int, quick: Boolean, onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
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
        val what = when (game) {
            Game.MEMORY -> "$goal pairs · win more than the Sensei"
            else -> "Goal: $goal terms" + (if (seconds > 0) " in $seconds s" else "") + " · ${game.hearts} hearts"
        }
        Text(what, color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text("Every clue gives you time to read it first.", color = Faint, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        BigButton("▶ Start", onStart, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
    }
}

@Composable
private fun Countdown(n: Int) {
    val a = remember(n) { Animatable(0f) }
    LaunchedEffect(n) { a.animateTo(1f, tween(500)) }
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

/** A quick green or red wash when you score or slip. */
@Composable
private fun HitFlash(ctl: GameCtl) {
    val f = ctl.flash ?: return
    val a = remember(f.first) { Animatable(1f) }
    LaunchedEffect(f.first) { a.animateTo(0f, tween(380)) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = a.value * 0.3f }
            .background(Brush.radialGradient(listOf(Color.Transparent, if (f.second) Good else Bad))),
    )
}

/** "+300 ×2" rising out of the action. */
@Composable
private fun PopupLayer(ctl: GameCtl) {
    val p = ctl.popup ?: return
    val a = remember(p.at) { Animatable(0f) }
    LaunchedEffect(p.at) { a.animateTo(1f, tween(1000)) }
    if (a.value >= 1f) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .padding(top = 70.dp)
                .graphicsLayer {
                    translationY = -50f * density * a.value
                    alpha = (1f - a.value * a.value).coerceIn(0f, 1f)
                    val pop = if (a.value < 0.15f) 0.6f + a.value / 0.15f * 0.6f else 1.2f - (a.value - 0.15f) * 0.25f
                    scaleX = pop
                    scaleY = pop
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (p.label.isNotEmpty()) Outlined(p.label, Gold, 24)
            Outlined(p.text, if (p.good) Color.White else Bad, if (p.good) 30 else 24)
        }
    }
}

/** Big comic text with a dark outline, readable on anything. */
@Composable
private fun Outlined(text: String, color: Color, size: Int) {
    Box {
        Text(
            text, color = Color(0xFF1A0E22), fontWeight = FontWeight.Black, fontSize = size.sp,
            style = TextStyle(drawStyle = Stroke(width = size * 0.35f, join = androidx.compose.ui.graphics.StrokeJoin.Round)),
        )
        Text(text, color = color, fontWeight = FontWeight.Black, fontSize = size.sp)
    }
}

@Composable
private fun Result(game: Game, ctl: GameCtl, again: Boolean, onAgain: () -> Unit, onDone: () -> Unit) {
    val won = ctl.won == true
    val stars = ctl.starCount()
    val shown by androidx.compose.animation.core.animateIntAsState(ctl.points, tween(900), label = "total")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until 3) {
                val a = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    delay(250L + i * 280L)
                    if (i < stars) Sound.play(Sound.Fx.COIN, 0.7f, 1f + i * 0.15f)
                    a.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 380f))
                }
                Text(
                    if (i < stars) "⭐" else "☆", fontSize = 44.sp, color = if (i < stars) Gold else Faint,
                    modifier = Modifier.graphicsLayer {
                        scaleX = a.value
                        scaleY = a.value
                        rotationZ = (1 - a.value) * -40f
                    },
                )
            }
        }
        Text(
            when {
                stars == 3 -> "Flawless!"
                won -> "You win!"
                else -> "So close!"
            },
            color = if (won) Gold else Paper, fontWeight = FontWeight.Black, fontSize = 30.sp,
        )
        Text("%,d points".format(shown), color = Paper, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        val line = buildList {
            if (game != Game.MEMORY) add("${ctl.solved} terms recalled")
            if (ctl.bestCombo >= 2) add("best combo ${ctl.bestCombo}")
        }.joinToString(" · ")
        if (line.isNotEmpty()) Text(line, color = Soft, fontSize = 14.sp)
        if (ctl.review.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("📌 WORTH ANOTHER LOOK", color = Faint, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(6.dp))
            ctl.review.values.take(6).forEach { c ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(10.dp),
                ) {
                    Text(c.answer, color = termColor(c.answer), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(c.clue, color = Soft, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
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

private fun label(tm: TextMeasurer, s: String, maxW: Float, sp: Float, color: Color = Color.White, lines: Int = 3, weight: FontWeight = FontWeight.Bold): TextLayoutResult =
    tm.measure(
        text = s,
        style = TextStyle(color = color, fontSize = sp.sp, fontWeight = weight, textAlign = TextAlign.Center, lineHeight = (sp * 1.15f).sp),
        maxLines = lines,
        constraints = Constraints(maxWidth = maxW.roundToInt().coerceAtLeast(1)),
    )

private fun DrawScope.textAt(t: TextLayoutResult, c: Offset, alpha: Float = 1f) {
    drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - t.size.height / 2f), alpha = alpha)
}

private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val col: Color, val born: Long, val size: Float)

private fun MutableList<Spark>.burst(c: Offset, col: Color, n: Int = 14, speed: Float = 600f, size: Float = 5f) {
    val t = now()
    repeat(n) {
        val a = Random.nextFloat() * 6.283f
        val v = speed * (0.4f + Random.nextFloat() * 0.6f)
        add(Spark(c.x, c.y, cos(a) * v, sin(a) * v, if (it % 3 == 0) Color.White else col, t, size * (0.6f + Random.nextFloat() * 0.8f)))
    }
}

private fun MutableList<Spark>.step(dt: Float) {
    val t = now()
    removeAll { t - it.born > 650 }
    for (s in this) {
        s.x += s.vx * dt
        s.y += s.vy * dt
        s.vy += 900f * dt
        s.vx *= 0.98f
    }
}

private fun DrawScope.drawSparks(list: List<Spark>) {
    val t = now()
    for (s in list) {
        val k = ((t - s.born) / 650f).coerceIn(0f, 1f)
        drawCircle(s.col, s.size * density * (1 - k), Offset(s.x, s.y), alpha = 1 - k, blendMode = BlendMode.Plus)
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

private fun segDist(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l = dx * dx + dy * dy
    if (l < 1e-3f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

private fun easeOutBack(t: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1
    val x = t - 1
    return 1 + c3 * x * x * x + c1 * x * x
}

// ================================================================ Blade Spell

/** A piece of a term to slice: a few letters, and which word they're in. */
internal class Piece(val text: String, val word: Int)

/** A term cut into slice-sized pieces: short words whole, longer ones in 2–3 letter chunks. */
internal fun pieces(term: String): List<Piece> {
    val out = ArrayList<Piece>()
    val words = term.uppercase().split(Regex("[\\s\\-/]+")).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
    words.forEachIndexed { wi, w ->
        var i = 0
        while (i < w.length) {
            val left = w.length - i
            val n = when {
                left <= 3 -> left
                left == 4 -> 2
                else -> 3
            }
            out.add(Piece(w.substring(i, i + n), wi))
            i += n
        }
    }
    return out
}

private class Tile(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var rot: Float,
    val spin: Float,
    val r: Float,
    val text: String,
    val layout: TextLayoutResult,
) {
    var cut = 0L
    var good = false
}

@Composable
private fun BladeSpell(kit: GameKit, ctl: GameCtl, playing: Boolean) {
    val tm = rememberTextMeasurer(cacheSize = 48)
    val d = LocalDensity.current.density
    val pool = remember(kit) { kit.spellable() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val r = min(w, h) * 0.1f
        val tiles = remember { mutableListOf<Tile>() }
        val sparks = remember { mutableListOf<Spark>() }
        val trail = remember { mutableListOf<Pair<Offset, Long>>() }
        var parts by remember { mutableStateOf<List<Piece>>(emptyList()) }
        var k by remember { mutableIntStateOf(0) }
        var hint by remember { mutableIntStateOf(0) }
        var wrongHere by remember { mutableIntStateOf(0) }
        var idle by remember { mutableStateOf(0f) }
        var took by remember { mutableStateOf(0f) }
        var spawnIn by remember { mutableStateOf(0.2f) }
        var doneAt by remember { mutableLongStateOf(0L) }
        var revealAt by remember { mutableLongStateOf(0L) }
        var slowUntil by remember { mutableLongStateOf(0L) }
        var big by remember { mutableStateOf<TextLayoutResult?>(null) }
        fun next() {
            val c = pool.pick(ctl.clue)
            ctl.ask(c)
            parts = pieces(c.answer)
            k = 0
            hint = 0
            wrongHere = 0
            idle = 0f
            took = 0f
            doneAt = 0
            revealAt = 0
            big = null
            tiles.clear()
            spawnIn = 0.15f
        }
        LaunchedEffect(Unit) { if (parts.isEmpty()) next() }
        fun launchWave() {
            val c = ctl.clue ?: return
            val need = parts.getOrNull(k)?.text ?: return
            val texts = ArrayList<String>()
            if (tiles.none { it.cut == 0L && it.text == need && it.vy < 0 }) texts.add(need)
            val later = parts.drop(k + 1).map { it.text }.filter { it != need }
            val others = pool.decoys(c, 3).flatMap { pieces(it) }.map { it.text }.filter { it != need }
            val n = (2 + ctl.solved / 2).coerceAtMost(4)
            repeat(n) {
                val t = when {
                    later.isNotEmpty() && Random.nextFloat() < 0.45f -> later.random()
                    others.isNotEmpty() -> others.random()
                    else -> need.reversed().takeIf { it != need } ?: (need + need.first())
                }
                texts.add(t)
            }
            val order = texts.shuffled()
            order.forEachIndexed { i, t ->
                val x = w * (0.14f + 0.72f * (i + 0.5f) / order.size) + (Random.nextFloat() - 0.5f) * w * 0.06f
                val vy = -h * (1.28f + Random.nextFloat() * 0.18f)
                val vx = (w / 2 - x) * (0.1f + Random.nextFloat() * 0.25f)
                val lay = label(tm, t, r * 1.8f, if (t.length <= 2) 24f else 20f, Ink, 1, FontWeight.Black)
                tiles.add(Tile(x, h + r * 1.2f, vx, vy, (Random.nextFloat() - 0.5f) * 30f, (Random.nextFloat() - 0.5f) * 120f, r, t, lay))
            }
            spawnIn = 1.7f + Random.nextFloat() * 0.5f
        }
        val tick = frames(playing) { raw ->
            val dt = if (now() < slowUntil) raw * 0.25f else raw
            sparks.step(dt)
            val t = now()
            trail.removeAll { t - it.second > 170 }
            val g = h * 1.3f
            for (f in tiles) {
                f.vy += g * dt
                f.x += f.vx * dt
                f.y += f.vy * dt
                f.rot += f.spin * dt
            }
            tiles.removeAll { (it.y > h + it.r * 2 && it.vy > 0) || (it.cut > 0 && t - it.cut > 550) }
            if (doneAt > 0) {
                if (t - doneAt > 1300) next()
                return@frames
            }
            if (revealAt > 0) {
                if (t - revealAt > 2600) next()
                return@frames
            }
            idle += raw
            took += raw
            // Hints come in steps if you're stuck: first letters, then the right tile glows, then the answer.
            if (hint == 0 && (wrongHere >= 2 || idle > 9f)) {
                hint = 1
                ctl.hinted()
                Sound.play(Sound.Fx.CHARGE, 0.4f, 1.6f)
            } else if (hint == 1 && (wrongHere >= 4 || idle > 16f)) {
                hint = 2
                ctl.hinted()
                Sound.play(Sound.Fx.CHARGE, 0.4f, 1.9f)
            } else if (hint == 2 && idle > 26f) {
                revealAt = t
                ctl.clue?.let { ctl.slip(it, heart = false, label = "Here's the answer") }
                tiles.forEach { if (it.cut == 0L) it.cut = t }
            }
            spawnIn -= dt
            if (spawnIn <= 0f) launchWave()
        }
        fun slice(a: Offset, b: Offset) {
            val c = ctl.clue ?: return
            if (doneAt > 0 || revealAt > 0 || !playing) return
            for (f in tiles) {
                if (f.cut > 0) continue
                if (segDist(Offset(f.x, f.y), a, b) > f.r) continue
                f.cut = now()
                val need = parts.getOrNull(k)?.text
                if (f.text == need) {
                    f.good = true
                    k++
                    idle = 0f
                    sparks.burst(Offset(f.x, f.y), termColor(c.answer), 16)
                    Sound.play(Sound.Fx.SMASH, 0.45f, 1.1f + k * 0.06f)
                    ctl.bit(5)
                    if (k >= parts.size) {
                        doneAt = now()
                        slowUntil = doneAt + 550
                        sparks.burst(Offset(w / 2, h * 0.4f), Gold, 40, 900f, 7f)
                        big = label(tm, c.answer, w * 0.9f, 30f, termColor(c.answer), 2, FontWeight.Black)
                        val fast = took < parts.size * 2.6f
                        ctl.solve(c, hint, if (fast) 50 else 0, if (hint == 0) (if (fast) "LIGHTNING!" else "PERFECT!") else "")
                        tiles.forEach { o ->
                            if (o.cut == 0L) {
                                o.cut = now()
                                sparks.burst(Offset(o.x, o.y), Color.White, 6, 260f)
                            }
                        }
                        return
                    }
                } else {
                    wrongHere++
                    sparks.burst(Offset(f.x, f.y), Bad, 12)
                    ctl.slip(null)
                    return
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    detectDragGestures(
                        onDragStart = { p ->
                            trail.clear()
                            trail.add(p to now())
                        },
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
            val c = ctl.clue
            // The answer slots across the top: filled pieces, the one you're on, and hints.
            if (c != null && parts.isNotEmpty()) {
                val gap = 6f * d
                val wordGap = 14f * d
                val charW = 15f * d
                val widths = parts.map { it.text.length * charW + 12f * d }
                var total = widths.sum() + gap * (parts.size - 1)
                for (i in 1 until parts.size) if (parts[i].word != parts[i - 1].word) total += wordGap - gap
                val sc = min(1f, (w * 0.94f) / total)
                var x = (w - total * sc) / 2
                val y = 12f * d
                val sh = 34f * d * sc
                parts.forEachIndexed { i, p ->
                    if (i > 0) x += (if (p.word != parts[i - 1].word) wordGap else gap) * sc
                    val pw = widths[i] * sc
                    val filled = i < k || revealAt > 0
                    val current = i == k && doneAt == 0L && revealAt == 0L
                    val pulse = if (current) 0.5f + 0.5f * sin(now() / 160f) else 0f
                    drawRoundRect(
                        if (filled) Color.White.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.08f),
                        Offset(x, y), Size(pw, sh), CornerRadius(8f * d),
                    )
                    drawRoundRect(
                        if (current) Gold.copy(alpha = 0.6f + 0.4f * pulse) else Color.White.copy(alpha = 0.25f),
                        Offset(x, y), Size(pw, sh), CornerRadius(8f * d), style = Stroke((if (current) 2.5f else 1f) * d),
                    )
                    val txt = when {
                        filled -> p.text
                        hint >= 1 && (i == 0 || parts[i - 1].word != p.word) -> p.text.first() + "·".repeat(p.text.length - 1)
                        else -> "·".repeat(p.text.length)
                    }
                    val col = when {
                        revealAt > 0 && i >= k -> Bad
                        filled -> termColor(c.answer, light = true)
                        hint >= 1 && txt.first() != '·' -> Gold
                        else -> Color.White.copy(alpha = 0.5f)
                    }
                    textAt(label(tm, txt, pw + 20f, 17f * sc.coerceAtLeast(0.7f), col, 1, FontWeight.Black), Offset(x + pw / 2, y + sh / 2))
                    x += pw
                }
            }
            for (f in tiles) {
                val ctr = Offset(f.x, f.y)
                if (f.cut > 0) {
                    // Two halves flying apart.
                    val q = ((now() - f.cut) / 550f).coerceIn(0f, 1f)
                    val col = if (f.good) termColor(c?.answer ?: "") else Bad
                    for (sgn in listOf(-1f, 1f)) {
                        val o = Offset(ctr.x + sgn * f.r * 1.2f * q, ctr.y + f.r * q * q * 1.5f)
                        rotate(f.rot + sgn * 50f * q, o) {
                            drawRoundRect(col, Offset(o.x - f.r * 0.5f, o.y - f.r * 0.8f), Size(f.r, f.r * 1.6f), CornerRadius(f.r * 0.25f), alpha = 1 - q)
                        }
                    }
                    continue
                }
                val glow = hint >= 2 && f.text == parts.getOrNull(k)?.text
                if (glow) {
                    val gp = 0.6f + 0.4f * sin(now() / 120f)
                    drawCircle(Brush.radialGradient(listOf(Gold.copy(alpha = 0.8f * gp), Color.Transparent), ctr, f.r * 1.9f), f.r * 1.9f, ctr, blendMode = BlendMode.Plus)
                }
                rotate(f.rot, ctr) {
                    drawRoundRect(Color.Black.copy(alpha = 0.3f), Offset(f.x - f.r + 3 * d, f.y - f.r + 5 * d), Size(f.r * 2, f.r * 2), CornerRadius(f.r * 0.35f))
                    drawRoundRect(
                        Brush.verticalGradient(listOf(Color(0xFFFFF4D6), Color(0xFFEFCB85)), f.y - f.r, f.y + f.r),
                        Offset(f.x - f.r, f.y - f.r), Size(f.r * 2, f.r * 2), CornerRadius(f.r * 0.35f),
                    )
                    drawRoundRect(Color(0xFF7A4E1C), Offset(f.x - f.r, f.y - f.r), Size(f.r * 2, f.r * 2), CornerRadius(f.r * 0.35f), style = Stroke(2.5f * d))
                    drawRoundRect(Color.White.copy(alpha = 0.6f), Offset(f.x - f.r * 0.82f, f.y - f.r * 0.86f), Size(f.r * 1.64f, f.r * 0.3f), CornerRadius(f.r * 0.15f))
                    textAt(f.layout, ctr)
                }
            }
            // The blade's trail: a glowing streak.
            if (trail.size > 1) {
                val col = c?.let { termColor(it.answer) } ?: Color.White
                for (i in 1 until trail.size) {
                    val a = trail[i - 1].first
                    val b = trail[i].first
                    val q = i / trail.size.toFloat()
                    drawLine(col, a, b, 14 * d * q, cap = StrokeCap.Round, alpha = 0.35f * q, blendMode = BlendMode.Plus)
                    drawLine(Color.White, a, b, 5 * d * q, cap = StrokeCap.Round, alpha = 0.95f * q)
                }
            }
            drawSparks(sparks)
            // The finished term, big in the middle.
            val bl = big
            if (doneAt > 0 && bl != null) {
                val q = ((now() - doneAt) / 500f).coerceIn(0f, 1f)
                val s = easeOutBack(q)
                val ctr = Offset(w / 2, h * 0.45f)
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), ctr, w * 0.5f), w * 0.5f, ctr, blendMode = BlendMode.Plus)
                scale(s, s, ctr) { textAt(bl, ctr) }
            }
            if (revealAt > 0 && c != null) {
                textAt(label(tm, "The answer: ${c.answer}", w * 0.9f, 22f, termColor(c.answer), 2, FontWeight.Black), Offset(w / 2, h * 0.45f))
            }
        }
        if (playing && doneAt == 0L && revealAt == 0L && hint < 2) {
            Text(
                "💡 Hint", color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable {
                        hint++
                        ctl.hinted()
                        Sound.play(Sound.Fx.CHARGE, 0.4f, 1.6f + hint * 0.2f)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

// ================================================================ Ninja Run

private class Thing(var z: Float, val lane: Int, val kind: Int) { // 0 coin, 1 log (jump it), 2 banner (slide under)
    var done = false
}

private class Gate(val clue: Clue, val answers: List<String>, val right: Int, val full: List<TextLayoutResult>, val initials: List<TextLayoutResult>) {
    var z = 1f
    var committed: Boolean? = null
    var done = false
    var hitAt = 0L
    var good = false
}

/** Something to draw at a depth (far things first). */
private class Draw(val z: Float, val f: DrawScope.() -> Unit)

@Composable
private fun NinjaRun(kit: GameKit, ctl: GameCtl, playing: Boolean, partner: Pair<Species, Int>) {
    val tm = rememberTextMeasurer(cacheSize = 16)
    val d = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val horizon = h * 0.2f
        val base = h * 1.02f
        fun s(z: Float) = 1f / (1f + 5f * z)
        val s1 = s(1f)
        fun yAt(z: Float) = horizon + (base - horizon) * (s(z) - s1) / (1 - s1)
        val laneW = w * 0.29f
        fun xAt(z: Float, lane: Float) = w / 2 + (lane - 1f) * laneW * s(z) / s(0f)
        val meZ = 0.03f
        val things = remember { mutableListOf<Thing>() }
        val gates = remember { mutableListOf<Gate>() }
        val sparks = remember { mutableListOf<Spark>() }
        var lane by remember { mutableIntStateOf(1) }
        var laneX by remember { mutableStateOf(1f) }
        var jumpT by remember { mutableStateOf(-1f) }
        var slideT by remember { mutableStateOf(-1f) }
        var hurtAt by remember { mutableLongStateOf(0L) }
        var scroll by remember { mutableStateOf(0f) }
        var gateIn by remember { mutableStateOf(0.6f) }
        var thingIn by remember { mutableStateOf(0.8f) }
        var pending by remember { mutableStateOf(false) } // a clue is up and its gate hasn't come yet
        fun initials(a: String) = a.split(Regex("[\\s\\-]+")).filter { it.isNotBlank() }.joinToString(" ") { it.first().uppercaseChar() + "…" }
        fun newClue() {
            ctl.ask(kit.pick(ctl.clue))
            pending = true
            gateIn = 0.9f
        }
        fun spawnGate() {
            val c = ctl.clue ?: return
            val answers = (listOf(c.answer) + kit.decoys(c, 2)).shuffled()
            gates.add(
                Gate(
                    c, answers, answers.indexOf(c.answer),
                    answers.map { label(tm, it, laneW * 0.86f, 13f, Ink, 3, FontWeight.Black) },
                    answers.map { label(tm, initials(it), laneW * 0.86f, 18f, Ink, 1, FontWeight.Black) },
                ),
            )
            pending = false
        }
        LaunchedEffect(Unit) { if (ctl.clue == null) newClue() }
        val airborne = { jumpT >= 0f && sin((jumpT / 0.7f) * Math.PI.toFloat()) > 0.25f }
        val tick = frames(playing) { dt ->
            sparks.step(dt)
            val speed = 0.26f + ctl.solved * 0.02f
            scroll += dt * speed
            laneX += (lane - laneX) * min(1f, dt * 16f)
            if (jumpT >= 0f) {
                jumpT += dt
                if (jumpT > 0.7f) jumpT = -1f
            }
            if (slideT >= 0f) {
                slideT += dt
                if (slideT > 0.65f) slideT = -1f
            }
            val t = now()
            for (g in gates) {
                g.z -= speed * dt
                // When the words appear: were you already in the right lane?
                if (g.committed == null && g.z <= 0.5f) g.committed = lane == g.right
                if (!g.done && g.z <= meZ) {
                    g.done = true
                    g.hitAt = t
                    g.good = lane == g.right
                    val at = Offset(xAt(meZ, lane.toFloat()), yAt(meZ) - h * 0.2f)
                    if (g.good) {
                        val called = g.committed == true
                        sparks.burst(at, termColor(g.clue.answer), 30, 800f, 6f)
                        ctl.solve(g.clue, 0, if (called) 200 else 0, if (called) "CALLED IT!" else "")
                    } else {
                        sparks.burst(at, Bad, 20)
                        ctl.slip(g.clue, label = "Wrong door!")
                    }
                    if (ctl.won == null) newClue()
                }
            }
            gates.removeAll { it.z < -0.2f }
            for (o in things) {
                o.z -= speed * dt
                if (!o.done && o.z <= meZ && o.lane == lane) {
                    o.done = true
                    val at = Offset(xAt(meZ, lane.toFloat()), yAt(meZ) - h * 0.12f)
                    when (o.kind) {
                        0 -> {
                            ctl.bit(10)
                            sparks.burst(at, Gold, 8, 300f)
                            Sound.play(Sound.Fx.COIN, 0.5f, 1.3f)
                        }
                        1 -> if (!airborne() && t - hurtAt > 1000) {
                            hurtAt = t
                            ctl.slip(null, label = "Tripped!")
                        }
                        2 -> if (slideT < 0f && t - hurtAt > 1000) {
                            hurtAt = t
                            ctl.slip(null, label = "Bonk!")
                        }
                    }
                }
            }
            things.removeAll { it.z < -0.2f }
            // What comes down the path: a gate once you've read its clue, and coins and obstacles in between.
            if (pending) {
                gateIn -= dt
                if (gateIn <= 0f) spawnGate()
            }
            thingIn -= dt
            if (thingIn <= 0f) {
                val nearGate = gates.any { abs(it.z - 1f) < 0.3f } || (pending && gateIn < 0.5f)
                if (!nearGate) {
                    val r = Random.nextFloat()
                    when {
                        r < 0.45f -> {
                            val ln = Random.nextInt(3)
                            for (i in 0 until 4) things.add(Thing(1f + i * 0.05f, ln, 0))
                        }
                        r < 0.75f -> things.add(Thing(1f, Random.nextInt(3), 1))
                        else -> things.add(Thing(1f, Random.nextInt(3), 2))
                    }
                }
                thingIn = 0.9f + Random.nextFloat() * 0.7f
            }
        }
        val dragMin = 24f * d
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    var total = Offset.Zero
                    var used = false
                    detectDragGestures(
                        onDragStart = {
                            total = Offset.Zero
                            used = false
                        },
                    ) { change, amount ->
                        change.consume()
                        if (used) return@detectDragGestures
                        total += amount
                        if (hypot(total.x, total.y) > dragMin) {
                            used = true
                            if (abs(total.x) > abs(total.y)) {
                                lane = (lane + if (total.x > 0) 1 else -1).coerceIn(0, 2)
                                Sound.play(Sound.Fx.WHOOSH, 0.35f, 1.5f)
                            } else if (total.y < 0) {
                                if (jumpT < 0f) {
                                    jumpT = 0f
                                    slideT = -1f
                                    Sound.play(Sound.Fx.WHOOSH, 0.45f, 1.2f)
                                }
                            } else {
                                slideT = 0f
                                jumpT = -1f
                                Sound.play(Sound.Fx.WHOOSH, 0.4f, 0.9f)
                            }
                        }
                    }
                }
                .pointerInput(playing) {
                    if (!playing) return@pointerInput
                    detectTapGestures { p -> lane = (lane + if (p.x < size.width / 2f) -1 else 1).coerceIn(0, 2) }
                },
        ) {
            tick
            // Sky, sun and mountains.
            drawRect(Brush.verticalGradient(listOf(Color(0xFF2B1F4E), Color(0xFFB0507A), Color(0xFFFFB37A)), 0f, horizon * 1.1f), size = Size(w, horizon + 2))
            drawCircle(Color(0xFFFFE2A8).copy(alpha = 0.9f), h * 0.07f, Offset(w * 0.7f, horizon * 0.62f))
            val mtn = Path().apply {
                moveTo(0f, horizon)
                lineTo(w * 0.12f, horizon * 0.62f); lineTo(w * 0.27f, horizon * 0.9f); lineTo(w * 0.42f, horizon * 0.5f)
                lineTo(w * 0.6f, horizon * 0.86f); lineTo(w * 0.78f, horizon * 0.58f); lineTo(w, horizon * 0.84f); lineTo(w, horizon); close()
            }
            drawPath(mtn, Color(0xFF3A2752))
            // The ground on either side, and the stone path.
            drawRect(Brush.verticalGradient(listOf(Color(0xFF1F4A33), Color(0xFF0F2A1C)), horizon, h), Offset(0f, horizon), Size(w, h - horizon))
            val road = Path().apply {
                moveTo(xAt(1f, -0.5f), horizon); lineTo(xAt(1f, 2.5f), horizon)
                lineTo(xAt(-0.1f, 2.5f), yAt(-0.1f)); lineTo(xAt(-0.1f, -0.5f), yAt(-0.1f)); close()
            }
            drawPath(road, Brush.verticalGradient(listOf(Color(0xFF5B5468), Color(0xFF8E8496)), horizon, h))
            // Lane markings and stones, scrolling toward you.
            for (i in 0 until 14) {
                val z = (i - (scroll * 14f) % 1f) / 14f
                if (z < -0.05f || z > 1f) continue
                val z2 = (z + 0.025f).coerceAtMost(1f)
                for (ln in listOf(0.5f, 1.5f)) drawLine(Color.White.copy(alpha = 0.35f), Offset(xAt(z, ln), yAt(z)), Offset(xAt(z2, ln), yAt(z2)), 3f * d * s(z) / s(0f) + 1f)
                for (side in listOf(-0.75f, 2.75f)) {
                    // Lanterns along the sides.
                    val p = Offset(xAt(z, side), yAt(z))
                    val sz = s(z) / s(0f)
                    drawRect(Color(0xFF2A1A12), Offset(p.x - 2.5f * d * sz, p.y - 46 * d * sz), Size(5 * d * sz, 46 * d * sz))
                    drawCircle(Color(0xFFFFB35C), 9 * d * sz, Offset(p.x, p.y - 50 * d * sz))
                    drawCircle(Brush.radialGradient(listOf(Color(0x88FFB35C), Color.Transparent), Offset(p.x, p.y - 50 * d * sz), 26 * d * sz), 26 * d * sz, Offset(p.x, p.y - 50 * d * sz), blendMode = BlendMode.Plus)
                }
            }
            // Far things first.
            val list = ArrayList<Draw>()
            for (o in things) {
                if (o.z > 1.05f || (o.done && o.kind == 0)) continue
                list.add(Draw(o.z) {
                    val sz = s(o.z) / s(0f)
                    val p = Offset(xAt(o.z, o.lane.toFloat()), yAt(o.z))
                    when (o.kind) {
                        0 -> {
                            val spin = abs(cos(now() / 180f + o.z * 10f))
                            drawOval(Gold, Offset(p.x - 10 * d * sz * spin, p.y - 34 * d * sz), Size(20 * d * sz * spin + 1f, 20 * d * sz))
                            drawOval(Color(0xFFFFF1B0), Offset(p.x - 5 * d * sz * spin, p.y - 30 * d * sz), Size(10 * d * sz * spin + 1f, 6 * d * sz))
                        }
                        1 -> {
                            val lw = laneW * 0.82f * sz
                            drawRoundRect(Color(0xFF6B3F1F), Offset(p.x - lw / 2, p.y - 20 * d * sz), Size(lw, 20 * d * sz), CornerRadius(10 * d * sz))
                            drawCircle(Color(0xFFC08A55), 10 * d * sz, Offset(p.x - lw / 2 + 10 * d * sz, p.y - 10 * d * sz))
                            drawLine(Color(0xFF4A2A12), Offset(p.x - lw * 0.3f, p.y - 14 * d * sz), Offset(p.x + lw * 0.4f, p.y - 14 * d * sz), 2 * d * sz)
                        }
                        else -> {
                            val lw = laneW * 0.9f * sz
                            val top = p.y - 96 * d * sz
                            drawRect(Color(0xFF2A1A12), Offset(p.x - lw / 2, top), Size(4 * d * sz, 96 * d * sz))
                            drawRect(Color(0xFF2A1A12), Offset(p.x + lw / 2 - 4 * d * sz, top), Size(4 * d * sz, 96 * d * sz))
                            drawRect(Color(0xFFD7263D), Offset(p.x - lw / 2, top + 6 * d * sz), Size(lw, 34 * d * sz))
                            drawRect(Color(0xFFFFE3A8), Offset(p.x - lw / 2, top + 6 * d * sz), Size(lw, 4 * d * sz))
                        }
                    }
                })
            }
            for (g in gates) {
                if (g.z > 1.05f || g.z < -0.15f) continue
                list.add(Draw(g.z) {
                    val sz = s(g.z) / s(0f)
                    val y = yAt(g.z)
                    val pillarH = h * 0.5f * sz
                    val left = xAt(g.z, -0.5f)
                    val right = xAt(g.z, 2.5f)
                    val red = Color(0xFFD7263D)
                    val fade = if (g.done) (1f - (now() - g.hitAt) / 400f).coerceIn(0f, 1f) else 1f
                    // A torii gate across the path, with a door per lane.
                    for (x in listOf(left, xAt(g.z, 0.5f), xAt(g.z, 1.5f), right)) {
                        drawRect(red, Offset(x - 5 * d * sz, y - pillarH), Size(10 * d * sz, pillarH), alpha = fade)
                    }
                    drawRect(Color(0xFF1E1420), Offset(left - 18 * d * sz, y - pillarH - 14 * d * sz), Size(right - left + 36 * d * sz, 10 * d * sz), alpha = fade)
                    drawRect(red, Offset(left - 10 * d * sz, y - pillarH - 4 * d * sz), Size(right - left + 20 * d * sz, 9 * d * sz), alpha = fade)
                    for (i in 0 until 3) {
                        val cx = xAt(g.z, i.toFloat())
                        val pw = laneW * 0.9f * sz
                        val ph = 44f * d * sz
                        val py = y - pillarH * 0.62f
                        val good = g.done && i == g.right
                        val plate = if (good) Color(0xFFB8F5A8) else if (g.done && i == lane && !g.good) Color(0xFFFFA3A3) else Paper
                        drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(cx - pw / 2 + 3 * d * sz, py - ph / 2 + 4 * d * sz), Size(pw, ph), CornerRadius(8 * d * sz), alpha = fade)
                        drawRoundRect(plate, Offset(cx - pw / 2, py - ph / 2), Size(pw, ph), CornerRadius(8 * d * sz), alpha = fade)
                        drawRoundRect(Color(0xFF7A4E1C), Offset(cx - pw / 2, py - ph / 2), Size(pw, ph), CornerRadius(8 * d * sz), style = Stroke(2 * d * sz), alpha = fade)
                        scale(sz, sz, Offset(cx, py)) { textAt(g.initials[i], Offset(cx, py), fade) }
                    }
                })
            }
            list.sortByDescending { it.z }
            list.forEach { it.f(this) }
            // Lane signs for the next gate, big enough to read: first letters, then the words up close.
            gates.firstOrNull { !it.done || now() - it.hitAt < 700 }?.let { g ->
                val revealed = g.z <= 0.5f
                val appear = ((1f - g.z) / 0.15f).coerceIn(0f, 1f)
                val fade = if (g.done) (1f - (now() - g.hitAt) / 700f).coerceIn(0f, 1f) else appear
                val sy = h * 0.34f
                for (i in 0 until 3) {
                    val lay = if (revealed) g.full[i] else g.initials[i]
                    val cx = xAt(meZ, i.toFloat())
                    val pw = laneW * 0.92f
                    val ph = max(lay.size.height + 16f * d, 44f * d)
                    val mineNow = lane == i && !g.done
                    val plate = when {
                        g.done && i == g.right -> Color(0xFFB8F5A8)
                        g.done && i == lane && !g.good -> Color(0xFFFFA3A3)
                        else -> Paper
                    }
                    drawLine(Color(0xFF2A1A12), Offset(cx - pw * 0.3f, sy - ph / 2 - 14 * d), Offset(cx - pw * 0.3f, sy - ph / 2), 2 * d, alpha = fade)
                    drawLine(Color(0xFF2A1A12), Offset(cx + pw * 0.3f, sy - ph / 2 - 14 * d), Offset(cx + pw * 0.3f, sy - ph / 2), 2 * d, alpha = fade)
                    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(cx - pw / 2 + 3 * d, sy - ph / 2 + 4 * d), Size(pw, ph), CornerRadius(10 * d), alpha = fade)
                    drawRoundRect(plate, Offset(cx - pw / 2, sy - ph / 2), Size(pw, ph), CornerRadius(10 * d), alpha = fade)
                    drawRoundRect(
                        if (mineNow) Gold else Color(0xFF7A4E1C), Offset(cx - pw / 2, sy - ph / 2), Size(pw, ph), CornerRadius(10 * d),
                        style = Stroke((if (mineNow) 4f else 2f) * d), alpha = fade,
                    )
                    textAt(lay, Offset(cx, sy), fade)
                }
                if (!revealed && !g.done) {
                    textAt(label(tm, "Recall it, pick your lane early for ×3!", w * 0.9f, 12f, Gold, 1), Offset(w / 2, sy + 44 * d), fade)
                }
            }
            // Your shadow on the path.
            val me = Offset(xAt(meZ, laneX), yAt(meZ))
            drawOval(Color.Black.copy(alpha = 0.3f), Offset(me.x - laneW * 0.25f, me.y - 10 * d), Size(laneW * 0.5f, 14 * d))
            // Speed lines when the combo is hot.
            if (ctl.mult >= 2) {
                val rr = Random(now() / 60)
                repeat(10) {
                    val a = rr.nextFloat() * 6.283f
                    val c = Offset(w / 2, horizon)
                    val r0 = w * (0.45f + rr.nextFloat() * 0.2f)
                    drawLine(Color.White.copy(alpha = 0.18f * (ctl.mult - 1)), Offset(c.x + cos(a) * r0, c.y + sin(a) * r0 * 0.7f), Offset(c.x + cos(a) * w, c.y + sin(a) * w * 0.7f), 2 * d)
                }
            }
            drawSparks(sparks)
        }
        // Your partner, running.
        val box = laneW * 0.62f
        val boxDp = with(LocalDensity.current) { box.toDp() }
        val bob = abs(sin(tick / 90f)) * 6f * d
        val jumpH = if (jumpT >= 0f) sin((jumpT / 0.7f) * Math.PI.toFloat()) * h * 0.2f else 0f
        val sliding = slideT >= 0f
        val blink = now() - hurtAt < 1000 && (now() / 90) % 2 == 0L
        CreatureView(
            partner.first,
            Modifier
                .offset { IntOffset((xAt(meZ, laneX) - box / 2).roundToInt(), (yAt(meZ) - box * 0.95f - jumpH - (if (sliding) 0f else bob)).roundToInt()) }
                .size(boxDp)
                .graphicsLayer {
                    scaleY = if (sliding) 0.55f else 1f
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    alpha = if (blink) 0.35f else 1f
                    rotationZ = (lane - laneX) * -18f
                },
            stage = partner.second, cheerKey = ctl.solved, hitKey = ctl.flaws,
        )
    }
}

// ================================================================ Memory Flip Duel

private class MCard(val id: Int, val pair: Int, val term: Boolean, val text: String, val clue: Clue) {
    var up by mutableStateOf(false)
    var owner by mutableIntStateOf(0) // 0 nobody yet, 1 you, 2 the Sensei
}

@Composable
private fun MemoryDuel(kit: GameKit, ctl: GameCtl, playing: Boolean, partner: Pair<Species, Int>, foe: Species, pairs: Int) {
    val cards = remember {
        kit.deal(pairs).flatMapIndexed { i, c ->
            listOf(MCard(i * 2, i, true, c.answer, c), MCard(i * 2 + 1, i, false, c.clue.let { if (it.length > 90) it.take(88).substringBeforeLast(' ') + "…" else it }, c))
        }.shuffled()
    }
    var turn by remember { mutableIntStateOf(1) }
    val picked = remember { mutableStateListOf<MCard>() }
    var mine by remember { mutableIntStateOf(0) }
    var theirs by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var hitFoe by remember { mutableIntStateOf(0) }
    var hitMe by remember { mutableIntStateOf(0) }
    val known = remember { HashSet<Int>() }
    val scope = rememberCoroutineScope()
    // The Sensei remembers most of what it sees, not all of it.
    fun glimpse(c: MCard) {
        if (Random.nextFloat() < 0.6f) known.add(c.id)
    }
    fun finishIfDone() {
        if (cards.any { it.owner == 0 }) return
        ctl.stars = when {
            mine <= theirs -> if (mine == theirs) 1 else 0
            mine - theirs >= 4 -> 3
            mine - theirs >= 2 -> 2
            else -> 1
        }
        ctl.won = mine >= theirs
    }
    suspend fun resolve(by: Int): Boolean {
        val a = picked[0]
        val b = picked[1]
        busy = true
        delay(500)
        if (a.pair == b.pair) {
            a.owner = by
            b.owner = by
            if (by == 1) {
                mine++
                hitFoe++
                note = ""
                Sound.play(Sound.Fx.HIT)
                ctl.solve(a.clue, 0, label = "MATCH!")
            } else {
                theirs++
                hitMe++
                Sound.play(Sound.Fx.HIT, 0.8f, 0.8f)
                Sound.play(Sound.Fx.LAUGH, 0.5f)
            }
            picked.clear()
            busy = false
            finishIfDone()
            return true
        }
        if (by == 1) {
            val t = listOf(a, b).firstOrNull { it.term }
            val m = listOf(a, b).firstOrNull { !it.term }
            note = if (t != null && m != null) "✗ That meaning isn't ${t.text}" else "✗ Not a pair: a term goes with its meaning"
            ctl.slip(t?.clue, heart = false)
        }
        delay(if (by == 1) 1200 else 1400) // a moment to remember where they are
        a.up = false
        b.up = false
        picked.clear()
        busy = false
        return false
    }
    fun tap(c: MCard) {
        if (!playing || busy || turn != 1 || c.up || c.owner != 0 || picked.size >= 2) return
        c.up = true
        glimpse(c)
        picked.add(c)
        Sound.play(Sound.Fx.WHOOSH, 0.35f, 1.7f)
        if (picked.size == 2) scope.launch {
            if (!resolve(1) && ctl.won == null) turn = 2
        }
    }
    LaunchedEffect(turn, playing) {
        if (turn != 2 || !playing) return@LaunchedEffect
        while (turn == 2 && ctl.won == null) {
            delay(750)
            val open = cards.filter { it.owner == 0 }
            if (open.size < 2) break
            val pairKnown = open.filter { it.id in known }.groupBy { it.pair }.values.firstOrNull { it.size == 2 }
            val first = if (pairKnown != null && Random.nextFloat() < 0.85f) pairKnown[0] else (open.filter { it.id !in known }.ifEmpty { open }).random()
            first.up = true
            glimpse(first)
            picked.add(first)
            Sound.play(Sound.Fx.WHOOSH, 0.35f, 1.4f)
            delay(700)
            val mate = open.first { it !== first && it.pair == first.pair }
            val rest = open.filter { it !== first }
            val second = if (mate.id in known && Random.nextFloat() < 0.8f) mate else (rest.filter { it.id !in known }.ifEmpty { rest }).random()
            second.up = true
            glimpse(second)
            picked.add(second)
            Sound.play(Sound.Fx.WHOOSH, 0.35f, 1.4f)
            if (!resolve(2)) turn = 1
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CreatureView(foe, Modifier.size(54.dp), faceLeft = true, hitKey = hitFoe, cheerKey = hitMe)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text("Sensei · $theirs " + if (theirs == 1) "pair" else "pairs", color = Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (turn == 2) Text("thinking…", color = Bad, fontSize = 12.sp, modifier = Modifier.floaty())
            }
        }
        val cols = if (cards.size > 8) 3 else 2
        val rows = (cards.size + cols - 1) / cols
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in 0 until rows) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in 0 until cols) {
                        val card = cards.getOrNull(r * cols + c)
                        if (card == null) Spacer(Modifier.weight(1f)) else FlipCard(card, Modifier.weight(1f).fillMaxSize()) { tap(card) }
                    }
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = Bad, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            CreatureView(partner.first, Modifier.size(54.dp), stage = partner.second, hitKey = hitMe, cheerKey = hitFoe)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text("You · $mine " + if (mine == 1) "pair" else "pairs", color = Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                if (turn == 1 && ctl.won == null) Text("Your turn: flip two", color = Gold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun FlipCard(card: MCard, modifier: Modifier, onTap: () -> Unit) {
    val rot by androidx.compose.animation.core.animateFloatAsState(
        if (card.up || card.owner != 0) 180f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 260f), label = "flip",
    )
    val gone by androidx.compose.animation.core.animateFloatAsState(if (card.owner != 0) 1f else 0f, tween(500), label = "won")
    Box(
        modifier
            .graphicsLayer {
                rotationY = rot
                cameraDistance = 14f * density
                val s = 1f - 0.12f * gone
                scaleX = s
                scaleY = s
                alpha = 1f - 0.55f * gone
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (rot <= 90f) {
            // The back: a wave pattern and the dojo mark.
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.linearGradient(listOf(Color(0xFF3B2A6E), Color(0xFF1C1440)), Offset.Zero, Offset(size.width, size.height)))
                val r = size.minDimension * 0.18f
                var y = 0f
                var row = 0
                while (y < size.height + r) {
                    var x = if (row % 2 == 0) 0f else r
                    while (x < size.width + r) {
                        for (k in 3 downTo 1) drawArc(Color.White.copy(alpha = 0.06f * k), 180f, 180f, false, Offset(x - r * k / 3f, y - r * k / 3f), Size(r * 2 * k / 3f, r * 2 * k / 3f), style = Stroke(1.2f * density))
                        x += r * 2
                    }
                    y += r * 0.9f
                    row++
                }
                drawRoundRect(Gold.copy(alpha = 0.5f), Offset(4 * density, 4 * density), Size(size.width - 8 * density, size.height - 8 * density), CornerRadius(9 * density), style = Stroke(1.5f * density))
            }
            Text("修", color = Gold.copy(alpha = 0.8f), fontSize = 26.sp, fontWeight = FontWeight.Black)
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationY = 180f }
                    .background(if (card.term) Color(0xFF221A33) else Paper)
                    .border(2.dp, if (card.owner == 1) Good else if (card.owner == 2) Bad else if (card.term) termColor(card.text) else Color(0xFF7A4E1C), RoundedCornerShape(12.dp))
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (card.term) {
                    Text(card.text, color = termColor(card.text), fontWeight = FontWeight.Black, fontSize = 15.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                } else {
                    Text(card.text, color = Ink, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
                }
                if (card.owner != 0) Text(if (card.owner == 1) "🗡" else "👹", fontSize = 14.sp, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
    }
}
