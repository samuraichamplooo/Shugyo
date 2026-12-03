package dev.shugyo.data

import java.time.LocalDate
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Spaced repetition, like Anki. A new or missed card goes through short learning steps (by default it
 * comes back in 1 minute, then 10), so you recall it again while it's fresh; once you know it, it moves
 * on to days, in boxes: knowing it moves it up a box and it comes back later.
 */
object Srs {
    /** Days until a card in each box is due again. */
    private val intervals = intArrayOf(0, 1, 2, 4, 8, 16, 32, 64)
    const val MASTERED_BOX = 4

    enum class Grade { AGAIN, HARD, GOOD, EASY }

    /** Learning steps, in seconds, for each choice in Settings. */
    val stepChoices = listOf(listOf(60, 600), listOf(60, 300, 900), listOf(30, 120, 600), emptyList())
    val stepLabels = listOf("1m → 10m", "1m → 5m → 15m", "30s → 2m → 10m", "Off")

    fun steps(): List<Int> = stepChoices[Prefs.current.learnSteps.coerceIn(0, stepChoices.size - 1)]

    fun now() = System.currentTimeMillis()

    fun today(): Long = LocalDate.now().toEpochDay()

    fun termCard(t: Term) = "t:${t.id}"
    fun figureCard(f: Figure) = "f:${f.id}"
    fun factCard(c: FactCard) = "c:${c.id}"
    fun outcomeCard(o: Objective) = "o:${o.id}"
    fun conceptCard(o: Objective, i: Int) = "l:${o.id}:$i"

    /** The lesson steps worth a card: the ones that teach something (not a one-line hello). */
    fun concepts(o: Objective): List<Int> = o.lesson.indices.filter { o.lesson[it].text.length >= 60 }

    /** Key terms, facts and explained diagrams: what a set's mastery is measured on. */
    fun coreIds(deck: Deck): List<String> =
        deck.terms.map { termCard(it) } + deck.cards.map { factCard(it) } +
            deck.figures.filter { it.explain.isNotBlank() }.map { figureCard(it) }

    /**
     * Every card with the objective it belongs to, in the book's order: for each learning outcome, its
     * outcome card, the lesson's concepts, then its key terms, facts and diagrams.
     */
    fun inBookOrder(deck: Deck): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>()
        fun add(id: String, oid: String) {
            if (seen.add(id)) out.add(id to oid)
        }
        for (o in deck.objectives) {
            if (o.answer.isNotBlank()) add(outcomeCard(o), o.id)
            for (i in concepts(o)) add(conceptCard(o, i), o.id)
            for (t in deck.termsFor(o)) if (t.objective == o.id || deck.objective(t.objective) == null) add(termCard(t), o.id)
            for (c in deck.cardsFor(o)) add(factCard(c), o.id)
            for (f in deck.figuresFor(o)) if (f.explain.isNotBlank()) add(figureCard(f), o.id)
        }
        for (t in deck.terms) add(termCard(t), t.objective)
        for (id in cardIds(deck)) add(id, "")
        return out
    }

    /** Every flashcard in a set: its key terms, its fact cards, then its explained diagrams. */
    fun cardIds(deck: Deck): List<String> =
        coreIds(deck) + deck.objectives.filter { it.answer.isNotBlank() }.map { outcomeCard(it) } +
            deck.objectives.flatMap { o -> concepts(o).map { conceptCard(o, it) } }

    fun grade(s: CardState?, g: Grade, at: Long = now()): CardState {
        val cur = s ?: CardState()
        val steps = steps()
        val learning = s == null || cur.step >= 0
        if (steps.isNotEmpty() && (learning || g == Grade.AGAIN)) {
            // Learning (new, or relearning a miss): short steps measured in minutes.
            val step = if (learning) cur.step.coerceIn(0, steps.size - 1) else 0
            val lapse = if (!learning && g == Grade.AGAIN) 1 else 0
            val box0 = if (lapse == 1) (cur.box - 2).coerceAtLeast(0) else cur.box
            fun stay(seconds: Int, k: Int) = cur.copy(box = box0, due = today(), reps = cur.reps + 1, lapses = cur.lapses + lapse, step = k, dueAt = at + seconds * 1000L)
            fun graduate(box: Int): CardState {
                val b = box.coerceIn(1, intervals.size - 1)
                return CardState(box = b, due = today() + intervals[b], reps = cur.reps + 1, lapses = cur.lapses, step = -1, dueAt = 0)
            }
            return when (g) {
                Grade.AGAIN -> stay(steps[0], 0)
                Grade.HARD -> stay(if (step + 1 < steps.size) (steps[step] + steps[step + 1]) / 2 else steps[step] * 3 / 2, step)
                Grade.GOOD -> if (step + 1 < steps.size) stay(steps[step + 1], step + 1) else graduate(box0 + 1)
                Grade.EASY -> graduate(maxOf(box0 + 2, 2))
            }
        }
        val box = when (g) {
            Grade.AGAIN -> 0
            Grade.HARD -> maxOf(1, cur.box)
            Grade.GOOD -> cur.box + 1
            Grade.EASY -> cur.box + 2
        }.coerceIn(0, intervals.size - 1)
        val due = today() + intervals[box]
        return CardState(
            box = box,
            due = due,
            reps = cur.reps + 1,
            lapses = cur.lapses + if (g == Grade.AGAIN && cur.reps > 0) 1 else 0,
        )
    }

    /** When a card graded [g] comes back: "1m", "10m", "1d", "4d". */
    fun nextLabel(s: CardState?, g: Grade): String {
        val at = now()
        val n = grade(s, g, at)
        if (n.step >= 0) {
            val sec = ((n.dueAt - at) / 1000).toInt()
            return if (sec < 60) "${sec}s" else if (sec < 3600) "${(sec + 30) / 60}m" else "${(sec + 1800) / 3600}h"
        }
        val days = n.due - today()
        return if (days <= 0) "soon" else "${days}d"
    }

    /** Cards due now: reviews due today, and learning cards whose minutes are up. */
    fun dueCards(deck: Deck, p: Progress): List<String> {
        val t = today()
        val n = now()
        return cardIds(deck).filter { id -> p.cards[id]?.let { if (it.step >= 0) it.dueAt <= n else it.due <= t } ?: false }
    }

    /** Learning cards coming back within the hour (they join a session when their minutes are up). */
    fun learningSoon(deck: Deck, p: Progress): Map<String, Long> {
        val n = now()
        return cardIds(deck).mapNotNull { id -> p.cards[id]?.takeIf { it.step >= 0 && it.dueAt > n && it.dueAt - n <= 3_600_000 }?.let { id to it.dueAt } }.toMap()
    }

    fun newCards(deck: Deck, p: Progress): List<String> = cardIds(deck).filter { it !in p.cards }

    /** How many new cards you can still start today in this set. */
    fun newLeftToday(p: Progress): Int {
        val used = if (p.newDay == today()) p.newToday else 0
        return (Prefs.current.newCardsPerDay - used).coerceAtLeast(0)
    }

    fun noteNewSeen(p: Progress) {
        val t = today()
        if (p.newDay != t) {
            p.newDay = t
            p.newToday = 0
        }
        p.newToday++
    }

    /** Cards waiting today: everything due plus today's share of new ones. */
    fun waitingToday(deck: Deck, p: Progress): Int =
        dueCards(deck, p).size + min(newCards(deck, p).size, newLeftToday(p))

    /** 0..1: how well you know a set, from cards, objectives and quiz answers. */
    fun mastery(deck: Deck, p: Progress): Float {
        val ids = coreIds(deck)
        val cards = if (ids.isEmpty()) 0f else
            ids.sumOf { min(p.cards[it]?.box ?: 0, MASTERED_BOX) }.toFloat() / (MASTERED_BOX * ids.size)
        val objectives = if (deck.objectives.isEmpty()) cards else
            deck.objectives.count { it.id in p.learned }.toFloat() / deck.objectives.size
        val quiz = if (deck.questions.isEmpty()) cards else
            deck.questions.count { (p.qRight[it.id] ?: 0) > 0 && (p.qRight[it.id] ?: 0) >= (p.qWrong[it.id] ?: 0) }
                .toFloat() / deck.questions.size
        return (0.45f * cards + 0.3f * objectives + 0.25f * quiz).coerceIn(0f, 1f)
    }
}

/** XP, trainer level and the daily streak, shared by every study set. */
object Stats {
    /** Each XP award as it happens, so the screen can float a "+12 XP". */
    val gained = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 16)

    /** Each level-up (old level to new), for the level-up chime and your partner's evolution. */
    val levelUps = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 4)

    /** XP needed to reach a level: 0, 100, 300, 600, 1000… */
    fun xpFor(level: Int) = 50 * level * (level - 1)

    fun level(xp: Int): Int {
        var l = ((1 + sqrt(1 + xp / 12.5)) / 2).toInt().coerceAtLeast(1)
        while (xpFor(l + 1) <= xp) l++
        while (l > 1 && xpFor(l) > xp) l--
        return l
    }

    /** 0..1 progress through the current level. */
    fun levelProgress(xp: Int): Float {
        val l = level(xp)
        val a = xpFor(l)
        val b = xpFor(l + 1)
        return ((xp - a).toFloat() / (b - a)).coerceIn(0f, 1f)
    }

    fun rank(level: Int) = when {
        level >= 30 -> "Kensei 剣聖"
        level >= 20 -> "Master 師範"
        level >= 12 -> "Samurai 侍"
        level >= 6 -> "Rōnin 浪人"
        level >= 3 -> "Student 門弟"
        else -> "Beginner 初心"
    }

    /** XP today, with the streak kept up to date (a day with any study keeps it going). */
    fun xpToday(): Int {
        val s = Prefs.current
        return if (s.lastStudyDay == Srs.today()) s.xpToday else 0
    }

    fun streakNow(): Int {
        val s = Prefs.current
        val t = Srs.today()
        return if (s.lastStudyDay >= t - 1) s.streak else 0
    }

    fun award(points: Int) {
        if (points <= 0) return
        val xp = if (Bag.current.teaLeft > 0) points * 2 else points
        gained.tryEmit(xp)
        Bag.note(Bag.Ev.XP, xp)
        val before = level(Prefs.current.xp)
        val after = level(Prefs.current.xp + xp)
        if (after > before) levelUps.tryEmit(before to after)
        val t = Srs.today()
        Prefs.update { s ->
            val streak = when {
                s.lastStudyDay == t -> s.streak
                s.lastStudyDay == t - 1 -> s.streak + 1
                else -> 1
            }
            s.copy(
                xp = s.xp + xp,
                xpToday = (if (s.lastStudyDay == t) s.xpToday else 0) + xp,
                streak = streak,
                bestStreak = maxOf(s.bestStreak, streak),
                lastStudyDay = t,
            )
        }
    }
}
