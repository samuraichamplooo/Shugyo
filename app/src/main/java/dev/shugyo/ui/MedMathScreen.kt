package dev.shugyo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.shugyo.data.MedMath
import dev.shugyo.data.MedMath.Frac
import dev.shugyo.data.MedMath.Part
import dev.shugyo.data.MedMath.Problem
import dev.shugyo.data.MedMath.Topic
import dev.shugyo.data.MedMathStats
import dev.shugyo.data.Stats
import kotlin.random.Random

private val Sky = Color(0xFF7FD3FF)
private val Pink = Color(0xFFFF9EC7)
private val Ember = Color(0xFFFFA65C)

private fun roleColor(r: MedMath.Role) = when (r) {
    MedMath.Role.ORDER -> Gold
    MedMath.Role.CONVERT -> Sky
    MedMath.Role.SUPPLY -> Good
    MedMath.Role.WEIGHT -> Pink
    MedMath.Role.TIME -> BattleColor
    MedMath.Role.FACTOR -> Ember
}

private val fmt = MedMath::fmt

/** Med Math Dojo: the hub, a topic, the mixed test, the cheat sheet or the method walkthrough. */
@Composable
fun MedMathScreen(page: String) {
    LaunchedEffect(Unit) { MedMathStats.load() }
    when (page) {
        "", "hub" -> Hub()
        "cheat" -> CheatSheet()
        "test" -> MixedTest()
        "method" -> Method()
        else -> Topic.of(page)?.let { TopicScreen(it) } ?: Hub()
    }
}

// ================================================================ hub

@Composable
private fun Hub() {
    val stats by MedMathStats.state.collectAsState()
    Screen("Med Math Dojo", subtitle = "One method for every problem") {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                InkCard(Modifier.fillMaxWidth(), border = Gold.copy(alpha = 0.6f), onClick = { Nav.go(Route.MedMath("method")) }) {
                    Text("🔑 The one method", color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Start with what's ordered. Multiply by fractions that cancel the units you don't want. Stop when only the unit you give is left. Every problem in nursing math works this way.",
                        color = Soft, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("See it step by step →", color = Gold, fontWeight = FontWeight.SemiBold)
                }
            }
            item {
                val next = MedMathStats.next()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkCard(Modifier.weight(1f), border = LearnColor.copy(alpha = 0.5f), onClick = { Nav.go(Route.MedMath(next.id)) }) {
                        Text("▶ Up next", color = LearnColor, fontWeight = FontWeight.Bold)
                        Text("${next.emoji} ${next.title}", color = Paper, fontSize = 14.sp)
                    }
                    InkCard(Modifier.weight(1f), border = Seal.copy(alpha = 0.5f), onClick = { Nav.go(Route.MedMath("test")) }) {
                        Text("🎯 Mixed test", color = Seal, fontWeight = FontWeight.Bold)
                        Text("10 problems, like the exam", color = Paper, fontSize = 14.sp)
                    }
                }
            }
            item {
                InkCard(Modifier.fillMaxWidth(), onClick = { Nav.go(Route.MedMath("cheat")) }) {
                    Text("📋 Cheat sheet", color = Paper, fontWeight = FontWeight.Bold)
                    Text("Conversions, rounding rules, formulas and safety checks on one page.", color = Faint, fontSize = 13.sp)
                }
            }
            for ((group, topics) in Topic.entries.groupBy { it.group }) {
                item(key = "g:$group") { SectionLabel(group) }
                items(topics, key = { it.id }) { t -> TopicRow(t, stats[t.id] ?: MedMathStats.T()) }
            }
            item { RulesCard() }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun TopicRow(t: Topic, s: MedMathStats.T) {
    InkCard(Modifier.fillMaxWidth(), onClick = { Nav.go(Route.MedMath(t.id)) }, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.emoji, fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(t.blurb, color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("★".repeat(s.stars) + "☆".repeat(3 - s.stars), color = Gold, fontSize = 15.sp)
                if (s.tries > 0) Text("${s.right}/${s.tries}", color = Faint, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun RulesCard() {
    var pumpTenths by remember { mutableStateOf(MedMath.Rules.pumpTenths) }
    var kgFirst by remember { mutableStateOf(MedMath.Rules.roundKgFirst) }
    InkCard(Modifier.fillMaxWidth()) {
        Text("⚙ Your program's rounding", color = Paper, fontWeight = FontWeight.Bold)
        Text("Programs differ a little. Match these to what your instructor says.", color = Faint, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("IV pump rates to tenths (else whole numbers)", color = Soft, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(pumpTenths, {
                pumpTenths = it
                MedMath.Rules.pumpTenths = it
                MedMathStats.saveRules()
            }, colors = SwitchDefaults.colors(checkedTrackColor = Gold))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Round the weight (kg) before using it", color = Soft, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(kgFirst, {
                kgFirst = it
                MedMath.Rules.roundKgFirst = it
                MedMathStats.saveRules()
            }, colors = SwitchDefaults.colors(checkedTrackColor = Gold))
        }
    }
}

// ================================================================ the chain of fractions

/** A number with its units, the cancelled ones struck through. */
private fun qty(n: Double, units: List<String>, struck: List<Boolean>, hide: Boolean, c: Color): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = Paper, fontWeight = FontWeight.Bold)) { append(if (hide) "?" else fmt(n)) }
    if (units.isNotEmpty()) append(" ")
    units.forEachIndexed { i, u ->
        if (i > 0) append("·")
        val gone = struck.getOrElse(i) { false }
        withStyle(SpanStyle(color = if (gone) c.copy(alpha = 0.45f) else c, textDecoration = if (gone) TextDecoration.LineThrough else null, fontWeight = FontWeight.SemiBold)) { append(u) }
    }
}

@Composable
private fun FracTile(f: Frac, flags: Pair<List<Boolean>, List<Boolean>>, hide: Boolean = false, modifier: Modifier = Modifier) {
    val c = roleColor(f.role)
    Column(
        modifier
            .width(IntrinsicSize.Max)
            .clip(RoundedCornerShape(10.dp))
            .background(c.copy(alpha = 0.10f))
            .border(1.dp, c.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(qty(f.top, f.topUnits, flags.first, hide && f.role != MedMath.Role.CONVERT && f.role != MedMath.Role.TIME, c), fontSize = 16.sp, textAlign = TextAlign.Center)
        if (!f.isWhole) {
            Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.5.dp).background(c.copy(alpha = 0.8f)))
            Text(qty(f.bot, f.botUnits, flags.second, hide && f.role != MedMath.Role.CONVERT && f.role != MedMath.Role.TIME, c), fontSize = 16.sp, textAlign = TextAlign.Center)
        }
    }
}

/** The setup: the fractions side by side, units cancelling, and the answer when it's in. */
@Composable
private fun ChainView(chain: List<Frac>, shown: Int = chain.size, hide: Boolean = false, result: String? = null) {
    val part = chain.take(shown)
    val flags = remember(chain, shown) { MedMath.cancelled(part) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        part.forEachIndexed { i, f ->
            if (i > 0) Text("×", color = Faint, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 6.dp))
            FracTile(f, flags[i], hide)
        }
        if (result != null) {
            Text("=", color = Faint, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 8.dp))
            Text(result, color = Gold, fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
    }
}

private fun unitsText(top: List<String>, bot: List<String>) =
    (top.joinToString("·").ifEmpty { "1" }) + if (bot.isNotEmpty()) "/" + bot.joinToString("·") else ""

/** "Multiply the tops, divide by the bottoms": the arithmetic of a chain, written out. */
private fun mathLine(p: Part): String {
    val tops = p.chain.map { fmt(it.top) }
    val bots = p.chain.map { it.bot }.filter { it != 1.0 }.map { fmt(it) }
    return tops.joinToString(" × ") + (if (bots.isNotEmpty()) " ÷ " + bots.joinToString(" ÷ ") else "") + " = " + fmt(MedMath.round(p.raw, MedMath.Round.EXACT))
}

@Composable
private fun ProblemCard(p: Problem) {
    InkCard(Modifier.fillMaxWidth(), border = Gold.copy(alpha = 0.35f)) {
        Text(p.story, color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp)
        p.facts.forEach { Text("• $it", color = Soft, fontSize = 15.sp, lineHeight = 21.sp) }
    }
}

@Composable
private fun Bubble(text: String, color: Color = LearnColor) {
    Text(
        text, color = Paper, fontSize = 14.sp, lineHeight = 20.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** After the answer: the arithmetic, the rounding, the formula check and the sanity check. */
@Composable
private fun Worked(p: Part) {
    Bubble("✖➗ Multiply the tops, divide by the bottoms: ${mathLine(p)}", Gold)
    if (MedMath.round(p.raw, MedMath.Round.EXACT) != p.answer) Bubble("🎯 Round ${p.round.label}: ${fmt(p.answer)} ${p.unit}", Gold)
    p.formula?.let { Bubble("🔁 Check with the formula: $it", Sky) }
    if (p.sanity.isNotBlank()) Bubble("🧠 ${p.sanity}", Good)
}

// ================================================================ a topic

@Composable
private fun TopicScreen(t: Topic) {
    val stats by MedMathStats.state.collectAsState()
    val s = stats[t.id] ?: MedMathStats.T()
    // New topics open on Watch, ones you've seen on Guided.
    var mode by remember { mutableIntStateOf(if (s.seen) 1 else 0) }
    var seed by remember { mutableIntStateOf(0) }
    val problem = remember(t, seed, mode) { MedMath.make(t, Random(System.nanoTime())) }
    Screen(t.title, subtitle = t.blurb) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("👀 Watch", mode == 0) { mode = 0 }
                Chip("🤝 Guided", mode == 1) { mode = 1 }
                Chip("💪 Solo", mode == 2) { mode = 2 }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("★".repeat(s.stars) + "☆".repeat(3 - s.stars), color = Gold, fontSize = 16.sp)
                if (s.streak > 0) Text("🔥 ${s.streak}", color = Ember, fontSize = 12.sp)
            }
        }
        Text(
            when (mode) {
                0 -> "Watch one worked out, a step at a time."
                1 -> "You build the setup: pick each fraction so the units cancel. Then do the math."
                else -> "On your own. Hints if you need them. Solve 1, 3, then 5 in a row for ★★★."
            },
            color = Faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp),
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            key(seed, mode) {
                when (mode) {
                    0 -> Watch(problem, onDone = { MedMathStats.watched(t) }, onNext = { seed++ }, onTry = { mode = 1 })
                    1 -> Guided(problem, onDone = { right -> MedMathStats.record(t, right, solo = false) }, onNext = { seed++ })
                    else -> Solo(problem, exam = false, onDone = { right ->
                        MedMathStats.record(t, right, solo = true)
                        if (right) Stats.award(10)
                    }, onNext = { seed++ })
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

// ---------------------------------------------------------------- watch
@Composable
private fun Watch(p: Problem, onDone: () -> Unit, onNext: () -> Unit, onTry: () -> Unit) {
    var part by remember { mutableIntStateOf(0) }
    var step by remember { mutableIntStateOf(0) }
    ProblemCard(p)
    val pt = p.parts[part]
    val n = pt.chain.size
    Text(pt.ask, color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    if (pt.isChoice) {
        Bubble("✅ ${pt.choices!![pt.choice]}", Good)
        Bubble(pt.reason, Good)
    } else {
        Bubble("🎯 What do we want? ${pt.unit}. That's where the setup has to end.", LearnColor)
        if (step > 0) ChainView(pt.chain, shown = minOf(step, n), result = if (step > n) "${fmt(pt.answer)} ${pt.unit}" else null)
        if (step in 1..n) {
            val (top, bot) = MedMath.leftover(pt.chain.take(step))
            Bubble("👉 " + pt.chain[step - 1].why, roleColor(pt.chain[step - 1].role))
            Text("Units left: ${unitsText(top, bot)}" + if (step == n) "  ✓ only ${pt.unit}!" else "", color = Faint, fontSize = 13.sp)
        }
        if (step > n) Worked(pt)
    }
    val last = part == p.parts.size - 1
    val atEnd = pt.isChoice || step > n
    if (!atEnd) {
        BigButton(if (step == 0) "Start ▶" else if (step == n) "Do the math ▶" else "Next step ▶", { step++ }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    } else if (!last) {
        BigButton("Next part ▶", {
            part++
            step = 0
        }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    } else {
        LaunchedEffect(Unit) { onDone() }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Another example", onNext, Modifier.weight(1f))
            BigButton("Try one guided ▶", onTry, Modifier.weight(1.3f), color = Gold, textColor = Ink)
        }
    }
}

// ---------------------------------------------------------------- guided
@Composable
private fun Guided(p: Problem, onDone: (Boolean) -> Unit, onNext: () -> Unit) {
    var part by remember { mutableIntStateOf(0) }
    var clean by remember { mutableStateOf(true) }
    var finished by remember { mutableStateOf(false) }
    ProblemCard(p)
    // Parts already done, shown small.
    for (i in 0 until part) DonePart(p.parts[i])
    if (!finished) {
        key(part) {
            GuidedPart(p.parts[part]) { right ->
                if (!right) clean = false
                if (part < p.parts.size - 1) part++ else {
                    finished = true
                    onDone(clean)
                }
            }
        }
    } else {
        Finished(clean, onNext)
    }
}

@Composable
private fun GuidedPart(pt: Part, onSolved: (Boolean) -> Unit) {
    Text(pt.ask, color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    if (pt.isChoice) {
        ChoicePart(pt, onSolved)
        return
    }
    val n = pt.chain.size
    var built by remember { mutableIntStateOf(1) }
    var slip by remember { mutableStateOf<String?>(null) }
    var slips by remember { mutableIntStateOf(0) }
    Bubble("🎯 We want ${pt.unit}. We start with: ${fmt(pt.chain[0].top)} ${unitsText(pt.chain[0].topUnits, pt.chain[0].botUnits)}.", LearnColor)
    ChainView(pt.chain, shown = built)
    val (top, bot) = MedMath.leftover(pt.chain.take(built))
    if (built < n) {
        val want = pt.chain[built]
        val gone = (top + bot).filter { it !in pt.unit.split("/") }
        Text(
            "Units left: ${unitsText(top, bot)}. " + if (gone.isNotEmpty()) "We still need to get rid of ${gone.distinct().joinToString(" and ")}. Which fraction comes next?" else "Which fraction comes next?",
            color = Soft, fontSize = 14.sp, lineHeight = 20.sp,
        )
        val options = remember(built) { listOf(want, want.flipped()).shuffled() }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEach { o ->
                FracTile(
                    o, o.topUnits.map { false } to o.botUnits.map { false },
                    modifier = Modifier.clickable {
                        if (o == want) {
                            built++
                            slip = null
                        } else {
                            slips++
                            val cancel = want.botUnits.firstOrNull() ?: want.topUnits.firstOrNull() ?: ""
                            slip = "Upside down! To cancel $cancel, it has to be on the bottom (top units cancel with bottom units)."
                        }
                    },
                )
            }
        }
        slip?.let { Text("⚠ $it", color = Bad, fontSize = 14.sp, lineHeight = 19.sp) }
    } else {
        Text("✓ Only ${pt.unit} is left: the setup is done. Now multiply the tops and divide by the bottoms, and round ${pt.round.label}.", color = Good, fontSize = 14.sp, lineHeight = 20.sp)
        AnswerBox(pt, tries = 3, showWork = true) { right -> onSolved(right && slips == 0) }
    }
}

@Composable
private fun DonePart(pt: Part) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(GoodDeep.copy(alpha = 0.5f)).padding(10.dp)) {
        Text("✓ ${pt.ask}", color = Good, fontSize = 13.sp)
        Text(if (pt.isChoice) pt.choices!![pt.choice] else "${fmt(pt.answer)} ${pt.unit}", color = Paper, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ChoicePart(pt: Part, onSolved: (Boolean) -> Unit) {
    var picked by remember { mutableIntStateOf(-1) }
    pt.choices!!.forEachIndexed { i, c ->
        ChoiceRow(text = c, multi = false, picked = picked == i, checked = picked >= 0, right = i == pt.choice) {
            if (picked < 0) {
                picked = i
                Fx.answer(i == pt.choice)
            }
        }
    }
    if (picked >= 0) {
        Bubble((if (picked == pt.choice) "✓ " else "✗ ") + pt.reason, if (picked == pt.choice) Good else Bad)
        BigButton("Continue ▶", { onSolved(picked == pt.choice) }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    }
}

@Composable
private fun Finished(clean: Boolean, onNext: () -> Unit) {
    Text(if (clean) "🎉 Nailed it, no slips!" else "✓ Done. Slips are how it sticks.", color = if (clean) Good else Gold, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    BigButton("Next problem ▶", onNext, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
}

// ---------------------------------------------------------------- the answer box (guided, solo, test)
@Composable
private fun AnswerBox(pt: Part, tries: Int, showWork: Boolean, onSolved: (Boolean) -> Unit) {
    var text by remember { mutableStateOf("") }
    var left by remember { mutableIntStateOf(tries) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableIntStateOf(0) } // 0 answering, 1 right, 2 out of tries
    var calc by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    if (calc) CalcDialog(onUse = {
        text = it
        calc = false
    }) { calc = false }

    fun check() {
        val v = text.replace(",", "").trim().toDoubleOrNull() ?: return
        if (MedMath.isRight(pt, v)) {
            state = 1
            feedback = null
            Fx.answer(true)
        } else {
            first = false
            left--
            feedback = MedMath.diagnose(pt, v)
            Fx.answer(false)
            if (left <= 0) state = 2
        }
    }
    if (state == 0) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Your answer", color = Faint) },
                suffix = { Text(pt.unit, color = Faint) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { check() }),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = Gold, unfocusedBorderColor = Line, cursorColor = Gold),
            )
            Text(
                "🧮", fontSize = 24.sp,
                modifier = Modifier.clip(CircleShape).background(CardHigh).clickable { calc = true }.padding(10.dp),
            )
        }
        feedback?.let { Bubble("✗ $it" + if (left > 0) "  (${left} ${if (left == 1) "try" else "tries"} left)" else "", Bad) }
        BigButton("Check", { check() }, Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = text.isNotBlank())
    } else {
        if (state == 1) Bubble("✓ Right! ${fmt(pt.answer)} ${pt.unit}", Good)
        else Bubble("The answer: ${fmt(pt.answer)} ${pt.unit}. Here's how:", Gold)
        if (state == 2 || !showWork) ChainView(pt.chain, result = "${fmt(pt.answer)} ${pt.unit}")
        Worked(pt)
        BigButton("Continue ▶", { onSolved(state == 1 && first) }, Modifier.fillMaxWidth(), color = LearnColor, textColor = Ink)
    }
}

// ---------------------------------------------------------------- solo
@Composable
private fun Solo(p: Problem, exam: Boolean, onDone: (Boolean) -> Unit, onNext: () -> Unit) {
    var part by remember { mutableIntStateOf(0) }
    var clean by remember { mutableStateOf(true) }
    var finished by remember { mutableStateOf(false) }
    ProblemCard(p)
    for (i in 0 until part) DonePart(p.parts[i])
    if (!finished) {
        key(part) {
            val pt = p.parts[part]
            var hint by remember { mutableIntStateOf(0) }
            Text(pt.ask, color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            val solved: (Boolean) -> Unit = { right ->
                if (!right || hint > 0) clean = false
                if (part < p.parts.size - 1) part++ else {
                    finished = true
                    onDone(clean)
                }
            }
            if (pt.isChoice) ChoicePart(pt, solved)
            else {
                if (hint > 0) ChainView(pt.chain, hide = hint == 1)
                if (!exam && hint < 2) {
                    Text(
                        if (hint == 0) "💡 Hint: show the setup's units" else "💡 Hint: show the numbers too",
                        color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { hint++ }.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                AnswerBox(pt, tries = if (exam) 1 else 2, showWork = false, onSolved = solved)
            }
        }
    } else if (!exam) {
        Finished(clean, onNext)
    } else {
        LaunchedEffect(Unit) { onNext() }
    }
}

// ================================================================ mixed test

@Composable
private fun MixedTest() {
    val stats by MedMathStats.state.collectAsState()
    var picked by remember { mutableStateOf(Topic.entries.filter { (stats[it.id]?.seen ?: false) }.toSet().ifEmpty { Topic.entries.toSet() }) }
    var started by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(0) }
    val results = remember { mutableStateListOf<Pair<Topic, Boolean>>() }
    var problems by remember { mutableStateOf<List<Problem>>(emptyList()) }
    Screen("Mixed test", subtitle = "10 problems, one try each, no hints") {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!started) {
                Text("Pick the topics to mix:", color = Soft)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Topic.entries.forEach { t ->
                        Chip("${t.emoji} ${t.title}", t in picked) { picked = if (t in picked) (picked - t).ifEmpty { picked } else picked + t }
                    }
                }
                BigButton("Start the test ▶", {
                    val r = Random(System.nanoTime())
                    val list = picked.toList()
                    problems = List(10) { MedMath.make(list[r.nextInt(list.size)], r) }
                    results.clear()
                    at = 0
                    started = true
                }, Modifier.fillMaxWidth(), color = Seal, textColor = Paper)
            } else if (at < problems.size) {
                Text("Problem ${at + 1} of ${problems.size}", style = Label)
                val p = problems[at]
                key(at) {
                    Solo(p, exam = true, onDone = { right ->
                        results.add(p.topic to right)
                        MedMathStats.record(p.topic, right, solo = true)
                        if (right) Stats.award(10)
                    }, onNext = { at++ })
                }
            } else {
                val right = results.count { it.second }
                Text("$right / ${results.size}", color = if (right >= 9) Good else if (right >= 7) Gold else Bad, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = Mincho)
                Text(
                    when {
                        right == results.size -> "Perfect. You're ready for this."
                        right >= 9 -> "Excellent: most programs pass med math at 90% or more."
                        right >= 7 -> "Close. Practise the ones you missed, then test again."
                        else -> "Keep going: do the topics below in Guided, then Solo."
                    },
                    color = Soft, fontSize = 15.sp,
                )
                val missed = results.filter { !it.second }.map { it.first }.distinct()
                if (missed.isNotEmpty()) {
                    SectionLabel("Practise these")
                    missed.forEach { t -> TopicRow(t, stats[t.id] ?: MedMathStats.T()) }
                }
                BigButton("Test again ▶", { started = false }, Modifier.fillMaxWidth(), color = Seal, textColor = Paper)
            }
        }
    }
}

// ================================================================ method walkthrough & cheat sheet

@Composable
private fun Method() {
    val example = remember { MedMath.make(Topic.TABLETS, Random(3)) }
    Screen("The one method", subtitle = "Dimensional analysis, in plain words") {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "1️⃣  What do I give? Find the unit the answer must be in (tablets, mL, mL/hr, gtt/min).",
                "2️⃣  Start with what's ordered (the dose, or the volume and time).",
                "3️⃣  Multiply by a fraction that cancels a unit you don't want: put that unit on the bottom.",
                "4️⃣  Keep going until only the unit you give is left.",
                "5️⃣  Multiply the tops, divide by the bottoms. A calculator is fine.",
                "6️⃣  Round the way your program says, then ask: does this make sense?",
            ).forEach { Bubble(it, Gold) }
            Text("Watch it work:", color = Paper, fontWeight = FontWeight.Bold)
            Watch(example, onDone = {}, onNext = { Nav.go(Route.MedMath(Topic.CONVERT.id)) }, onTry = { Nav.go(Route.MedMath(Topic.TABLETS.id)) })
            Text("Every topic is this same recipe, just with different fractions.", color = Faint, fontSize = 13.sp)
            BigButton("Start with conversions ▶", { Nav.go(Route.MedMath(Topic.CONVERT.id)) }, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
        }
    }
}

@Composable
private fun CheatSheet() {
    Screen("Cheat sheet", subtitle = "Med math on one page") {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Conversions to know by heart")
            InkCard(Modifier.fillMaxWidth()) {
                MedMath.conversions.forEach { (a, b) ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(a, color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.width(80.dp))
                        Text("= $b", color = Paper)
                    }
                }
            }
            SectionLabel("Rounding")
            InkCard(Modifier.fillMaxWidth()) {
                MedMath.roundingRules.forEach { (a, b) ->
                    Text(a, color = Gold, fontWeight = FontWeight.Bold)
                    Text(b, color = Soft, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            SectionLabel("The method (works for everything)")
            Bubble("Ordered × (fractions that cancel units) = what you give. The unit you want gone goes on the bottom.", Gold)
            SectionLabel("Formulas (to double-check)")
            InkCard(Modifier.fillMaxWidth()) {
                listOf(
                    "Dose" to "Desired ÷ Have × Quantity (D/H × Q)",
                    "mL/hr" to "Total mL ÷ total hours",
                    "gtt/min" to "Total mL × drop factor ÷ total minutes",
                    "Time" to "Total mL ÷ mL/hr = hours (× 60 for minutes)",
                    "Weight-based" to "mg/kg × kg (lb ÷ 2.2 first)",
                    "Safe dose" to "Low and high mg/kg × kg (÷ doses a day if per day); is the order between them?",
                    "Drips" to "(dose × kg × 60) ÷ concentration (mcg/mL) = mL/hr",
                ).forEach { (a, b) ->
                    Text(a, color = Sky, fontWeight = FontWeight.Bold)
                    Text(b, color = Soft, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            SectionLabel("Sanity checks")
            InkCard(Modifier.fillMaxWidth()) {
                listOf(
                    "Tablets: usually ½ to 3. More? Recheck.",
                    "Injections: usually 0.1 to 3 mL (IM up to ~3 mL, subcut ~1 mL).",
                    "kg is always the smaller number (lb ÷ 2.2).",
                    "Off by 1,000 = a metric slip. Off by 60 = minutes vs hours.",
                    "With 60 gtt/mL tubing, gtt/min = mL/hr.",
                    "High-alert drugs (heparin, insulin, opioids, drips): a second nurse double-checks.",
                ).forEach { Text("• $it", color = Paper, fontSize = 14.sp, lineHeight = 20.sp) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ================================================================ calculator

/** A small calculator (+ − × ÷), with "Use" to put the result in the answer. */
@Composable
private fun CalcDialog(onUse: (String) -> Unit, onClose: () -> Unit) {
    var expr by remember { mutableStateOf("") }
    val value = remember(expr) { evaluate(expr) }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Card)
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(expr.ifEmpty { "0" }, color = Soft, fontSize = 20.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            Text(value?.let { "= " + fmt(it) } ?: " ", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
            val rows = listOf(listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"), listOf("1", "2", "3", "−"), listOf("0", ".", "⌫", "+"))
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        val op = k in listOf("÷", "×", "−", "+")
                        Text(
                            k, color = if (op) Gold else Paper, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (op) Gold.copy(alpha = 0.12f) else CardHigh)
                                .clickable {
                                    expr = when (k) {
                                        "⌫" -> expr.dropLast(1)
                                        else -> expr + k
                                    }
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Clear", { expr = "" }, Modifier.weight(1f))
                BigButton("Use", { value?.let { onUse(fmt(MedMath.round(it, MedMath.Round.EXACT))) } }, Modifier.weight(1.4f), color = Gold, textColor = Ink, enabled = value != null)
            }
        }
    }
}

/** Works out "0.25×1000÷125" with × ÷ before + −. Null while it's not a whole sum yet. */
private fun evaluate(e: String): Double? {
    if (e.isBlank()) return null
    val tokens = ArrayList<String>()
    var num = StringBuilder()
    for (c in e) {
        if (c.isDigit() || c == '.') num.append(c)
        else {
            if (num.isEmpty()) return null
            tokens.add(num.toString())
            num = StringBuilder()
            tokens.add(c.toString())
        }
    }
    if (num.isEmpty()) return null
    tokens.add(num.toString())
    // × and ÷ first.
    val sums = ArrayList<Any>()
    var i = 0
    var acc = tokens[0].toDoubleOrNull() ?: return null
    while (i + 1 < tokens.size) {
        val op = tokens[i + 1]
        val v = tokens[i + 2].toDoubleOrNull() ?: return null
        when (op) {
            "×" -> acc *= v
            "÷" -> { if (v == 0.0) return null; acc /= v }
            else -> {
                sums.add(acc)
                sums.add(op)
                acc = v
            }
        }
        i += 2
    }
    sums.add(acc)
    var total = sums[0] as Double
    var j = 1
    while (j < sums.size) {
        val v = sums[j + 1] as Double
        total = if (sums[j] == "+") total + v else total - v
        j += 2
    }
    return total
}
