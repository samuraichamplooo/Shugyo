package dev.shugyo.data

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Med math, taught one way: dimensional analysis. Start with what's ordered, multiply by fractions that
 * cancel the units you don't want, until only the unit you give is left. Every problem here is a [Chain]
 * of those fractions, so the app can show the units cancelling, ask for the next fraction, check the
 * answer against the program's rounding rules, and say which step slipped when it's wrong.
 */
object MedMath {
    enum class Topic(val id: String, val title: String, val emoji: String, val group: String, val blurb: String) {
        CONVERT("convert", "Conversions", "🔁", "Start here", "mg ↔ mcg ↔ g, lb ↔ kg, mL ↔ L, tsp, oz, hours"),
        TABLETS("tablets", "Tablets & capsules", "💊", "Doses", "How many tablets for the dose ordered"),
        LIQUIDS("liquids", "Oral liquids", "🥄", "Doses", "mL of a syrup, suspension or solution"),
        INJECT("inject", "Injections", "💉", "Doses", "mL to draw up from a vial"),
        RECON("recon", "Reconstitution", "🧪", "Doses", "Mix a powder, then draw up the dose"),
        WEIGHT("weight", "Weight-based doses", "⚖️", "Weight-based", "mg/kg: dose from the patient's weight"),
        PEDS("peds", "Safe dose range", "🧒", "Weight-based", "Is the ordered dose safe for this child?"),
        PUMP("pump", "IV pump (mL/hr)", "📟", "IV", "Volume over time, set on a pump"),
        GRAVITY("gravity", "IV gravity (gtt/min)", "💧", "IV", "Drops per minute, with a drop factor"),
        TIME("time", "Infusion time", "⏱️", "IV", "How long a bag or piggyback will run"),
        HEPARIN("heparin", "Heparin drips", "🩸", "Critical care", "units/hr ↔ mL/hr, weight-based"),
        INSULIN("insulin", "Insulin drips", "🍬", "Critical care", "units/hr ↔ mL/hr"),
        TITRATE("titrate", "mcg/kg/min & mcg/min", "📈", "Critical care", "Dopamine, dobutamine, nitro, norepi"),
        ;

        companion object {
            fun of(id: String) = entries.firstOrNull { it.id == id }
        }
    }

    /** What a fraction is in the chain (it colors it): the order, a conversion, the supply, the weight, time, drop factor. */
    enum class Role { ORDER, CONVERT, SUPPLY, WEIGHT, TIME, FACTOR }

    /** One fraction: top number and units over bottom number and units, and why it goes that way round. */
    data class Frac(
        val top: Double,
        val topUnits: List<String>,
        val bot: Double = 1.0,
        val botUnits: List<String> = emptyList(),
        val role: Role,
        val why: String,
    ) {
        val value get() = top / bot
        /** The same fraction upside down (the classic slip). */
        fun flipped() = copy(top = bot, topUnits = botUnits, bot = top, botUnits = topUnits)
        val isWhole get() = bot == 1.0 && botUnits.isEmpty()
    }

    enum class Round(val label: String) {
        HALF("to the nearest ½ tablet"),
        WHOLE("to a whole number"),
        TENTH("to tenths (0.1)"),
        HUNDREDTH("to hundredths (0.01)"),
        ML("to tenths, or hundredths if under 1 mL"),
        EXACT("exact, no rounding"),
    }

    /** One thing to answer: a number (most) or a choice (is it safe?). */
    class Part(
        val ask: String,
        val unit: String,
        val chain: List<Frac>,
        val round: Round,
        /** Other answers that are right too (another accepted rounding, or rounding the weight later). */
        val alsoOk: List<Double> = emptyList(),
        val choices: List<String>? = null,
        val choice: Int = -1,
        /** The same problem with a formula, as a check. */
        val formula: String? = null,
        /** Why the answer makes sense. */
        val sanity: String = "",
        /** Common wrong answers and what slipped. */
        val traps: List<Pair<Double, String>> = emptyList(),
        /** For a choice: why. */
        val reason: String = "",
    ) {
        val raw: Double = if (chain.isEmpty()) 0.0 else chain.fold(1.0) { acc, f -> acc * f.value }
        val answer: Double = round(raw, round)
        val isChoice get() = choices != null
    }

    class Problem(val topic: Topic, val story: String, val facts: List<String>, val parts: List<Part>)

    // ================================================================ checking

    fun round(x: Double, r: Round): Double = when (r) {
        Round.HALF -> (x * 2).roundToLong() / 2.0
        Round.WHOLE -> x.roundToLong().toDouble()
        Round.TENTH -> (x * 10).roundToLong() / 10.0
        Round.HUNDREDTH -> (x * 100).roundToLong() / 100.0
        Round.ML -> if (x < 1) (x * 100).roundToLong() / 100.0 else (x * 10).roundToLong() / 10.0
        Round.EXACT -> (x * 10000).roundToLong() / 10000.0
    }

    private fun same(a: Double, b: Double) = abs(a - b) <= 1e-6 * maxOf(1.0, abs(b))
    private fun near(a: Double, b: Double, rel: Double = 0.012) = b != 0.0 && abs(a - b) / abs(b) <= rel

    /** Right: the rounded answer, or one of the other accepted ones. */
    fun isRight(p: Part, typed: Double) = same(typed, p.answer) || p.alsoOk.any { same(typed, it) }

    /** What went wrong, as specifically as the number allows. */
    fun diagnose(p: Part, typed: Double): String {
        if (typed == 0.0) return "Zero can't be the dose. Build the setup below one fraction at a time."
        // The right number, just not rounded the way this one asks.
        if (near(typed, p.raw, 0.002) || Round.entries.any { it != p.round && same(typed, round(p.raw, it)) }) {
            return "Your math is right! Now round it ${p.round.label}: ${fmt(p.answer)} ${p.unit}."
        }
        p.traps.firstOrNull { near(typed, it.first) }?.let { return it.second }
        val ratio = typed / p.answer
        fun r(x: Double) = near(ratio, x, 0.02)
        return when {
            r(1000.0) || r(0.001) -> "Off by 1,000: a metric slip. 1 g = 1,000 mg and 1 mg = 1,000 mcg. Check which way that conversion fraction goes."
            r(1_000_000.0) || r(0.000001) -> "Off by a million: two metric conversions went the wrong way (g ↔ mg ↔ mcg)."
            r(2.2) || r(1 / 2.2) || r(2.2 * 2.2) || r(1 / (2.2 * 2.2)) -> "Weight slip: kg = lb ÷ 2.2. Doses go by kg, and kg is always the smaller number."
            r(60.0) || r(1 / 60.0) -> "Off by 60: a minutes ↔ hours slip. 1 hr = 60 min. Is the rate per hour or per minute?"
            r(10.0) || r(0.1) || r(100.0) || r(0.01) -> "A decimal point moved. Redo the multiplication carefully (a calculator helps)."
            r(1 / (p.answer * p.answer)) -> "The fraction is upside down. What's ordered goes on top; what you have (the supply) goes on the bottom."
            else -> "Not quite. Go through the setup below one fraction at a time."
        }
    }

    /** A number the way nurses write it: leading zero, no trailing zeros, commas from 10,000. */
    fun fmt(x: Double): String {
        if (x.isNaN() || x.isInfinite()) return "?"
        val r = (x * 10000).roundToLong() / 10000.0
        val whole = floor(r).toLong()
        var s = if (same(r, whole.toDouble())) whole.toString() else r.toBigDecimal().stripTrailingZeros().toPlainString()
        if (abs(r) >= 10000 && same(r, whole.toDouble())) s = "%,d".format(whole)
        return s
    }

    /** The units left after cancelling: (top, bottom). */
    fun leftover(chain: List<Frac>): Pair<List<String>, List<String>> {
        val top = chain.flatMap { it.topUnits }.toMutableList()
        val bot = chain.flatMap { it.botUnits }.toMutableList()
        for (u in top.toList()) if (bot.remove(u)) top.remove(u)
        return top to bot
    }

    /** Which unit tokens cancel, per fraction: (top flags, bottom flags), for drawing them struck through. */
    fun cancelled(chain: List<Frac>): List<Pair<List<Boolean>, List<Boolean>>> {
        val topFlags = chain.map { it.topUnits.map { false }.toMutableList() }
        val botFlags = chain.map { it.botUnits.map { false }.toMutableList() }
        for (i in chain.indices) for (a in chain[i].topUnits.indices) {
            val u = chain[i].topUnits[a]
            loop@ for (j in chain.indices) for (b in chain[j].botUnits.indices) {
                if (!botFlags[j][b] && chain[j].botUnits[b] == u) {
                    botFlags[j][b] = true
                    topFlags[i][a] = true
                    break@loop
                }
            }
        }
        return chain.indices.map { topFlags[it] to botFlags[it] }
    }

    // ================================================================ rules the program can change

    /** Rounding choices that differ between programs. */
    object Rules {
        /** Pumps set to tenths of a mL/hr (else whole numbers) for regular IV fluids. */
        var pumpTenths = false
        /** Round the weight in kg to tenths before using it (else keep every decimal until the end). */
        var roundKgFirst = true
    }

    // ================================================================ making problems

    fun make(t: Topic, r: Random = Random): Problem = when (t) {
        Topic.CONVERT -> convert(r)
        Topic.TABLETS -> tablets(r)
        Topic.LIQUIDS -> liquids(r)
        Topic.INJECT -> inject(r)
        Topic.RECON -> recon(r)
        Topic.WEIGHT -> weight(r)
        Topic.PEDS -> peds(r)
        Topic.PUMP -> pump(r)
        Topic.GRAVITY -> gravity(r)
        Topic.TIME -> time(r)
        Topic.HEPARIN -> heparin(r)
        Topic.INSULIN -> insulin(r)
        Topic.TITRATE -> titrate(r)
    }

    private fun <T> List<T>.pick(r: Random) = this[r.nextInt(size)]

    private fun order(x: Double, u: String, per: List<String> = emptyList(), why: String = "Start with what's ordered.") =
        Frac(x, listOf(u), 1.0, per, Role.ORDER, why)

    // Conversion fractions, written so the unit to cancel goes on the bottom.
    private fun conv(from: String, to: String): Frac? {
        val f = when (from to to) {
            "g" to "mg" -> Frac(1000.0, listOf("mg"), 1.0, listOf("g"), Role.CONVERT, "1 g = 1,000 mg. g is on top, so g goes on the bottom to cancel.")
            "mg" to "g" -> Frac(1.0, listOf("g"), 1000.0, listOf("mg"), Role.CONVERT, "1 g = 1,000 mg. mg is on top, so mg goes on the bottom to cancel.")
            "mg" to "mcg" -> Frac(1000.0, listOf("mcg"), 1.0, listOf("mg"), Role.CONVERT, "1 mg = 1,000 mcg. mg goes on the bottom to cancel.")
            "mcg" to "mg" -> Frac(1.0, listOf("mg"), 1000.0, listOf("mcg"), Role.CONVERT, "1 mg = 1,000 mcg. mcg goes on the bottom to cancel.")
            "L" to "mL" -> Frac(1000.0, listOf("mL"), 1.0, listOf("L"), Role.CONVERT, "1 L = 1,000 mL. L goes on the bottom to cancel.")
            "mL" to "L" -> Frac(1.0, listOf("L"), 1000.0, listOf("mL"), Role.CONVERT, "1 L = 1,000 mL. mL goes on the bottom to cancel.")
            "lb" to "kg" -> Frac(1.0, listOf("kg"), 2.2, listOf("lb"), Role.CONVERT, "1 kg = 2.2 lb. lb goes on the bottom to cancel.")
            "kg" to "lb" -> Frac(2.2, listOf("lb"), 1.0, listOf("kg"), Role.CONVERT, "1 kg = 2.2 lb. kg goes on the bottom to cancel.")
            "tsp" to "mL" -> Frac(5.0, listOf("mL"), 1.0, listOf("tsp"), Role.CONVERT, "1 tsp = 5 mL. tsp goes on the bottom to cancel.")
            "tbsp" to "mL" -> Frac(15.0, listOf("mL"), 1.0, listOf("tbsp"), Role.CONVERT, "1 tbsp = 15 mL. tbsp goes on the bottom to cancel.")
            "oz" to "mL" -> Frac(30.0, listOf("mL"), 1.0, listOf("oz"), Role.CONVERT, "1 oz = 30 mL. oz goes on the bottom to cancel.")
            "min" to "hr" -> Frac(1.0, listOf("hr"), 60.0, listOf("min"), Role.TIME, "1 hr = 60 min. min goes on the bottom to cancel.")
            "hr" to "min" -> Frac(60.0, listOf("min"), 1.0, listOf("hr"), Role.TIME, "1 hr = 60 min. hr goes on the bottom to cancel.")
            else -> null
        }
        return f
    }

    private const val ROUND_HALF = "Round tablets to the nearest ½ (only scored tablets can be split)."

    // ---------------------------------------------------------------- conversions
    private fun convert(r: Random): Problem {
        data class C(val from: String, val to: String, val values: List<Double>, val round: Round)
        val c = listOf(
            C("g", "mg", listOf(0.5, 0.25, 1.5, 2.0, 0.1, 0.05, 0.75), Round.EXACT),
            C("mg", "g", listOf(500.0, 250.0, 1500.0, 750.0, 125.0, 2000.0), Round.EXACT),
            C("mg", "mcg", listOf(0.125, 0.25, 0.4, 0.05, 1.5, 0.1), Round.EXACT),
            C("mcg", "mg", listOf(250.0, 125.0, 500.0, 50.0, 1500.0, 75.0), Round.EXACT),
            C("lb", "kg", listOf(22.0, 33.0, 44.0, 154.0, 176.0, 198.0, 37.0, 63.0, 145.0, 212.0), Round.TENTH),
            C("kg", "lb", listOf(5.5, 12.0, 68.0, 80.0, 3.6, 25.0), Round.TENTH),
            C("L", "mL", listOf(0.5, 1.5, 0.25, 2.0, 1.2), Round.EXACT),
            C("mL", "L", listOf(500.0, 250.0, 1500.0, 750.0), Round.EXACT),
            C("tsp", "mL", listOf(1.0, 2.0, 1.5, 3.0, 0.5), Round.EXACT),
            C("tbsp", "mL", listOf(1.0, 2.0, 0.5, 3.0), Round.EXACT),
            C("oz", "mL", listOf(2.0, 4.0, 6.0, 8.0, 1.5), Round.EXACT),
            C("min", "hr", listOf(30.0, 45.0, 90.0, 120.0, 20.0, 15.0), Round.HUNDREDTH),
            C("hr", "min", listOf(1.5, 0.25, 2.5, 0.75, 1.25), Round.EXACT),
        ).pick(r)
        val x = c.values.pick(r)
        val chain = listOf(order(x, c.from, why = "Start with what you have: ${fmt(x)} ${c.from}."), conv(c.from, c.to)!!)
        val bigger = setOf("g" to "mg", "mg" to "mcg", "L" to "mL", "kg" to "lb", "tsp" to "mL", "tbsp" to "mL", "oz" to "mL", "hr" to "min")
        val sanity = if ((c.from to c.to) in bigger) "${c.to} is the smaller unit, so the number gets bigger." else "${c.to} is the bigger unit, so the number gets smaller."
        return Problem(
            Topic.CONVERT, "Convert ${fmt(x)} ${c.from} to ${c.to}.", emptyList(),
            listOf(Part("How many ${c.to}?", c.to, chain, c.round, sanity = sanity)),
        )
    }

    // ---------------------------------------------------------------- tablets
    private class Tab(val drug: String, val strength: Double, val unit: String, val form: String, val orders: List<Pair<Double, String>>, val split: Boolean = true)

    private val tabs = listOf(
        Tab("metoprolol tartrate", 25.0, "mg", "tablets", listOf(12.5 to "mg", 25.0 to "mg", 50.0 to "mg")),
        Tab("furosemide", 20.0, "mg", "tablets", listOf(20.0 to "mg", 40.0 to "mg", 10.0 to "mg")),
        Tab("lisinopril", 10.0, "mg", "tablets", listOf(5.0 to "mg", 10.0 to "mg", 20.0 to "mg")),
        Tab("digoxin", 125.0, "mcg", "tablets", listOf(0.25 to "mg", 0.125 to "mg", 250.0 to "mcg")),
        Tab("levothyroxine", 50.0, "mcg", "tablets", listOf(0.1 to "mg", 0.05 to "mg", 100.0 to "mcg", 0.075 to "mg")),
        Tab("acetaminophen", 325.0, "mg", "tablets", listOf(650.0 to "mg", 0.65 to "g")),
        Tab("warfarin", 5.0, "mg", "tablets", listOf(2.5 to "mg", 5.0 to "mg", 7.5 to "mg")),
        Tab("amlodipine", 5.0, "mg", "tablets", listOf(5.0 to "mg", 10.0 to "mg", 2.5 to "mg")),
        Tab("prednisone", 10.0, "mg", "tablets", listOf(5.0 to "mg", 20.0 to "mg", 30.0 to "mg")),
        Tab("carvedilol", 6.25, "mg", "tablets", listOf(12.5 to "mg", 6.25 to "mg", 3.125 to "mg")),
        Tab("alprazolam", 0.5, "mg", "tablets", listOf(0.25 to "mg", 1.0 to "mg", 0.5 to "mg")),
        Tab("potassium chloride ER", 20.0, "mEq", "extended-release tablets", listOf(40.0 to "mEq", 20.0 to "mEq"), split = false),
        Tab("amoxicillin", 500.0, "mg", "capsules", listOf(1.0 to "g", 500.0 to "mg"), split = false),
        Tab("metformin", 500.0, "mg", "tablets", listOf(1000.0 to "mg", 1.0 to "g", 500.0 to "mg")),
        Tab("hydralazine", 25.0, "mg", "tablets", listOf(50.0 to "mg", 12.5 to "mg")),
    )

    private fun tablets(r: Random): Problem {
        val t = tabs.pick(r)
        val (dose, du) = t.orders.pick(r)
        val unitWord = if (t.form.contains("capsule")) "cap" else "tab"
        val chain = buildList {
            add(order(dose, du, why = "Start with the dose ordered: ${fmt(dose)} $du."))
            if (du != t.unit) add(conv(du, t.unit)!!)
            add(Frac(1.0, listOf(unitWord), t.strength, listOf(t.unit), Role.SUPPLY, "Each $unitWord has ${fmt(t.strength)} ${t.unit}: ${t.unit} goes on the bottom to cancel, $unitWord on top because that's what you give."))
        }
        val p = Part(
            "How many ${if (unitWord == "cap") "capsules" else "tablets"} will you give?", unitWord, chain, Round.HALF,
            formula = "Desired ÷ Have × Quantity: ${fmt(dose)} $du${if (du != t.unit) " (= ${fmt(chain.take(2).fold(1.0) { a, f -> a * f.value })} ${t.unit})" else ""} ÷ ${fmt(t.strength)} ${t.unit} × 1 $unitWord",
            sanity = "Oral doses are usually ½ to 3 tablets. More than 3, or a sliver of one? Recheck the units." + if (!t.split) " (${t.form.replaceFirstChar { it.uppercase() }} are never split or crushed.)" else "",
            traps = listOf(t.strength / (chain.dropLast(1).fold(1.0) { a, f -> a * f.value }) to "The fraction is upside down: what's ordered goes on top, what one tablet has goes on the bottom."),
        )
        return Problem(
            Topic.TABLETS,
            "Order: ${t.drug} ${fmt(dose)} $du PO now.",
            listOf("On hand: ${t.drug} ${fmt(t.strength)} ${t.unit} ${t.form}" + if (t.split) " (scored)" else ""),
            listOf(p),
        )
    }

    // ---------------------------------------------------------------- oral liquids
    private class Liq(val drug: String, val amount: Double, val unit: String, val perMl: Double, val form: String, val orders: List<Pair<Double, String>>)

    private val liquids = listOf(
        Liq("amoxicillin", 250.0, "mg", 5.0, "oral suspension", listOf(500.0 to "mg", 375.0 to "mg", 250.0 to "mg", 0.5 to "g")),
        Liq("acetaminophen", 160.0, "mg", 5.0, "oral solution", listOf(320.0 to "mg", 480.0 to "mg", 240.0 to "mg", 650.0 to "mg")),
        Liq("cephalexin", 125.0, "mg", 5.0, "oral suspension", listOf(250.0 to "mg", 500.0 to "mg", 0.25 to "g")),
        Liq("ondansetron", 4.0, "mg", 5.0, "oral solution", listOf(4.0 to "mg", 8.0 to "mg", 2.0 to "mg")),
        Liq("lactulose", 10.0, "g", 15.0, "oral solution", listOf(20.0 to "g", 30.0 to "g", 10.0 to "g")),
        Liq("potassium chloride", 20.0, "mEq", 15.0, "oral solution", listOf(40.0 to "mEq", 20.0 to "mEq", 10.0 to "mEq")),
        Liq("ibuprofen", 100.0, "mg", 5.0, "oral suspension", listOf(200.0 to "mg", 150.0 to "mg", 400.0 to "mg")),
        Liq("prednisolone", 15.0, "mg", 5.0, "oral solution", listOf(10.0 to "mg", 30.0 to "mg", 20.0 to "mg")),
    )

    private fun liquids(r: Random): Problem {
        val l = liquids.pick(r)
        val (dose, du) = l.orders.pick(r)
        val chain = buildList {
            add(order(dose, du, why = "Start with the dose ordered: ${fmt(dose)} $du."))
            if (du != l.unit) add(conv(du, l.unit)!!)
            add(Frac(l.perMl, listOf("mL"), l.amount, listOf(l.unit), Role.SUPPLY, "The label says ${fmt(l.amount)} ${l.unit} in ${fmt(l.perMl)} mL: ${l.unit} on the bottom to cancel, mL on top because mL is what you pour."))
        }
        val p = Part(
            "How many mL will you give?", "mL", chain, Round.ML,
            formula = "Desired ÷ Have × Quantity: ${fmt(dose)} $du ÷ ${fmt(l.amount)} ${l.unit} × ${fmt(l.perMl)} mL",
            sanity = "Compare with the label: ${fmt(l.amount)} ${l.unit} is in ${fmt(l.perMl)} mL, so twice the dose is twice the mL.",
            traps = listOf(
                chain.dropLast(1).fold(1.0) { a, f -> a * f.value } / l.amount to "You found how many 'doses' of the label strength, but forgot to multiply by the ${fmt(l.perMl)} mL each one comes in.",
            ),
        )
        return Problem(Topic.LIQUIDS, "Order: ${l.drug} ${fmt(dose)} $du PO now.", listOf("On hand: ${l.drug} ${l.form} ${fmt(l.amount)} ${l.unit} per ${fmt(l.perMl)} mL"), listOf(p))
    }

    // ---------------------------------------------------------------- injections
    private class Vial(val drug: String, val amount: Double, val unit: String, val perMl: Double, val route: String, val orders: List<Pair<Double, String>>)

    private val vials = listOf(
        Vial("morphine", 4.0, "mg", 1.0, "IV", listOf(2.0 to "mg", 3.0 to "mg", 4.0 to "mg")),
        Vial("hydromorphone", 2.0, "mg", 1.0, "IV", listOf(0.5 to "mg", 1.0 to "mg")),
        Vial("ondansetron", 2.0, "mg", 1.0, "IV", listOf(4.0 to "mg")),
        Vial("furosemide", 10.0, "mg", 1.0, "IV", listOf(20.0 to "mg", 40.0 to "mg")),
        Vial("ketorolac", 30.0, "mg", 1.0, "IV", listOf(15.0 to "mg", 30.0 to "mg")),
        Vial("heparin", 5000.0, "units", 1.0, "subcut", listOf(5000.0 to "units")),
        Vial("heparin", 10000.0, "units", 1.0, "subcut", listOf(5000.0 to "units", 7500.0 to "units")),
        Vial("enoxaparin", 100.0, "mg", 1.0, "subcut", listOf(30.0 to "mg", 40.0 to "mg")),
        Vial("promethazine", 25.0, "mg", 1.0, "deep IM", listOf(12.5 to "mg", 25.0 to "mg")),
        Vial("diphenhydramine", 50.0, "mg", 1.0, "IV", listOf(25.0 to "mg", 50.0 to "mg")),
        Vial("metoclopramide", 5.0, "mg", 1.0, "IV", listOf(10.0 to "mg")),
        Vial("cyanocobalamin", 1000.0, "mcg", 1.0, "IM", listOf(1.0 to "mg", 500.0 to "mcg")),
        Vial("naloxone", 0.4, "mg", 1.0, "IV", listOf(0.4 to "mg", 0.2 to "mg", 0.1 to "mg")),
        Vial("methylprednisolone", 40.0, "mg", 1.0, "IV", listOf(60.0 to "mg", 40.0 to "mg", 20.0 to "mg")),
        Vial("gentamicin", 40.0, "mg", 1.0, "IM", listOf(60.0 to "mg", 80.0 to "mg")),
    )

    private fun inject(r: Random): Problem {
        val v = vials.pick(r)
        val (dose, du) = v.orders.pick(r)
        val chain = buildList {
            add(order(dose, du, why = "Start with the dose ordered: ${fmt(dose)} $du."))
            if (du != v.unit) add(conv(du, v.unit)!!)
            add(Frac(v.perMl, listOf("mL"), v.amount, listOf(v.unit), Role.SUPPLY, "The vial has ${fmt(v.amount)} ${v.unit} per ${fmt(v.perMl)} mL: ${v.unit} on the bottom to cancel, mL on top (that's what you draw up)."))
        }
        val p = Part(
            "How many mL will you draw up?", "mL", chain, Round.ML,
            formula = "Desired ÷ Have × Quantity: ${fmt(dose)} $du ÷ ${fmt(v.amount)} ${v.unit} × ${fmt(v.perMl)} mL",
            sanity = "Most injections are 0.1 to 3 mL (IM sites hold up to about 3 mL, subcut about 1 mL). Under 1 mL: use a 1 mL syringe and round to hundredths.",
            traps = listOf(v.amount / (chain.dropLast(1).fold(1.0) { a, f -> a * f.value }) to "The fraction is upside down: the dose ordered goes on top, the vial's strength on the bottom."),
        )
        return Problem(Topic.INJECT, "Order: ${v.drug} ${fmt(dose)} $du ${v.route} now.", listOf("On hand: ${v.drug} ${fmt(v.amount)} ${v.unit}/mL vial"), listOf(p))
    }

    // ---------------------------------------------------------------- reconstitution
    private class Powder(val drug: String, val vial: Double, val unit: String, val add: Double, val yields: Double, val route: String, val orders: List<Double>)

    private val powders = listOf(
        Powder("ampicillin", 500.0, "mg", 1.8, 250.0, "IM", listOf(250.0, 375.0, 500.0)),
        Powder("ceftriaxone", 1000.0, "mg", 2.1, 350.0, "IM", listOf(500.0, 250.0, 750.0)),
        Powder("cefazolin", 1000.0, "mg", 2.5, 330.0, "IM", listOf(500.0, 250.0)),
        Powder("oxacillin", 1000.0, "mg", 5.7, 167.0, "IM", listOf(500.0, 250.0)),
        Powder("penicillin G potassium", 1_000_000.0, "units", 9.6, 100_000.0, "IM", listOf(200_000.0, 300_000.0)),
    )

    private fun recon(r: Random): Problem {
        val w = powders.pick(r)
        val dose = w.orders.pick(r)
        val vialText = if (w.unit == "mg" && w.vial >= 1000) "${fmt(w.vial / 1000)} g" else "${fmt(w.vial)} ${w.unit}"
        val chain = listOf(
            order(dose, w.unit, why = "Start with the dose ordered: ${fmt(dose)} ${w.unit}."),
            Frac(1.0, listOf("mL"), w.yields, listOf(w.unit), Role.SUPPLY, "After mixing, it's ${fmt(w.yields)} ${w.unit} per mL: use that, not the diluent amount. ${w.unit} on the bottom, mL on top."),
        )
        val p = Part(
            "How many mL will you draw up?", "mL", chain, Round.ML,
            formula = "Desired ÷ Have × Quantity: ${fmt(dose)} ${w.unit} ÷ ${fmt(w.yields)} ${w.unit} × 1 mL",
            sanity = "Label the vial after mixing: date, time, concentration, your initials.",
            traps = listOf(
                dose / w.vial * w.add to "You used the ${fmt(w.add)} mL of diluent. Use the concentration after mixing: ${fmt(w.yields)} ${w.unit}/mL.",
            ),
        )
        return Problem(
            Topic.RECON, "Order: ${w.drug} ${fmt(dose)} ${w.unit} ${w.route} now.",
            listOf("On hand: ${w.drug} $vialText vial of powder", "Label: add ${fmt(w.add)} mL sterile water to yield ${fmt(w.yields)} ${w.unit}/mL"),
            listOf(p),
        )
    }

    // ---------------------------------------------------------------- weight-based
    private fun kgParts(lb: Double): Pair<Part, Double> {
        val chain = listOf(order(lb, "lb", why = "Doses go by kg: start with the weight, ${fmt(lb)} lb."), conv("lb", "kg")!!)
        val p = Part("First, the weight in kg?", "kg", chain, Round.TENTH, sanity = "kg is always the smaller number (about half the lb).")
        val kg = if (Rules.roundKgFirst) p.answer else p.raw
        return p to kg
    }

    private class WDrug(val drug: String, val perKg: Double, val unit: String, val route: String, val supply: Pair<Double, Double>?, val supplyForm: String, val adult: Boolean)

    private val wdrugs = listOf(
        WDrug("acetaminophen", 15.0, "mg", "PO", 160.0 to 5.0, "oral solution 160 mg/5 mL", adult = false),
        WDrug("ibuprofen", 10.0, "mg", "PO", 100.0 to 5.0, "oral suspension 100 mg/5 mL", adult = false),
        WDrug("ceftriaxone", 50.0, "mg", "IV", null, "", adult = false),
        WDrug("morphine", 0.1, "mg", "IV", 2.0 to 1.0, "2 mg/mL", adult = false),
        WDrug("vancomycin", 15.0, "mg", "IV", null, "", adult = true),
        WDrug("enoxaparin", 1.0, "mg", "subcut", 100.0 to 1.0, "100 mg/mL", adult = true),
        WDrug("gentamicin", 2.0, "mg", "IV", 40.0 to 1.0, "40 mg/mL", adult = true),
    )

    private fun weight(r: Random): Problem {
        val d = wdrugs.pick(r)
        val lb = if (d.adult) listOf(132.0, 154.0, 176.0, 198.0, 165.0, 143.0, 220.0, 187.0).pick(r) else listOf(22.0, 33.0, 44.0, 26.0, 37.0, 51.0, 18.0).pick(r)
        val (kgPart, kg) = kgParts(lb)
        val dose = listOf(
            Frac(d.perKg, listOf(d.unit), 1.0, listOf("kg"), Role.ORDER, "The order is ${fmt(d.perKg)} ${d.unit} for every kg: kg on the bottom."),
            Frac(kg, listOf("kg"), 1.0, emptyList(), Role.WEIGHT, "Multiply by the weight in kg: kg cancels."),
        )
        val otherKg = if (Rules.roundKgFirst) kgPart.raw else kgPart.answer
        val doseRound = if (d.perKg < 1) Round.HUNDREDTH else Round.TENTH
        val parts = mutableListOf(
            kgPart,
            Part(
                "Then the dose in ${d.unit}?", d.unit, dose, doseRound,
                alsoOk = listOf(round(d.perKg * otherKg, doseRound)),
                formula = "Dose = ${fmt(d.perKg)} ${d.unit}/kg × ${fmt(kg)} kg",
                sanity = "Check it against the weight: ${fmt(d.perKg)} ${d.unit} for each of ${fmt(kg)} kg.",
                traps = listOf(d.perKg * lb to "You used pounds. Convert to kg first (lb ÷ 2.2): the dose would be over twice too big."),
            ),
        )
        d.supply?.let { (amt, ml) ->
            val doseVal = parts[1].answer
            parts.add(
                Part(
                    "Now the mL to give?", "mL",
                    listOf(
                        Frac(doseVal, listOf(d.unit), 1.0, emptyList(), Role.ORDER, "Start with the dose you just found: ${fmt(doseVal)} ${d.unit}."),
                        Frac(ml, listOf("mL"), amt, listOf(d.unit), Role.SUPPLY, "On hand: ${fmt(amt)} ${d.unit} per ${fmt(ml)} mL."),
                    ),
                    Round.ML,
                    formula = "Desired ÷ Have × Quantity: ${fmt(doseVal)} ${d.unit} ÷ ${fmt(amt)} ${d.unit} × ${fmt(ml)} mL",
                ),
            )
        }
        val facts = buildList {
            add("Patient weighs ${fmt(lb)} lb")
            if (d.supply != null) add("On hand: ${d.drug} ${d.supplyForm}")
        }
        return Problem(Topic.WEIGHT, "Order: ${d.drug} ${fmt(d.perKg)} ${d.unit}/kg ${d.route} now.", facts, parts)
    }

    private class Range(val drug: String, val low: Double, val high: Double, val perDay: Boolean, val doses: Int, val freq: String, val route: String)

    private val ranges = listOf(
        Range("amoxicillin", 20.0, 40.0, true, 3, "q8h", "PO"),
        Range("cephalexin", 25.0, 50.0, true, 4, "q6h", "PO"),
        Range("cefazolin", 25.0, 50.0, true, 3, "q8h", "IV"),
        Range("acetaminophen", 10.0, 15.0, false, 1, "q6h", "PO"),
        Range("ibuprofen", 5.0, 10.0, false, 1, "q8h", "PO"),
    )

    private fun peds(r: Random): Problem {
        val g = ranges.pick(r)
        val lb = listOf(22.0, 33.0, 44.0, 55.0, 26.4, 39.6).pick(r)
        val (kgPart, kg) = kgParts(lb)
        val per = if (g.perDay) "per day" else "per dose"
        fun perDose(x: Double) = listOf(
            Frac(x, listOf("mg"), 1.0, listOf("kg", if (g.perDay) "day" else "dose").filter { it != "dose" }, Role.ORDER, "The reference: ${fmt(x)} mg for every kg ${if (g.perDay) "per day" else "per dose"}."),
            Frac(kg, listOf("kg"), 1.0, emptyList(), Role.WEIGHT, "Times the weight in kg: kg cancels."),
        ) + if (g.perDay) listOf(Frac(1.0, listOf("day"), g.doses.toDouble(), listOf("dose"), Role.FACTOR, "${g.freq} is ${g.doses} doses a day: divide the day's amount by ${g.doses} for one dose.")) else emptyList()
        val lowChain = perDose(g.low)
        val highChain = perDose(g.high)
        val lowPart = Part("Lowest safe single dose (mg)?", "mg", lowChain, Round.TENTH,
            traps = if (g.perDay) listOf(g.low * kg to "That's the whole day's amount. The order is per dose: divide by ${g.doses} (${g.freq}).") else emptyList())
        val highPart = Part("Highest safe single dose (mg)?", "mg", highChain, Round.TENTH,
            traps = if (g.perDay) listOf(g.high * kg to "That's the whole day's amount. Divide by ${g.doses} for one dose.") else emptyList())
        // The order: sometimes safe, sometimes too high, sometimes too low.
        val lo = lowPart.answer
        val hi = highPart.answer
        val ordered = when (r.nextInt(5)) {
            0 -> hi * 1.5
            1 -> lo * 0.6
            else -> lo + (hi - lo) * listOf(0.3, 0.5, 0.8).pick(r)
        }.let { x -> if (x >= 50) (x / 5).roundToLong() * 5.0 else (x * 2).roundToLong() / 2.0 }
        val safe = ordered in lo..hi
        val decision = Part(
            "The order is ${fmt(ordered)} mg ${g.freq}. Is it safe to give?", "",
            emptyList(), Round.EXACT,
            choices = listOf("Yes: it's in the safe range, give it", "No: hold it and call the prescriber"),
            choice = if (safe) 0 else 1,
            reason = if (safe) "${fmt(ordered)} mg is between ${fmt(lo)} and ${fmt(hi)} mg per dose: safe."
            else if (ordered > hi) "${fmt(ordered)} mg is more than the highest safe dose (${fmt(hi)} mg): an overdose. Hold it and clarify with the prescriber."
            else "${fmt(ordered)} mg is less than the lowest safe dose (${fmt(lo)} mg): it may not work. Hold it and clarify with the prescriber.",
        )
        return Problem(
            Topic.PEDS, "Order: ${g.drug} ${fmt(ordered)} mg ${g.route} ${g.freq}.",
            listOf("Child weighs ${fmt(lb)} lb", "Drug reference: ${fmt(g.low)}–${fmt(g.high)} mg/kg $per${if (g.perDay) ", divided ${g.freq}" else ""}"),
            listOf(kgPart, lowPart, highPart, decision),
        )
    }

    // ---------------------------------------------------------------- IV pump
    private fun pump(r: Random): Problem {
        val round = if (Rules.pumpTenths) Round.TENTH else Round.WHOLE
        val other = if (Rules.pumpTenths) Round.WHOLE else Round.TENTH
        return if (r.nextInt(3) == 0) {
            // A piggyback over minutes.
            val (vol, mins) = listOf(50.0 to 30.0, 100.0 to 30.0, 100.0 to 60.0, 50.0 to 20.0, 250.0 to 90.0, 100.0 to 45.0, 150.0 to 60.0).pick(r)
            val chain = listOf(
                Frac(vol, listOf("mL"), mins, listOf("min"), Role.ORDER, "Start with the order: ${fmt(vol)} mL over ${fmt(mins)} minutes."),
                conv("min", "hr")!!.flipped().copy(why = "Pumps run in mL per hour: min is on the bottom, so put min on top to cancel (60 min in 1 hr)."),
            )
            val p = Part("What rate will you set the pump to (mL/hr)?", "mL/hr", chain, round,
                alsoOk = listOf(round(chain.fold(1.0) { a, f -> a * f.value }, other)),
                formula = "mL ÷ hours: ${fmt(vol)} mL ÷ ${fmt(mins / 60)} hr",
                sanity = "Over less than an hour, the hourly rate is bigger than the volume.",
                traps = listOf(vol / mins to "That's mL per minute. Pumps run per hour: multiply by 60."))
            Problem(Topic.PUMP, "Order: cefazolin 1 g in ${fmt(vol)} mL NS IV over ${fmt(mins)} minutes.", emptyList(), listOf(p))
        } else {
            val (vol, hrs) = listOf(1000.0 to 8.0, 1000.0 to 12.0, 500.0 to 4.0, 500.0 to 6.0, 1000.0 to 10.0, 250.0 to 2.0, 1000.0 to 24.0, 3000.0 to 24.0, 750.0 to 6.0, 1000.0 to 6.0).pick(r)
            val chain = listOf(Frac(vol, listOf("mL"), hrs, listOf("hr"), Role.ORDER, "The order is already mL per hr: ${fmt(vol)} mL over ${fmt(hrs)} hr. Just divide."))
            val p = Part("What rate will you set the pump to (mL/hr)?", "mL/hr", chain, round,
                alsoOk = listOf(round(vol / hrs, other)),
                formula = "mL ÷ hours: ${fmt(vol)} ÷ ${fmt(hrs)}",
                sanity = "A liter over 8 hr is 125 mL/hr: most maintenance fluids run 75–150 mL/hr.")
            Problem(Topic.PUMP, "Order: ${listOf("0.9% NS", "lactated Ringer's", "D5W", "D5 ½NS").pick(r)} ${fmt(vol)} mL IV over ${fmt(hrs)} hours.", emptyList(), listOf(p))
        }
    }

    // ---------------------------------------------------------------- IV gravity
    private fun gravity(r: Random): Problem {
        val df = listOf(10.0, 15.0, 20.0, 60.0).pick(r)
        val tubing = if (df == 60.0) "microdrip tubing, 60 gtt/mL" else "macrodrip tubing, ${fmt(df)} gtt/mL"
        val dfFrac = Frac(df, listOf("gtt"), 1.0, listOf("mL"), Role.FACTOR, "The tubing's drop factor: ${fmt(df)} drops (gtt) in every mL. mL on the bottom to cancel.")
        return if (r.nextBoolean()) {
            val (vol, hrs) = listOf(1000.0 to 8.0, 500.0 to 4.0, 1000.0 to 12.0, 250.0 to 2.0, 500.0 to 6.0, 1000.0 to 6.0).pick(r)
            val chain = listOf(
                Frac(vol, listOf("mL"), hrs, listOf("hr"), Role.ORDER, "Start with the order: ${fmt(vol)} mL over ${fmt(hrs)} hr."),
                Frac(1.0, listOf("hr"), 60.0, listOf("min"), Role.TIME, "Drops are counted per minute: hr is on the bottom, so hr on top (1 hr = 60 min)."),
                dfFrac,
            )
            val p = Part("How many drops per minute (gtt/min)?", "gtt/min", chain, Round.WHOLE,
                formula = "mL × drop factor ÷ minutes: ${fmt(vol)} × ${fmt(df)} ÷ ${fmt(hrs * 60)}",
                sanity = "You can't count part of a drop: round to a whole number. With 60 gtt/mL tubing, gtt/min = mL/hr.",
                traps = listOf(vol / (hrs * 60) to "That's mL per minute. Multiply by the drop factor (${fmt(df)} gtt/mL) to get drops."))
            Problem(Topic.GRAVITY, "Order: 0.9% NS ${fmt(vol)} mL IV over ${fmt(hrs)} hours, by gravity.", listOf("Tubing: $tubing"), listOf(p))
        } else {
            val rate = listOf(125.0, 100.0, 75.0, 150.0, 83.0, 50.0).pick(r)
            val chain = listOf(
                Frac(rate, listOf("mL"), 1.0, listOf("hr"), Role.ORDER, "Start with the rate: ${fmt(rate)} mL per hr."),
                Frac(1.0, listOf("hr"), 60.0, listOf("min"), Role.TIME, "Per minute: hr on top to cancel (1 hr = 60 min)."),
                dfFrac,
            )
            val p = Part("How many drops per minute (gtt/min)?", "gtt/min", chain, Round.WHOLE,
                formula = "mL/hr × drop factor ÷ 60: ${fmt(rate)} × ${fmt(df)} ÷ 60",
                sanity = "Shortcut: drop factor 60 → gtt/min = mL/hr; 15 → ÷4; 20 → ÷3; 10 → ÷6.",
                traps = listOf(rate * df to "Drops per hour: divide by 60 for per minute."))
            Problem(Topic.GRAVITY, "Order: lactated Ringer's at ${fmt(rate)} mL/hr, by gravity.", listOf("Tubing: $tubing"), listOf(p))
        }
    }

    // ---------------------------------------------------------------- infusion time
    private fun time(r: Random): Problem {
        return if (r.nextBoolean()) {
            val (vol, rate) = listOf(1000.0 to 125.0, 500.0 to 75.0, 1000.0 to 80.0, 250.0 to 100.0, 750.0 to 125.0, 1000.0 to 150.0, 500.0 to 60.0).pick(r)
            val chain = listOf(
                Frac(vol, listOf("mL"), 1.0, emptyList(), Role.ORDER, "Start with the volume: ${fmt(vol)} mL."),
                Frac(1.0, listOf("hr"), rate, listOf("mL"), Role.SUPPLY, "The rate is ${fmt(rate)} mL per hr; flip it (1 hr per ${fmt(rate)} mL) so mL cancels and hr is left."),
            )
            val hrs = vol / rate
            val h = floor(hrs).toInt()
            val m = ((hrs - h) * 60).roundToLong()
            val p = Part("How many hours will it take?", "hr", chain, Round.TENTH,
                alsoOk = listOf(round(hrs, Round.HUNDREDTH)),
                formula = "Volume ÷ rate: ${fmt(vol)} mL ÷ ${fmt(rate)} mL/hr",
                sanity = "${fmt(round(hrs, Round.HUNDREDTH))} hr = $h hr ${m} min (multiply the decimal part by 60).",
                traps = listOf(rate / vol to "Upside down: volume goes on top, the rate on the bottom."))
            Problem(Topic.TIME, "A ${fmt(vol)} mL bag of 0.9% NS is running at ${fmt(rate)} mL/hr.", emptyList(), listOf(p))
        } else {
            val (vol, rate) = listOf(50.0 to 100.0, 100.0 to 200.0, 100.0 to 150.0, 50.0 to 150.0, 250.0 to 125.0).pick(r)
            val chain = listOf(
                Frac(vol, listOf("mL"), 1.0, emptyList(), Role.ORDER, "Start with the volume: ${fmt(vol)} mL."),
                Frac(1.0, listOf("hr"), rate, listOf("mL"), Role.SUPPLY, "The rate, flipped (1 hr per ${fmt(rate)} mL): mL cancels."),
                Frac(60.0, listOf("min"), 1.0, listOf("hr"), Role.TIME, "Minutes: 60 min in 1 hr, hr on the bottom to cancel."),
            )
            val p = Part("How many minutes will it take?", "min", chain, Round.WHOLE,
                formula = "Volume ÷ rate × 60: ${fmt(vol)} ÷ ${fmt(rate)} × 60",
                traps = listOf(vol / rate to "That's in hours. Multiply by 60 for minutes."))
            Problem(Topic.TIME, "A ${fmt(vol)} mL IV piggyback is running at ${fmt(rate)} mL/hr.", emptyList(), listOf(p))
        }
    }

    // ---------------------------------------------------------------- heparin
    private fun heparin(r: Random): Problem {
        val (units, ml) = listOf(25000.0 to 250.0, 25000.0 to 500.0).pick(r)
        val bag = "heparin ${fmt(units)} units in ${fmt(ml)} mL D5W"
        val supply = Frac(ml, listOf("mL"), units, listOf("units"), Role.SUPPLY, "The bag: ${fmt(units)} units in ${fmt(ml)} mL. units on the bottom to cancel, mL on top.")
        return when (r.nextInt(3)) {
            0 -> {
                val order = listOf(800.0, 1000.0, 1200.0, 1300.0, 1500.0, 900.0, 1100.0).pick(r)
                val chain = listOf(Frac(order, listOf("units"), 1.0, listOf("hr"), Role.ORDER, "Start with the order: ${fmt(order)} units per hr."), supply)
                Problem(Topic.HEPARIN, "Order: heparin infusion at ${fmt(order)} units/hr.", listOf("Bag: $bag"),
                    listOf(Part("What rate will you set the pump to (mL/hr)?", "mL/hr", chain, Round.TENTH,
                        alsoOk = listOf(round(chain.fold(1.0) { a, f -> a * f.value }, Round.WHOLE)),
                        formula = "units/hr ÷ concentration (units/mL): ${fmt(order)} ÷ ${fmt(units / ml)}",
                        sanity = "Heparin is a high-alert drug: a second nurse double-checks the rate.",
                        traps = listOf(order / ml to "Use the concentration (${fmt(units / ml)} units/mL), not the bag volume."))))
            }
            1 -> {
                val rate = listOf(10.0, 12.0, 15.0, 18.0, 20.0, 24.0, 14.0).pick(r)
                val chain = listOf(
                    Frac(rate, listOf("mL"), 1.0, listOf("hr"), Role.ORDER, "Start with the rate running: ${fmt(rate)} mL per hr."),
                    Frac(units, listOf("units"), ml, listOf("mL"), Role.SUPPLY, "The bag, units on top this time: mL cancels, units are left."),
                )
                Problem(Topic.HEPARIN, "A heparin infusion is running at ${fmt(rate)} mL/hr.", listOf("Bag: $bag"),
                    listOf(Part("How many units per hour is the patient getting?", "units/hr", chain, Round.WHOLE,
                        formula = "mL/hr × concentration: ${fmt(rate)} × ${fmt(units / ml)} units/mL")))
            }
            else -> {
                val kg = listOf(60.0, 70.0, 80.0, 90.0, 75.0, 85.0, 100.0).pick(r)
                val perKg = listOf(18.0, 12.0, 15.0).pick(r)
                val first = listOf(
                    Frac(perKg, listOf("units"), 1.0, listOf("kg", "hr"), Role.ORDER, "The order: ${fmt(perKg)} units for each kg, per hr."),
                    Frac(kg, listOf("kg"), 1.0, emptyList(), Role.WEIGHT, "Times the weight: kg cancels, units/hr is left."),
                )
                val perHr = perKg * kg
                val second = listOf(Frac(perHr, listOf("units"), 1.0, listOf("hr"), Role.ORDER, "Start with the units/hr you just found."), supply)
                Problem(Topic.HEPARIN, "Order: heparin ${fmt(perKg)} units/kg/hr IV.", listOf("Patient weighs ${fmt(kg)} kg", "Bag: $bag"),
                    listOf(
                        Part("First, how many units per hour?", "units/hr", first, Round.WHOLE, formula = "${fmt(perKg)} units/kg/hr × ${fmt(kg)} kg"),
                        Part("Then the pump rate (mL/hr)?", "mL/hr", second, Round.TENTH,
                            alsoOk = listOf(round(second.fold(1.0) { a, f -> a * f.value }, Round.WHOLE)),
                            formula = "${fmt(perHr)} units/hr ÷ ${fmt(units / ml)} units/mL"),
                    ))
            }
        }
    }

    // ---------------------------------------------------------------- insulin
    private fun insulin(r: Random): Problem {
        val (units, ml) = listOf(100.0 to 100.0, 50.0 to 100.0, 250.0 to 250.0).pick(r)
        val bag = "regular insulin ${fmt(units)} units in ${fmt(ml)} mL 0.9% NS"
        val supply = Frac(ml, listOf("mL"), units, listOf("units"), Role.SUPPLY, "The bag: ${fmt(units)} units in ${fmt(ml)} mL (${fmt(units / ml)} unit/mL). units on the bottom to cancel.")
        return if (r.nextBoolean()) {
            val order = listOf(2.0, 4.0, 5.0, 6.0, 8.0, 3.5, 7.0).pick(r)
            val chain = listOf(Frac(order, listOf("units"), 1.0, listOf("hr"), Role.ORDER, "Start with the order: ${fmt(order)} units per hr."), supply)
            Problem(Topic.INSULIN, "Order: regular insulin infusion at ${fmt(order)} units/hr.", listOf("Bag: $bag"),
                listOf(Part("What rate will you set the pump to (mL/hr)?", "mL/hr", chain, Round.TENTH,
                    formula = "units/hr ÷ units/mL: ${fmt(order)} ÷ ${fmt(units / ml)}",
                    sanity = "Only regular insulin goes IV. Check the blood glucose as ordered (often every hour).")))
        } else {
            val kg = listOf(60.0, 70.0, 80.0, 90.0, 75.0, 65.0).pick(r)
            val first = listOf(
                Frac(0.1, listOf("units"), 1.0, listOf("kg", "hr"), Role.ORDER, "The order: 0.1 unit for each kg, per hr."),
                Frac(kg, listOf("kg"), 1.0, emptyList(), Role.WEIGHT, "Times the weight: kg cancels."),
            )
            val perHr = 0.1 * kg
            val second = listOf(Frac(perHr, listOf("units"), 1.0, listOf("hr"), Role.ORDER, "Start with the units/hr you just found."), supply)
            Problem(Topic.INSULIN, "Order: regular insulin 0.1 units/kg/hr IV.", listOf("Patient weighs ${fmt(kg)} kg", "Bag: $bag"),
                listOf(
                    Part("First, how many units per hour?", "units/hr", first, Round.TENTH, formula = "0.1 × ${fmt(kg)} kg"),
                    Part("Then the pump rate (mL/hr)?", "mL/hr", second, Round.TENTH, formula = "${fmt(perHr)} units/hr ÷ ${fmt(units / ml)} units/mL"),
                ))
        }
    }

    // ---------------------------------------------------------------- mcg/kg/min and mcg/min
    private class Drip(val drug: String, val mg: Double, val ml: Double, val doses: List<Double>, val perKg: Boolean)

    private val drips = listOf(
        Drip("dopamine", 400.0, 250.0, listOf(3.0, 5.0, 8.0, 10.0), perKg = true),
        Drip("dobutamine", 500.0, 250.0, listOf(2.5, 5.0, 7.5, 10.0), perKg = true),
        Drip("nitroglycerin", 50.0, 250.0, listOf(5.0, 10.0, 15.0, 20.0), perKg = false),
        Drip("norepinephrine", 4.0, 250.0, listOf(2.0, 4.0, 8.0, 10.0), perKg = false),
    )

    private fun titrate(r: Random): Problem {
        val d = drips.pick(r)
        val dose = d.doses.pick(r)
        val kg = listOf(60.0, 70.0, 80.0, 90.0, 75.0, 85.0).pick(r)
        val chain = buildList {
            if (d.perKg) {
                add(Frac(dose, listOf("mcg"), 1.0, listOf("kg", "min"), Role.ORDER, "The order: ${fmt(dose)} mcg for each kg, every minute."))
                add(Frac(kg, listOf("kg"), 1.0, emptyList(), Role.WEIGHT, "Times the weight: kg cancels."))
            } else {
                add(Frac(dose, listOf("mcg"), 1.0, listOf("min"), Role.ORDER, "The order: ${fmt(dose)} mcg every minute."))
            }
            add(Frac(60.0, listOf("min"), 1.0, listOf("hr"), Role.TIME, "Pumps run per hour: min is on the bottom, so put min on top (60 min in 1 hr)."))
            add(conv("mcg", "mg")!!.copy(why = "The bag is in mg: mcg on the bottom to cancel (1 mg = 1,000 mcg)."))
            add(Frac(d.ml, listOf("mL"), d.mg, listOf("mg"), Role.SUPPLY, "The bag: ${fmt(d.mg)} mg in ${fmt(d.ml)} mL. mg on the bottom, mL on top."))
        }
        val facts = buildList {
            if (d.perKg) add("Patient weighs ${fmt(kg)} kg")
            add("Bag: ${d.drug} ${fmt(d.mg)} mg in ${fmt(d.ml)} mL D5W")
        }
        val p = Part("What rate will you set the pump to (mL/hr)?", "mL/hr", chain, Round.TENTH,
            alsoOk = listOf(round(chain.fold(1.0) { a, f -> a * f.value }, Round.WHOLE)),
            formula = "${if (d.perKg) "mcg/kg/min × kg" else "mcg/min"} × 60 ÷ concentration (${fmt(d.mg * 1000 / d.ml)} mcg/mL)",
            sanity = "Titrated drips are high-alert: double-check with a second nurse and watch the BP and heart rate.",
            traps = listOf(chain.fold(1.0) { a, f -> a * f.value } / 60 to "That's per minute: pumps are per hour, multiply by 60."))
        return Problem(Topic.TITRATE, "Order: ${d.drug} ${fmt(dose)} mcg/${if (d.perKg) "kg/" else ""}min IV.", facts, listOf(p))
    }

    // ================================================================ cheat sheet

    val conversions = listOf(
        "1 g" to "1,000 mg",
        "1 mg" to "1,000 mcg",
        "1 kg" to "2.2 lb",
        "1 L" to "1,000 mL",
        "1 tsp" to "5 mL",
        "1 tbsp" to "15 mL (3 tsp)",
        "1 oz" to "30 mL",
        "1 cup" to "240 mL (8 oz)",
        "1 hr" to "60 min",
        "1 mL" to "1 cc",
    )

    val roundingRules = listOf(
        "Tablets" to "Nearest ½, and only if the tablet is scored. Never split extended-release (ER, XL, SR) tablets or capsules.",
        "mL (liquids, injections)" to "Tenths (0.1). Under 1 mL: hundredths (0.01), in a 1 mL syringe.",
        "Weight" to "kg to tenths. Many programs round the kg first, then continue; check yours.",
        "IV pump (mL/hr)" to "Whole numbers on most pumps; some round to tenths. Drips (heparin, insulin, titrated) usually to tenths.",
        "gtt/min" to "Always a whole number: you can't count part of a drop.",
        "Writing it" to "Always a leading zero (0.5 mg, never .5 mg) and never a trailing zero (5 mg, never 5.0 mg).",
    )
}
