package dev.shugyo.data

import android.content.Context
import android.content.SharedPreferences
import dev.shugyo.game.Creatures
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Your dojo record: lifetime numbers (best streak, right answers, spars, trials, bosses), the coins that
 * streaks pay, and the goals that unlock evolutions, supers and the gear you can't buy.
 */
object Goals {
    data class Record(
        val right: Int = 0,
        val bestStreak: Int = 0,
        val lessons: Int = 0,
        val trials: Int = 0,
        val bosses: Int = 0,
        val specials: Int = 0,
        val friends: Int = 0,
        /** Study sets whose whole dojo (every lesson) you've passed. */
        val dojos: Int = 0,
        /** The highest stage your partner has reached (it never goes back). */
        val earnedStage: Int = 1,
        /** The stage whose evolution scene you've seen. */
        val shownStage: Int = 1,
    )

    class Goal(val id: String, val text: String, val emoji: String, val have: (Record) -> Int, val need: Int) {
        fun met(r: Record) = have(r) >= need
        fun progress(r: Record) = have(r).coerceAtMost(need) to need
    }

    val goals = listOf(
        Goal("streak10", "Land 10 right in a row", "🔥", { it.bestStreak }, 10),
        Goal("streak15", "Land 15 right in a row", "🔥", { it.bestStreak }, 15),
        Goal("streak20", "Land 20 right in a row", "💥", { it.bestStreak }, 20),
        Goal("lessons3", "Pass 3 lesson spars", "⛩", { it.lessons }, 3),
        Goal("dojo1", "Finish every lesson in a set's dojo", "🥋", { it.dojos }, 1),
        Goal("trials2", "Earn 2 section trial seals", "🏯", { it.trials }, 2),
        Goal("boss1", "Defeat a Shihan (pass a mock exam)", "👹", { it.bosses }, 1),
        Goal("right100", "Get 100 answers right", "📚", { it.right }, 100),
        Goal("right500", "Get 500 answers right", "📚", { it.right }, 500),
        Goal("friends10", "Befriend 10 creatures", "🤝", { it.friends }, 10),
    ).associateBy { it.id }

    private var sp: SharedPreferences? = null
    private val _state = MutableStateFlow(Record())
    val state: StateFlow<Record> = _state
    val current get() = _state.value

    /** Your partner evolves: (from stage, to stage). */
    val evolutions = MutableSharedFlow<Pair<Int, Int>>(extraBufferCapacity = 2)

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("goals", Context.MODE_PRIVATE)
        sp = p
        // Partners that evolved before evolutions needed goals keep their stage.
        val before = Creatures.stage(Stats.level(Prefs.current.xp))
        _state.value = Record(
            right = p.getInt("right", 0),
            bestStreak = p.getInt("bestStreak", 0),
            lessons = p.getInt("lessons", 0),
            trials = p.getInt("trials", 0),
            bosses = p.getInt("bosses", 0),
            specials = p.getInt("specials", 0),
            friends = p.getInt("friends", 0),
            dojos = p.getStringSet("dojoDecks", null)?.size ?: 0,
            earnedStage = p.getInt("earnedStage", before),
            shownStage = p.getInt("shownStage", before),
        )
        if (!p.contains("earnedStage")) save(current)
    }

    @Synchronized
    private fun update(f: (Record) -> Record) {
        val r = f(current)
        _state.value = r
        save(r)
    }

    private fun save(r: Record) {
        sp?.edit()
            ?.putInt("right", r.right)
            ?.putInt("bestStreak", r.bestStreak)
            ?.putInt("lessons", r.lessons)
            ?.putInt("trials", r.trials)
            ?.putInt("bosses", r.bosses)
            ?.putInt("specials", r.specials)
            ?.putInt("friends", r.friends)
            ?.putInt("earnedStage", r.earnedStage)
            ?.putInt("shownStage", r.shownStage)
            ?.apply()
    }

    fun met(id: String) = id.isBlank() || goals[id]?.met(current) ?: true

    // ---------------------------------------------------------------- evolution

    /**
     * Stage 2: level 10 and 3 lesson spars passed, or a whole dojo finished (so working through a set's
     * lessons always earns at least one evolution). Stage 3: level 25, 2 trials cleared and a Shihan defeated.
     */
    fun stage(level: Int): Int {
        val byLevel = Creatures.stage(level)
        var st = 1
        if ((byLevel >= 2 && met("lessons3")) || met("dojo1")) st = 2
        if (byLevel >= 3 && st == 2 && met("trials2") && met("boss1")) st = 3
        return maxOf(st, current.earnedStage)
    }

    /** What the next evolution still needs: (what, done) lines; empty when fully evolved. */
    fun nextEvolution(level: Int): List<Pair<String, Boolean>> = when (stage(level)) {
        1 -> listOf("Reach Lv 10" to (level >= 10), goalLine("lessons3"), "…or finish every lesson in a set's dojo" to met("dojo1"))
        2 -> listOf("Reach Lv 25" to (level >= 25), goalLine("trials2"), goalLine("boss1"))
        else -> emptyList()
    }

    private fun goalLine(id: String): Pair<String, Boolean> {
        val g = goals.getValue(id)
        val (have, need) = g.progress(current)
        return (if (need > 1) "${g.text} ($have/$need)" else g.text) to g.met(current)
    }

    /** Starts the evolution scene if your partner has newly reached a stage. */
    fun checkEvolution() {
        if (sp == null || !Creatures.hasPartner()) return
        val st = stage(Stats.level(Prefs.current.xp))
        val shown = current.shownStage
        if (st > shown) {
            update { it.copy(shownStage = st, earnedStage = maxOf(it.earnedStage, st)) }
            evolutions.tryEmit(shown to st)
        } else if (st > current.earnedStage) {
            update { it.copy(earnedStage = st) }
        }
    }

    // ---------------------------------------------------------------- counting

    /** Every answer: right answers and streaks pay out at milestones. [streak] is the run so far. */
    fun answer(ok: Boolean, streak: Int) {
        if (sp == null || !ok) return
        val before = current
        update { it.copy(right = it.right + 1, bestStreak = maxOf(it.bestStreak, streak)) }
        val r = current
        when {
            streak == 10 -> {
                Bag.give("potion")
                Bag.earn(25, "🔥 10 in a row! +🧪 Potion")
            }
            streak == 15 -> {
                Bag.give("herb")
                Bag.earn(50, "🔥🔥 15 in a row! +🌿 Revival Herb")
            }
            streak == 20 -> Bag.earn(80, "💥 20 in a row!")
            streak > 20 && streak % 5 == 0 -> Bag.earn(100, "💥 $streak in a row!")
        }
        for (milestone in listOf(100, 250, 500, 1000)) {
            if (before.right < milestone && r.right >= milestone) Bag.earn(milestone / 2, "📚 $milestone right answers!")
        }
        // Anything this unlocked.
        for (g in goals.values) {
            if (!g.met(before) && g.met(r)) {
                val gear = Gear.items.filter { it.goal == g.id }
                for (item in gear) Bag.news.tryEmit("🎁 Unlocked: ${item.emoji} ${item.name}!")
                if (g.id == "streak10" && Creatures.hasPartner()) Bag.news.tryEmit("⚡ ${g.emoji} A new super move may be ready!")
            }
        }
    }

    /** Things done that goals count (lessons, trials, specials, befriending). */
    fun event(ev: Bag.Ev) {
        if (sp == null) return
        when (ev) {
            Bag.Ev.LESSON -> update { it.copy(lessons = it.lessons + 1) }
            Bag.Ev.SPECIAL -> update { it.copy(specials = it.specials + 1) }
            Bag.Ev.BEFRIEND -> update { it.copy(friends = it.friends + 1) }
            else -> return
        }
        checkEvolution()
    }

    /**
     * Counts [deckId]'s dojo as finished if you've passed every one of its lessons (each set once). Called when
     * a lesson is passed and when a set is opened, so dojos finished before this existed count too.
     */
    fun dojoCheck(deckId: String, objectives: List<String>, learned: Set<String>) {
        val p = sp ?: return
        if (objectives.isEmpty() || !objectives.all { it in learned }) return
        val done = p.getStringSet("dojoDecks", null)?.toMutableSet() ?: mutableSetOf()
        if (!done.add(deckId)) return
        p.edit().putStringSet("dojoDecks", done).apply()
        val first = current.dojos == 0
        update { it.copy(dojos = done.size) }
        if (first) Bag.news.tryEmit("🥋 Dojo complete! Your partner feels a change coming…")
        checkEvolution()
    }

    /** A section's seal earned in a trial: counts the sections sealed (each once). */
    fun trialCleared() {
        if (sp == null) return
        val sealed = Trials.sealCount()
        update { it.copy(trials = maxOf(it.trials, sealed)) }
        checkEvolution()
    }

    /** A Shihan defeated (a mock exam passed). */
    fun bossDefeated() {
        if (sp == null) return
        val first = current.bosses == 0
        update { it.copy(bosses = it.bosses + 1) }
        if (first) {
            for (item in Gear.items.filter { it.goal == "boss1" }) Bag.news.tryEmit("🎁 Unlocked: ${item.emoji} ${item.name}!")
        }
        checkEvolution()
    }
}

/**
 * Gear for your partner: headbands, hats, masks and blades. Most you buy with coins; some can only be
 * earned (their [Item.goal]). One per slot.
 */
object Gear {
    enum class Slot(val label: String) { HEAD("Head"), FACE("Face"), BACK("Blade") }

    class Item(val id: String, val slot: Slot, val name: String, val emoji: String, val price: Int, val what: String, val goal: String = "")

    val items = listOf(
        Item("band_navy", Slot.HEAD, "Ninja Headband", "🥷", 60, "A navy hitai-ate with a steel plate."),
        Item("band_black", Slot.HEAD, "Shadow Headband", "🌑", 80, "Black cloth, dark steel. For night missions."),
        Item("band_red", Slot.HEAD, "Crimson Headband", "🎌", 100, "A red hitai-ate that says you mean business."),
        Item("oni_horns", Slot.HEAD, "Oni Horns", "👹", 90, "Little red demon horns."),
        Item("fox_mask", Slot.HEAD, "Kitsune Mask", "🦊", 110, "A festival fox mask, worn to the side."),
        Item("kasa", Slot.HEAD, "Ronin's Straw Hat", "🎋", 120, "A wide straw kasa for the wandering warrior."),
        Item("kabuto", Slot.HEAD, "Samurai Kabuto", "⛑️", 200, "A lacquered helmet with a golden crest."),
        Item("menpo", Slot.FACE, "Samurai Half Mask", "👺", 150, "A red lacquered menpō with a fierce mustache."),
        Item("ninja_mask", Slot.FACE, "Ninja Face Wrap", "😶", 90, "Cloth over the face. Silent and focused."),
        Item("bo", Slot.BACK, "Bō Staff", "🥢", 100, "A long oak staff, carried on the back."),
        Item("katana", Slot.BACK, "Katana", "🗡️", 150, "A black-sheathed blade with a gold guard."),
        Item("katana_red", Slot.BACK, "Crimson Katana", "⚔️", 220, "A red sheath, a sharper attitude."),
        Item("twin", Slot.BACK, "Twin Katanas", "⚔️", 300, "Two blades crossed on the back."),
        // Earned, not bought.
        Item("band_scholar", Slot.HEAD, "Scholar's Headband", "📚", 0, "For 100 right answers.", "right100"),
        Item("band_blaze", Slot.HEAD, "Blazing Headband", "🔥", 0, "For landing 15 in a row.", "streak15"),
        Item("katana_dragon", Slot.BACK, "Dragon Katana", "🐉", 0, "For landing 20 in a row.", "streak20"),
        Item("kabuto_gold", Slot.HEAD, "Shihan's Golden Kabuto", "👑", 0, "For defeating a Shihan.", "boss1"),
        Item("menpo_gold", Slot.FACE, "Golden Menpō", "🌟", 0, "For 500 right answers.", "right500"),
    )

    fun item(id: String) = items.firstOrNull { it.id == id }
}
