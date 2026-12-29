package dev.shugyo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.shuffledChoices
import dev.shugyo.data.Deck
import dev.shugyo.data.Exam
import dev.shugyo.data.ExamSession
import dev.shugyo.data.Store
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Species
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ExamColor = Gold

/** The dojo's master: the "elite trainer" you challenge in an exam. */
private fun shihan(deck: Deck): Species =
    Creatures.shihan(deck)

private fun clock(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
internal fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (on) Seal else Card)
            .border(1.dp, if (on) Seal else Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) { Text(text, color = if (on) Ink else Soft, fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 0.4.sp) }
}

@Composable
private fun Toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Paper)
            Text(sub, color = Faint, fontSize = 13.sp)
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = ExamColor, checkedThumbColor = Ink),
        )
    }
}

// ================================================================ the exam hall (setup)

/** Pick the sets, length and pace, then challenge the Shihan. */
@Composable
fun ExamSetupScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val boss = remember(deck.id) { shihan(deck) }
    val hasPartner = Creatures.hasPartner()
    val partner = if (hasPartner) Creatures.partner() else null

    var selected by remember { mutableStateOf(setOf(deck.id)) }
    /** Book sections picked (keys from Exam.sectionKey); none for a set means all of its sections. */
    var sections by remember { mutableStateOf(setOf<String>()) }
    /** Focused: one question per key concept, nothing else. */
    var focused by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(50) }
    var pace by remember { mutableIntStateOf(1) }       // 0 untimed, 1 one minute each, 2 forty-five seconds each
    var weakFirst by remember { mutableStateOf(false) }
    var trueFalse by remember { mutableStateOf(false) }
    var written by remember { mutableStateOf(false) }
    var battle by remember { mutableStateOf(dev.shugyo.data.Prefs.current.examBattle) }
    val chosen = decks.filter { it.id in selected }
    val only = sections.filter { key -> chosen.any { key.startsWith(it.id + "|") } }.toSet()
    val focusCount = remember(chosen.map { it.id }, only, focused) { if (focused) Exam.focused(chosen, only, false).size else 0 }
    val pool = if (focused) focusCount else chosen.sumOf { d ->
        val qs = if (only.none { it.startsWith(d.id + "|") }) d.questions
        else Exam.objectivesFor(d, only).flatMap { d.questionsFor(it) }.distinctBy { it.id }
        qs.count { trueFalse || it.type != dev.shugyo.data.QType.TF }
    }
    val history = remember(deck.id, Exam.current?.finished) { Exam.history().filter { r -> r.deckIds.any { id -> decks.any { it.id == id } } }.reversed() }
    val running = Exam.current?.takeIf { !it.finished }

    Screen("🏯 Exam Hall", subtitle = deck.title) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InkCard(Modifier.fillMaxWidth(), border = ExamColor.copy(alpha = 0.45f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        if (partner != null) CreatureView(partner.first, Modifier.size(96.dp), stage = partner.second)
                        Text("VS", color = ExamColor, fontWeight = FontWeight.Black, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 10.dp))
                        CreatureView(boss, Modifier.size(110.dp), stage = 3, faceLeft = true)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("${boss.name} guards this dojo", color = Paper, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        if (battle) {
                            "Score ${Exam.PASS}% or more to defeat them. Every answer is an attack: right answers hit the Shihan, " +
                                "misses let them strike back. Their HP is your pass mark."
                        } else {
                            "Score ${Exam.PASS}% or more to defeat them. It works like the real test: multiple choice, no hints, " +
                                "and no answers until you hand it in."
                        },
                        color = Soft, fontSize = 14.sp,
                    )
                    Exam.best(deck.id)?.let { b ->
                        Spacer(Modifier.height(6.dp))
                        Text("Your best on this set: ${b.percent}% (${Exam.grade(b.percent)})", color = if (b.percent >= Exam.PASS) Good else Gold, fontSize = 13.sp)
                    }
                }
            }
            if (running != null) {
                item {
                    InkCard(Modifier.fillMaxWidth(), color = CardHigh) {
                        Text("An exam is in progress", color = Paper, fontWeight = FontWeight.Bold)
                        Text("${running.answered} of ${running.total} answered · ${running.title}", color = Faint, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            BigButton("Resume", { Nav.go(Route.Exam) }, Modifier.weight(1f), color = ExamColor, textColor = Ink)
                            Spacer(Modifier.width(8.dp))
                            GhostButton("Discard", { Exam.current = null }, Modifier.weight(1f))
                        }
                    }
                }
            }

            item { SectionLabel("Sets on this exam") }
            items(decks, key = { it.id }) { d ->
                val on = d.id in selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) CardHigh else Card)
                        .clickable {
                            selected = if (on && selected.size > 1) selected - d.id else selected + d.id
                            if (d.id !in selected) sections = sections.filterNot { it.startsWith(d.id + "|") }.toSet()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = on, onCheckedChange = { selected = if (!it && selected.size > 1) selected - d.id else selected + d.id },
                        colors = CheckboxDefaults.colors(checkedColor = ExamColor, checkmarkColor = Ink),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(d.title, color = Paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${d.objectives.size} objectives · ${d.questions.size} questions", color = Faint, fontSize = 12.sp)
                    }
                }
            }

            // Which book sections: all of them, or just the ones you pick (like 14.1 and 14.2).
            val withSections = chosen.filter { d -> d.objectives.any { it.section.isNotBlank() } }
            if (withSections.isNotEmpty()) {
                item { SectionLabel("Sections") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (only.isEmpty()) "Tested on every section. Tap sections to test just those."
                            else "Tested on ${only.size} section" + (if (only.size == 1) "" else "s") + " only.",
                            color = Faint, fontSize = 13.sp,
                        )
                        for (d in withSections) {
                            if (withSections.size > 1) Text(d.title, color = Soft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val mine = only.filter { it.startsWith(d.id + "|") }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip("All sections", mine.isEmpty()) { sections = sections.filterNot { it.startsWith(d.id + "|") }.toSet() }
                                d.objectives.map { it.section }.filter { it.isNotBlank() }.distinct().forEach { sec ->
                                    val key = Exam.sectionKey(d.id, sec)
                                    Chip(sectionChip(sec), key in sections) { sections = if (key in sections) sections - key else sections + key }
                                }
                            }
                        }
                    }
                }
            }

            item { SectionLabel("What's on it") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("📚 Full exam", !focused) { focused = false }
                    Chip("🎯 Focused: key concepts only", focused) { focused = true }
                }
            }
            item {
                Text(
                    if (focused) {
                        "One question per key concept: each key term and each learning outcome of the sections above, once. " +
                            "No trivia, no true/false, no repeats. Understanding and scenario questions come first."
                    } else {
                        "Questions spread evenly over every learning outcome, at the length you pick."
                    },
                    color = Faint, fontSize = 13.sp,
                )
            }
            if (focused) {
                item {
                    GhostButton(if (preview) "Hide the key concepts" else "👀 Preview the key concepts", { preview = !preview }, Modifier.fillMaxWidth(), color = ExamColor)
                }
                if (preview) {
                    for (d in chosen) {
                        for ((sec, objectives) in Exam.objectivesFor(d, only).groupBy { it.section }) {
                            item(key = "kc:${d.id}:$sec") {
                                InkCard(Modifier.fillMaxWidth()) {
                                    Text(sec.ifBlank { d.title }, color = ExamColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Spacer(Modifier.height(4.dp))
                                    for (o in objectives) {
                                        Text("• " + o.simple.ifBlank { o.text }, color = Paper, fontSize = 13.sp, lineHeight = 17.sp)
                                        for (t in d.termsFor(o)) {
                                            Text(
                                                rich("**${t.term}**: " + t.simple.ifBlank { t.definition }),
                                                color = Soft, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(start = 12.dp, top = 2.dp),
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { SectionLabel("Style") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("⚔️ Boss battle", battle) {
                        battle = true
                        dev.shugyo.data.Prefs.update { it.copy(examBattle = true) }
                    }
                    Chip("📝 Real test", !battle) {
                        battle = false
                        dev.shugyo.data.Prefs.update { it.copy(examBattle = false) }
                    }
                }
            }
            item {
                Text(
                    if (battle) {
                        "See right or wrong after each answer, with the explanation. Answers lock in, and the HP bars track whether you're on course for ${Exam.PASS}%."
                    } else {
                        "Like the real thing: go back and change answers, flag ones to check, and see your score and the battle when you hand it in."
                    },
                    color = Faint, fontSize = 13.sp,
                )
            }
            if (battle) item { PressureToggle() }
            if (!focused) {
                item { SectionLabel("Length") }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(25, 50, 75, 100).forEach { n -> if (n < pool) Chip("$n", count == n) { count = n } }
                        Chip("All $pool", count == 0 || count >= pool) { count = 0 }
                    }
                }
            }
            item { SectionLabel("Time") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Untimed", pace == 0) { pace = 0 }
                    Chip("Test pace · 1 min each", pace == 1) { pace = 1 }
                    Chip("Pressure · 45 s each", pace == 2) { pace = 2 }
                }
            }
            item { Spacer(Modifier.height(4.dp)) }
            item { Toggle("Weak spots first", "Questions you've missed or never seen come first.", weakFirst) { weakFirst = it } }
            if (!focused) {
                item {
                    Toggle(
                        "Include true/false",
                        "Off: only multiple choice and select-all, like your real tests.",
                        trueFalse,
                    ) { trueFalse = it }
                }
            }
            item {
                Toggle(
                    "✍️ Written answers (optional)",
                    "Adds 3 \"explain it in your own words\" questions at the end. The AI grades them and shows what you missed. Not part of your score.",
                    written,
                ) { written = it }
            }
            item {
                Spacer(Modifier.height(6.dp))
                val n = if (focused || count <= 0) pool else minOf(count, pool)
                BigButton(
                    if (battle) "⚔️ Challenge ${boss.name} ($n questions)" else if (focused) "🎯 Start: $n key concepts" else "📝 Start the exam ($n questions)",
                    {
                        val items = if (focused) Exam.focused(chosen, only, weakFirst) else Exam.pick(chosen, count, weakFirst, trueFalse, only = only)
                        val wr = if (written) Exam.written(chosen, 3, only = only) else emptyList()
                        val secNames = only.map { it.substringAfter('|') }.map { s -> s.substringBefore(' ').takeIf { n -> n.any(Char::isDigit) } ?: s.take(20) }
                        val secs = when (pace) {
                            1 -> items.size * 60
                            2 -> items.size * 45
                            else -> 0
                        }
                        val setName = (if (focused) "🎯 " else "") + (if (chosen.size == 1) chosen[0].title else "${chosen.size} sets")
                        Exam.current = ExamSession(
                            chosen.map { it.id },
                            if (secNames.isEmpty()) setName else "$setName · " + (if (secNames.size == 1) "Section " else "Sections ") + secNames.sorted().joinToString(", "),
                            items, wr, if (secs > 0) secs + wr.size * 180 else 0,
                            battle = battle,
                            partial = only.isNotEmpty() || focused,
                        )
                        Nav.go(Route.Exam)
                    },
                    Modifier.fillMaxWidth(), color = ExamColor, textColor = Ink, enabled = pool > 0 && running == null,
                )
                if (running != null) Text("Finish or discard the exam in progress first.", color = Faint, fontSize = 12.sp)
            }
            if (history.isNotEmpty()) {
                item { SectionLabel("Past exams") }
                items(history.take(12)) { r ->
                    val whenText = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(r.time))
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title, color = Paper, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$whenText · ${r.right}/${r.total} · ${clock(r.seconds)}", color = Faint, fontSize = 12.sp)
                        }
                        Text(
                            "${r.percent}% ${Exam.grade(r.percent)}",
                            color = if (r.percent >= Exam.PASS) Good else Gold, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

// ================================================================ taking the exam

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScreen() {
    val s = Exam.current
    if (s == null) {
        LaunchedEffect(Unit) { Nav.back() }
        return
    }
    if (s.finished) {
        LaunchedEffect(Unit) { Nav.replace(Route.ExamResults) }
        return
    }
    fun handIn() {
        s.finishedAt = System.currentTimeMillis()
        s.finished = true
        Nav.replace(Route.ExamResults)
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) {
        while (!s.finished) {
            now = System.currentTimeMillis()
            if (s.seconds > 0 && s.left(now) <= 0) {
                handIn()
                break
            }
            delay(500)
        }
    }
    val pages = s.items.size + s.written.size
    var grid by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val left = s.left(now)

    if (s.battle && s.at < s.items.size) {
        BattleExam(s, left, onHandIn = { confirm = true })
    } else Screen(
        "Exam", subtitle = s.title,
        actions = {
            if (s.seconds > 0) {
                Text(
                    "⏱ ${clock(left)}",
                    color = if (left < 120) Bad else Paper, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            if (!s.battle) TextButton(onClick = { grid = true }) { Text("☰ ${s.answered}/${s.total}", color = ExamColor) }
        },
    ) {
        Bar(if (s.total == 0) 0f else s.answered.toFloat() / s.total, ExamColor, Modifier.padding(horizontal = 16.dp), height = 5.dp)
        AnimatedContent(
            targetState = s.at,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                val enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { dir * it / 8 } +
                    fadeIn(tween(200, delayMillis = 80, easing = LinearOutSlowInEasing))
                val exit = slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -dir * it / 8 } +
                    fadeOut(tween(80, easing = FastOutLinearInEasing))
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            modifier = Modifier.weight(1f),
            label = "exam",
        ) { i ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (i < s.items.size) ExamQuestion(s, i) else WrittenQuestion(s, i - s.items.size)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // In a battle, answers are locked in: back only goes as far as the first written question.
            val firstPage = if (s.battle) s.items.size else 0
            GhostButton("←", { if (s.at > firstPage) s.at-- }, Modifier.weight(1f), enabled = s.at > firstPage)
            val onQuestion = s.at < s.items.size && !s.battle
            if (onQuestion) {
                val flagged = s.flagged[s.at] == true
                GhostButton(if (flagged) "🚩" else "⚑", { s.flagged[s.at] = !flagged }, Modifier.weight(1f), color = if (flagged) Gold else Paper)
            }
            if (s.at < pages - 1) {
                BigButton("Next →", { s.at++ }, Modifier.weight(2.4f), color = ExamColor, textColor = Ink)
            } else {
                BigButton("Hand it in", { confirm = true }, Modifier.weight(2.4f), color = Good, textColor = Ink)
            }
        }
    }

    if (grid) {
        ModalBottomSheet(onDismissRequest = { grid = false }, containerColor = Card) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Text("Questions", color = Paper, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("Gold: answered · 🚩 flagged · outline: not yet. Tap one to go there.", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0 until pages).forEach { i ->
                        val done = if (i < s.items.size) s.picked[i]?.isNotEmpty() == true else s.answers[i - s.items.size].orEmpty().isNotBlank()
                        val flag = s.flagged[i] == true
                        val here = i == s.at
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (done) ExamColor.copy(alpha = 0.85f) else CardHigh)
                                .border(if (here) 2.dp else 1.dp, if (here) Paper else Line, RoundedCornerShape(10.dp))
                                .clickable {
                                    s.at = i
                                    grid = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (flag) "🚩" else if (i < s.items.size) "${i + 1}" else "✍️",
                                color = if (done) Ink else Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                BigButton("Hand it in", { grid = false; confirm = true }, Modifier.fillMaxWidth(), color = Good, textColor = Ink)
            }
        }
    }

    if (confirm) {
        val blank = s.total - s.answered
        val flags = s.flagged.values.count { it }
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Card,
            title = { Text("Hand in your exam?", color = Paper) },
            text = {
                Text(
                    buildString {
                        append("You've answered ${s.answered} of ${s.total}.")
                        if (blank > 0) append(" $blank unanswered count as wrong.")
                        if (s.battle && s.at < s.items.size) append(" The battle ends here.")
                        if (flags > 0) append(" $flags flagged for review.")
                    },
                    color = Soft,
                )
            },
            confirmButton = { TextButton(onClick = { confirm = false; handIn() }) { Text("Hand it in", color = Good) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep going", color = Paper) } },
        )
    }
}

/**
 * A battle exam question: your partner and the Shihan above, the question below. Answer, then attack:
 * right lands a hit, wrong lets the Shihan counter, and the explanation shows either way.
 */
@Composable
private fun BattleExam(s: ExamSession, left: Int, onHandIn: () -> Unit) {
    val deck = remember(s) { Store.deck(s.deckIds.first()) }
    val partner = remember { if (Creatures.hasPartner()) Creatures.partner() else null }
    val bout = remember(s) {
        val boss = deck?.let { shihan(it) } ?: Creatures.starters[3].species
        Bout(partner, boss, 3, "Shihan", s.bossHp, s.partnerHp, FoeKind.SHIHAN, s.bossMax, s.partnerMax)
    }
    LaunchedEffect(bout) {
        if (s.locked.isEmpty()) bout.intro() else bout.say(Who.SYS, "The battle goes on! ${s.lockedRight} of ${s.need} hits landed.")
    }
    val i = s.at
    val q = s.items[i].q
    val picked = s.picked[i].orEmpty()
    val locked = s.locked[i] == true
    val last = i >= s.items.size - 1

    // Pressure mode: each question timed; the Shihan enrages at half HP and gives you less time.
    val pressure = dev.shugyo.data.Prefs.settings.collectAsState().value.pressure
    val seconds = if (pressure) Pressure.seconds(q.prompt, q.choices, false) else 0
    val enraged = pressure && bout.foeHp * 2 <= bout.foeMax
    var shownAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(i) { shownAt = android.os.SystemClock.uptimeMillis() }
    var late by remember(i) { mutableStateOf(false) }

    fun attack(timedOut: Boolean = false) {
        if ((picked.isEmpty() && !timedOut) || locked) return
        s.locked[i] = true
        val ok = !timedOut && s.isRight(i)
        val swift = ok && Pressure.swift(android.os.SystemClock.uptimeMillis() - shownAt, (seconds * (if (enraged) 0.8f else 1f)).toInt())
        if (swift) Fx.pop("⚡ Swift strike!", Gold, center = true)
        Fx.answer(ok, spark = false)
        val term = Store.deck(s.items[i].deckId)?.term(q.term)?.term.orEmpty()
        if (ok) {
            // Dazed: the hit misses, so the Shihan keeps its HP this round.
            if (!bout.hit(s.bossHp, "−10", term, strong = q.level >= 3 || swift)) s.whiffs++
        } else if (!bout.miss(s.partnerHp, if (timedOut) "⏰ −10" else "−10", term)) {
            // A Guard Charm blocked the counter: no HP lost.
            s.hpBack += 10
        }
    }

    Screen(
        "⚔️ Exam battle", subtitle = s.title,
        actions = {
            if (s.seconds > 0) {
                Text("⏱ ${clock(left)}", color = if (left < 120) Bad else Paper, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 6.dp))
            }
            Text("${i + 1}/${s.total}", color = ExamColor, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
        },
    ) {
        BattleStage(bout)
        ItemBar(bout, onHealed = { s.hpBack += it })
        if (seconds > 0) {
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                PressureBar(i, seconds, locked, enraged) {
                    late = true
                    attack(timedOut = true)
                }
            }
            if (late) Text("⏰ Too slow! The Shihan strikes.", color = Bad, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            else if (enraged && !locked) Text("😡 The Shihan is enraged: less time!", color = Bad, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Text(
            "${s.lockedRight}/${s.need} hits to pass" + if (Fx.combo >= 2) " · 🔥 ×${Fx.combo}" else "",
            color = Faint, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        AnimatedContent(
            targetState = i,
            transitionSpec = {
                (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 8 } + fadeIn(tween(200, delayMillis = 80)))
                    .togetherWith(slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 8 } + fadeOut(tween(80)))
                    .using(SizeTransform(clip = false))
            },
            modifier = Modifier.weight(1f),
            label = "battleq",
        ) { k ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                BattleQuestion(s, k)
                Spacer(Modifier.height(10.dp))
                if (k == s.at && s.locked[k] == true && s.partnerHp == 0) {
                    KnockedOut(bout, "Start the exam over", onRevived = { to -> s.hpBack += to - s.partnerHp }) {
                        Exam.current = ExamSession(
                            s.deckIds, s.title, s.items.map { it.copy(q = it.q.shuffledChoices()) }, s.written, s.seconds,
                            battle = true, partial = s.partial,
                        )
                    }
                } else if (s.locked[k] == true && !s.isRight(k)) {
                    val item = s.items[k]
                    val pool = remember(s, k) {
                        val onExam = s.items.map { it.q.id }.toSet()
                        Store.deck(item.deckId)?.let { d -> d.objective(item.q.objective)?.let { d.questionsFor(it) } }.orEmpty().filter { it.id !in onExam }
                    }
                    if (pool.isNotEmpty()) {
                        BonusRound("exam:${s.startedAt}:$k", pool, 10) {
                            s.hpBack += bout.heal(10, "🎲 Bonus won! ${bout.me.first.name} gets 10 HP back.")
                        }
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GhostButton("Hand in", onHandIn, Modifier.weight(1f))
            when {
                !locked -> BigButton("⚔️ Attack", { attack() }, Modifier.weight(2.2f), color = BattleColor, textColor = Ink, enabled = picked.isNotEmpty())
                s.partnerHp == 0 -> BigButton("Knocked out", {}, Modifier.weight(2.2f), color = Bad, textColor = Ink, enabled = false)
                !last -> BigButton("Next →", { s.at++ }, Modifier.weight(2.2f), color = ExamColor, textColor = Ink)
                s.written.isNotEmpty() -> BigButton("✍️ Written part →", { s.at++ }, Modifier.weight(2.2f), color = LearnColor, textColor = Ink)
                else -> BigButton("🏁 End the battle", {
                    s.finishedAt = System.currentTimeMillis()
                    s.finished = true
                    Nav.replace(Route.ExamResults)
                }, Modifier.weight(2.2f), color = Good, textColor = Ink)
            }
        }
    }
}

@Composable
private fun BattleQuestion(s: ExamSession, i: Int) {
    val item = s.items[i]
    val q = item.q
    val picked = s.picked[i].orEmpty()
    val locked = s.locked[i] == true
    InkCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Question ${i + 1} of ${s.total}", ExamColor)
            if (q.isMulti) Pill(q.typeLabel, QuizColor)
        }
        Spacer(Modifier.height(12.dp))
        RichText(q.prompt, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(12.dp))
        q.choices.forEachIndexed { c, text ->
            ChoiceRow(text = text, multi = q.isMulti, picked = c in picked, checked = locked, right = c in q.answer) {
                if (!locked) s.picked[i] = if (q.isMulti) (if (c in picked) picked - c else picked + c) else setOf(c)
            }
            Spacer(Modifier.height(8.dp))
        }
        if (locked) {
            val ok = s.isRight(i)
            Column(
                Modifier
                    .enter()
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (ok) GoodDeep else BadDeep)
                    .padding(14.dp),
            ) {
                Text(if (ok) "✓ A clean hit!" else "✗ Not quite", color = if (ok) Good else Bad, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (!ok) {
                    Text(
                        "Answer: " + q.answer.mapNotNull { q.choices.getOrNull(it) }.joinToString(" · "),
                        color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                if (q.explain.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    RichText(q.explain, color = Soft, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ExamQuestion(s: ExamSession, i: Int) {
    val item = s.items[i]
    val q = item.q
    val picked = s.picked[i].orEmpty()
    val deckTitle = if (s.deckIds.size > 1) Store.deck(item.deckId)?.title.orEmpty() else ""
    InkCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Question ${i + 1} of ${s.total}", ExamColor)
            if (q.isMulti) Pill(q.typeLabel, QuizColor)
        }
        if (deckTitle.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(deckTitle, color = Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(12.dp))
        RichText(q.prompt, color = Paper, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(12.dp))
        q.choices.forEachIndexed { c, text ->
            ChoiceRow(text = text, multi = q.isMulti, picked = c in picked, checked = false, right = false) {
                s.picked[i] = if (q.isMulti) (if (c in picked) picked - c else picked + c) else setOf(c)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun WrittenQuestion(s: ExamSession, k: Int) {
    val w = s.written[k]
    InkCard(Modifier.fillMaxWidth()) {
        Pill("✍️ Written · ${k + 1} of ${s.written.size} · optional", LearnColor)
        Spacer(Modifier.height(12.dp))
        Text(w.prompt, color = Paper, fontWeight = FontWeight.Medium, fontSize = 17.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = s.answers[k].orEmpty(),
            onValueChange = { s.answers[k] = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 7,
            placeholder = { Text("Explain it like you're teaching a classmate…", color = Faint) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Paper, unfocusedTextColor = Paper, focusedBorderColor = LearnColor, unfocusedBorderColor = Line,
                cursorColor = LearnColor,
            ),
        )
        Spacer(Modifier.height(6.dp))
        Text("Leave it blank to skip. It's graded after you hand in, against your lessons and the book.", color = Faint, fontSize = 12.sp)
    }
}

// ================================================================ results

@Composable
fun ExamResultsScreen() {
    val s = Exam.current
    if (s == null || !s.finished) {
        LaunchedEffect(Unit) { Nav.back() }
        return
    }
    val decks by Store.decks.collectAsState()
    val first = decks.firstOrNull { it.id == s.deckIds.firstOrNull() }
    val xp = remember(s) { Exam.finish(s) }
    val passed = s.percent >= Exam.PASS
    val boss = remember(s) { first?.let { shihan(it) } }
    val partner = if (Creatures.hasPartner()) Creatures.partner() else null
    val scope = rememberCoroutineScope()

    // The battle replay: your partner's hits drain the Shihan's HP by your score.
    val hp = remember(s) { Animatable(1f) }
    var hits by remember(s) { mutableIntStateOf(0) }
    LaunchedEffect(s) {
        delay(350)
        launch {
            repeat((s.right / 5).coerceIn(1, 8)) {
                hits++
                delay(220)
            }
        }
        hp.animateTo((1f - s.percent / 100f).coerceIn(0f, 1f), tween(1700, easing = FastOutSlowInEasing))
    }

    suspend fun gradeAll() {
        s.grading = true
        s.gradeError = ""
        for (k in s.written.indices) {
            val a = s.answers[k].orEmpty()
            if (a.isBlank() || s.grades[k] != null) continue
            try {
                s.grades[k] = Exam.gradeWritten(s.written[k], a)
            } catch (e: Exception) {
                s.gradeError = e.message ?: "Couldn't grade right now."
            }
        }
        s.grading = false
    }
    LaunchedEffect(s) { if (s.written.any { s.answers[s.written.indexOf(it)].orEmpty().isNotBlank() }) gradeAll() }

    var filter by remember { mutableIntStateOf(0) }   // 0 all, 1 missed, 2 flagged
    val missed = s.items.indices.filter { !s.isRight(it) }
    val flagged = s.items.indices.filter { s.flagged[it] == true }
    val shown = when (filter) {
        1 -> missed
        2 -> flagged
        else -> s.items.indices.toList()
    }
    // By objective, weakest first.
    val byObjective = remember(s) {
        s.items.indices.groupBy { s.items[it].deckId to s.items[it].q.objective }.map { (k, idx) ->
            Triple(k, idx.count { s.isRight(it) }, idx.size)
        }.sortedBy { it.second.toFloat() / it.third }
    }

    Screen("Exam results", subtitle = s.title) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InkCard(Modifier.fillMaxWidth(), border = (if (passed) Good else ExamColor).copy(alpha = 0.5f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (partner != null) CreatureView(partner.first, Modifier.size(92.dp), stage = partner.second, attackKey = hits)
                        Spacer(Modifier.width(12.dp))
                        if (boss != null) {
                            CreatureView(
                                boss, Modifier.size(104.dp), stage = 3, faceLeft = true, hitKey = hits,
                                fainted = passed && hp.value <= 1f - s.percent / 100f + 0.001f,
                            )
                        }
                    }
                    if (boss != null) {
                        Text(boss.name, color = Faint, fontSize = 12.sp)
                        Bar(hp.value, if (hp.value < 0.2f) Bad else BattleColor, height = 9.dp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (passed) "🏆 Victory! ${boss?.name ?: "The Shihan"} is defeated" else "${boss?.name ?: "The Shihan"} still stands",
                        color = if (passed) Good else Paper, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${s.percent}%", color = Paper, fontWeight = FontWeight.Black, fontSize = 44.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(Exam.grade(s.percent), color = if (passed) Good else Gold, fontWeight = FontWeight.Black, fontSize = 30.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Text("${s.right} of ${s.total} right · ${clock(s.usedSeconds)}", color = Soft, fontSize = 14.sp)
                    if (!passed) Text("Score ${Exam.PASS}% to beat them. Your weakest objectives are below.", color = Faint, fontSize = 13.sp)
                    if (xp > 0) Text("+$xp XP", color = Gold, fontWeight = FontWeight.Bold)
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (missed.isNotEmpty() && s.deckIds.size == 1) {
                        BigButton("⚔️ Practice my misses", { Nav.go(Route.Quiz(s.deckIds[0], missedOnly = true)) }, Modifier.weight(1f), color = ExamColor, textColor = Ink)
                    }
                    GhostButton("🏯 New exam", { Nav.back() }, Modifier.weight(1f))
                }
            }

            item { SectionLabel("By objective · weakest first") }
            items(byObjective, key = { it.first.first + it.first.second }) { (k, right, total) ->
                val d = decks.firstOrNull { it.id == k.first }
                val idx = d?.objectives?.indexOfFirst { it.id == k.second } ?: -1
                val o = d?.objectives?.getOrNull(idx)
                val f = right.toFloat() / total
                InkCard(Modifier.fillMaxWidth(), onClick = { if (d != null && idx >= 0) Nav.go(Route.Player(d.id, idx)) }) {
                    val label = if (d != null && o != null) d.outcomeLabel(o) else ""
                    Text((if (label.isNotEmpty()) "$label  " else "") + (o?.text ?: "Other"), color = Paper, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Bar(f, if (f >= 0.8f) Good else if (f >= 0.6f) Gold else Bad, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text("$right/$total", color = Soft, fontSize = 13.sp)
                    }
                    if (f < 0.8f) Text("Tap to review the lesson", color = LearnColor, fontSize = 12.sp)
                }
            }

            if (s.written.isNotEmpty()) {
                item { SectionLabel("Written answers") }
                itemsIndexed(s.written) { k, w ->
                    val a = s.answers[k].orEmpty()
                    val g = s.grades[k]
                    InkCard(Modifier.fillMaxWidth()) {
                        Text(w.prompt, color = Paper, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(if (a.isBlank()) "(skipped)" else a, color = Soft, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        when {
                            a.isBlank() -> {}
                            g != null -> {
                                Text("${"★".repeat(g.score)}${"☆".repeat(4 - g.score)}  ${g.score}/4 · ${g.verdict}", color = if (g.score >= 3) Good else Gold, fontWeight = FontWeight.Bold)
                                if (g.good.isNotEmpty()) Detail("✅ You got", g.good.joinToString("\n") { "• $it" }, Good)
                                if (g.missing.isNotEmpty()) Detail("➕ You left out", g.missing.joinToString("\n") { "• $it" }, Gold)
                                if (g.wrong.isNotEmpty()) Detail("✏️ Fix", g.wrong.joinToString("\n") { "• $it" }, Bad)
                                if (g.model.isNotBlank()) Detail("🥋 A top answer", g.model, LearnColor)
                            }
                            s.grading -> Text("Grading…", color = Faint, fontSize = 13.sp)
                            else -> {
                                if (s.gradeError.isNotBlank()) Text(s.gradeError, color = Bad, fontSize = 13.sp)
                                GhostButton("Grade it", { scope.launch { gradeAll() } })
                            }
                        }
                    }
                }
            }

            item { SectionLabel("Review") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("All ${s.total}", filter == 0) { filter = 0 }
                    Chip("Missed ${missed.size}", filter == 1) { filter = 1 }
                    if (flagged.isNotEmpty()) Chip("Flagged ${flagged.size}", filter == 2) { filter = 2 }
                }
            }
            items(shown, key = { "r$it" }) { i -> ReviewCard(s, i) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ReviewCard(s: ExamSession, i: Int) {
    val q = s.items[i].q
    val picked = s.picked[i].orEmpty()
    val ok = s.isRight(i)
    InkCard(Modifier.fillMaxWidth(), border = (if (ok) Good else Bad).copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (ok) "✅" else if (picked.isEmpty()) "⬜" else "❌", fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            val d = Store.deck(s.items[i].deckId)
            val o = d?.objective(q.objective)
            val label = if (d != null && o != null) d.outcomeLabel(o) else ""
            Text(
                "Question ${i + 1}" + (if (label.isNotEmpty()) " · outcome $label" else "") + if (picked.isEmpty()) " · not answered" else "",
                color = Faint, fontSize = 12.sp,
            )
            if (s.flagged[i] == true) Text("  🚩", fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        RichText(q.prompt, color = Paper, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(8.dp))
        q.choices.forEachIndexed { c, text ->
            ChoiceRow(text = text, multi = q.isMulti, picked = c in picked, checked = true, right = c in q.answer) {}
            Spacer(Modifier.height(6.dp))
        }
        if (q.explain.isNotBlank()) {
            RichText(q.explain, color = Soft, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp))
        }
    }
}

/** A section's chip: its number and the start of its title ("14.1 The Lymphatic Sys…"). */
private fun sectionChip(section: String): String {
    val t = section.trim()
    return if (t.length <= 30) t else t.take(28).trimEnd() + "…"
}
