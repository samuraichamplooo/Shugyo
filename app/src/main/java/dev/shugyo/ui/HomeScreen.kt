package dev.shugyo.ui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Deck
import dev.shugyo.data.Prefs
import dev.shugyo.data.Srs
import dev.shugyo.data.Stats
import dev.shugyo.data.Store

@Composable
fun HomeScreen(loaded: Boolean) {
    val decks by Store.decks.collectAsState()
    val tick = Store.version.collectAsState().value
    val settings by Prefs.settings.collectAsState()
    val run by BuildRunner.state.collectAsState()
    var adding by remember { mutableStateOf(false) }
    // Deleting chapters: pick several in Manage mode, or long-press one.
    var manage by remember { mutableStateOf(false) }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var askDelete by remember { mutableStateOf<List<String>?>(null) }
    askDelete?.let { ids ->
        val names = decks.filter { it.id in ids }.map { it.title }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askDelete = null },
            containerColor = Card,
            title = { Text(if (ids.size == 1) "Delete this chapter?" else "Delete ${ids.size} chapters?", fontFamily = Condensed, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    names.take(6).joinToString("\n") { "▸ $it" } + (if (names.size > 6) "\n…and ${names.size - 6} more" else "") +
                        "\n\nIts lessons, cards, progress and saved pages are removed for good.",
                    color = Soft,
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    ids.forEach { Store.delete(it) }
                    askDelete = null
                    manage = false
                    picked.clear()
                }) { Text("DELETE", color = Bad, fontFamily = Condensed, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { askDelete = null }) { Text("CANCEL", color = Soft, fontFamily = Condensed) } },
        )
    }
    val importers = rememberImporters(onAdded = { Nav.go(Route.Build) })

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("修行", fontFamily = Mincho, fontWeight = FontWeight.Bold, fontSize = 34.sp, color = Seal)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("SHUGYŌ", fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = 4.sp, color = Paper)
                        val date = remember { java.text.SimpleDateFormat("EEE dd MMM", java.util.Locale.US).format(java.util.Date()).uppercase() }
                        Text(
                            "SYS.OK · $date · LV ${Stats.level(settings.xp)}",
                            fontFamily = Mono, fontSize = 10.5.sp, letterSpacing = 1.sp, color = Faint,
                        )
                    }
                    IconButton(onClick = { Nav.go(Route.Settings) }) { Icon(Icons.Filled.Settings, "Settings", tint = Seal) }
                }
            }
            item(key = "today") { TodayPanel(decks, settings.xp, settings.dailyGoal) }

            if (run.running) {
                item {
                    InkCard(onClick = { if (run.upgrade) Nav.go(Route.DeckHome(run.upgradeDeck)) else Nav.go(Route.Build) }, border = Gold.copy(alpha = 0.4f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.padding(end = 14.dp), color = Gold)
                            Column {
                                Text(
                                    (if (run.upgrade) "Deep checking a study set… " else "Building your study set… ") + "${(run.fraction * 100).toInt()}%",
                                    color = Paper, fontWeight = FontWeight.SemiBold,
                                )
                                Text(run.status, color = Faint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (run.doneDeck.isNotEmpty()) {
                item {
                    InkCard(
                        onClick = {
                            val id = run.doneDeck
                            val upgraded = run.upgrade
                            BuildRunner.clear()
                            if (!upgraded) dev.shugyo.scan.Basket.clear()
                            Nav.go(Route.DeckHome(id))
                        },
                        color = GoodDeep, border = Good.copy(alpha = 0.4f),
                    ) {
                        Text(
                            if (run.upgrade) "✨ Your study set has its lessons and new cards" else "✨ Your new study set is ready",
                            color = Good, fontWeight = FontWeight.Bold,
                        )
                        Text("Tap to open it.", color = Soft, fontSize = 14.sp)
                    }
                }
            }
            if (run.error.isNotEmpty()) {
                item {
                    InkCard(onClick = { if (!run.upgrade) Nav.go(Route.Build) else BuildRunner.clear() }, color = BadDeep, border = Bad.copy(alpha = 0.4f)) {
                        Text(if (run.upgrade) "The upgrade didn't finish" else "The last build didn't finish", color = Bad, fontWeight = FontWeight.Bold)
                        Text(run.error, color = Soft, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (loaded && decks.isEmpty()) {
                item {
                    EmptyNote(
                        "🏯", "Begin your training",
                        "Scan a chapter of your textbook and Shugyō turns it into lessons, flashcards and practice quizzes. " +
                            "Tap ＋ Scan a chapter below to start.",
                    )
                }
            }

            if (decks.isNotEmpty()) {
                item(key = "courses") {
                    CoursesPanel(decks, tick, manage, picked, onManage = {
                        manage = !manage
                        picked.clear()
                    }, onAskDelete = { askDelete = it })
                }
                item(key = "study") {
                    TermPanel("Study modes", tag = "学", accent = LearnColor) {
                        MenuRow("Cram", "▶", Seal, sub = "Terms, mix-ups, outcomes & questions across chapters") { Nav.go(Route.Cram()) }
                        MenuRow("Speed Read", "▶", NotesColor, sub = "The book you scanned, facts lit up") { Nav.go(Route.Reader()) }
                        MenuRow("Outcome cards", "▶", LearnColor, sub = "Every learning outcome, step by step") { Nav.go(Route.Outcomes()) }
                    }
                }
            }
            item(key = "nursing") { NursingToolkit() }
            item(key = "training") { TrainingRow() }
            item { Spacer(Modifier.height(8.dp)) }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            if (manage) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Cancel", {
                        manage = false
                        picked.clear()
                    }, Modifier.weight(1f))
                    BigButton("Delete ${picked.size}", { askDelete = picked.toList() }, Modifier.weight(1.4f), color = Bad, textColor = Ink, enabled = picked.isNotEmpty())
                }
            } else {
                BigButton("＋ Scan a chapter", { adding = true }, Modifier.fillMaxWidth())
            }
        }
    }

    if (adding) {
        ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = Card) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Add pages", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = Paper)
                AddOption("🌐", "Open my textbook", "Your class site (like Moodle) or McGraw Hill: sign in, then scan each page") {
                    adding = false
                    Nav.go(Route.Browser)
                }
                AddOption("🖼", "Screenshots or photos", "Pictures of pages, slides or whiteboards") {
                    adding = false
                    importers.photos()
                }
                AddOption("📄", "A PDF", "Pick the chapter's pages") {
                    adding = false
                    importers.pdf()
                }
                AddOption("📊", "PowerPoint slides", "Lecture slides (.pptx): titles, bullets, tables and speaker notes") {
                    adding = false
                    importers.slides()
                }
                AddOption("📋", "Paste text", "From your notes or a document") {
                    adding = false
                    importers.paste()
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun AddOption(emoji: String, title: String, body: String, onClick: () -> Unit) {
    InkCard(onClick = onClick, color = CardHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 26.sp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, color = Paper, fontWeight = FontWeight.SemiBold)
                Text(body, color = Faint, fontSize = 13.sp)
            }
        }
    }
}

/** Today: the daily goal, the streak, and the cards that are due. */
@Composable
private fun TodayPanel(decks: List<Deck>, xp: Int, goal: Int) {
    val today = Stats.xpToday()
    val streak = Stats.streakNow()
    val due = decks.map { it to Srs.waitingToday(it, Store.progress(it.id)) }.filter { it.second > 0 }
    val dueTotal = due.sumOf { it.second }
    val g = goal.coerceAtLeast(1)
    TermPanel("Today", tag = "日課", accent = Gold) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("DAILY GOAL", style = Label)
            Spacer(Modifier.weight(1f))
            Text("$today/$g XP · ${(today * 100 / g).coerceAtMost(999)}%", fontFamily = Mono, fontSize = 12.sp, color = Gold, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Bar(today.toFloat() / g, Gold, height = 10.dp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (streak > 0) "🔥 $streak-DAY STREAK" else "○ START A STREAK TODAY", fontFamily = Mono, fontSize = 11.sp, color = if (streak > 0) Seal else Faint, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (dueTotal > 0) Text(
                "⚠ $dueTotal CARDS DUE · 警告", fontFamily = Mono, fontSize = 11.sp, color = Gold, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { Nav.go(Route.Cards(due.maxBy { it.second }.first.id)) }.padding(4.dp),
            )
        }
    }
}

/** Courses: each subject a folder of chapters; long-press a chapter (or Manage) to delete. */
@Composable
private fun CoursesPanel(
    decks: List<Deck>,
    @Suppress("UNUSED_PARAMETER") tick: Int,
    manage: Boolean,
    picked: MutableList<String>,
    onManage: () -> Unit,
    onAskDelete: (List<String>) -> Unit,
) {
    val groups = decks.groupBy { it.subject.ifBlank { "Other" } }
    val open = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    TermPanel("Courses", tag = "${decks.size} SETS", accent = Seal) {
        groups.forEach { (subject, list) ->
            val isOpen = manage || (open[subject] ?: (groups.size == 1))
            val due = list.sumOf { Srs.waitingToday(it, Store.progress(it.id)) }
            MenuRow(
                subject, "[${list.size.toString().padStart(2, '0')} SETS]", Seal,
                sub = if (due > 0) "$due cards due" else "",
                lead = if (isOpen) "▾" else "▸",
            ) { open[subject] = !isOpen }
            if (isOpen) list.forEach { d -> ChapterRow(d, manage, d.id in picked, onPick = {
                if (d.id in picked) picked.remove(d.id) else picked.add(d.id)
            }, onLong = { onAskDelete(listOf(d.id)) }) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = 0.6f)))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            Text(
                if (manage) "DONE" else "MANAGE", fontFamily = Mono, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                color = if (manage) Seal else Faint,
                modifier = Modifier.clickable(onClick = onManage).padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        if (!manage) Text("Long-press a chapter to delete it.", color = Faint, fontSize = 11.sp, fontFamily = Mono)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(d: Deck, manage: Boolean, isPicked: Boolean, onPick: () -> Unit, onLong: () -> Unit) {
    val p = Store.progress(d.id)
    val mastery = Srs.mastery(d, p)
    val waiting = Srs.waitingToday(d, p)
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (manage) onPick() else Nav.go(Route.DeckHome(d.id)) },
                onLongClick = onLong,
            )
            .padding(start = 22.dp, top = 7.dp, bottom = 7.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (manage) {
            Box(
                Modifier
                    .size(18.dp)
                    .border(1.5.dp, if (isPicked) Bad else Faint, androidx.compose.foundation.shape.CutCornerShape(3.dp))
                    .background(if (isPicked) Bad.copy(alpha = 0.5f) else Card),
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(d.title, color = Paper, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Text(
                "${d.objectives.size} OBJ · ${d.terms.size} TERMS · ${d.questions.size} Q" + if (d.drugs.isNotEmpty()) " · ${d.drugs.size} DRUGS" else "",
                fontFamily = Mono, fontSize = 10.sp, color = Faint,
            )
            Spacer(Modifier.height(4.dp))
            Bar(mastery, if (mastery >= 0.8f) Good else Seal, height = 4.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${(mastery * 100).toInt()}%", fontFamily = Mono, fontSize = 12.sp, color = if (mastery >= 0.8f) Good else Paper, fontWeight = FontWeight.Bold)
            if (waiting > 0) Text("$waiting DUE", fontFamily = Mono, fontSize = 10.sp, color = Gold)
        }
    }
}

/** The game, tucked into one row: your partner and level, quests and coins. */
@Composable
private fun TrainingRow() {
    val bag by dev.shugyo.data.Bag.state.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val level = Stats.level(settings.xp)
    val done = bag.quests.count { it in bag.done }
    TermPanel("Training", tag = "修", accent = BattleColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dev.shugyo.game.Creatures.hasPartner()) {
                val (partner, stage) = dev.shugyo.game.Creatures.partner()
                Row(
                    Modifier.weight(1f).clickable { Nav.go(Route.Partner) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dev.shugyo.game.CreatureView(partner, Modifier.size(52.dp), stage = stage)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(partner.name.uppercase(), fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Paper)
                        Text("LV $level · ${Stats.rank(level).uppercase()}", fontFamily = Mono, fontSize = 10.sp, color = Faint)
                        Spacer(Modifier.height(3.dp))
                        Bar(Stats.levelProgress(settings.xp), BattleColor, height = 4.dp)
                    }
                }
            } else {
                Text(
                    "▸ CHOOSE YOUR PARTNER", fontFamily = Condensed, fontWeight = FontWeight.Bold, color = Paper,
                    modifier = Modifier.weight(1f).clickable { Nav.go(Route.Partner) }.padding(vertical = 8.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.clickable { Nav.go(Route.Shop) }.padding(4.dp), horizontalAlignment = Alignment.End) {
                Text("QUESTS $done/${bag.quests.size}", fontFamily = Mono, fontSize = 11.sp, color = Gold, fontWeight = FontWeight.Bold)
                Text("🪙 ${bag.coins}", fontFamily = Mono, fontSize = 13.sp, color = Gold, fontWeight = FontWeight.Bold)
                Text("SHOP ▸", fontFamily = Mono, fontSize = 10.sp, color = Faint)
            }
        }
    }
}
