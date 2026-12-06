package dev.shugyo.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.shugyo.data.Prefs
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Element
import dev.shugyo.game.Motion
import dev.shugyo.game.Sound
import dev.shugyo.game.Species
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// ================================================================ the fight (what screens drive)

/** Who is talking in the battle's text box. */
enum class Who { SYS, ME, FOE }

/** The kind of opponent, which decides what they say. */
enum class FoeKind { WILD, SENSEI, GATEKEEPER, SHIHAN }

internal sealed interface Act {
    data object Intro : Act
    data class Hit(
        val foeFrom: Int, val foeTo: Int, val label: String, val term: String, val level: Int,
        val special: Boolean, val spFrom: Int, val spTo: Int, val me: Int,
    ) : Act
    data class Miss(val meFrom: Int, val meTo: Int, val label: String, val term: String, val foe: Int, val sp: Int) : Act
    data class NewFoe(val foe: Int, val me: Int, val sp: Int, val line: String, val shiny: Boolean = false) : Act
    data class Charge(val sp: Int, val text: String) : Act
    data class Revive(val me: Int, val foe: Int, val sp: Int) : Act
    data class Block(val me: Int, val foe: Int, val sp: Int) : Act
    data class Line(val who: Who, val text: String) : Act
}

/**
 * A fight on the battle stage: your partner against a foe, like Germ Quest. A screen keeps one, calls
 * [intro] when it starts, [hit] for a right answer and [miss] for a wrong one, giving the HP after; the
 * stage plays the moves, the damage, the lines and the knockouts. HP is the screen's to decide.
 */
class Bout(
    partner: Pair<Species, Int>?,
    foe: Species,
    foeStage: Int,
    foeTitle: String,
    foeHp: Int,
    myHp: Int,
    val kind: FoeKind,
    foeMaxHp: Int = foeHp,
    myMaxHp: Int = myHp,
    /** Knocking this foe out befriends it instead (flashcards). */
    val befriends: Boolean = false,
) {
    /** Your partner (the first starter stands in if you haven't picked one). */
    val me: Pair<Species, Int> = partner ?: (Creatures.starters[0].species to 1)
    var foe by mutableStateOf(foe)
        private set
    var foeStage by mutableIntStateOf(foeStage)
        private set
    var foeTitle by mutableStateOf(foeTitle)
        private set
    var foeMax by mutableIntStateOf(foeMaxHp.coerceAtLeast(1))
        private set
    var foeHp by mutableIntStateOf(foeHp.coerceAtLeast(0))
        private set
    var myMax by mutableIntStateOf(myMaxHp.coerceAtLeast(1))
        private set
    var myHp by mutableIntStateOf(myHp.coerceAtLeast(0))
        private set
    /** The special meter: full at [SP_MAX], and the next right answer is the special move. */
    var sp by mutableIntStateOf(0)
        private set
    private var streak = 0
    /** Ten right in a row: the next foe to step in is shiny. */
    private var shinyNext = false
    var foeShiny by mutableStateOf(false)
        private set
    /** The special meter is full: the next right answer is the special move. */
    val specialReady get() = sp >= SP_MAX
    internal val acts = Channel<Act>(Channel.UNLIMITED)

    fun intro() {
        acts.trySend(Act.Intro)
    }

    /** A right answer: the foe drops to [to] HP. [strong] (a harder question) lands as super effective. */
    fun hit(to: Int, label: String = "", term: String = "", strong: Boolean = false) {
        val from = foeHp
        streak++
        if (streak % 10 == 0 && !shinyNext) {
            shinyNext = true
        }
        val special = sp >= SP_MAX
        val spFrom = sp
        sp = if (special) 0 else (sp + 1).coerceAtMost(SP_MAX)
        foeHp = to.coerceIn(0, foeMax)
        val level = when {
            special -> 3
            streak >= 6 -> 2
            streak >= 3 || strong -> 1
            else -> 0
        }
        acts.trySend(Act.Hit(from, foeHp, label.ifEmpty { "−${from - foeHp}" }, term, level, special, spFrom, sp, myHp))
        if (special) dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.SPECIAL)
        if (streak % 10 == 0) acts.trySend(Act.Line(Who.SYS, "✨ $streak in a row! Something shimmers nearby…"))
        if (from > 0 && foeHp == 0) {
            if (foeShiny) dev.shugyo.data.Bag.addShiny(foe.key, foe.name)
            if (befriends) {
                dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.BEFRIEND)
            } else {
                dev.shugyo.data.Bag.note(dev.shugyo.data.Bag.Ev.KO)
                dev.shugyo.data.Bag.earn(5)
            }
        }
    }

    /** A wrong answer, but a Guard Charm takes the hit. */
    fun block() {
        streak = 0
        acts.trySend(Act.Block(myHp, foeHp, sp))
    }

    /** A wrong answer: your partner drops to [to] HP. */
    fun miss(to: Int, label: String = "", term: String = "") {
        streak = 0
        val from = myHp
        myHp = to.coerceIn(0, myMax)
        acts.trySend(Act.Miss(from, myHp, label.ifEmpty { "−${from - myHp}" }, term, foeHp, sp))
    }

    /** The next opponent steps in ([line]: what the text box says, instead of the usual entrance). */
    fun newFoe(s: Species, hp: Int, stage: Int = foeStage, title: String = foeTitle, max: Int = hp, line: String = "") {
        foe = s
        foeStage = stage
        foeTitle = title
        foeMax = max.coerceAtLeast(1)
        foeHp = hp.coerceIn(0, foeMax)
        foeShiny = shinyNext
        shinyNext = false
        acts.trySend(Act.NewFoe(foeHp, myHp, sp, if (foeShiny) "✨ A shiny ${s.name} appeared!" else line, foeShiny))
    }

    /** Fills the special meter (a great explanation in Teach your partner). */
    fun charge() {
        sp = SP_MAX
        acts.trySend(Act.Charge(sp, "⚡ ${me.first.name}'s special meter is full!"))
    }

    /** Changes the label on the foe's nameplate. */
    fun retitle(title: String) {
        foeTitle = title
    }

    /** Your partner gets back up (an onigiri, a new round). */
    fun revive(to: Int = myMax) {
        myHp = to.coerceIn(0, myMax)
        acts.trySend(Act.Revive(myHp, foeHp, sp))
    }

    fun say(who: Who, text: String) {
        acts.trySend(Act.Line(who, text))
    }

    companion object {
        const val SP_MAX = 4
    }
}

// ================================================================ what everyone says

private object Lines {
    class Set(
        val intro: String,
        val boast: List<String>,
        val hurt: List<String>,
        val hurtTerm: List<String>,
        val taunt: List<String>,
        val tauntTerm: List<String>,
        val low: List<String>,
        val ko: List<String>,
    )

    val foe = mapOf(
        FoeKind.WILD to Set(
            "A wild {foe} appeared!",
            listOf("Think you know this chapter?", "Nobody gets past me without studying!", "I've been waiting for a challenger!", "Show me what you've got!"),
            listOf("Ow! You actually studied!", "That one stung!", "How did you know that?!", "Okay, okay, you're good."),
            listOf("You really know {t}!", "{t}?! You got it right?!", "Ugh, {t} was my best trick!"),
            listOf("Ha! Read that part again!", "Not quite, rookie!", "That one's coming back to haunt you!", "Missed me!"),
            listOf("{t} tripped you up!", "Mixed up {t}, huh?", "Brush up on {t}!"),
            listOf("I'm… running out of tricks…", "Maybe you did study…"),
            listOf("You… really know your stuff…", "I'll be back… after I study…"),
        ),
        FoeKind.SENSEI to Set(
            "{foe} wants to spar!",
            listOf("Show me what this lesson taught you.", "A good student answers without peeking.", "Ready? Let's see if it stuck."),
            listOf("Well struck!", "You were listening!", "Good form!", "That's the idea!"),
            listOf("Yes! That's {t}!", "You've got {t} down."),
            listOf("Not quite. Look at that step again.", "Close, but remember the lesson.", "Breathe, read, try again."),
            listOf("Think about {t} again.", "{t} is the key here."),
            listOf("You've learned well…", "Almost there, student!"),
            listOf("Splendid! This lesson is yours.", "I yield! Well trained."),
        ),
        FoeKind.GATEKEEPER to Set(
            "{foe} blocks the gate!",
            listOf("None pass without every key term.", "This section's secrets are mine to guard.", "Prove you know all of it."),
            listOf("Hmph! You know this section.", "A crack in my gate!", "Lucky… or did you study?"),
            listOf("You know {t}?!", "{t}… correct. Grr."),
            listOf("The gate holds!", "Wrong! That one comes back.", "Not good enough to pass!"),
            listOf("{t} isn't yours yet!", "Learn {t}, then return!"),
            listOf("My gate… is cracking…", "Just a few more… and you're through…"),
            listOf("The gate… is open…", "You may pass… this time."),
        ),
        FoeKind.SHIHAN to Set(
            "{foe} accepts your challenge!",
            listOf("An exam shows the truth of your training.", "Eighty percent, or you don't leave this hall.", "Every chapter. Every term. Begin."),
            listOf("Impressive.", "Your training shows.", "Hmph. Well answered."),
            listOf("You know {t} well.", "{t}. Correct."),
            listOf("Careless!", "The real exam won't forgive that.", "Focus!"),
            listOf("{t} escapes you.", "Review {t}."),
            listOf("You've… grown strong…", "Is this… your full power?"),
            listOf("You have surpassed me. You pass!", "Well done… student."),
        ),
    )

    // Your partner speaks English, with a little Japanese (meaning alongside).
    val brag = listOf("Studied every page!", "いくぞ！ (Let's go!)", "Too easy!", "That's the stuff!", "Knowledge is power!", "よし！ (Alright!)")
    val hurt = listOf("Ouch! Note to self: reread that.", "痛っ！ (Ouch!)", "I'll get that one next time.", "That one's coming back…")
    val worried = listOf("Running low… focus up!", "We need a clean hit!", "負けない！ (I won't lose!)")
    val special = listOf("Time to go all out!", "全力だ！ (Full power!)", "Special attack, charged!")
    val win = listOf("やった！ (We did it!)", "Another one down!", "Victory!")
    val back = listOf("I'm not done yet!", "まだまだ！ (Not over yet!)")

    private val specials = listOf(
        listOf("Foxfire Waltz", "Kitsune-bi Storm", "Nine-Tail Inferno"),
        listOf("Splash Spiral", "River Rush", "Tidal Trident"),
        listOf("Leaf Barrage", "Teapot Tempest", "Thousand Disguises"),
        listOf("Ember Roar", "Drake Blaze", "Crimson Meteor"),
        listOf("Shadow Claw Flurry", "Shuriken Rain", "Twin-Tail Phantom"),
        listOf("Pup Rush", "Gale Fang", "Guardian Quake"),
        listOf("Mochi Pound", "Moonbeam Mallet", "Full Moon Rising"),
        listOf("Chick Spark", "Falcon Dive", "Thunderstorm Wings"),
    )

    fun specialMove(stage: Int): String {
        val i = Prefs.current.partner.coerceIn(0, specials.size - 1)
        return specials[i][(stage - 1).coerceIn(0, 2)]
    }

    fun move(me: Species): String {
        val signature = Creatures.starters.getOrNull(Prefs.current.partner)?.move
        return listOfNotNull(signature, me.element.move).random()
    }

    fun fill(s: String, foe: String, term: String) = s.replace("{foe}", foe).replace("{t}", term)
}

// ================================================================ the stage

private val PlateInk = Color(0xFF22090F)
private val PlateLine = Color(0xFF2A0A12)
private val PlatePaper = Color(0xFFFFF8EC)
private val HpGreen = Color(0xFF2FD36B)

private class Shot(val kind: Int, val from: Offset, val to: Offset, val c: Color, val born: Long, val ms: Int, val seed: Int)

private object K {
    const val ORB = 0
    const val BEAM = 1
    const val SLASH = 2
    const val BURST = 3
    const val RING = 4
    const val BUBBLE = 5
    const val LEAF = 6
    const val BOLT = 7
    const val ROCK = 8
    const val PETAL = 9
    const val SHARD = 10
    const val HAZE = 11
    const val FLAME = 12
    const val SHIELD = 13
}

private class FloatText(val id: Long, val text: String, val color: Color, val at: Offset, val big: Boolean)

/** What the stage is showing right now (the fight's numbers trail the [Bout] while moves play). */
private class StageState(b: Bout) {
    var shownFoe by mutableIntStateOf(b.foeHp)
    var shownMe by mutableIntStateOf(b.myHp)
    var shownSp by mutableIntStateOf(b.sp)
    var foeDown by mutableStateOf(b.foeHp == 0)
    var meDown by mutableStateOf(b.myHp == 0)
    var meAtk by mutableIntStateOf(0)
    var meHit by mutableIntStateOf(0)
    var meCheer by mutableIntStateOf(0)
    var foeAtk by mutableIntStateOf(0)
    var foeHit by mutableIntStateOf(0)
    var foeCheer by mutableIntStateOf(0)
    var who by mutableStateOf(Who.SYS)
    var text by mutableStateOf("")
    var lineId by mutableIntStateOf(0)
    var meEmote by mutableStateOf<Pair<Long, String>?>(null)
    var foeEmote by mutableStateOf<Pair<Long, String>?>(null)
    val shots = mutableStateListOf<Shot>()
    val texts = mutableStateListOf<FloatText>()
    var vs by mutableIntStateOf(0)
    var cut by mutableStateOf<Pair<Long, String>?>(null)
    var flashColor by mutableStateOf(Color.White)
    val flash = Animatable(0f)
    val shakeX = Animatable(0f)
    val meIn = Animatable(0f)
    val foeIn = Animatable(0f)
    private var ids = 0L

    fun say(w: Who, t: String) {
        who = w
        text = t
        lineId++
    }

    fun emote(me: Boolean, e: String) {
        val v = SystemClock.uptimeMillis() to e
        if (me) meEmote = v else foeEmote = v
    }

    fun float(t: String, c: Color, at: Offset, big: Boolean = false) {
        texts.add(FloatText(ids++, t, c, at, big))
    }
}

/** Where things stand on a stage of [w]×[h] pixels. */
private class Geo(val w: Float, val h: Float, val foeBox: Float, val meBox: Float, val foeX: Float, val foeY: Float, val meX: Float, val meY: Float, val px: Float) {
    val foe get() = Offset(foeX + foeBox / 2, foeY + foeBox * 0.55f)
    val me get() = Offset(meX + meBox / 2, meY + meBox * 0.55f)
}

/**
 * The battle stage: the foe on its platform at the top right with its nameplate, your partner at the
 * bottom left with HP and the special meter, a text box along the bottom, and every move played out
 * between them. [height] 220dp fits above a question on a phone.
 */
@Composable
fun BattleStage(bout: Bout, modifier: Modifier = Modifier, height: Dp = 220.dp) {
    val s = remember(bout) { StageState(bout) }
    val lively = Motion.lively
    androidx.compose.runtime.DisposableEffect(Unit) {
        Sound.battleStart(Sound.trackFor(bout.kind.name, bout.befriends))
        onDispose { Sound.battleEnd() }
    }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        val px = with(androidx.compose.ui.platform.LocalDensity.current) { 1.dp.toPx() }
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Like the games: the foe top right with its plate top left; your partner bottom left with its
        // plate bottom right, just above the text box. Sized so no plate covers a creature.
        val foeBox = min(h * 0.38f, w * 0.27f)
        val meBox = min(h * 0.44f, w * 0.3f)
        val tbox = 54f * px
        val geo = Geo(
            w, h, foeBox, meBox,
            foeX = w - foeBox - 16f * px, foeY = 2f * px,
            meX = 12f * px, meY = h - tbox - 2f * px - meBox,
            px = px,
        )

        // Plays each thing that happens; a new one cuts the last one short (its numbers snap into place).
        val where = androidx.compose.runtime.rememberUpdatedState(geo)
        LaunchedEffect(bout) {
            var job: Job? = null
            for (act in bout.acts) {
                job?.cancel()
                job = launch { s.play(act, bout, where.value, Motion.lively) }
            }
        }

        val meName = bout.me.first.name
        val foe = bout.foe
        val theme = dev.shugyo.data.Bag.state.collectAsState().value.theme
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = s.shakeX.value * 9f * px }
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(sky(theme, foe.element, bout.me.first.element))),
        ) {
            // Scenery, sky glow and the two platforms.
            Canvas(Modifier.fillMaxSize()) {
                scenery(theme)
                drawCircle(
                    Brush.radialGradient(listOf(foe.element.main.copy(alpha = 0.28f), Color.Transparent), Offset(w * 0.78f, h * 0.12f), w * 0.6f),
                    w * 0.6f, Offset(w * 0.78f, h * 0.12f),
                )
                pad(Offset(geo.foe.x, geo.foeY + foeBox * 0.93f), foeBox * 1.45f, foeBox * 0.24f, foe.element)
                pad(Offset(geo.me.x, geo.meY + meBox * 0.93f), meBox * 1.5f, meBox * 0.26f, bout.me.first.element)
            }
            // The foe.
            Box(
                Modifier
                    .offset { IntOffset((geo.foeX + s.foeIn.value * w * 0.7f).roundToInt(), geo.foeY.roundToInt()) }
                    .size(with(androidx.compose.ui.platform.LocalDensity.current) { foeBox.toDp() }),
            ) {
                CreatureView(
                    foe, Modifier.fillMaxSize(), stage = bout.foeStage, faceLeft = true,
                    hitKey = s.foeHit, attackKey = s.foeAtk, cheerKey = s.foeCheer, fainted = s.foeDown, shiny = bout.foeShiny,
                )
                Emote(s.foeEmote, Modifier.align(Alignment.TopStart))
            }
            // Your partner.
            Box(
                Modifier
                    .offset { IntOffset((geo.meX + s.meIn.value * w * 0.7f).roundToInt(), geo.meY.roundToInt()) }
                    .size(with(androidx.compose.ui.platform.LocalDensity.current) { meBox.toDp() }),
            ) {
                CreatureView(
                    bout.me.first, Modifier.fillMaxSize(), stage = bout.me.second,
                    hitKey = s.meHit, attackKey = s.meAtk, cheerKey = s.meCheer, fainted = s.meDown,
                )
                Emote(s.meEmote, Modifier.align(Alignment.TopEnd))
            }
            // Nameplates.
            Plate(
                foe.name, bout.foeTitle.ifEmpty { foe.element.emoji + " " + foe.element.label }, s.shownFoe, bout.foeMax, null,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .widthIn(max = 220.dp)
                    .fillMaxWidth(0.47f),
            )
            Plate(
                meName, "Lv ${dev.shugyo.data.Stats.level(Prefs.current.xp)}", s.shownMe, bout.myMax, s.shownSp,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 60.dp)
                    .widthIn(max = 210.dp)
                    .fillMaxWidth(0.47f),
                square = true,
            )
            // Moves in flight.
            ShotLayer(s)
            for (t in s.texts) androidx.compose.runtime.key(t.id) { FloatUp(t, s) }
            // Flash.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = s.flash.value }
                    .background(s.flashColor.copy(alpha = 0.7f)),
            )
            TextBox(
                s, meName, foe.name, bout.me.first.element.dark, foe.element.dark,
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(8.dp),
            )
            if (lively) {
                CutIn(s, bout)
                VsSplash(s, bout)
            }
        }
    }
}

private fun lerpC(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)

/** The sky for a stage theme (bought in the shop); the Dojo takes its colours from the two fighters. */
private fun sky(theme: String, foe: Element, me: Element): List<Color> = when (theme) {
    "sakura" -> listOf(Color(0xFFF7B6C8), Color(0xFFB5577A), Color(0xFF3A1626))
    "night" -> listOf(Color(0xFF0B1540), Color(0xFF1E2C5E), Color(0xFF0A0F24))
    "sea" -> listOf(Color(0xFF7FD3F5), Color(0xFF2E86C1), Color(0xFF0F3D63))
    "volcano" -> listOf(Color(0xFF2A0606), Color(0xFF8A2A10), Color(0xFF2A0A05))
    "shrine" -> listOf(Color(0xFFF6B26B), Color(0xFFC2452D), Color(0xFF3A1410))
    else -> listOf(lerpC(foe.dark, Ink, 0.35f), lerpC(Card, foe.dark, 0.25f), lerpC(me.dark, Ink, 0.5f))
}

/** A theme's backdrop: blossoms, a moon and stars, the sea, a volcano, a torii gate. */
private fun DrawScope.scenery(theme: String) {
    val w = size.width
    val h = size.height
    val r = Random(theme.hashCode())
    when (theme) {
        "sakura" -> {
            drawCircle(Color(0xFFFFD1DC).copy(alpha = 0.55f), w * 0.16f, Offset(w * 0.08f, h * 0.02f))
            drawCircle(Color(0xFFFFC1D0).copy(alpha = 0.45f), w * 0.12f, Offset(w * 0.24f, -h * 0.02f))
            repeat(18) {
                val c = Offset(r.nextFloat() * w, r.nextFloat() * h * 0.8f)
                rotate(r.nextFloat() * 180f, c) { drawOval(Color(0xFFFFE4EC), Offset(c.x - 5 * density, c.y - 2.5f * density), Size(10 * density, 5 * density), alpha = 0.75f) }
            }
        }
        "night" -> {
            repeat(30) { drawCircle(Color.White, (0.8f + r.nextFloat() * 1.4f) * density, Offset(r.nextFloat() * w, r.nextFloat() * h * 0.7f), alpha = 0.4f + r.nextFloat() * 0.5f) }
            val m = Offset(w * 0.5f, h * 0.2f)
            drawCircle(Brush.radialGradient(listOf(Color(0x66FFF6D5), Color.Transparent), m, h * 0.4f), h * 0.4f, m)
            drawCircle(Color(0xFFFFF3C4), h * 0.11f, m)
        }
        "sea" -> {
            drawRect(Color(0xFF1B6FA8).copy(alpha = 0.6f), Offset(0f, h * 0.48f), Size(w, h * 0.52f))
            repeat(6) { i ->
                val y = h * (0.52f + i * 0.07f)
                drawLine(Color.White.copy(alpha = 0.25f), Offset(r.nextFloat() * w * 0.4f, y), Offset(w * (0.5f + r.nextFloat() * 0.5f), y), 2 * density)
            }
            drawCircle(Color(0xFFFFF4C2).copy(alpha = 0.9f), h * 0.09f, Offset(w * 0.5f, h * 0.16f))
        }
        "volcano" -> {
            val p = Path().apply {
                moveTo(w * 0.22f, h * 0.62f); lineTo(w * 0.42f, h * 0.16f); lineTo(w * 0.52f, h * 0.16f); lineTo(w * 0.74f, h * 0.62f); close()
            }
            drawPath(p, Color(0xFF1A0606).copy(alpha = 0.85f))
            drawOval(Color(0xFFFF7A1A).copy(alpha = 0.8f), Offset(w * 0.42f, h * 0.13f), Size(w * 0.1f, h * 0.06f))
            repeat(20) { drawCircle(if (it % 2 == 0) Color(0xFFFFB347) else Color(0xFFFF5A1F), (1 + r.nextFloat() * 2) * density, Offset(r.nextFloat() * w, r.nextFloat() * h), alpha = 0.6f) }
        }
        "shrine" -> {
            drawCircle(Color(0xFFFFE0A3).copy(alpha = 0.7f), h * 0.14f, Offset(w * 0.5f, h * 0.36f))
            val c = Color(0xFF3A0E0A).copy(alpha = 0.8f)
            val x0 = w * 0.36f
            val x1 = w * 0.64f
            val top = h * 0.12f
            drawRect(c, Offset(x0 - w * 0.04f, top), Size(x1 - x0 + w * 0.08f, h * 0.035f))
            drawRect(c, Offset(x0 - w * 0.01f, top + h * 0.09f), Size(x1 - x0 + w * 0.02f, h * 0.025f))
            drawRect(c, Offset(x0, top), Size(w * 0.02f, h * 0.55f))
            drawRect(c, Offset(x1 - w * 0.02f, top), Size(w * 0.02f, h * 0.55f))
        }
    }
}

private fun DrawScope.pad(c: Offset, w: Float, h: Float, e: Element) {
    drawOval(
        Brush.radialGradient(listOf(lerpC(e.main, Color.White, 0.25f).copy(alpha = 0.55f), e.dark.copy(alpha = 0.55f)), c, w / 2),
        Offset(c.x - w / 2, c.y - h / 2), Size(w, h),
    )
    drawOval(Color.White.copy(alpha = 0.12f), Offset(c.x - w / 2, c.y - h / 2), Size(w, h), style = Stroke(1.5f))
}

// ---------------------------------------------------------------- choreography

private suspend fun StageState.play(act: Act, b: Bout, g: Geo, lively: Boolean): Unit = coroutineScope {
    val foeName = b.foe.name
    val meName = b.me.first.name
    val set = Lines.foe.getValue(b.kind)
    fun now() = SystemClock.uptimeMillis()
    suspend fun wait(ms: Long) = delay(if (lively) ms else ms / 3)

    when (act) {
        is Act.Intro -> {
            shownFoe = b.foeHp
            shownMe = b.myHp
            shownSp = b.sp
            foeDown = b.foeHp == 0
            meDown = b.myHp == 0
            if (lively) {
                vs++
                meIn.snapTo(-1f)
                foeIn.snapTo(1f)
                launch {
                    delay(300)
                    Sound.play(Sound.Fx.VS)
                }
                delay(1500)
                launch { meIn.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f)) }
                launch {
                    delay(160)
                    foeIn.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f))
                }
            }
            say(Who.SYS, Lines.fill(set.intro, foeName, ""))
            wait(1100)
            emote(false, "❗")
            foeCheer++
            say(Who.FOE, set.boast.random())
            wait(2000)
            emote(true, "💢")
            wait(600)
            say(Who.SYS, "What will $meName do? Answer to attack!")
        }

        is Act.Hit -> {
            shownSp = act.spFrom
            shownMe = act.me
            if (act.foeFrom == 0) {
                // Already beaten: bonus points.
                foeDown = true
                shownFoe = 0
                meCheer++
                emote(true, "✨")
                say(Who.ME, listOf("Bonus points!", "Grade going up!", "まだまだ！ (Still going!)").random())
                return@coroutineScope
            }
            foeDown = false
            shownFoe = act.foeFrom
            if (meDown) {
                meDown = false
                emote(true, "❤️")
                say(Who.ME, Lines.back.random())
                wait(700)
            }
            val from = g.me
            val to = g.foe
            if (act.special) {
                emote(true, "❗")
                say(Who.ME, Lines.special.random())
                wait(500)
                val name = Lines.specialMove(b.me.second)
                if (lively) cut = now() to name
                Sound.play(Sound.Fx.SPECIAL)
                say(Who.SYS, "$meName unleashed $name!")
                wait(1400)
                meAtk++
                repeat(3) { r ->
                    volley(b.me.first.element, from, to, now() + r * 200L, g.px).let { shots.addAll(it.first) }
                }
                shots.add(Shot(K.BEAM, from, to, b.me.first.element.main, now() + 350, 460, 0))
                wait(900)
            } else {
                say(Who.SYS, "$meName used ${Lines.move(b.me.first)}!")
                meAtk++
                wait(150)
                val (v, travel) = volley(b.me.first.element, from, to, now(), g.px)
                shots.addAll(v)
                wait(travel.toLong())
            }
            // Impact.
            val e = b.me.first.element
            shots.add(Shot(K.RING, to, to, e.main, now(), 440, act.level))
            shots.add(Shot(K.BURST, to, to, e.main, now(), 520, act.level))
            if (e == Element.EMBER) shots.add(Shot(K.FLAME, to, to, e.main, now(), 800, 0))
            foeHit++
            Sound.play(if (act.level >= 2) Sound.Fx.CRIT else Sound.Fx.HIT)
            shownFoe = act.foeTo
            shownSp = act.spTo
            emote(false, if (act.level >= 2) "💀" else "💢")
            float(act.label, if (act.level > 0) Gold else Color.White, Offset(to.x, to.y - 30 * g.px), act.level > 0)
            launch { flashOnce(Color.White) }
            launch { shakeOnce(act.level >= 2) }
            when (act.level) {
                3 -> {
                    float("SPECIAL!", Gold, Offset(to.x - 10 * g.px, to.y - 70 * g.px), true)
                    say(Who.SYS, "It's devastating!")
                }
                2 -> {
                    float("CRITICAL!", Gold, Offset(to.x - 10 * g.px, to.y - 70 * g.px), true)
                    say(Who.SYS, "A critical hit!")
                }
                1 -> {
                    float("SUPER!", Color(0xFFFFD84D), Offset(to.x - 10 * g.px, to.y - 70 * g.px), true)
                    say(Who.SYS, "It's super effective!")
                }
            }
            wait(if (act.level > 0) 1000 else 700)
            if (act.foeTo == 0 && b.befriends) {
                // Befriended, not beaten.
                emote(false, "❤️")
                foeCheer++
                meCheer++
                Sound.play(Sound.Fx.WIN)
                say(Who.SYS, "$foeName's bond is full! 🤝")
                wait(1200)
                emote(true, "✨")
                say(Who.ME, listOf("A new friend!", "友達だ！ (We're friends!)", "Welcome to the team!").random())
                return@coroutineScope
            }
            if (act.foeTo == 0) {
                say(Who.FOE, set.ko.random())
                emote(false, "💫")
                wait(1000)
                foeDown = true
                Sound.play(Sound.Fx.KO)
                say(Who.SYS, "$foeName fainted!")
                wait(1000)
                Sound.play(Sound.Fx.WIN)
                meCheer++
                emote(true, "✨")
                say(Who.ME, Lines.win.random())
                return@coroutineScope
            }
            val low = act.foeTo * 10 <= b.foeMax * 3
            val line = if (act.term.isNotBlank() && Random.nextInt(3) > 0) set.hurtTerm.random() else if (low) set.low.random() else set.hurt.random()
            say(Who.FOE, Lines.fill(line, foeName, act.term))
            if (low) emote(false, "💦")
            wait(500)
            meCheer++
            emote(true, "✨")
            wait(1100)
            if (Random.nextInt(10) < 4) say(Who.ME, Lines.brag.random())
        }

        is Act.Miss -> {
            shownFoe = act.foe
            foeDown = act.foe == 0
            shownSp = act.sp
            shownMe = act.meFrom
            meDown = act.meFrom == 0
            val from = g.foe
            val to = g.me
            say(Who.SYS, "$foeName used ${b.foe.element.move}!")
            emote(false, "💢")
            foeAtk++
            wait(150)
            val (v, travel) = volley(b.foe.element, from, to, now(), g.px)
            shots.addAll(v)
            wait(travel.toLong())
            shots.add(Shot(K.RING, to, to, b.foe.element.main, now(), 440, 0))
            shots.add(Shot(K.SLASH, to, to, Color(0xFFFF8AA0), now(), 420, 0))
            meHit++
            Sound.play(Sound.Fx.HURT)
            shownMe = act.meTo
            float(act.label, Color(0xFFFF8AA0), Offset(to.x, to.y - 30 * g.px))
            launch { flashOnce(Color(0xFFFF3D5E)) }
            launch { shakeOnce(false) }
            wait(700)
            val taunt = if (act.term.isNotBlank() && Random.nextBoolean()) set.tauntTerm.random() else set.taunt.random()
            say(Who.FOE, Lines.fill(taunt, foeName, act.term))
            foeCheer++
            wait(1100)
            when {
                act.meTo == 0 -> {
                    meDown = true
                    Sound.play(Sound.Fx.KO, 0.8f)
                    emote(true, "💫")
                    say(Who.SYS, "$meName fainted!")
                }
                act.meTo * 10 <= b.myMax * 3 -> {
                    emote(true, "💦")
                    say(Who.ME, Lines.worried.random())
                }
                Random.nextBoolean() -> say(Who.ME, Lines.hurt.random())
            }
        }

        is Act.NewFoe -> {
            shownFoe = act.foe
            shownMe = act.me
            shownSp = act.sp
            foeDown = false
            if (act.shiny) Sound.play(Sound.Fx.LEVEL)
            if (lively) {
                foeIn.snapTo(1f)
                launch { foeIn.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 260f)) }
            }
            say(Who.SYS, act.line.ifEmpty { Lines.fill(set.intro, foeName, "") })
            wait(900)
            emote(false, "❗")
            foeCheer++
            if (act.line.isEmpty()) say(Who.FOE, set.boast.random())
        }

        is Act.Revive -> {
            shownFoe = act.foe
            shownSp = act.sp
            meDown = false
            shownMe = act.me
            meCheer++
            Sound.play(Sound.Fx.COIN)
            emote(true, "❤️")
            say(Who.SYS, "$meName is back on its feet!")
        }

        is Act.Block -> {
            shownFoe = act.foe
            shownSp = act.sp
            shownMe = act.me
            say(Who.SYS, "$foeName used ${b.foe.element.move}!")
            foeAtk++
            wait(150)
            val (v, travel) = volley(b.foe.element, g.foe, g.me, now(), g.px)
            shots.addAll(v)
            wait(travel.toLong())
            shots.add(Shot(K.SHIELD, g.me, g.me, Color(0xFF7FD1FF), now(), 900, 0))
            Sound.play(Sound.Fx.CHARGE)
            meCheer++
            emote(true, "🛡️")
            say(Who.SYS, "The Guard Charm blocked it! 🛡️")
            wait(1100)
            say(Who.FOE, listOf("A charm?! No fair!", "Blocked?!", "Grr… lucky charm…").random())
        }

        is Act.Charge -> {
            shownSp = act.sp
            Sound.play(Sound.Fx.CHARGE)
            meCheer++
            emote(true, "⚡")
            say(Who.SYS, act.text)
        }

        is Act.Line -> say(act.who, act.text)
    }
    Unit
}

private suspend fun StageState.flashOnce(c: Color) {
    flashColor = c
    flash.snapTo(0f)
    flash.animateTo(1f, tween(70))
    flash.animateTo(0f, tween(160))
}

private suspend fun StageState.shakeOnce(big: Boolean) {
    val a = if (big) 1.2f else 0.6f
    for (v in listOf(1f, -0.85f, 0.65f, -0.45f, 0.25f, 0f)) shakeX.animateTo(v * a, tween(45))
}

/** A move's projectiles for an element, from [f] to [t], and how long until they land. */
private fun volley(e: Element, f: Offset, t: Offset, at: Long, px: Float): Pair<List<Shot>, Int> {
    val c = e.main
    val seed = (at % 10_000).toInt()
    return when (e) {
        Element.EMBER -> listOf(Shot(K.ORB, f, t, c, at, 420, seed)) to 420
        Element.TIDE -> List(4) { Shot(K.BUBBLE, f, t, c, at + it * 70L, 500, seed + it) } to 640
        Element.LEAF -> List(4) { Shot(K.LEAF, f, t, c, at + it * 80L, 460, seed + it) } to 620
        Element.SPARK -> listOf(Shot(K.BOLT, f, t, c, at, 380, seed), Shot(K.BOLT, f, Offset(t.x + 8 * px, t.y), Color.White, at + 90, 300, seed + 1)) to 380
        Element.STONE -> List(3) { Shot(K.ROCK, f, Offset(t.x + (it - 1) * 18 * px, t.y), c, at + it * 110L, 480, seed + it) } to 600
        Element.MIST -> listOf(Shot(K.HAZE, f, t, c, at, 520, seed)) to 520
        Element.BLOOM -> List(6) { Shot(K.PETAL, f, t, c, at + it * 50L, 520, seed + it) } to 700
        Element.FROST -> List(3) { Shot(K.SHARD, f, Offset(t.x, t.y + (it - 1) * 12 * px), c, at + it * 70L, 360, seed + it) } to 500
    }
}

// ---------------------------------------------------------------- drawing the moves

@Composable
private fun ShotLayer(s: StageState) {
    val now = remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val busy = s.shots.isNotEmpty()
    LaunchedEffect(busy) {
        while (s.shots.isNotEmpty()) {
            withFrameMillis { }
            val t = SystemClock.uptimeMillis()
            now.longValue = t
            s.shots.removeAll { t - it.born > it.ms }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = now.longValue
        for (shot in s.shots) {
            val k = (t - shot.born).toFloat() / shot.ms
            if (k in 0f..1f) drawShot(shot, k)
        }
    }
}

private fun quad(a: Offset, m: Offset, b: Offset, k: Float): Offset {
    val u = 1 - k
    return Offset(u * u * a.x + 2 * u * k * m.x + k * k * b.x, u * u * a.y + 2 * u * k * m.y + k * k * b.y)
}

private fun DrawScope.drawShot(s: Shot, k: Float) {
    val d = density
    val f = s.from
    val t = s.to
    val mid = Offset((f.x + t.x) / 2, min(f.y, t.y) - 34 * d)
    val r = Random(s.seed)
    when (s.kind) {
        K.ORB -> {
            val e = k * k
            for (j in 5 downTo 1) {
                val kj = (e - j * 0.06f)
                if (kj > 0) drawCircle(s.c, 7 * d * (1 - j * 0.13f), quad(f, mid, t, kj), alpha = 0.45f * (1 - j / 6f))
            }
            val p = quad(f, mid, t, e)
            val rad = 10 * d * (0.7f + 0.45f * sin(k * PI.toFloat()))
            drawCircle(s.c.copy(alpha = 0.35f), rad * 2f, p)
            drawCircle(Brush.radialGradient(listOf(Color.White, s.c, s.c.copy(alpha = 0.6f)), p, rad), rad, p)
        }
        K.BEAM -> {
            val grow = (k / 0.45f).coerceAtMost(1f)
            val end = Offset(f.x + (t.x - f.x) * grow, f.y + (t.y - f.y) * grow)
            val wv = 12 * d * (if (k < 0.45f) 1f else 1f - (k - 0.45f) / 0.55f)
            drawLine(s.c.copy(alpha = 0.4f), f, end, wv * 2.2f, StrokeCap.Round)
            drawLine(s.c, f, end, wv, StrokeCap.Round)
            drawLine(Color.White, f, end, wv * 0.4f, StrokeCap.Round)
        }
        K.SLASH -> for (i in 0..2) {
            val ki = ((k - i * 0.15f) / 0.6f).coerceIn(0f, 1f)
            if (ki <= 0f) continue
            val len = 96 * d * ki
            val a = if (ki < 0.5f) 1f else 1f - (ki - 0.5f) * 2
            val y = t.y + (i - 1) * 16 * d
            rotate(-32f, Offset(t.x, y)) {
                drawLine(s.c, Offset(t.x - len / 2, y), Offset(t.x + len / 2, y), 7 * d, StrokeCap.Round, alpha = a)
                drawLine(Color.White, Offset(t.x - len / 2.6f, y), Offset(t.x + len / 2.6f, y), 2.5f * d, StrokeCap.Round, alpha = a)
            }
        }
        K.BURST -> {
            val n = if (s.seed >= 2) 22 else 14
            val e = 1 - (1 - k) * (1 - k)
            for (i in 0 until n) {
                val a = (i.toFloat() / n) * 2 * PI.toFloat() + r.nextFloat() * 0.4f
                val dist = (40 + r.nextFloat() * 34) * d * e
                val c = if (i % 3 == 0) Color.White else s.c
                drawCircle(c, 4.5f * d * (1 - k * 0.8f), Offset(t.x + cos(a) * dist, t.y + sin(a) * dist), alpha = 1 - k * 0.8f)
            }
        }
        K.RING -> {
            val big = s.seed >= 2
            drawCircle(s.c, 30 * d * (0.2f + (if (big) 2.6f else 1.7f) * k), t, alpha = 1 - k, style = Stroke(5 * d * (1 - k) + 0.5f))
            val sk = if (k < 0.4f) k / 0.4f else 1.05f
            val a = if (k < 0.4f) 1f else 1 - (k - 0.4f) / 0.6f
            rotate(30f * k, t) { drawPath(star(t, 30 * d * sk, 8), Color.White, alpha = a) }
            rotate(30f * k, t) { drawPath(star(t, 30 * d * sk, 8), s.c, alpha = a, style = Stroke(2.5f * d)) }
        }
        K.BUBBLE -> {
            val p0 = quad(f, mid, t, k)
            val p = Offset(p0.x + sin(k * 14 + s.seed) * 6 * d, p0.y)
            val rad = 8 * d * (if (k > 0.85f) 1 + (k - 0.85f) * 6 else 0.6f + k * 0.5f)
            val a = if (k > 0.85f) 1 - (k - 0.85f) / 0.15f else 1f
            drawCircle(s.c.copy(alpha = 0.25f * a), rad, p)
            drawCircle(Color.White, rad, p, alpha = a, style = Stroke(2 * d))
            drawCircle(Color.White, rad * 0.25f, Offset(p.x - rad * 0.35f, p.y - rad * 0.35f), alpha = 0.8f * a)
        }
        K.LEAF, K.PETAL -> {
            val m2 = Offset(mid.x + (r.nextFloat() - 0.5f) * 40 * d, mid.y - r.nextFloat() * 20 * d)
            val p = quad(f, m2, t, k)
            val leaf = s.kind == K.LEAF
            val c = if (leaf) s.c else lerpC(s.c, Color.White, 0.3f)
            rotate(k * 720f + s.seed * 40f, p) {
                drawOval(c, Offset(p.x - 8 * d, p.y - 4 * d), Size(16 * d, 8 * d))
                if (leaf) drawLine(lerpC(s.c, Color.Black, 0.35f), Offset(p.x - 7 * d, p.y), Offset(p.x + 7 * d, p.y), 1.2f * d)
            }
        }
        K.BOLT -> {
            if (((k * 12).toInt() % 2) == 1 && k > 0.2f) return
            val top = Offset(t.x + (r.nextFloat() - 0.5f) * 30 * d, -10f)
            val path = Path().apply {
                moveTo(top.x, top.y)
                for (i in 1..6) {
                    val y = top.y + (t.y - top.y) * i / 6f
                    val x = top.x + (t.x - top.x) * i / 6f + (if (i < 6) (r.nextFloat() - 0.5f) * 26 * d else 0f)
                    lineTo(x, y)
                }
            }
            drawPath(path, s.c.copy(alpha = 0.45f), style = Stroke(9 * d))
            drawPath(path, s.c, style = Stroke(4 * d))
            drawPath(path, Color.White, style = Stroke(1.6f * d))
        }
        K.ROCK -> {
            val fall = (k / 0.8f).coerceAtMost(1f)
            val y = -20 * d + (t.y + 10 * d) * fall * fall
            val squash = if (k > 0.8f) 1 - (k - 0.8f) * 2 else 1f
            val a = if (k > 0.85f) 1 - (k - 0.85f) / 0.15f else 1f
            val sz = 15 * d
            drawOval(s.c, Offset(t.x - sz, y - sz * squash), Size(sz * 2, sz * 2 * squash), alpha = a)
            drawOval(lerpC(s.c, Color.Black, 0.4f), Offset(t.x - sz, y - sz * squash), Size(sz * 2, sz * 2 * squash), alpha = a, style = Stroke(2.5f * d))
            drawCircle(Color.White, 3 * d, Offset(t.x - sz * 0.4f, y - sz * 0.4f * squash), alpha = 0.5f * a)
        }
        K.SHARD -> {
            val e = k * k
            val p = Offset(f.x + (t.x - f.x) * e, f.y + (t.y - f.y) * e)
            val ang = kotlin.math.atan2(t.y - f.y, t.x - f.x) * 180 / PI.toFloat()
            rotate(ang, p) {
                val path = Path().apply {
                    moveTo(p.x + 14 * d, p.y)
                    lineTo(p.x - 10 * d, p.y - 6 * d)
                    lineTo(p.x - 6 * d, p.y)
                    lineTo(p.x - 10 * d, p.y + 6 * d)
                    close()
                }
                drawPath(path, lerpC(s.c, Color.White, 0.35f))
                drawPath(path, Color.White, style = Stroke(1.5f * d))
            }
        }
        K.HAZE -> {
            val p = quad(f, mid, t, k)
            for (i in 0..2) {
                val o = Offset(p.x + cos(k * 9 + i * 2.1f) * 10 * d, p.y + sin(k * 9 + i * 2.1f) * 8 * d)
                drawCircle(s.c, (12 + i * 5) * d * (0.6f + k * 0.7f), o, alpha = 0.32f * (1 - k * 0.5f))
            }
        }
        K.SHIELD -> {
            val sc = if (k < 0.3f) k / 0.3f else 1f
            val a = if (k > 0.75f) 1 - (k - 0.75f) / 0.25f else 1f
            val rad = 58 * d * sc
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.7f * a), s.c.copy(alpha = 0.28f * a), s.c.copy(alpha = 0.12f * a)), Offset(t.x - rad * 0.3f, t.y - rad * 0.3f), rad * 1.4f), rad, t)
            drawCircle(Color(0xFFDFF6FF), rad, t, alpha = a, style = Stroke(3 * d))
        }
        K.FLAME -> for (i in 0 until 12) {
            val x = t.x + (r.nextFloat() - 0.5f) * 56 * d
            val rise = (30 + r.nextFloat() * 36) * d * k
            val c = if (i % 2 == 0) Color(0xFFFFD166) else s.c
            drawCircle(c, 5 * d * (1 - k), Offset(x, t.y - rise), alpha = 1 - k)
        }
    }
}

private fun star(c: Offset, r: Float, points: Int): Path = Path().apply {
    for (i in 0 until points * 2) {
        val rr = if (i % 2 == 0) r else r * 0.45f
        val a = i * PI.toFloat() / points - PI.toFloat() / 2
        val x = c.x + cos(a) * rr
        val y = c.y + sin(a) * rr
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

// ---------------------------------------------------------------- pieces

/** Sizes for the stage's game text that stay put when the phone's font size is turned up (the plates are tight). */
@Composable
private fun fsp(v: Float) = (v / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp

/** A Pokémon-style nameplate: name, a label, HP with a pale bar that drains behind it, and the special meter. */
@Composable
private fun Plate(name: String, sub: String, hp: Int, max: Int, sp: Int?, modifier: Modifier, square: Boolean = false) {
    val f = (hp.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f)
    val bar by animateFloatAsState(f, tween(350), label = "hp")
    val ghost by animateFloatAsState(f, tween(900, delayMillis = 450), label = "ghost")
    val color = when {
        f > 0.5f -> HpGreen
        f > 0.2f -> Gold
        else -> Color(0xFFFF3D5E)
    }
    val shape = if (square) RoundedCornerShape(4.dp, 12.dp, 4.dp, 12.dp) else RoundedCornerShape(12.dp, 4.dp, 12.dp, 4.dp)
    Column(
        modifier
            .zIndex(2f)
            .clip(shape)
            .background(PlatePaper)
            .border(2.dp, PlateLine, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name, color = PlateInk, fontWeight = FontWeight.Black, fontSize = fsp(13f), lineHeight = fsp(15f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                sub, color = Color(0xFF6B4E55), fontWeight = FontWeight.Bold, fontSize = fsp(10f), lineHeight = fsp(12f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 72.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge("HP", Color(0xFF3B2300), Color(0xFFFFC53D))
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xFF3A2A2E))
                    .border(1.dp, PlateLine, RoundedCornerShape(5.dp)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(ghost).background(Color.White))
                Box(Modifier.fillMaxHeight().fillMaxWidth(bar).clip(RoundedCornerShape(4.dp)).background(color))
            }
            if (sp != null) {
                Spacer(Modifier.width(4.dp))
                Text("$hp/$max", color = Color(0xFF6B4E55), fontWeight = FontWeight.Bold, fontSize = fsp(9.5f), lineHeight = fsp(11f))
            }
        }
        if (sp != null) {
            val ready = sp >= Bout.SP_MAX
            val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "sp").animateFloat(
                0.5f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(450), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse",
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge("SP", PlateLine, Color(0xFF7FD1FF))
                Spacer(Modifier.width(4.dp))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(Bout.SP_MAX) { i ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(6.dp)
                                .graphicsLayer { alpha = if (ready) pulse else 1f }
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    if (i < sp) Brush.horizontalGradient(listOf(Color(0xFF7FD1FF), Color(0xFFB46CFF)))
                                    else Brush.horizontalGradient(listOf(Color(0xFF3A2A2E), Color(0xFF3A2A2E))),
                                ),
                        )
                    }
                }
                if (ready) {
                    Spacer(Modifier.width(4.dp))
                    Text("READY", color = Color(0xFF8A4BE0), fontWeight = FontWeight.Black, fontSize = fsp(9f), lineHeight = fsp(10f))
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .height(13.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = FontWeight.Black, fontSize = fsp(8.5f), lineHeight = fsp(9f)) }
}

/** The text box: who's talking, and the words typing out. Tap to finish the line. */
@Composable
private fun TextBox(s: StageState, meName: String, foeName: String, meColor: Color, foeColor: Color, modifier: Modifier) {
    val full = if (s.who == Who.SYS) s.text else "“${s.text}”"
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(s.lineId) {
        shown = 0
        while (shown < full.length) {
            shown++
            if (s.who != Who.SYS && shown % 2 == 0 && full[shown - 1] != ' ') {
                Sound.play(if (s.who == Who.ME) Sound.Fx.BLIP_ME else Sound.Fx.BLIP_FOE, 0.45f)
            }
            delay(18)
        }
    }
    val settings by Prefs.settings.collectAsState()
    val muted = !settings.soundOn && !settings.musicOn
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(3.dp, PlateLine, RoundedCornerShape(12.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { shown = full.length }
                .padding(start = 12.dp, end = 44.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                full.take(shown), color = PlateInk, fontWeight = FontWeight.Bold, fontSize = fsp(13f), lineHeight = fsp(16f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        // Sound on/off, right in the battle.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 8.dp, end = 6.dp)
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFF6EDEF))
                .clickable {
                    Prefs.update { it.copy(soundOn = muted, musicOn = muted) }
                    Sound.syncMusic()
                },
            contentAlignment = Alignment.Center,
        ) { Text(if (muted) "🔇" else "🔊", fontSize = fsp(16f)) }
        if (s.who != Who.SYS && s.text.isNotEmpty()) {
            Text(
                if (s.who == Who.ME) meName else foeName,
                color = Color.White, fontWeight = FontWeight.Black, fontSize = fsp(10f), lineHeight = fsp(12f), maxLines = 1,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (s.who == Who.ME) lerpC(meColor, HpGreen, 0.35f) else foeColor)
                    .border(2.dp, PlateLine, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

/** A little reaction over a fighter's head: 💢 ✨ 💦 💫 ❗ ❤️ 💀. */
@Composable
private fun Emote(e: Pair<Long, String>?, modifier: Modifier) {
    if (e == null) return
    val a = remember(e.first) { Animatable(0f) }
    LaunchedEffect(e.first) { a.animateTo(1f, tween(1600, easing = LinearEasing)) }
    val v = a.value
    if (v >= 1f) return
    Text(
        e.second, fontSize = 24.sp,
        modifier = modifier
            .zIndex(3f)
            .graphicsLayer {
                val pop = (v / 0.14f).coerceAtMost(1f)
                val s = if (v < 0.14f) pop * 1.35f else if (v < 0.24f) 1.35f - (v - 0.14f) / 0.1f * 0.35f else 1f
                scaleX = s
                scaleY = s
                alpha = if (v > 0.82f) 1 - (v - 0.82f) / 0.18f else pop
                translationY = -v * 10.dp.toPx()
            },
    )
}

/** Damage numbers and battle words, rising and fading where they land. */
@Composable
private fun FloatUp(t: FloatText, s: StageState) {
    val a = remember(t.id) { Animatable(0f) }
    LaunchedEffect(t.id) {
        a.animateTo(1f, tween(if (t.big) 900 else 1000, easing = LinearEasing))
        s.texts.remove(t)
    }
    val v = a.value
    val half = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
    Text(
        t.text, color = t.color, fontWeight = FontWeight.Black, fontSize = if (t.big) 22.sp else 26.sp,
        style = TextStyle(shadow = Shadow(Color(0xCC000000), Offset(0f, 4f), 6f)),
        modifier = Modifier
            .zIndex(4f)
            .offset { IntOffset((t.at.x - half).roundToInt(), (t.at.y - half / 2).roundToInt()) }
            .graphicsLayer {
                val sc = if (v < 0.2f) 0.6f + v * 3f else 1.2f - (v - 0.2f) * 0.25f
                scaleX = sc
                scaleY = sc
                rotationZ = if (t.big) -8f else 0f
                translationY = -v * 46.dp.toPx()
                alpha = if (v > 0.7f) 1 - (v - 0.7f) / 0.3f else 1f
            },
    )
}

/** Before the first move: you on the left, the foe on the right, VS in the middle. */
@Composable
private fun VsSplash(s: StageState, b: Bout) {
    if (s.vs == 0) return
    val p = remember(s.vs) { Animatable(0f) }
    LaunchedEffect(s.vs) { p.animateTo(1f, tween(1700, easing = LinearEasing)) }
    val v = p.value
    if (v >= 1f) return
    val slide = (v / 0.19f).coerceAtMost(1f).let { 1 - (1 - it) * (1 - it) }
    val vsIn = ((v - 0.16f) / 0.18f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(10f)
            .graphicsLayer { alpha = if (v > 0.82f) 1 - (v - 0.82f) / 0.18f else 1f }
            .background(Color(0xFF1A0208)),
    ) {
        val left = GenericShape { size, _ ->
            moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width * 0.74f, size.height); lineTo(0f, size.height); close()
        }
        val right = GenericShape { size, _ ->
            moveTo(size.width * 0.26f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.6f)
                .graphicsLayer { translationX = -(1 - slide) * size.width }
                .clip(left)
                .background(Brush.verticalGradient(listOf(b.me.first.element.main, b.me.first.element.dark)))
                .padding(end = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CreatureView(b.me.first, Modifier.size(96.dp), stage = b.me.second, bob = false)
            Text(b.me.first.name, color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp, style = TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 3f), 2f)))
        }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(0.6f)
                .graphicsLayer { translationX = (1 - slide) * size.width }
                .clip(right)
                .background(Brush.verticalGradient(listOf(b.foe.element.main, b.foe.element.dark)))
                .padding(start = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CreatureView(b.foe, Modifier.size(96.dp), stage = b.foeStage, faceLeft = true, bob = false)
            Text(b.foe.name, color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 3f), 2f)))
            if (b.foeTitle.isNotEmpty()) Text(b.foeTitle, color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
        }
        Text(
            "VS", color = Color(0xFFFFD84D), fontWeight = FontWeight.Black, fontSize = 52.sp,
            style = TextStyle(shadow = Shadow(PlateLine, Offset(0f, 6f), 1f)),
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val sc = 4f - 3f * vsIn
                    scaleX = sc
                    scaleY = sc
                    rotationZ = -20f + 12f * vsIn
                    alpha = vsIn
                },
        )
    }
}

/** A special move: the screen dims and your partner's banner sweeps across with the move's name. */
@Composable
private fun CutIn(s: StageState, b: Bout) {
    val cut = s.cut ?: return
    val p = remember(cut.first) { Animatable(0f) }
    LaunchedEffect(cut.first) { p.animateTo(1f, tween(1400, easing = LinearEasing)) }
    val v = p.value
    if (v >= 1f) return
    val e = b.me.first.element
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(9f)
            .background(Color.Black.copy(alpha = 0.6f * (if (v < 0.15f) v / 0.15f else if (v > 0.85f) (1 - v) / 0.15f else 1f))),
        contentAlignment = Alignment.Center,
    ) {
        val x = when {
            v < 0.2f -> -1.05f + v / 0.2f * 1.05f
            v < 0.75f -> (v - 0.2f) / 0.55f * 0.04f
            else -> 0.04f + (v - 0.75f) / 0.25f * 1.1f
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .graphicsLayer {
                    translationX = x * size.width
                    scaleX = 1.15f
                    rotationZ = -6f
                }
                .background(Brush.horizontalGradient(listOf(e.dark, e.main, lerpC(e.light, Color.White, 0.2f))))
                .drawBehind {
                    drawLine(Color.White, Offset(0f, 0f), Offset(size.width, 0f), 4.dp.toPx())
                    drawLine(Color.White, Offset(0f, size.height), Offset(size.width, size.height), 4.dp.toPx())
                }
                .padding(start = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CreatureView(b.me.first, Modifier.size(72.dp), stage = b.me.second, bob = false)
            Spacer(Modifier.width(10.dp))
            Text(
                cut.second, color = Color.White, fontWeight = FontWeight.Black, fontSize = 24.sp, maxLines = 1,
                style = TextStyle(shadow = Shadow(Color(0x88000000), Offset(0f, 3f), 2f)),
            )
        }
    }
}

/** Your partner's special move at an evolution [stage] (for the evolution scene). */
internal fun specialMoveName(stage: Int): String = Lines.specialMove(stage)
