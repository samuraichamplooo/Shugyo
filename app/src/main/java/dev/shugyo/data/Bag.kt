package dev.shugyo.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/**
 * Your bag: coins, battle items, stage themes, and today's three quests. Studying fills it: quests pay
 * coins (and a bonus for all three), battles won pay a little, an exam passed pays a lot.
 */
object Bag {
    data class State(
        val coins: Int = 0,
        val smoke: Int = 1,
        val guard: Int = 1,
        val tea: Int = 0,
        /** Revival Herbs: the only way to get a knocked-out partner back up without starting over. */
        val herb: Int = 1,
        val potion: Int = 2,
        val antidote: Int = 1,
        /** Power Scrolls: fill the special meter. */
        val power: Int = 1,
        /** Right answers left on the Focus Tea you drank (double XP while > 0). */
        val teaLeft: Int = 0,
        val themes: Set<String> = setOf("dojo", "mix"),
        val theme: String = "mix",
        val day: Long = 0,
        val quests: List<String> = emptyList(),
        val progress: Map<String, Int> = emptyMap(),
        val done: Set<String> = emptySet(),
        val bonus: Boolean = false,
        /** Shiny creatures you've beaten or befriended (their species keys). */
        val shiny: Set<String> = emptySet(),
        /** Gear you've bought ([Gear] ids). */
        val gear: Set<String> = emptySet(),
        /** Gear your partner has on (one per slot). */
        val worn: Set<String> = emptySet(),
    )

    /** Things you do that quests count. */
    enum class Ev { RIGHT, STREAK5, SPECIAL, KO, BEFRIEND, CARD, LESSON, TRIAL, XP }

    class Quest(val id: String, val ev: Ev, val target: Int, val coins: Int, val title: String, val emoji: String)

    val catalog = listOf(
        Quest("right10", Ev.RIGHT, 10, 20, "Get 10 answers right", "✅"),
        Quest("right25", Ev.RIGHT, 25, 40, "Get 25 answers right", "✅"),
        Quest("streak5", Ev.STREAK5, 1, 30, "Get 5 right in a row", "🔥"),
        Quest("special", Ev.SPECIAL, 1, 30, "Land a special move", "⚡"),
        Quest("ko3", Ev.KO, 3, 30, "Win 3 battles", "⚔️"),
        Quest("friend2", Ev.BEFRIEND, 2, 30, "Befriend 2 creatures", "🤝"),
        Quest("cards20", Ev.CARD, 20, 25, "Review 20 flashcards", "🃏"),
        Quest("lesson1", Ev.LESSON, 1, 30, "Pass a lesson spar", "⛩"),
        Quest("trial1", Ev.TRIAL, 1, 40, "Finish a section trial", "🏯"),
        Quest("xp150", Ev.XP, 150, 30, "Earn 150 XP", "⭐"),
    )
    const val BONUS = 50

    class Item(val id: String, val emoji: String, val name: String, val price: Int, val what: String)

    val items = listOf(
        Item("herb", "🌿", "Revival Herb", 60, "Brings a knocked-out partner back with half its HP. Without one, a knockout means starting the fight over."),
        Item("potion", "🧪", "Potion", 25, "Restores HP in the middle of a fight."),
        Item("antidote", "💊", "Antidote", 20, "Cures poison, burns, paralysis, sleep and daze."),
        Item("power", "⚡", "Power Scroll", 35, "Fills the special meter: your next right answer is the special move."),
        Item("guard", "🛡️", "Guard Charm", 25, "Raise it before you answer: blocks the next counterattack."),
        Item("smoke", "💨", "Smoke Bomb", 20, "Clears away two wrong choices on a question (not in exams)."),
        Item("tea", "🍵", "Focus Tea", 40, "Double XP for your next 10 right answers."),
    )

    class Theme(val id: String, val emoji: String, val name: String, val price: Int)

    val themes = listOf(
        Theme("mix", "🎲", "Mix it up: a new stage every dojo", 0),
        Theme("dojo", "🥋", "Dojo", 0),
        Theme("sakura", "🌸", "Sakura Garden", 80),
        Theme("night", "🌙", "Moonlit Night", 80),
        Theme("sea", "🌊", "Seaside", 80),
        Theme("volcano", "🌋", "Volcano", 120),
        Theme("shrine", "⛩️", "Shrine Gate", 120),
    )

    private var sp: SharedPreferences? = null
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    val current get() = _state.value

    /** Things worth a pop on screen ("🎯 Quest done! +30 🪙"). */
    val news = MutableSharedFlow<String>(extraBufferCapacity = 8)

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("bag", Context.MODE_PRIVATE)
        sp = p
        _state.value = State(
            coins = p.getInt("coins", 0),
            smoke = p.getInt("smoke", 1),
            guard = p.getInt("guard", 1),
            tea = p.getInt("tea", 0),
            herb = p.getInt("herb", 1),
            potion = p.getInt("potion", 2),
            antidote = p.getInt("antidote", 1),
            power = p.getInt("power", 1),
            teaLeft = p.getInt("teaLeft", 0),
            themes = (p.getStringSet("themes", null)?.toSet() ?: emptySet()) + "dojo" + "mix",
            theme = (p.getString("theme", "mix") ?: "mix").let { if (it == "dojo" && !p.getBoolean("mix1", false)) "mix" else it },
            day = p.getLong("day", 0),
            quests = p.getString("quests", "").orEmpty().split(",").filter { it.isNotBlank() },
            progress = p.getString("progress", "").orEmpty().split(",").mapNotNull {
                val k = it.substringBefore(":", "")
                val v = it.substringAfter(":", "").toIntOrNull()
                if (k.isBlank() || v == null) null else k to v
            }.toMap(),
            done = p.getStringSet("done", null)?.toSet() ?: emptySet(),
            bonus = p.getBoolean("bonus", false),
            shiny = p.getStringSet("shiny", null)?.toSet() ?: emptySet(),
            gear = p.getStringSet("gear", null)?.toSet() ?: emptySet(),
            worn = p.getStringSet("worn", null)?.toSet() ?: emptySet(),
        )
        rollDay()
        p.edit().putBoolean("mix1", true).apply()
    }

    @Synchronized
    private fun update(f: (State) -> State) {
        val s = f(_state.value)
        _state.value = s
        sp?.edit()
            ?.putInt("coins", s.coins)
            ?.putInt("smoke", s.smoke)
            ?.putInt("guard", s.guard)
            ?.putInt("tea", s.tea)
            ?.putInt("herb", s.herb)
            ?.putInt("potion", s.potion)
            ?.putInt("antidote", s.antidote)
            ?.putInt("power", s.power)
            ?.putInt("teaLeft", s.teaLeft)
            ?.putStringSet("themes", s.themes)
            ?.putString("theme", s.theme)
            ?.putLong("day", s.day)
            ?.putString("quests", s.quests.joinToString(","))
            ?.putString("progress", s.progress.entries.joinToString(",") { "${it.key}:${it.value}" })
            ?.putStringSet("done", s.done)
            ?.putBoolean("bonus", s.bonus)
            ?.putStringSet("shiny", s.shiny)
            ?.putStringSet("gear", s.gear)
            ?.putStringSet("worn", s.worn)
            ?.apply()
    }

    /** A new day brings three new quests (all different kinds), the same for the whole day. */
    fun rollDay() {
        val t = Srs.today()
        if (current.day == t && current.quests.size == 3) return
        val picked = catalog.shuffled(Random(t * 7919)).distinctBy { it.ev }.take(3).map { it.id }
        update { it.copy(day = t, quests = picked, progress = emptyMap(), done = emptySet(), bonus = false) }
    }

    fun quest(id: String) = catalog.firstOrNull { it.id == id }

    /** Counts something you did toward today's quests, paying out any that complete. */
    fun note(ev: Ev, n: Int = 1) {
        if (sp == null || n <= 0) return
        repeat(n) { Goals.event(ev) }
        rollDay()
        val s = current
        val mine = s.quests.mapNotNull { quest(it) }.filter { it.ev == ev && it.id !in s.done }
        if (mine.isEmpty()) return
        var coins = 0
        val progress = s.progress.toMutableMap()
        val done = s.done.toMutableSet()
        for (q in mine) {
            val now = (progress[q.id] ?: 0) + n
            progress[q.id] = now.coerceAtMost(q.target)
            if (now >= q.target) {
                done.add(q.id)
                coins += q.coins
                news.tryEmit("🎯 ${q.title}! +${q.coins} 🪙")
            }
        }
        var bonus = s.bonus
        if (!bonus && s.quests.all { it in done }) {
            bonus = true
            coins += BONUS
            news.tryEmit("🏆 All 3 quests done! +$BONUS 🪙")
        }
        update { it.copy(progress = progress, done = done, bonus = bonus, coins = it.coins + coins) }
    }

    /** Coins for something else (a battle won, an exam passed). */
    fun earn(coins: Int, why: String = "") {
        if (sp == null || coins <= 0) return
        update { it.copy(coins = it.coins + coins) }
        if (why.isNotEmpty()) news.tryEmit("$why +$coins 🪙")
    }

    fun count(item: String) = when (item) {
        "smoke" -> current.smoke
        "guard" -> current.guard
        "tea" -> current.tea
        "herb" -> current.herb
        "potion" -> current.potion
        "antidote" -> current.antidote
        "power" -> current.power
        else -> 0
    }

    /** Adds [n] of an item (a reward). */
    fun give(item: String, n: Int = 1) = update { it.add(item, n) }

    private fun State.add(item: String, n: Int): State = when (item) {
        "smoke" -> copy(smoke = (smoke + n).coerceAtLeast(0))
        "guard" -> copy(guard = (guard + n).coerceAtLeast(0))
        "herb" -> copy(herb = (herb + n).coerceAtLeast(0))
        "potion" -> copy(potion = (potion + n).coerceAtLeast(0))
        "antidote" -> copy(antidote = (antidote + n).coerceAtLeast(0))
        "power" -> copy(power = (power + n).coerceAtLeast(0))
        else -> copy(tea = (tea + n).coerceAtLeast(0))
    }

    fun buy(item: Item): Boolean {
        if (current.coins < item.price) return false
        update { it.copy(coins = it.coins - item.price).add(item.id, 1) }
        return true
    }

    /** Uses one of an item, if you have one. */
    fun use(item: String): Boolean {
        if (count(item) <= 0) return false
        update {
            if (item == "tea") it.copy(tea = it.tea - 1, teaLeft = it.teaLeft + 10) else it.add(item, -1)
        }
        return true
    }

    /** A right answer: counts down a Focus Tea. */
    fun rightAnswer() {
        if (current.teaLeft > 0) update { it.copy(teaLeft = it.teaLeft - 1) }
    }

    /** A shiny creature joins your collection. */
    fun addShiny(key: String, name: String) {
        if (sp == null || key in current.shiny) return
        update { it.copy(shiny = it.shiny + key) }
        news.tryEmit("✨ Shiny $name joined your Codex!")
    }

    /** Whether you have this gear: bought, or earned by meeting its goal. */
    fun owns(item: Gear.Item) = if (item.goal.isNotEmpty()) Goals.met(item.goal) else item.id in current.gear

    fun buyGear(item: Gear.Item): Boolean {
        if (owns(item)) return true
        if (item.goal.isNotEmpty() || current.coins < item.price) return false
        update { it.copy(coins = it.coins - item.price, gear = it.gear + item.id) }
        wear(item)
        return true
    }

    /** Puts it on (taking off whatever was in that slot), or takes it off if it's on. */
    fun wear(item: Gear.Item) {
        if (!owns(item)) return
        update {
            if (item.id in it.worn) {
                it.copy(worn = it.worn - item.id)
            } else {
                val others = it.worn.filter { id -> Gear.item(id)?.slot != item.slot }.toSet()
                it.copy(worn = others + item.id)
            }
        }
    }

    fun buyTheme(t: Theme): Boolean {
        if (t.id in current.themes) return true
        if (current.coins < t.price) return false
        update { it.copy(coins = it.coins - t.price, themes = it.themes + t.id, theme = t.id) }
        return true
    }

    fun wear(t: Theme) {
        if (t.id in current.themes) update { it.copy(theme = t.id) }
    }
}
