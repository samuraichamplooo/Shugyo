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
import androidx.compose.runtime.mutableFloatStateOf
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
        /** Right answers in a row. */
        val combo: Int = 0,
        val meStBefore: Status = Status.NONE, val meSt: Status = Status.NONE,
        val foeStBefore: Status = Status.NONE, val foeSt: Status = Status.NONE,
        /** The status this hit left on the foe. */
        val inflict: Status = Status.NONE,
        /** The status your partner shook off. */
        val cured: Status = Status.NONE,
        /** Your partner was asleep: this answer woke it up. */
        val woke: Boolean = false,
        /** HP your partner lost to poison or a burn this turn (your partner's HP before it: [meBefore]). */
        val chip: Int = 0, val meBefore: Int = me,
        /** Paralysis kept the special meter from filling. */
        val spBlocked: Boolean = false,
        /** Dazed: your partner hurt itself and lost a bit of the meter. */
        val confused: Boolean = false,
        /** The foe had a status: the hit charged the meter twice. */
        val open: Boolean = false,
    ) : Act
    data class Miss(
        val meFrom: Int, val meTo: Int, val label: String, val term: String, val foe: Int, val sp: Int,
        val turn: FoeTurn = FoeTurn.ATTACK,
        val inflict: Status = Status.NONE,
        val meStBefore: Status = Status.NONE, val meSt: Status = Status.NONE,
        val foeStBefore: Status = Status.NONE, val foeSt: Status = Status.NONE,
        /** Wrong answers in a row. */
        val misses: Int = 1,
        val heavy: Boolean = false,
        /** Asleep, your partner took double. */
        val sleepHit: Boolean = false,
        /** Dazed, your partner also hurt itself. */
        val dazedHit: Boolean = false,
        /** The foe's burn or poison weakened its attack. */
        val weakened: Boolean = false,
        /** Poison or a burn drained the special meter. */
        val drained: Boolean = false,
        val spFrom: Int = sp,
    ) : Act
    data class NewFoe(val foe: Int, val me: Int, val sp: Int, val line: String, val shiny: Boolean = false) : Act
    data class Charge(val sp: Int, val text: String) : Act
    data class Revive(val me: Int, val foe: Int, val sp: Int) : Act
    data class Block(val me: Int, val foe: Int, val sp: Int) : Act
    data class Line(val who: Who, val text: String) : Act
    /** Dazed: a right answer, but the attack misses (no damage this round). */
    data class Whiff(val foe: Int, val sp: Int, val me: Int, val text: String) : Act
    /** A Potion, a bonus question won, or an Antidote ([cure]). */
    data class Heal(val me: Int, val amount: Int, val cure: Boolean, val text: String) : Act
}

/**
 * A fight on the battle stage: your partner against a foe, like Germ Quest. A screen keeps one, calls
 * [intro] when it starts, [hit] for a right answer and [miss] (or [wrong]) for a wrong one; the stage plays
 * the moves, the damage, the statuses, the lines and the knockouts.
 *
 * HP: with [miss] the screen decides your partner's HP (lessons, trials and exams, where HP shows how many
 * misses you can still afford); with [wrong] the bout does, and misses in a row hit harder, a sleeping
 * partner takes double, poison and burns chip away, and a paralyzed or sleeping foe may not attack at all.
 * Statuses sap or boost the special meter everywhere.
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
    var meStatus by mutableStateOf(Status.NONE)
        private set
    var foeStatus by mutableStateOf(Status.NONE)
        private set
    private var meTurns = 0
    private var foeTurns = 0
    private var streak = 0
    private var misses = 0
    /** Ten right in a row: the next foe to step in is shiny. */
    private var shinyNext = false
    var foeShiny by mutableStateOf(false)
        private set
    /** The special meter is full: the next right answer is the special move. */
    val specialReady get() = sp >= SP_MAX
    /** A Guard Charm is up: the next counterattack is blocked. */
    var guarded by mutableStateOf(false)
    internal val acts = Channel<Act>(Channel.UNLIMITED)

    fun intro() {
        acts.trySend(Act.Intro)
    }

    private fun chipDamage() = (myMax / 20).coerceIn(3, 8)

    /**
     * A right answer: the foe drops to [to] HP. [strong] (a harder question) lands as super effective.
     * Dazed, though, your partner swings wide: no damage this round (false), and the daze wears off.
     */
    fun hit(to: Int, label: String = "", term: String = "", strong: Boolean = false): Boolean {
        if (meStatus == Status.DAZE) {
            meStatus = Status.NONE
            streak++
            misses = 0
            acts.trySend(Act.Whiff(foeHp, sp, myHp, "💫 ${me.first.name} was dazed and swung wide: no damage this round. Clear-headed again!"))
            return false
        }
        val from = foeHp
        streak++
        misses = 0
        if (streak % 10 == 0 && !shinyNext) {
            shinyNext = true
        }
        val meStBefore = meStatus
        val foeStBefore = foeStatus
        val special = sp >= SP_MAX
        val spFrom = sp
        // Paralysis or sleep: the meter can't fill. A foe with a status is open: it fills twice.
        val spBlocked = !special && (meStatus == Status.PARALYZE || meStatus == Status.SLEEP)
        val open = !special && !spBlocked && foeStatus != Status.NONE
        val confused = false
        sp = when {
            special -> 0
            spBlocked -> sp
            confused -> (sp - 1).coerceAtLeast(0)
            open -> (sp + 2).coerceAtMost(SP_MAX)
            else -> (sp + 1).coerceAtMost(SP_MAX)
        }
        foeHp = to.coerceIn(0, foeMax)
        val level = when {
            special -> 3
            streak >= 6 -> 2
            streak >= 3 || strong -> 1
            else -> 0
        }
        // Your partner's status plays out.
        var woke = false
        var cured = Status.NONE
        var chip = 0
        val meBefore = myHp
        when (meStatus) {
            Status.NONE -> {}
            Status.SLEEP -> {
                woke = true
                meStatus = Status.NONE
            }
            else -> {
                if (ownsHp && (meStatus == Status.POISON || meStatus == Status.BURN) && myHp > 1) {
                    chip = minOf(chipDamage(), myHp - 1)
                    myHp -= chip
                }
                meTurns--
                if (meTurns <= 0 || streak >= 2) {
                    cured = meStatus
                    meStatus = Status.NONE
                }
            }
        }
        // The foe's status wears off; a strong hit can leave a new one.
        var inflict = Status.NONE
        if (foeStatus != Status.NONE) {
            foeTurns--
            if (foeTurns <= 0) foeStatus = Status.NONE
        }
        if (foeHp == 0) {
            foeStatus = Status.NONE
        } else if (foeStatus == Status.NONE && foeStBefore == Status.NONE) {
            val chance = when (level) {
                3 -> 75
                2 -> 40
                1 -> 22
                else -> 10
            }
            if (Random.nextInt(100) < chance) {
                inflict = statusFor(me.first.element)
                // Where the screen decides HP, a sleeping foe would still attack: daze it instead.
                if (inflict == Status.SLEEP && !ownsHp) inflict = Status.DAZE
                foeStatus = inflict
                foeTurns = 3
            }
        }
        acts.trySend(
            Act.Hit(
                from, foeHp, label.ifEmpty { "−${from - foeHp}" }, term, level, special, spFrom, sp, myHp,
                streak, meStBefore, meStatus, foeStBefore, foeStatus, inflict, cured, woke, chip, meBefore, spBlocked, confused, open,
            ),
        )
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
        return true
    }

    /** A wrong answer, but a Guard Charm takes the hit. */
    fun block() {
        guarded = false
        streak = 0
        acts.trySend(Act.Block(myHp, foeHp, sp))
    }

    /** The bout decides your partner's HP (quizzes, flashcards): see [wrong]. */
    private var ownsHp = false

    /** A wrong answer where the screen decides your partner's HP: it drops to [to] (false: a Guard Charm blocked it). */
    fun miss(to: Int, label: String = "", term: String = ""): Boolean = foeTurn(to, label, term, 10)

    /**
     * A wrong answer where the bout decides the damage: [base] HP, more for misses in a row (×1.5, ×2, ×2.5),
     * double while asleep, plus poison; none if the foe is too paralyzed or sleepy to attack.
     */
    fun wrong(term: String = "", base: Int = 10): Boolean {
        ownsHp = true
        return foeTurn(null, "", term, base)
    }

    private fun foeTurn(given: Int?, label: String, term: String, base: Int): Boolean {
        if (guarded) {
            block()
            return false
        }
        streak = 0
        misses++
        val from = myHp
        val spFrom = sp
        val meStBefore = meStatus
        val foeStBefore = foeStatus
        // The foe's own status first.
        var turn = FoeTurn.ATTACK
        if (given == null) {
            turn = when (foeStatus) {
                Status.PARALYZE -> if (Random.nextInt(100) < 50) FoeTurn.STUCK else FoeTurn.ATTACK
                Status.SLEEP -> FoeTurn.ASLEEP
                Status.DAZE -> if (Random.nextInt(100) < 40) FoeTurn.SELF_HIT else FoeTurn.ATTACK
                else -> FoeTurn.ATTACK
            }
        }
        if (foeStatus != Status.NONE) {
            foeTurns--
            if (foeStatus == Status.SLEEP || foeTurns <= 0) foeStatus = Status.NONE
        }
        var dmg = 0
        var sleepHit = false
        var dazedHit = false
        var weakened = false
        if (given != null) {
            myHp = given.coerceIn(0, myMax)
            dmg = from - myHp
        } else if (turn == FoeTurn.ATTACK) {
            var d = base * (1.0 + 0.5 * (misses - 1).coerceAtMost(3))
            if (meStatus == Status.SLEEP) {
                d *= 2
                sleepHit = true
            }
            if (foeStBefore == Status.BURN || foeStBefore == Status.POISON) {
                d *= 0.7
                weakened = true
            }
            if (meStatus == Status.DAZE && Random.nextBoolean()) {
                d += base / 2.0
                dazedHit = true
            }
            if (meStatus == Status.POISON || meStatus == Status.BURN) d += chipDamage()
            dmg = d.roundToInt().coerceAtLeast(1)
            myHp = (myHp - dmg).coerceAtLeast(0)
        }
        // Poison and burns sap the special meter.
        val drained = (meStatus == Status.POISON || meStatus == Status.BURN) && sp > 0 && sp < SP_MAX
        if (drained) sp--
        // The foe's hit can leave a status; misses in a row make it likely.
        var inflict = Status.NONE
        if (turn == FoeTurn.ATTACK && myHp > 0 && meStatus == Status.NONE) {
            val chance = when {
                misses >= 3 -> 85
                misses == 2 -> 60
                else -> 28
            }
            if (Random.nextInt(100) < chance) {
                inflict = statusFor(foe.element)
                meStatus = inflict
                meTurns = 3
            }
        }
        if (myHp == 0) meStatus = Status.NONE
        val heavy = misses >= 2 || sleepHit || dmg >= base * 2
        acts.trySend(
            Act.Miss(
                from, myHp, label.ifEmpty { if (dmg > 0) "−$dmg" else "" }, term, foeHp, sp,
                turn, inflict, meStBefore, meStatus, foeStBefore, foeStatus, misses, heavy, sleepHit, dazedHit, weakened, drained, spFrom,
            ),
        )
        return true
    }

    /** Heals your partner by up to [amount] HP; returns how much it really healed. */
    fun heal(amount: Int, text: String): Int {
        if (myHp == 0) return 0
        val before = myHp
        myHp = (myHp + amount).coerceAtMost(myMax)
        val got = myHp - before
        acts.trySend(Act.Heal(myHp, got, false, text))
        return got
    }

    /** An Antidote: your partner's status is gone. */
    fun cure(text: String) {
        meStatus = Status.NONE
        meTurns = 0
        acts.trySend(Act.Heal(myHp, 0, true, text))
    }

    /** The next opponent steps in ([line]: what the text box says, instead of the usual entrance). */
    fun newFoe(s: Species, hp: Int, stage: Int = foeStage, title: String = foeTitle, max: Int = hp, line: String = "") {
        foe = s
        foeStage = stage
        foeTitle = title
        foeMax = max.coerceAtLeast(1)
        foeHp = hp.coerceIn(0, foeMax)
        foeStatus = Status.NONE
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

    /** Your partner gets back up (an onigiri, a new round), its status gone. */
    fun revive(to: Int = myMax) {
        myHp = to.coerceIn(0, myMax)
        meStatus = Status.NONE
        misses = 0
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
            "A wild {foe} appeared! It's spoiling for a fight!",
            listOf("Think you know this chapter? Prove it!", "I'll knock that knowledge right out of you!", "Fresh challenger! You look tasty!", "Nobody gets past me without studying!"),
            listOf("Gah! You actually studied!", "That one STUNG!", "How did you know that?!", "Grr… lucky guess!"),
            listOf("You really know {t}?!", "{t}?! Ugh, that was my best trick!", "Fine, you know {t}. Next one gets you!"),
            listOf("HA! Read that part again!", "Too easy! Is that all?", "Missed! You're mine now!", "Gotcha! Rookie mistake!"),
            listOf("{t} tripped you up! Ha!", "Mixed up {t}? I'll hit it again!", "{t} is your weak spot. I can smell it!"),
            listOf("I'm… running out of tricks…", "No… not to a student…!"),
            listOf("You… really know your stuff…", "I'll be back… after I study…"),
        ),
        FoeKind.SENSEI to Set(
            "{foe} drops into a stance. It's not holding back!",
            listOf("Show me this lesson, or get swept off the mat.", "I don't go easy on students I believe in.", "Guard up. I'm coming for every weak spot.", "Hesitate, and you lose."),
            listOf("Hn! Good strike.", "Better… but I'm still standing!", "Grr… so you WERE listening.", "That's the spirit! Again!"),
            listOf("{t}… you nailed it. Don't get cocky.", "So {t} stuck. Let's see what else did."),
            listOf("Sloppy! Again!", "Is that all your studying gave you?", "Too slow! Read it again!", "I expected more from you!"),
            listOf("{t} is your weak spot. I'll strike it again!", "You fumbled {t}. Fix it, or fall!"),
            listOf("Hah… you're stronger than you look…", "Don't you dare let up now!"),
            listOf("Splendid… this lesson is yours.", "I yield… well fought, student."),
        ),
        FoeKind.GATEKEEPER to Set(
            "{foe} slams the gate shut!",
            listOf("No one passes while I stand!", "Every key term, or turn back NOW.", "I've crushed a hundred students at this gate.", "This section's secrets are mine to guard!"),
            listOf("Grr! A crack in my gate!", "Lucky strike… it won't happen twice!", "Hmph! You know this section."),
            listOf("{t}?! Tch… correct.", "So you know {t}. The next one breaks you!"),
            listOf("The gate holds! Crawl back and study!", "Wrong! I'll throw that at you again!", "You'll NEVER pass like that!"),
            listOf("{t} isn't yours. Not even close!", "Forgot {t}? The gate laughs at you!"),
            listOf("The gate… is cracking…!", "No… I won't fall to a student…!"),
            listOf("The gate… is open… go.", "You may pass… this time."),
        ),
        FoeKind.SHIHAN to Set(
            "{foe} rises. The whole dojo trembles!",
            listOf("This exam decides your fate. Begin.", "Eighty percent, or you leave in defeat.", "I've watched you train. Now I break you.", "Every chapter. Every term. No mercy."),
            listOf("Impressive. But I'm far from finished.", "Your training shows… for now.", "Hmph. Well answered."),
            listOf("{t}. Correct. Don't relax.", "You know {t}. Prove the rest."),
            listOf("Careless! The real exam will crush that!", "FOCUS! You're better than this!", "Weak. Again!"),
            listOf("{t} escapes you. I'll exploit it.", "{t} again? You'll fail it again."),
            listOf("You've… grown strong…", "Is this… your full power?!"),
            listOf("You have surpassed me. You pass!", "Well done… student."),
        ),
    )

    // Your partner speaks English, with a little Japanese (meaning alongside).
    val brag = listOf("Studied every page!", "いくぞ！ (Let's go!)", "Too easy!", "That's the stuff!", "Knowledge is power!", "よし！ (Alright!)", "Who's next?!")
    val hurt = listOf("Ouch! Note to self: reread that.", "痛っ！ (Ouch!)", "I'll get that one next time.", "That one's coming back…", "Ugh… that hurt…")
    val worried = listOf("Running low… focus up!", "We need a clean hit!", "負けない！ (I won't lose!)", "Hang on… I can still fight!")
    val special = listOf("Time to go all out!", "全力だ！ (Full power!)", "Special attack, charged!", "Feel THIS!")
    val win = listOf("やった！ (We did it!)", "Another one down!", "Victory!", "That's how it's done!")
    val back = listOf("I'm not done yet!", "まだまだ！ (Not over yet!)")

    // Shouts in the bubbles over the fighters.
    val cry = listOf("Hyaa!", "Take this!", "Orryaa!", "Hah!", "Yaah!", "はっ！", "せいっ！")
    val bigCry = listOf("HAAAAH!", "FULL POWER!", "ORYAAA!", "全力！")
    val ow = listOf("Gah!", "Ow!", "Ugh!", "Waah!", "Ngh!")
    val cheer = listOf("Yeah!", "Got it!", "Nice!", "Boom!", "よし！")
    val foeCry = listOf("Hrraagh!", "Take THIS!", "Too slow!", "Hmph!", "Fall!")
    val foeOw = listOf("Ngh!", "Gah!", "Grr!", "Tch!", "Guh!")
    val foeLaugh = listOf("HA HA!", "Heh heh…", "Mwahaha!", "Pathetic!", "Hmph!")
    val foeGrr = listOf("Grrr…", "Come on!", "Again!", "Hmph.", "Is that it?")
    val bang = listOf("POW!", "WHAM!", "BAM!", "SMASH!", "KA-POW!", "THWACK!")


    /** The super a stage brings (for the evolution scene). */
    fun specialMove(stage: Int): String = Supers.newest(Prefs.current.partner, stage).name

    /** Your partner's signature move, used now and then for a plain shot. */
    fun signature(): String? = if (Random.nextBoolean()) Creatures.starters.getOrNull(Prefs.current.partner)?.move else null

    fun fill(s: String, foe: String, term: String) = s.replace("{foe}", foe).replace("{t}", term)
}

// ================================================================ the stage

private val PlateInk = Color(0xFF22090F)
private val PlateLine = Color(0xFF2A0A12)
private val PlatePaper = Color(0xFFFFF8EC)
private val HpGreen = Color(0xFF2FD36B)

internal class Shot(val kind: Int, val from: Offset, val to: Offset, val c: Color, val born: Long, val ms: Int, val seed: Int)

internal object K {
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
    const val SPARKS = 14
    const val LINES = 15
    const val CROSS = 16
    // Ordinary attacks (see BattleMoves.kt).
    const val LOB = 17
    const val RAY = 18
    const val CRESCENT = 19
    const val TWISTER = 20
    const val HITFLASH = 21
    // Supers.
    const val CHARGE = 22
    const val MEGABEAM = 23
    const val BIGORB = 24
    const val DOME = 25
    const val SKYBOLT = 26
    const val CRACK = 27
    const val SPIKES = 28
    const val VORTEX = 29
    const val DISC = 30
    const val NOVA = 31
    const val WAVE = 32
    // Glow, impact frames and weapons (see BattleWeapons.kt).
    const val GLOW = 33
    const val IMPACT = 34
    const val GLINT = 35
    const val SWING = 36
    const val SLICE = 37
    const val BLADEWAVE = 38
    const val STAFF = 39
}

internal class FloatText(val id: Long, val text: String, val color: Color, val at: Offset, val big: Boolean, val comic: Boolean = false)

/** What the stage is showing right now (the fight's numbers trail the [Bout] while moves play). */
internal class StageState(b: Bout) {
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
    // Statuses on show (they trail the bout like the HP does).
    var meStatus by mutableStateOf(b.meStatus)
    var foeStatus by mutableStateOf(b.foeStatus)
    var nextMe = b.meStatus
    var nextFoe = b.foeStatus
    // Wind-ups, how hard moves land, shouts and the foe's temper.
    var meWind by mutableIntStateOf(0)
    var foeWind by mutableIntStateOf(0)
    var mePower by mutableFloatStateOf(1f)
    var foePower by mutableFloatStateOf(1f)
    var meHurt by mutableFloatStateOf(1f)
    var foeHurt by mutableFloatStateOf(1f)
    var meShout by mutableStateOf<Pair<Long, String>?>(null)
    var foeShout by mutableStateOf<Pair<Long, String>?>(null)
    var rage by mutableFloatStateOf(0f)
    var busy by mutableStateOf(false)
    var lastAct = 0L
    val meGlow = Animatable(0f)
    val shakeY = Animatable(0f)
    val zoom = Animatable(1f)
    val meKnock = Animatable(0f)
    val foeKnock = Animatable(0f)
    val dark = Animatable(0f)
    // Dashing across the stage (0 home, 1 up against the other fighter), leaping, being knocked into the air.
    val meDash = Animatable(0f)
    val foeDash = Animatable(0f)
    val meLeap = Animatable(0f)
    val foeLeap = Animatable(0f)
    val foeLift = Animatable(0f)
    var lastMeStyle: Style? = null
    var lastFoeStyle: Style? = null
    var lastSuper = ""
    var lastTech = ""
    /** Your partner's weapon is out of its sheath (off its back) for a technique. */
    var bladeOut by mutableStateOf(false)
    private var ids = 0L

    fun shout(me: Boolean, t: String) {
        val v = SystemClock.uptimeMillis() to t
        if (me) meShout = v else foeShout = v
    }

    fun say(w: Who, t: String) {
        who = w
        text = t
        lineId++
    }

    fun emote(me: Boolean, e: String) {
        val v = SystemClock.uptimeMillis() to e
        if (me) meEmote = v else foeEmote = v
    }

    fun float(t: String, c: Color, at: Offset, big: Boolean = false, comic: Boolean = false) {
        texts.add(FloatText(ids++, t, c, at, big, comic))
    }
}

/** Where things stand on a stage of [w]×[h] pixels. */
internal class Geo(val w: Float, val h: Float, val foeBox: Float, val meBox: Float, val foeX: Float, val foeY: Float, val meX: Float, val meY: Float, val px: Float) {
    val foe get() = Offset(foeX + foeBox / 2, foeY + foeBox * 0.55f)
    val me get() = Offset(meX + meBox / 2, meY + meBox * 0.55f)
}

/** How tall the battle stage is: a good share of the screen, so the fight stays in view while you answer. */
@Composable
fun battleHeight(share: Float = 0.38f): Dp =
    (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * share).dp.coerceIn(220.dp, 350.dp)

/**
 * The battle stage: the foe on its platform at the top right with its nameplate, your partner at the
 * bottom left with HP and the special meter, a text box along the bottom, and every move played out
 * between them.
 */
@Composable
fun BattleStage(bout: Bout, modifier: Modifier = Modifier, height: Dp = battleHeight()) {
    val s = remember(bout) { StageState(bout) }
    val lively = Motion.lively
    androidx.compose.runtime.DisposableEffect(Unit) {
        Sound.battleStart(Sound.poolFor(bout.kind.name, bout.befriends))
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
        val foeBox = min(h * 0.38f, w * 0.31f)
        val meBox = min(h * 0.44f, w * 0.35f)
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
                // Whatever the last move was doing, its statuses land.
                s.meStatus = s.nextMe
                s.foeStatus = s.nextFoe
                when (act) {
                    is Act.Hit -> {
                        s.nextMe = act.meSt
                        s.nextFoe = act.foeSt
                    }
                    is Act.Miss -> {
                        s.nextMe = act.meSt
                        s.nextFoe = act.foeSt
                    }
                    is Act.Revive -> s.nextMe = Status.NONE
                    is Act.Whiff -> s.nextMe = Status.NONE
                    is Act.Heal -> if (act.cure) s.nextMe = Status.NONE
                    is Act.NewFoe -> s.nextFoe = Status.NONE
                    else -> {}
                }
                job = launch {
                    s.busy = true
                    try {
                        s.play(act, bout, where.value, Motion.lively)
                    } finally {
                        s.busy = false
                        s.lastAct = SystemClock.uptimeMillis()
                    }
                }
            }
        }
        // Between moves the foe stays menacing: it leans in, glowers, growls.
        LaunchedEffect(bout) {
            while (true) {
                delay(Random.nextLong(5500, 9000))
                if (s.busy || SystemClock.uptimeMillis() - s.lastAct < 3000 || s.foeDown || !Motion.lively) continue
                if (bout.befriends) {
                    s.emote(false, listOf("❓", "🎵", "💢", "👀").random())
                    continue
                }
                s.foeWind++
                delay(260)
                s.foeCheer++
                s.emote(false, listOf("😤", "💢", "😈", "👊", "🔥", "😠").random())
                if (Random.nextInt(3) == 0) s.shout(false, Lines.foeGrr.random())
                if (!s.meDown && s.shownMe * 4 <= bout.myMax) {
                    delay(600)
                    s.emote(true, "😰")
                }
            }
        }

        val meName = bout.me.first.name
        val foe = bout.foe
        val bagNow = dev.shugyo.data.Bag.state.collectAsState().value
        val chosen = bagNow.theme
        val theme = remember(bout, chosen) { arenaFor(chosen, bout.foe.key + bout.foeTitle) }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = s.shakeX.value * 9f * px
                    translationY = s.shakeY.value * 7f * px
                    scaleX = s.zoom.value
                    scaleY = s.zoom.value
                }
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
            val meDash = geo.dashTo(true)
            val foeDash = geo.dashTo(false)
            // Afterimages while your partner dashes.
            val speed = kotlin.math.abs(s.meDash.velocity)
            if (speed > 0.8f && lively) {
                for (lag in listOf(0.14f, 0.28f)) {
                    val back = (s.meDash.value - lag * kotlin.math.sign(s.meDash.velocity)).coerceIn(0f, 1f)
                    CreatureView(
                        bout.me.first,
                        Modifier
                            .offset { IntOffset((geo.meX + back * meDash.x).roundToInt(), (geo.meY + back * meDash.y - s.meLeap.value * h * 0.3f).roundToInt()) }
                            .size(with(androidx.compose.ui.platform.LocalDensity.current) { meBox.toDp() })
                            .graphicsLayer { alpha = (0.45f - lag) * (speed / 6f).coerceAtMost(1f) },
                        stage = bout.me.second, bob = false,
                    )
                }
            }
            // The foe's roar darkens the stage.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = s.dark.value }
                    .background(Color(0xFF14030B).copy(alpha = 0.6f)),
            )
            // The foe, its menacing aura (stronger the angrier it gets) and its status.
            val menace = when {
                bout.befriends -> foe.element.main
                bout.kind == FoeKind.WILD -> lerpC(foe.element.main, Color(0xFFE0182D), 0.5f)
                else -> Color(0xFFE0182D)
            }
            val auraPower = when {
                s.foeDown -> 0f
                bout.befriends -> 0.2f + 0.25f * s.rage
                else -> 0.35f + 0.65f * s.rage
            }
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (geo.foeX + s.foeIn.value * w * 0.7f + s.foeKnock.value * foeBox * 0.3f + s.foeDash.value * foeDash.x).roundToInt(),
                            (geo.foeY - s.foeKnock.value * foeBox * 0.06f + s.foeDash.value * foeDash.y - s.foeLeap.value * h * 0.3f - s.foeLift.value * foeBox * 0.6f).roundToInt(),
                        )
                    }
                    .size(with(androidx.compose.ui.platform.LocalDensity.current) { foeBox.toDp() }),
            ) {
                Aura(menace, auraPower, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.25f; scaleY = 1.25f })
                CreatureView(
                    foe, Modifier.fillMaxSize(), stage = bout.foeStage, faceLeft = true,
                    hitKey = s.foeHit, attackKey = s.foeAtk, cheerKey = s.foeCheer, fainted = s.foeDown, shiny = bout.foeShiny,
                    power = s.foePower, hurt = s.foeHurt, windKey = s.foeWind,
                    tremble = s.foeStatus == Status.PARALYZE, sleepy = s.foeStatus == Status.SLEEP, woozy = s.foeStatus == Status.DAZE,
                    tint = statusTint(s.foeStatus) ?: if (!bout.befriends && s.rage > 0.55f) Color(0xFFFF2040).copy(alpha = ((s.rage - 0.55f) / 0.45f).coerceIn(0f, 1f)) else Color.Unspecified,
                    low = !s.foeDown && bout.foeMax > 0 && s.shownFoe * 10 <= bout.foeMax * 3,
                )
                StatusOverlay(s.foeStatus, Modifier.fillMaxSize())
                Emote(s.foeEmote, Modifier.align(Alignment.TopStart))
                Shout(s.foeShout, false, Modifier.align(Alignment.CenterStart).offset(x = (-36).dp, y = (-10).dp))
            }
            // Your partner, its charge-up aura and its status.
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (geo.meX + s.meIn.value * w * 0.7f - s.meKnock.value * meBox * 0.3f + s.meDash.value * meDash.x).roundToInt(),
                            (geo.meY + s.meKnock.value * meBox * 0.05f + s.meDash.value * meDash.y - s.meLeap.value * h * 0.3f).roundToInt(),
                        )
                    }
                    .size(with(androidx.compose.ui.platform.LocalDensity.current) { meBox.toDp() }),
            ) {
                Aura(bout.me.first.element.main, s.meGlow.value, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f })
                CreatureView(
                    bout.me.first, Modifier.fillMaxSize(), stage = bout.me.second,
                    hitKey = s.meHit, attackKey = s.meAtk, cheerKey = s.meCheer, fainted = s.meDown,
                    power = s.mePower, hurt = s.meHurt, windKey = s.meWind,
                    tremble = s.meStatus == Status.PARALYZE, sleepy = s.meStatus == Status.SLEEP, woozy = s.meStatus == Status.DAZE,
                    tint = statusTint(s.meStatus) ?: Color.Unspecified,
                    outfit = if (s.bladeOut) bagNow.worn - Weapons.ids else null,
                    low = !s.meDown && bout.myMax > 0 && s.shownMe * 10 <= bout.myMax * 3,
                )
                StatusOverlay(s.meStatus, Modifier.fillMaxSize())
                Emote(s.meEmote, Modifier.align(Alignment.TopEnd))
                Shout(s.meShout, true, Modifier.align(Alignment.TopStart).offset(x = 4.dp, y = (-14).dp))
            }
            // Nameplates.
            Plate(
                foe.name, bout.foeTitle.ifEmpty { foe.element.emoji + " " + foe.element.label }, s.shownFoe, bout.foeMax, null, s.foeStatus,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .widthIn(max = 220.dp)
                    .fillMaxWidth(0.47f),
            )
            Plate(
                meName, "Lv ${dev.shugyo.data.Stats.level(Prefs.current.xp)}", s.shownMe, bout.myMax, s.shownSp, s.meStatus,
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
            // Low HP: the edges pulse red.
            if (!s.meDown && s.shownMe > 0 && s.shownMe * 4 <= bout.myMax) {
                val beat by androidx.compose.animation.core.rememberInfiniteTransition(label = "danger").animateFloat(
                    0.15f, 0.5f, androidx.compose.animation.core.infiniteRepeatable(tween(520), androidx.compose.animation.core.RepeatMode.Reverse), label = "beat",
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0xFFFF1E3C).copy(alpha = beat)), center, size.maxDimension * 0.62f))
                        },
                )
            }
            // Sound on/off: small and out of the way, top right.
            val settings by Prefs.settings.collectAsState()
            val muted = !settings.soundOn && !settings.musicOn
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(6f)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable {
                        Prefs.update { it.copy(soundOn = muted, musicOn = muted) }
                        Sound.syncMusic()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(14.dp)) { speakerGlyph(Color.White.copy(alpha = if (muted) 0.6f else 0.9f), muted) }
            }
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
/** The stages "Mix it up" picks from: each dojo, gate and boss gets its own (the same one every visit). */
private val arenas = listOf("dojo", "bamboo", "maple", "snow", "dusk", "mist", "sakura", "night", "sea", "volcano", "shrine")

private fun arenaFor(theme: String, key: String): String =
    if (theme != "mix") theme else arenas[(key.hashCode() and 0x7fffffff) % arenas.size]

private fun sky(theme: String, foe: Element, me: Element): List<Color> = when (theme) {
    "bamboo" -> listOf(Color(0xFFCDEBB0), Color(0xFF4E8B4A), Color(0xFF14301A))
    "maple" -> listOf(Color(0xFFFFC98A), Color(0xFFD2561F), Color(0xFF3A1508))
    "snow" -> listOf(Color(0xFFEAF4FF), Color(0xFF8FB3D9), Color(0xFF243652))
    "dusk" -> listOf(Color(0xFFFFA6C9), Color(0xFF7B4FB8), Color(0xFF1A1036))
    "mist" -> listOf(Color(0xFFC4DED9), Color(0xFF5E8C8A), Color(0xFF1B3230))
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
    val d = density
    when (theme) {
        "bamboo" -> {
            drawCircle(Brush.radialGradient(listOf(Color(0x99FFFBD6), Color.Transparent), Offset(w * 0.5f, 0f), h * 0.7f), h * 0.7f, Offset(w * 0.5f, 0f))
            repeat(11) { i ->
                val x = (i + r.nextFloat() * 0.6f) * w / 10.5f
                val bw = w * (0.018f + r.nextFloat() * 0.014f)
                val far = i % 2 == 0
                val c = if (far) Color(0xFF6FA35F) else Color(0xFF2F6B34)
                val a = if (far) 0.45f else 0.8f
                drawRect(c, Offset(x, 0f), Size(bw, h), alpha = a)
                var y = r.nextFloat() * h * 0.2f
                while (y < h) {
                    drawRect(Color(0xFFB8D99A), Offset(x - bw * 0.1f, y), Size(bw * 1.2f, 1.6f * d), alpha = a)
                    if (r.nextFloat() < 0.35f) {
                        val leaf = Offset(x + bw, y)
                        rotate(-25f - r.nextFloat() * 30f, leaf) { drawOval(c, Offset(leaf.x, leaf.y - 2.5f * d), Size(16 * d, 5 * d), alpha = a) }
                    }
                    y += h * (0.16f + r.nextFloat() * 0.08f)
                }
            }
        }
        "maple" -> {
            drawCircle(Color(0xFFFFE3A8).copy(alpha = 0.75f), h * 0.16f, Offset(w * 0.3f, h * 0.3f))
            val hill = Path().apply {
                moveTo(0f, h * 0.62f)
                quadraticBezierTo(w * 0.25f, h * 0.42f, w * 0.5f, h * 0.58f)
                quadraticBezierTo(w * 0.78f, h * 0.38f, w, h * 0.55f)
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(hill, Color(0xFF4A1A0A).copy(alpha = 0.55f))
            val leaves = listOf(Color(0xFFE8452C), Color(0xFFFF8C1A), Color(0xFFFFC13B), Color(0xFFB8261A))
            repeat(16) {
                val c = Offset(r.nextFloat() * w, r.nextFloat() * h * 0.85f)
                rotate(r.nextFloat() * 360f, c) { drawPath(star(c, (5 + r.nextFloat() * 4) * d, 5), leaves[it % leaves.size], alpha = 0.85f) }
            }
        }
        "snow" -> {
            fun peak(x: Float, top: Float, half: Float, c: Color) {
                val p = Path().apply { moveTo(x - half, h * 0.7f); lineTo(x, top); lineTo(x + half, h * 0.7f); close() }
                drawPath(p, c)
                val cap = Path().apply {
                    moveTo(x - half * 0.32f, top + (h * 0.7f - top) * 0.32f); lineTo(x, top); lineTo(x + half * 0.32f, top + (h * 0.7f - top) * 0.32f)
                    lineTo(x + half * 0.12f, top + (h * 0.7f - top) * 0.26f); lineTo(x - half * 0.05f, top + (h * 0.7f - top) * 0.36f); close()
                }
                drawPath(cap, Color.White, alpha = 0.95f)
            }
            peak(w * 0.28f, h * 0.12f, w * 0.3f, Color(0xFF5F7FA6).copy(alpha = 0.8f))
            peak(w * 0.62f, h * 0.22f, w * 0.26f, Color(0xFF4A678C).copy(alpha = 0.85f))
            peak(w * 0.92f, h * 0.18f, w * 0.22f, Color(0xFF5F7FA6).copy(alpha = 0.7f))
            repeat(40) { drawCircle(Color.White, (0.8f + r.nextFloat() * 1.8f) * d, Offset(r.nextFloat() * w, r.nextFloat() * h), alpha = 0.5f + r.nextFloat() * 0.4f) }
        }
        "dusk" -> {
            repeat(14) { drawCircle(Color.White, (0.6f + r.nextFloat() * 1.1f) * d, Offset(r.nextFloat() * w, r.nextFloat() * h * 0.35f), alpha = 0.3f + r.nextFloat() * 0.5f) }
            val m = Offset(w * 0.2f, h * 0.2f)
            drawCircle(Brush.radialGradient(listOf(Color(0x55FFE9F2), Color.Transparent), m, h * 0.3f), h * 0.3f, m)
            drawCircle(Color(0xFFFFF0F5), h * 0.08f, m)
            drawCircle(Color(0xFFCA83C2), h * 0.075f, Offset(m.x + h * 0.035f, m.y - h * 0.02f))
            // A pagoda on the hill.
            val c = Color(0xFF1A0F2E).copy(alpha = 0.85f)
            val px = w * 0.5f
            var y = h * 0.62f
            for (tier in 0 until 4) {
                val half = w * (0.1f - tier * 0.018f)
                val roof = Path().apply { moveTo(px - half * 1.25f, y); lineTo(px + half * 1.25f, y); lineTo(px + half * 0.7f, y - h * 0.04f); lineTo(px - half * 0.7f, y - h * 0.04f); close() }
                drawPath(roof, c)
                drawRect(c, Offset(px - half * 0.6f, y - h * 0.09f), Size(half * 1.2f, h * 0.05f))
                y -= h * 0.09f
            }
            drawLine(c, Offset(px, y + h * 0.02f), Offset(px, y - h * 0.06f), 2 * d)
            drawRect(c, Offset(0f, h * 0.62f), Size(w, h * 0.38f), alpha = 0.6f)
        }
        "mist" -> {
            val layers = listOf(Color(0xFF8FB5B0) to 0.34f, Color(0xFF5E8C8A) to 0.46f, Color(0xFF345E5B) to 0.58f)
            layers.forEachIndexed { i, (c, base) ->
                val p = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, h * base)
                    var x = 0f
                    while (x < w) {
                        val nx = x + w * (0.12f + r.nextFloat() * 0.14f)
                        quadraticBezierTo((x + nx) / 2, h * (base - 0.12f - r.nextFloat() * 0.12f), nx, h * (base + r.nextFloat() * 0.04f))
                        x = nx
                    }
                    lineTo(w, h); close()
                }
                drawPath(p, c, alpha = 0.75f)
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.28f), Color.Transparent), h * (base - 0.02f), h * (base + 0.14f)),
                    Offset(0f, h * (base - 0.02f)), Size(w, h * 0.16f),
                )
                if (i == 0) drawCircle(Color(0xFFF2FFF8).copy(alpha = 0.6f), h * 0.07f, Offset(w * 0.7f, h * 0.14f))
            }
        }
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
    // Snap the last move's motion back into place.
    zoom.snapTo(1f)
    meKnock.snapTo(0f)
    foeKnock.snapTo(0f)
    meGlow.snapTo(0f)
    shakeY.snapTo(0f)
    meDash.snapTo(0f)
    foeDash.snapTo(0f)
    meLeap.snapTo(0f)
    foeLeap.snapTo(0f)
    foeLift.snapTo(0f)
    bladeOut = false
    if (act !is Act.Line && act !is Act.Charge) dark.snapTo(0f)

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
            meStatus = b.meStatus
            foeStatus = b.foeStatus
            say(Who.SYS, Lines.fill(set.intro, foeName, ""))
            if (!b.befriends && b.foeHp > 0) roar(0.85f)
            wait(1100)
            emote(false, if (b.befriends) "❗" else "😠")
            foeCheer++
            if (!b.befriends) shout(false, Lines.foeCry.random())
            say(Who.FOE, set.boast.random())
            launch { dark.animateTo(0f, tween(800)) }
            wait(2000)
            emote(true, "😤")
            meWind++
            shout(true, listOf("Bring it!", "I'm ready!", "Let's go!", "いくぞ！").random())
            wait(700)
            say(Who.SYS, "What will $meName do? Answer to attack!")
        }

        is Act.Hit -> {
            shownSp = act.spFrom
            shownMe = act.meBefore
            meStatus = act.meStBefore
            foeStatus = act.foeStBefore
            if (act.foeFrom == 0) {
                // Already beaten: bonus points.
                foeDown = true
                shownFoe = 0
                shownMe = act.me
                shownSp = act.spTo
                meStatus = act.meSt
                meCheer++
                emote(true, "✨")
                shout(true, Lines.cheer.random())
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
            if (act.woke) {
                meStatus = Status.NONE
                Sound.play(Sound.Fx.CURE, 0.7f)
                emote(true, "❗")
                meCheer++
                say(Who.SYS, "$meName woke up!")
                wait(800)
            }
            val from = g.me
            val to = g.foe
            val e = b.me.first.element
            // Wind up: a crouch, the aura flares, a battle cry.
            meWind++
            launch { meGlow.animateTo(1f, tween(220)) }
            emote(true, if (act.special || act.level >= 2) "🔥" else "😤")
            if (act.special) {
                say(Who.ME, Lines.special.random())
                shout(true, Lines.bigCry.random())
                Sound.play(Sound.Fx.CHARGE)
                wait(600)
                val weapon = Weapons.worn()
                val finisher = if (weapon != null && Random.nextFloat() < 0.4f) weapon.finisher else null
                val sup = if (finisher == null) pickSuper(b) else null
                val title = finisher?.first ?: sup!!.name
                if (lively) cut = now() to title
                Sound.play(Sound.Fx.SPECIAL)
                say(Who.SYS, "$meName unleashed $title!")
                wait(1400)
                shots.add(Shot(K.LINES, to, to, Color.White, now(), 800, 0))
                if (weapon != null && finisher != null) weaponAttack(this, weapon, finisher.second, g, true) { wait(it) }
                else superMove(this, sup!!, b, g) { wait(it) }
            } else {
                val weapon = Weapons.worn()
                val tech = weapon?.let { pickTech(it, act.level) }
                val style = if (tech == null) pickStyle(true, act.level >= 1) else Style.SHOT
                shout(true, if (act.level >= 2) Lines.bigCry.random() else Lines.cry.random())
                say(Who.SYS, "$meName used ${tech?.first ?: moveName(e, style, Lines.signature())}!")
                wait(240)
                mePower = 1.3f + act.level * 0.35f
                Sound.play(Sound.Fx.WHOOSH, 0.7f)
                launch { meGlow.animateTo(0f, tween(300)) }
                if (act.level >= 2) shots.add(Shot(K.LINES, to, to, Color.White, now(), 600, 0))
                if (weapon != null && tech != null) weaponAttack(this, weapon, tech.second, g, act.level >= 1) { wait(it) }
                else attack(this, true, e, style, g, act.level >= 1) { wait(it) }
            }
            // Impact: the foe is rocked back, the stage punches in, sparks fly.
            foeHurt = 1.2f + act.level * 0.45f
            shots.add(Shot(K.RING, to, to, e.main, now(), 440, act.level))
            shots.add(Shot(K.BURST, to, to, e.main, now(), 520, act.level))
            shots.add(Shot(K.SPARKS, to, to, e.main, now(), 520, act.level))
            if (act.level >= 2) shots.add(Shot(K.CROSS, to, to, Color.White, now(), 380, 0))
            if (e == Element.EMBER) shots.add(Shot(K.FLAME, to, to, e.main, now(), 800, 0))
            shots.add(Shot(K.GLOW, to, to, e.main, now(), 560, act.level))
            if (lively && (act.level >= 2 || act.special)) shots.add(Shot(K.IMPACT, to, to, Color.White, now(), 150, 0))
            Sound.play(Sound.Fx.SMASH, (0.55f + act.level * 0.15f).coerceAtMost(1f))
            Sound.play(if (act.level >= 2) Sound.Fx.CRIT else Sound.Fx.HIT)
            shownFoe = act.foeTo
            shownSp = act.spTo
            // Hit-stop: the blow lands and everything holds for a beat before the foe flies back.
            if (lively) delay(55L + act.level * 30L + (if (act.special) 60L else 0L))
            foeHit++
            launch { punch(act.level) }
            launch { knock(false, 0.45f + act.level * 0.25f) }
            launch { flashOnce(Color.White) }
            launch { shakeOnce(act.level >= 1, act.level >= 2) }
            emote(false, if (act.level >= 2) "😵" else "😖")
            shout(false, Lines.foeOw.random())
            float(act.label, if (act.level > 0) Gold else Color.White, Offset(to.x, to.y - 30 * g.px), true)
            float(Lines.bang.random(), Color(0xFFFFE14D), Offset(to.x - 40 * g.px, to.y - 70 * g.px), comic = true)
            if (act.combo >= 2) float("${act.combo} HIT COMBO!", Color(0xFF7FE0FF), Offset(from.x + 30 * g.px, from.y - 78 * g.px), true)
            rage = (1f - act.foeTo.toFloat() / b.foeMax).coerceIn(0f, 1f)
            when (act.level) {
                3 -> {
                    float("SPECIAL!", Gold, Offset(to.x - 10 * g.px, to.y - 100 * g.px), true)
                    say(Who.SYS, "It's devastating!")
                }
                2 -> {
                    float("CRITICAL!", Gold, Offset(to.x - 10 * g.px, to.y - 100 * g.px), true)
                    say(Who.SYS, "A critical hit!")
                }
                1 -> {
                    float("SUPER!", Color(0xFFFFD84D), Offset(to.x - 10 * g.px, to.y - 100 * g.px), true)
                    say(Who.SYS, "It's super effective!")
                }
            }
            wait(if (act.level > 0) 1000 else 750)
            meCheer++
            if (Random.nextBoolean()) shout(true, Lines.cheer.random())
            // How statuses played into it.
            if (act.confused) {
                meHurt = 0.8f
                meHit++
                shownSp = act.spTo
                Sound.play(Sound.Fx.DIZZY)
                emote(true, "💫")
                say(Who.SYS, "…but $meName is dazed and hurt itself! The special meter dipped.")
                wait(1100)
            }
            if (act.spBlocked && act.meStBefore == Status.PARALYZE) {
                Sound.play(Sound.Fx.ZAP, 0.7f)
                emote(true, "⚡")
                say(Who.SYS, "$meName is paralyzed! The special meter can't charge!")
                wait(1100)
            }
            if (act.open) {
                float("SP ×2", Color(0xFFB46CFF), Offset(from.x + 30 * g.px, from.y - 46 * g.px), true)
                say(Who.SYS, "$foeName is open! The special meter charges double!")
                wait(900)
            }
            if (act.inflict != Status.NONE) afflict(false, act.inflict, foeName, g, lively)
            shownMe = act.me
            if (act.chip > 0) {
                meHurt = 0.6f
                meHit++
                Sound.play(if (act.meStBefore == Status.BURN) Sound.Fx.BURN else Sound.Fx.POISON, 0.7f)
                float("−${act.chip}", act.meStBefore.color, Offset(from.x, from.y - 30 * g.px))
                say(Who.SYS, "$meName is hurt by its ${act.meStBefore.noun}!")
                wait(1000)
            }
            if (act.cured != Status.NONE) {
                meStatus = Status.NONE
                Sound.play(Sound.Fx.CURE)
                meCheer++
                emote(true, "✨")
                say(Who.SYS, "$meName shook off the ${act.cured.noun}!")
                wait(1000)
            }
            meStatus = act.meSt
            foeStatus = act.foeSt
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
                shout(false, listOf("Nooo…!", "Impossible…!", "Gah…!").random())
                say(Who.FOE, set.ko.random())
                emote(false, "💫")
                wait(1000)
                foeDown = true
                rage = 0f
                Sound.play(Sound.Fx.KO)
                launch { shakeOnce(true) }
                say(Who.SYS, "$foeName fainted!")
                wait(1000)
                Sound.play(Sound.Fx.WIN)
                meCheer++
                emote(true, "🎉")
                shout(true, Lines.cheer.random())
                say(Who.ME, Lines.win.random())
                wait(500)
                meCheer++
                return@coroutineScope
            }
            // The foe glares back.
            val low = act.foeTo * 10 <= b.foeMax * 3
            val line = if (act.term.isNotBlank() && Random.nextInt(3) > 0) set.hurtTerm.random() else if (low) set.low.random() else set.hurt.random()
            say(Who.FOE, Lines.fill(line, foeName, act.term))
            emote(false, if (low) "💦" else "😠")
            if (!b.befriends) foeWind++
            wait(700)
            if (Random.nextInt(10) < 4) say(Who.ME, Lines.brag.random())
        }

        is Act.Miss -> {
            shownFoe = act.foe
            foeDown = act.foe == 0
            shownSp = act.spFrom
            shownMe = act.meFrom
            meDown = act.meFrom == 0
            meStatus = act.meStBefore
            foeStatus = act.foeStBefore
            val from = g.foe
            val to = g.me
            // The foe's own status may stop it.
            when (act.turn) {
                FoeTurn.STUCK -> {
                    Sound.play(Sound.Fx.ZAP)
                    foeHurt = 0.5f
                    foeHit++
                    emote(false, "😣")
                    shout(false, "Ngh…!")
                    say(Who.SYS, "$foeName is paralyzed! It can't move!")
                    wait(1300)
                    foeStatus = act.foeSt
                    shownSp = act.sp
                    emote(true, "😅")
                    say(Who.ME, listOf("Phew! Saved by the paralysis!", "Close one…", "助かった！ (Saved!)").random())
                    return@coroutineScope
                }
                FoeTurn.ASLEEP -> {
                    Sound.play(Sound.Fx.SLEEP)
                    emote(false, "💤")
                    say(Who.SYS, "$foeName is fast asleep…")
                    wait(1300)
                    foeStatus = act.foeSt
                    shownSp = act.sp
                    foeCheer++
                    emote(false, "💢")
                    shout(false, "Hm?! GRR!")
                    say(Who.SYS, "$foeName woke up, and it's angry!")
                    rage = (rage + 0.15f).coerceAtMost(1f)
                    return@coroutineScope
                }
                FoeTurn.SELF_HIT -> {
                    Sound.play(Sound.Fx.DIZZY)
                    say(Who.SYS, "$foeName is dazed…")
                    emote(false, "💫")
                    wait(800)
                    foeHurt = 1.2f
                    foeHit++
                    Sound.play(Sound.Fx.HURT)
                    launch { knock(false, 0.4f) }
                    shout(false, Lines.foeOw.random())
                    say(Who.SYS, "It hurt itself in its confusion!")
                    wait(1000)
                    foeStatus = act.foeSt
                    shownSp = act.sp
                    return@coroutineScope
                }
                FoeTurn.ATTACK -> {}
            }
            // The foe winds up, roars and strikes.
            foeWind++
            emote(false, if (act.heavy) "😈" else "💢")
            shout(false, Lines.foeCry.random())
            if (act.heavy) {
                Sound.play(Sound.Fx.ROAR, 0.7f)
                launch { dark.animateTo(0.8f, tween(220)) }
            }
            val foeStyle = pickStyle(false, act.heavy)
            say(
                Who.SYS,
                "$foeName used ${moveName(b.foe.element, foeStyle)}!" + when {
                    act.misses >= 3 -> " It's merciless!"
                    act.misses == 2 -> " It smells weakness!"
                    else -> ""
                },
            )
            wait(if (act.heavy) 420 else 260)
            foePower = if (act.heavy) 1.9f else 1.4f
            Sound.play(Sound.Fx.WHOOSH, 0.6f)
            attack(this, false, b.foe.element, foeStyle, g, act.heavy) { wait(it) }
            // Impact: your partner is knocked back hard.
            shots.add(Shot(K.RING, to, to, b.foe.element.main, now(), 440, 0))
            shots.add(Shot(K.SLASH, to, to, Color(0xFFFF8AA0), now(), 420, 0))
            shots.add(Shot(K.SPARKS, to, to, Color(0xFFFF4D6D), now(), 520, if (act.heavy) 2 else 1))
            if (act.heavy) shots.add(Shot(K.CROSS, to, to, Color(0xFFFF6B81), now(), 380, 0))
            shots.add(Shot(K.GLOW, to, to, Color(0xFFFF3D5E), now(), 520, if (act.heavy) 2 else 0))
            if (lively && act.heavy) shots.add(Shot(K.IMPACT, to, to, Color.White, now(), 130, 0))
            meHurt = if (act.heavy) 2f else 1.5f
            Sound.play(Sound.Fx.SMASH, if (act.heavy) 0.95f else 0.65f)
            Sound.play(Sound.Fx.HURT)
            shownMe = act.meTo
            // Hit-stop, then the knockback.
            if (lively) delay(if (act.heavy) 110L else 60L)
            meHit++
            launch { punch(if (act.heavy) 2 else 1) }
            launch { knock(true, if (act.heavy) 1f else 0.6f) }
            launch { flashOnce(Color(0xFFFF3D5E)) }
            launch { shakeOnce(true, act.heavy) }
            if (act.heavy) launch {
                delay(500)
                dark.animateTo(0f, tween(500))
            }
            emote(true, if (act.heavy) "😵" else "😖")
            shout(true, Lines.ow.random())
            if (act.label.isNotEmpty()) float(act.label, Color(0xFFFF6B81), Offset(to.x, to.y - 30 * g.px), true)
            if (act.heavy) float(listOf("OUCH!", "CRUNCH!", "WHAM!").random(), Color(0xFFFF5A5A), Offset(to.x - 20 * g.px, to.y - 72 * g.px), comic = true)
            wait(850)
            // What made it worse (or softer).
            if (act.sleepHit) {
                say(Who.SYS, "$meName was defenseless in its sleep! Double damage!")
                wait(1000)
            }
            if (act.dazedHit) {
                Sound.play(Sound.Fx.DIZZY, 0.7f)
                say(Who.SYS, "$meName is dazed and hurt itself too!")
                wait(1000)
            }
            if (act.weakened) {
                say(Who.SYS, "$foeName's ${act.foeStBefore.noun} weakened its attack!")
                wait(900)
            }
            if (act.drained) {
                shownSp = act.sp
                Sound.play(if (act.meStBefore == Status.BURN) Sound.Fx.BURN else Sound.Fx.POISON, 0.6f)
                say(Who.SYS, "The ${act.meStBefore.noun} drained $meName's special meter!")
                wait(1000)
            }
            shownSp = act.sp
            if (act.inflict != Status.NONE) afflict(true, act.inflict, meName, g, lively)
            meStatus = act.meSt
            foeStatus = act.foeSt
            // The foe gloats.
            foeCheer++
            Sound.play(Sound.Fx.LAUGH, 0.7f)
            shout(false, Lines.foeLaugh.random())
            emote(false, listOf("😈", "😏", "😤").random())
            rage = (rage + 0.1f).coerceAtMost(1f)
            val taunt = if (act.term.isNotBlank() && Random.nextBoolean()) set.tauntTerm.random() else set.taunt.random()
            say(Who.FOE, Lines.fill(taunt, foeName, act.term))
            wait(500)
            foeCheer++
            wait(800)
            when {
                act.meTo == 0 -> {
                    meDown = true
                    meStatus = Status.NONE
                    Sound.play(Sound.Fx.KO, 0.8f)
                    emote(true, "💫")
                    say(Who.SYS, "$meName fainted!")
                }
                act.meTo * 10 <= b.myMax * 3 -> {
                    emote(true, "😰")
                    say(Who.ME, Lines.worried.random())
                }
                Random.nextBoolean() -> {
                    emote(true, "😣")
                    say(Who.ME, Lines.hurt.random())
                }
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
            foeStatus = Status.NONE
            rage = 0f
            say(Who.SYS, act.line.ifEmpty { Lines.fill(set.intro, foeName, "") })
            if (!b.befriends) roar(0.6f)
            wait(900)
            emote(false, if (b.befriends) "❗" else "😠")
            foeCheer++
            if (!b.befriends) shout(false, Lines.foeCry.random())
            launch { dark.animateTo(0f, tween(700)) }
            if (act.line.isEmpty()) say(Who.FOE, set.boast.random())
        }

        is Act.Revive -> {
            shownFoe = act.foe
            shownSp = act.sp
            meDown = false
            shownMe = act.me
            meStatus = Status.NONE
            meCheer++
            Sound.play(Sound.Fx.COIN)
            emote(true, "❤️")
            say(Who.SYS, "$meName is back on its feet!")
        }

        is Act.Block -> {
            shownFoe = act.foe
            shownSp = act.sp
            shownMe = act.me
            foeWind++
            shout(false, Lines.foeCry.random())
            say(Who.SYS, "$foeName used ${b.foe.element.move}!")
            wait(260)
            foePower = 1.4f
            foeAtk++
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

        is Act.Whiff -> {
            shownFoe = act.foe
            shownSp = act.sp
            shownMe = act.me
            emote(true, "💫")
            say(Who.SYS, "$meName is dazed…")
            meWind++
            wait(380)
            Sound.play(Sound.Fx.WHOOSH, 0.7f, 0.8f)
            meAtk++
            wait(320)
            Sound.play(Sound.Fx.DIZZY)
            float("MISS", Color(0xFFB8B0C8), Offset(g.foe.x, g.foe.y - g.foeBox * 0.4f), big = true, comic = true)
            meStatus = Status.NONE
            foeCheer++
            say(Who.SYS, act.text)
            wait(900)
            say(Who.FOE, listOf("Ha! Missed me!", "Seeing double?", "Swing and a miss!", "Shake it off… if you can.").random())
        }

        is Act.Heal -> {
            shownMe = act.me
            if (act.cure) meStatus = Status.NONE
            meCheer++
            Sound.play(if (act.cure) Sound.Fx.CURE else Sound.Fx.COIN)
            emote(true, if (act.cure) "✨" else "💚")
            shots.add(Shot(K.GLOW, g.me, g.me, if (act.cure) Color(0xFF9EE8FF) else Good, now(), 700, 1))
            if (act.amount > 0) float("+${act.amount}", Good, Offset(g.me.x, g.me.y - g.meBox * 0.4f), big = true, comic = true)
            say(Who.SYS, act.text)
        }
    }
    Unit
}

internal suspend fun StageState.flashOnce(c: Color) {
    flashColor = c
    flash.snapTo(0f)
    flash.animateTo(1f, tween(70))
    flash.animateTo(0f, tween(160))
}

internal suspend fun StageState.shakeOnce(big: Boolean, huge: Boolean = false) = coroutineScope {
    val a = if (huge) 1.8f else if (big) 1.2f else 0.6f
    launch { for (v in listOf(1f, -0.85f, 0.65f, -0.45f, 0.25f, 0f)) shakeX.animateTo(v * a, tween(if (huge) 40 else 45)) }
    if (big) launch { for (v in listOf(-0.7f, 0.6f, -0.4f, 0.25f, 0f)) shakeY.animateTo(v * a, tween(50)) }
}

/** The stage punches in on an impact, then settles. */
internal suspend fun StageState.punch(level: Int) {
    zoom.snapTo(1f + 0.022f * (level + 1))
    zoom.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f))
}

/** A fighter is knocked back ([amount] of its box), then springs back. */
internal suspend fun StageState.knock(me: Boolean, amount: Float) {
    val a = if (me) meKnock else foeKnock
    a.animateTo(amount, tween(70))
    a.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 260f))
}

/** The foe roars: the stage darkens, it crouches, everything shakes. */
private suspend fun StageState.roar(dim: Float) = coroutineScope {
    launch { dark.animateTo(dim, tween(300)) }
    Sound.play(Sound.Fx.ROAR, 0.8f)
    foeWind++
    launch { shakeOnce(true) }
    rage = maxOf(rage, 0.3f)
}

/** A status lands on a fighter: a burst in its color, its sound, a line saying what it does. */
private suspend fun StageState.afflict(onMe: Boolean, st: Status, name: String, g: Geo, lively: Boolean) {
    val at = if (onMe) g.me else g.foe
    val t = SystemClock.uptimeMillis()
    shots.add(Shot(K.BURST, at, at, st.color, t, 600, 2))
    shots.add(Shot(K.RING, at, at, st.color, t, 520, 1))
    shots.add(Shot(K.SPARKS, at, at, st.color, t, 560, 1))
    Sound.play(
        when (st) {
            Status.POISON -> Sound.Fx.POISON
            Status.PARALYZE -> Sound.Fx.ZAP
            Status.SLEEP -> Sound.Fx.SLEEP
            Status.DAZE -> Sound.Fx.DIZZY
            Status.BURN -> Sound.Fx.BURN
            Status.NONE -> Sound.Fx.HIT
        },
    )
    if (onMe) {
        meStatus = st
        meHurt = 0.6f
        meHit++
    } else {
        foeStatus = st
        foeHurt = 0.6f
        foeHit++
    }
    emote(onMe, st.emoji)
    val what = if (onMe) {
        when (st) {
            Status.PARALYZE -> "Its special meter can't charge!"
            Status.SLEEP -> "Answer right to wake it!"
            Status.DAZE -> "It may hurt itself!"
            else -> "It saps the special meter!"
        }
    } else {
        "It's open: your hits charge double!"
    }
    say(Who.SYS, "$name ${st.word}! $what")
    delay(if (lively) 1300 else 450)
}

/** A move's projectiles for an element, from [f] to [t], and how long until they land. */
internal fun volley(e: Element, f: Offset, t: Offset, at: Long, px: Float): Pair<List<Shot>, Int> {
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
                val fall = 26 * d * k * k
                drawCircle(c, 4.5f * d * (1 - k * 0.8f), Offset(t.x + cos(a) * dist, t.y + sin(a) * dist + fall), alpha = 1 - k * 0.8f, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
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
        in K.LOB..K.WAVE -> drawMoveShot(s, k)
        in K.GLOW..K.STAFF -> drawFxShot(s, k)
        K.SPARKS -> {
            // Streaks flying out of the impact (more for a stronger hit).
            val n = 10 + s.seed.coerceIn(0, 3) * 5
            val e = 1 - (1 - k) * (1 - k)
            for (i in 0 until n) {
                val ang = r.nextFloat() * 6.283f
                val reach = (38 + r.nextFloat() * (60 + s.seed * 18)) * d
                val dx = cos(ang)
                val dy = sin(ang)
                val p1 = Offset(t.x + dx * reach * e, t.y + dy * reach * e)
                val p0 = Offset(t.x + dx * reach * e * 0.55f, t.y + dy * reach * e * 0.55f)
                drawLine(if (i % 3 == 0) Color.White else s.c, p0, p1, (3.2f - 2.2f * k) * d, cap = StrokeCap.Round, alpha = 1 - k, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            }
        }
        K.LINES -> {
            // Speed lines rushing in on the target.
            val far = size.maxDimension
            for (i in 0 until 28) {
                val ang = i * 6.283f / 28 + r.nextFloat() * 0.12f
                val dx = cos(ang)
                val dy = sin(ang)
                val inner = (70 + r.nextFloat() * 50) * d * (1.3f - k * 0.5f)
                drawLine(
                    Color.White, Offset(t.x + dx * far, t.y + dy * far), Offset(t.x + dx * inner, t.y + dy * inner),
                    (1.2f + r.nextFloat() * 2.6f) * d, alpha = 0.5f * (if (k < 0.15f) k / 0.15f else 1 - k),
                )
            }
        }
        K.CROSS -> {
            // Two slashes crossing on the target.
            val len = 70 * d * (0.4f + k * 0.8f)
            val a = 1 - k
            for (sign in listOf(1f, -1f)) {
                val dx = 0.7071f * len
                val dy = 0.7071f * len * sign
                drawLine(s.c, Offset(t.x - dx, t.y - dy), Offset(t.x + dx, t.y + dy), 9 * d * a, cap = StrokeCap.Round, alpha = 0.55f * a)
                drawLine(Color.White, Offset(t.x - dx, t.y - dy), Offset(t.x + dx, t.y + dy), 4 * d * a, cap = StrokeCap.Round, alpha = a)
            }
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
private fun Plate(name: String, sub: String, hp: Int, max: Int, sp: Int?, status: Status, modifier: Modifier, square: Boolean = false) {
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
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name, color = PlateInk, fontWeight = FontWeight.Black, fontSize = fsp(13f), lineHeight = fsp(15f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (status != Status.NONE) {
                    Spacer(Modifier.width(3.dp))
                    StatusBadge(status)
                }
            }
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
                .padding(start = 12.dp, end = if (s.who == Who.ME && dev.shugyo.game.Speak.hasJapanese(s.text)) 62.dp else 12.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                full.take(shown), color = PlateInk, fontWeight = FontWeight.Bold, fontSize = fsp(13f), lineHeight = fsp(16f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        // Japanese in the line: hear how it's said.
        if (s.who == Who.ME && dev.shugyo.game.Speak.hasJapanese(s.text)) {
            SayButton(s.text, Modifier.align(Alignment.CenterEnd).padding(top = 8.dp, end = 10.dp))
        }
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
    if (t.comic) {
        val tilt = remember(t.id) { Random.nextInt(-14, 14).toFloat() }
        Box(
            Modifier
                .zIndex(4f)
                .offset { IntOffset((t.at.x - half).roundToInt(), (t.at.y - half / 2).roundToInt()) }
                .graphicsLayer {
                    val sc = if (v < 0.12f) 0.3f + v / 0.12f * 1.1f else if (v < 0.22f) 1.4f - (v - 0.12f) / 0.1f * 0.3f else 1.1f
                    scaleX = sc
                    scaleY = sc
                    rotationZ = tilt
                    translationY = -v * 18.dp.toPx()
                    alpha = if (v > 0.75f) 1 - (v - 0.75f) / 0.25f else 1f
                },
        ) {
            Text(
                t.text, color = Color(0xFF2A0A12), fontWeight = FontWeight.Black, fontSize = 26.sp,
                style = TextStyle(drawStyle = Stroke(width = 9f, join = androidx.compose.ui.graphics.StrokeJoin.Round)),
            )
            Text(t.text, color = t.color, fontWeight = FontWeight.Black, fontSize = 26.sp)
        }
        return
    }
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
