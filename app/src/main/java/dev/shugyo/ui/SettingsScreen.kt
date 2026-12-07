package dev.shugyo.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.ai.Ai
import dev.shugyo.ai.Claude
import dev.shugyo.data.Prefs
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val s by Prefs.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showKeys by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }

    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            // no browser
        }
    }

    Screen("Settings") {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            SectionLabel("AI that builds your study sets")
            InkCard(Modifier.fillMaxWidth()) {
                Text("Gemini (free)", color = Paper, fontWeight = FontWeight.SemiBold)
                Text(
                    "Get a free key at Google AI Studio, then paste it here. You can use the same key as Yomiage.",
                    color = Faint, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    s.geminiKey, { v -> Prefs.update { it.copy(geminiKey = v.trim()) } },
                    label = { Text("Gemini API key") }, singleLine = true,
                    visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { open("https://aistudio.google.com/apikey") }) { Text("Get a free Gemini key →", color = Gold) }

                Spacer(Modifier.height(10.dp))
                Text("Claude (optional)", color = Paper, fontWeight = FontWeight.SemiBold)
                Text("A key from the Claude Console. Used as a backup, or first if you switch it on below.", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    s.claudeKey, { v -> Prefs.update { it.copy(claudeKey = v.trim()) } },
                    label = { Text("Claude API key") }, singleLine = true,
                    visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (s.claudeKey.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Claude.models.forEach { (id, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = s.claudeModel == id,
                                onClick = { Prefs.update { it.copy(claudeModel = id) } },
                                colors = RadioButtonDefaults.colors(selectedColor = Seal),
                            )
                            Text(label, color = Soft, fontSize = 14.sp)
                        }
                    }
                    ToggleRow("Use Claude first", "Otherwise Gemini goes first and Claude is the backup", s.preferClaude) { v ->
                        Prefs.update { it.copy(preferClaude = v) }
                    }
                }
                ToggleRow("Show keys", "", showKeys) { showKeys = it }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("Test my keys", {
                        testing = true
                        results = emptyList()
                        scope.launch {
                            results = Ai.testAll()
                            testing = false
                        }
                    }, enabled = !testing)
                    if (testing) {
                        Spacer(Modifier.width(12.dp))
                        CircularProgressIndicator(Modifier.size(22.dp), color = Gold, strokeWidth = 2.dp)
                    }
                }
                results.forEach { Text(it, color = if ("✓" in it) Good else Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            }

            SectionLabel("How things are explained")
            InkCard(Modifier.fillMaxWidth()) {
                Text("Explain things for…", color = Paper, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    s.audience, { v -> Prefs.update { it.copy(audience = v) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionLabel("Study")
            InkCard(Modifier.fillMaxWidth()) {
                SettingStepper("Questions per objective", "When building a set", s.questionsPerObjective, 2, 10, 1) { v ->
                    Prefs.update { it.copy(questionsPerObjective = v) }
                }
                SettingStepper("New flashcards a day", "Per study set", s.newCardsPerDay, 5, 100, 5) { v ->
                    Prefs.update { it.copy(newCardsPerDay = v) }
                }
                Spacer(Modifier.height(10.dp))
                Text("Flashcard learning steps", color = Paper, fontWeight = FontWeight.SemiBold)
                Text(
                    "How soon a new or missed card comes back before it moves on to days. Short gaps test real recall.",
                    color = Faint, fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    dev.shugyo.data.Srs.stepLabels.forEachIndexed { n, label ->
                        val on = n == s.learnSteps
                        Text(
                            label,
                            color = if (on) Ink else Paper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) CardsColor else CardHigh)
                                .clickable { Prefs.update { it.copy(learnSteps = n) } }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
                SettingStepper("Daily XP goal", "Fills the ring on the home screen", s.dailyGoal, 50, 1000, 50) { v ->
                    Prefs.update { it.copy(dailyGoal = v) }
                }
            }

            SectionLabel("Look and feel")
            InkCard(Modifier.fillMaxWidth()) {
                ToggleRow("Sound effects", "Hits, chimes and the text box's blips in battles.", s.soundOn) { v ->
                    Prefs.update { it.copy(soundOn = v) }
                }
                ToggleRow("Battle music", "8-bit tracks in Japanese scales while you battle.", s.musicOn) { v ->
                    Prefs.update { it.copy(musicOn = v) }
                    dev.shugyo.game.Sound.syncMusic()
                    if (!v) dev.shugyo.game.Sound.stopPreview()
                }
                if (s.musicOn) MusicPicker(s.musicTrack)
                ToggleRow(
                    "Podcast studio voices",
                    "Natural Gemini voices for podcast episodes, recorded with your Gemini key and saved for offline listening. Pick the voices on a set's Podcast screen. Off: the phone's own voices.",
                    s.podStudio,
                ) { v -> Prefs.update { it.copy(podStudio = v) } }
                ToggleRow(
                    "Calm motion",
                    "Still backgrounds, no bursts, and creatures that hold still. Saves a little battery.",
                    s.calm,
                ) { v -> Prefs.update { it.copy(calm = v) } }
            }

            SectionLabel("Your partner")
            InkCard(Modifier.fillMaxWidth(), border = BattleColor.copy(alpha = 0.35f)) {
                Text(
                    if (dev.shugyo.game.Creatures.hasPartner()) "Training with ${dev.shugyo.game.Creatures.partner().first.name}" else "No partner yet",
                    color = Paper, fontWeight = FontWeight.SemiBold,
                )
                Text("Your partner evolves at levels 10 and 25. Changing partners keeps your level.", color = Faint, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                GhostButton(if (dev.shugyo.game.Creatures.hasPartner()) "Change partner" else "Choose a partner", { Nav.go(Route.Partner) })
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Paper)
            if (body.isNotBlank()) Text(body, color = Faint, fontSize = 12.sp)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Seal))
    }
}

/** Which battle music plays: each mode its own track, or one you pick (tap one to hear a bit of it). */
@Composable
private fun MusicPicker(selected: String) {
    DisposableEffect(Unit) { onDispose { dev.shugyo.game.Sound.stopPreview() } }
    Column(Modifier.padding(bottom = 6.dp)) {
        Text("Track", color = Paper)
        Text("Mix it up shuffles a new track about every minute (calmer ones for flashcards, the fiercest for boss exams). Or pin one. Tap a track to hear a bit of it.", color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(6.dp))
        val options = listOf(Triple("", "🔀 Mix it up", "Shuffles tracks that fit each mode")) + dev.shugyo.game.Sound.tracks
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (id, title, about) ->
                val on = id == selected
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) Seal else CardHigh)
                        .clickable {
                            Prefs.update { it.copy(musicTrack = id) }
                            if (id.isEmpty()) dev.shugyo.game.Sound.stopPreview() else dev.shugyo.game.Sound.preview(id)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(title, color = Paper, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(about, color = if (on) Paper.copy(alpha = 0.8f) else Faint, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingStepper(title: String, body: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Paper)
            Text(body, color = Faint, fontSize = 12.sp)
        }
        Stepper(value, min, max, step, onChange)
    }
}
