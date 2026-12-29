package dev.shugyo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import kotlinx.coroutines.launch
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Srs
import dev.shugyo.data.Store

/** One study set: how you're doing and the ways to study it. */
@Composable
fun DeckScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val tick = Store.version.collectAsState().value
    val deck = decks.firstOrNull { it.id == deckId }
    if (deck == null) {
        Screen("Study set") { EmptyNote("🍃", "This set is gone", "It may have been deleted.") }
        return
    }
    val p = Store.progress(deck.id)
    // A dojo finished before this check existed still counts toward your partner's evolution.
    LaunchedEffect(deck.id, tick) { dev.shugyo.data.Goals.dojoCheck(deck.id, deck.objectives.map { it.id }, p.learned) }
    val mastery = remember(tick, deck) { Srs.mastery(deck, p) }
    val learned = deck.objectives.count { it.id in p.learned }
    val due = remember(tick, deck) { Srs.waitingToday(deck, p) }
    val mastered = remember(tick, deck) { Srs.cardIds(deck).count { (p.cards[it]?.box ?: 0) >= Srs.MASTERED_BOX } }
    val answered = deck.questions.count { (p.qRight[it.id] ?: 0) + (p.qWrong[it.id] ?: 0) > 0 }
    val missed = deck.questions.count { (p.qWrong[it.id] ?: 0) > (p.qRight[it.id] ?: 0) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val run by BuildRunner.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val cardCount = Srs.cardIds(deck).size
    androidx.compose.runtime.LaunchedEffect(run.doneDeck) {
        if (run.upgrade && run.doneDeck == deck.id) BuildRunner.clear()
    }
    var confirm by remember { mutableStateOf("") }
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()

    Screen(
        deck.title,
        subtitle = deck.subject,
        buddy = true,
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = Paper) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = {
                        menu = false
                        renaming = true
                    })
                    DropdownMenuItem(text = { Text("🔍 Deep check & fill gaps") }, onClick = {
                        menu = false
                        BuildRunner.upgrade(context, deck.id)
                    })
                    DropdownMenuItem(text = { Text("📊 Coverage report") }, onClick = {
                        menu = false
                        Nav.go(Route.Report(deck.id))
                    })
                    DropdownMenuItem(text = { Text("📖 Attach book pages") }, onClick = {
                        menu = false
                        AttachTarget.deckId = deck.id
                        Nav.go(Route.Browser)
                    })
                    DropdownMenuItem(text = { Text("📤 Export set (for a coverage check)") }, onClick = {
                        menu = false
                        exportScope.launch {
                            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching {
                                    val f = dev.shugyo.data.Export.file(context, deck)
                                    f to dev.shugyo.data.Export.saveToDownloads(context, f)
                                }
                            }
                            result.onSuccess { (f, saved) ->
                                if (saved) android.widget.Toast.makeText(context, "Saved to Downloads/Shugyo", android.widget.Toast.LENGTH_SHORT).show()
                                runCatching { dev.shugyo.data.Export.share(context, f, deck.title) }
                            }.onFailure {
                                android.widget.Toast.makeText(context, "Couldn't export: ${it.message}", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    })
                    DropdownMenuItem(text = { Text("Reset progress") }, onClick = {
                        menu = false
                        confirm = "reset"
                    })
                    DropdownMenuItem(text = { Text("Delete set", color = Bad) }, onClick = {
                        menu = false
                        confirm = "delete"
                    })
                }
            }
        },
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                InkCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Ring(mastery, if (mastery >= 0.8f) Good else Seal, size = 96.dp, stroke = 9.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${(mastery * 100).toInt()}%", color = Paper, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                                Text("mastery", color = Faint, fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatLine("📘", "$learned / ${deck.objectives.size} objectives learned")
                            StatLine("🃏", "$mastered / ${Srs.cardIds(deck).size} cards mastered")
                            StatLine("✍️", "$answered / ${deck.questions.size} questions tried")
                        }
                    }
                    if (deck.overview.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        RichText(deck.overview, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (run.running && run.upgrade && run.upgradeDeck == deck.id) {
                item {
                    InkCard(border = Gold.copy(alpha = 0.4f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(22.dp), color = Gold, strokeWidth = 3.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("🔍 Deep checking this set… ${(run.fraction * 100).toInt()}%", color = Paper, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(run.status, color = Faint, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        Bar(run.fraction, Gold)
                        Spacer(Modifier.height(6.dp))
                        Text("It takes a while for a whole chapter. You can leave the app; it keeps going.", color = Faint, fontSize = 12.sp)
                    }
                }
            } else if (run.upgrade && run.error.isNotEmpty()) {
                item {
                    InkCard(color = BadDeep, border = Bad.copy(alpha = 0.4f)) {
                        Text("The deep check didn't finish", color = Bad, fontWeight = FontWeight.Bold)
                        Text(run.error, color = Soft, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        GhostButton("Continue (finished steps are kept)", { val t = run.topUp; BuildRunner.clear(); BuildRunner.upgrade(context, deck.id, t) })
                    }
                }
            } else {
                item {
                    DeepCheckCard(
                        deck, busy = run.running,
                        onRun = { BuildRunner.upgrade(context, deck.id) },
                        onTopUp = { BuildRunner.upgrade(context, deck.id, topUp = true) },
                    )
                }
            }
            item {
                Row(Modifier.enter(1), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "⛩", "Dojo Journey", "${deck.objectives.size} dojos, each with a Sensei's lesson", LearnColor,
                        badge = if (learned < deck.objectives.size) "$learned/${deck.objectives.size} seals" else "all seals ✓",
                        modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Learn(deck.id)) }
                    ModeTile(
                        "🌿", "Wild Encounters", "$cardCount flashcards: meet and befriend creatures", CardsColor,
                        badge = if (due > 0) "$due due" else "all caught up",
                        modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Cards(deck.id)) }
                }
            }
            item {
                Row(Modifier.enter(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "⚔️", "Battle Dojo", "${deck.questions.size} questions as turn-based battles", BattleColor,
                        badge = if (missed > 0) "$missed rematches" else "ready",
                        modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Battle(deck.id)) }
                    ModeTile(
                        "📖", "Codex", "Every key term is a creature to collect", NotesColor,
                        badge = "${deck.terms.count { dev.shugyo.game.Creatures.befriended(deck, it) }}/${deck.terms.size} friends",
                        modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Codex(deck.id)) }
                }
            }
            item {
                Row(Modifier.enter(3), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "📜", "Scrolls", "Notes: terms, tables & diagrams", QuizColor,
                        badge = "${deck.figures.size} diagrams",
                        modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Notes(deck.id)) }
                    val best = remember(deck.id, dev.shugyo.data.Exam.current?.finished) { dev.shugyo.data.Exam.best(deck.id) }
                    ModeTile(
                        "🏯", "Exam", "Timed mock exam: beat the Shihan", Gold,
                        badge = best?.let { "best ${it.percent}%" } ?: "new", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.ExamSetup(deck.id)) }
                }
            }
            item {
                Row(Modifier.enter(4), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val eps = remember(deck.id, dev.shugyo.build.Podcasts.version.collectAsState().value) { dev.shugyo.build.Podcasts.episodes(deck.id) }
                    ModeTile(
                        "🎧", "Podcast", "Listen: Sensei and your partner talk it through", NotesColor,
                        badge = if (eps.isEmpty()) "new" else "${eps.size} episodes", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Podcast(deck.id)) }
                    ModeTile(
                        "🎯", "Quests", "Daily quests, coins & the shop", Gold,
                        badge = "🪙 ${dev.shugyo.data.Bag.state.collectAsState().value.coins}", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Shop) }
                }
            }
            item {
                Row(Modifier.enter(5), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "📋", "Outcome cards", "Every learning outcome answered step by step: rapid exam review", LearnColor,
                        badge = "${deck.objectives.size} outcomes", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Outcomes(deck.id)) }
                }
            }
            item {
                Row(Modifier.enter(6), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "📖", "Speed Read", "The scanned book, section by section, facts lit up", NotesColor,
                        badge = if (dev.shugyo.data.SpeedRead.has(deck.id)) "book pages" else "no pages", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Reader(deck.id)) }
                    ModeTile(
                        "🔥", "Cram", "Terms, mix-ups & outcomes until they stick", Seal,
                        badge = "${deck.terms.size} terms", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Cram(deck.id)) }
                }
            }
            item {
                Row(Modifier.enter(7), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "💊", "Drug cards", "Class, action, side effects, nursing actions, teaching, labs, antidote", Gold,
                        badge = if (deck.drugs.isEmpty()) "make them" else "${deck.drugs.size} drugs", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Nursing(deck.id, "drugs")) }
                    ModeTile(
                        "🏥", "Conditions", "What goes wrong, signs, tests, treatment, nursing care", BattleColor,
                        badge = if (deck.conditions.isEmpty()) "make them" else "${deck.conditions.size} diseases", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Nursing(deck.id, "conditions")) }
                }
            }
            item {
                Row(Modifier.enter(8), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeTile(
                        "🩺", "NGN case studies", "A client, their chart, and 6 clinical-judgment items: highlight, matrix, bowtie…", BattleColor,
                        badge = "Next-Gen NCLEX", modifier = Modifier.weight(1f),
                    ) { Nav.go(Route.Cases(deck.id)) }
                }
            }
            if (deck.source.startsWith("http")) {
                item {
                    Text(
                        "From ${deck.source}", color = Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.navigationBarsPadding(),
                    )
                }
            }
        }
    }

    if (renaming) {
        var t by remember { mutableStateOf(deck.title) }
        var s by remember { mutableStateOf(deck.subject) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            containerColor = CardHigh,
            title = { Text("Rename") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(t, { t = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(s, { s = it }, label = { Text("Class") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Store.rename(deck.id, t, s)
                    renaming = false
                }) { Text("Save", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel", color = Faint) } },
        )
    }
    if (confirm.isNotEmpty()) {
        val deleting = confirm == "delete"
        AlertDialog(
            onDismissRequest = { confirm = "" },
            containerColor = CardHigh,
            title = { Text(if (deleting) "Delete this set?" else "Reset progress?") },
            text = {
                Text(
                    if (deleting) "\"${deck.title}\" and its diagrams will be removed from your phone."
                    else "Cards, objectives and quiz scores for this set start over. Your XP stays.",
                    color = Soft,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = ""
                    if (deleting) {
                        Nav.back()
                        Store.delete(deck.id)
                    } else Store.resetProgress(deck.id)
                }) { Text(if (deleting) "Delete" else "Reset", color = Bad) }
            },
            dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Cancel", color = Faint) } },
        )
    }
}

@Composable
private fun StatLine(emoji: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Soft, fontSize = 14.sp)
    }
}

@Composable
private fun ModeTile(
    emoji: String,
    title: String,
    body: String,
    color: Color,
    badge: String,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onClick: () -> Unit,
) {
    InkCard(
        modifier = modifier.heightIn(min = 150.dp),
        color = if (locked) Card.copy(alpha = 0.6f) else Card,
        border = color.copy(alpha = if (locked) 0.15f else 0.35f),
        onClick = if (locked) null else onClick,
    ) {
        Text(emoji, fontSize = 24.sp)
        Spacer(Modifier.height(8.dp))
        Text(title.uppercase(), color = if (locked) Faint else Paper, fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 17.sp, letterSpacing = 0.8.sp)
        Text(body, color = Faint, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        if (badge.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Pill(badge, color)
        }
    }
}

/** The deep check: what it does, whether the book is attached, and how covered the set is now. */
@Composable
private fun DeepCheckCard(deck: dev.shugyo.data.Deck, busy: Boolean, onRun: () -> Unit, onTopUp: () -> Unit) {
    val version by Store.version.collectAsState()
    val info = remember(deck.id, version) { dev.shugyo.build.BookText.info(deck.id) }
    val report = remember(deck.id, version) { dev.shugyo.build.DeepCheck.loadReport(deck.id) }
    val complete = remember(deck) { dev.shugyo.build.DeepCheck.coverage(deck).values.count { it.complete } }
    InkCard(border = Gold.copy(alpha = 0.45f)) {
        Text("🔍 Deep check", color = Gold, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Spacer(Modifier.height(4.dp))
        if (report == null) {
            Text(
                "Makes this set complete and accurate. It fills every objective from the book (a full lesson, " +
                    "flashcards, key terms, tables, and questions that test each learning outcome, no filler), " +
                    "then fact-checks every card and question and fixes or removes anything wrong.",
                color = Soft, fontSize = 14.sp,
            )
        } else {
            val whenText = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
                .format(java.util.Date(report.optLong("time")))
            Text("Last checked $whenText.", color = Soft, fontSize = 14.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "$complete of ${deck.objectives.size} objectives fully covered",
            color = if (complete == deck.objectives.size) Good else Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (info.pages > 0) "📖 Book attached: ${info.pages} page${if (info.pages == 1) "" else "s"}, ${info.chars / 1000}k characters"
            else "📖 No book pages attached. For the most accurate check, attach the chapter's pages first.",
            color = if (info.pages > 0) Good else Gold, fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        if (report != null) {
            BigButton(
                if (busy) "Another set is being built…" else "🔧 Finish & re-check",
                onTopUp, Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = !busy,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Reads the book again for anything still missing, tops up short objectives, removes repeats and " +
                    "fact-checks everything again. Keeps your lessons and progress.",
                color = Faint, fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            GhostButton("Full deep check again", onRun, Modifier.fillMaxWidth(), enabled = !busy)
        } else {
            BigButton(
                when {
                    busy -> "Another set is being built…"
                    report == null -> "Run deep check"
                    else -> "Run deep check again"
                },
                onRun, Modifier.fillMaxWidth(), color = Gold, textColor = Ink, enabled = !busy,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row {
            GhostButton("📖 Attach pages", { AttachTarget.deckId = deck.id; Nav.go(Route.Browser) }, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            GhostButton("📊 Report", { Nav.go(Route.Report(deck.id)) }, Modifier.weight(1f))
        }
    }
}
