package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.build.Episode
import dev.shugyo.build.Podcasts
import dev.shugyo.build.StudioAudio
import dev.shugyo.voice.Accent
import dev.shugyo.voice.KokoroPack
import dev.shugyo.voice.ModelStatus
import dev.shugyo.voice.OnDevice
import dev.shugyo.voice.SupertonicPack
import dev.shugyo.voice.Voice
import dev.shugyo.voice.VoiceEngine
import dev.shugyo.voice.Voices
import dev.shugyo.data.Deck
import dev.shugyo.data.Prefs
import dev.shugyo.data.Store
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.PodcastPlayer

/** The set's podcast: an episode per book section (and a whole-chapter recap), made on request. */
@Composable
fun PodcastScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val version by Podcasts.version.collectAsState()
    val making by Podcasts.making.collectAsState()
    val episodes = remember(deckId, version) { Podcasts.episodes(deckId).associateBy { it.id } }
    val groups = remember(deck) { deck.sectionGroups() }
    val partner = remember { if (Creatures.hasPartner()) Creatures.partner() else null }
    val sensei = remember(deck.id) { deck.objectives.firstOrNull()?.let { Creatures.sensei(deck, it) } }
    Screen("🎧 Podcast", subtitle = deck.title) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InkCard(Modifier.fillMaxWidth(), tint = NotesColor) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (sensei != null) CreatureView(sensei, Modifier.size(58.dp), stage = 2)
                        if (partner != null) CreatureView(partner.first, Modifier.size(58.dp), stage = partner.second, faceLeft = true)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Listen and learn", color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(
                                "${sensei?.name ?: "Sensei"} and ${partner?.first?.name ?: "your partner"} talk through each section's learning outcomes: " +
                                    "analogies, real-life examples, memory tricks and a quick recall round. For walks, commutes and chores.",
                                color = Faint, fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            item { VoicesCard(sensei?.name ?: "Sensei", partner?.first?.name ?: "Your partner") }
            val missing = groups.map { it.first.ifEmpty { "" } }.filter { s -> episodeId(s) !in episodes }
            if (missing.size > 1) {
                item {
                    GhostButton("✨ Make all ${missing.size} episodes", { missing.forEach { Podcasts.make(deckId, it) } }, Modifier.fillMaxWidth())
                }
            }
            itemsIndexed(groups, key = { _, g -> g.first }) { k, (section, idxs) ->
                EpisodeCard(
                    deck, section, section.ifEmpty { "All learning outcomes" }, "${idxs.size} learning outcomes",
                    episodes[episodeId(section)], making["$deckId|$section"], Modifier.enter(k),
                )
            }
            if (groups.size > 1) {
                item {
                    EpisodeCard(
                        deck, Podcasts.WHOLE, "🌀 Whole-chapter recap", "Every outcome in one short episode, for the night before",
                        episodes[Podcasts.WHOLE], making["$deckId|${Podcasts.WHOLE}"], Modifier,
                    )
                }
            }
            item { Spacer(Modifier.height(70.dp)) }
        }
        NowPlayingBar(deckId)
    }
}

private fun episodeId(section: String) = if (section == Podcasts.WHOLE) Podcasts.WHOLE else "s:$section"

@Composable
private fun EpisodeCard(deck: Deck, section: String, title: String, sub: String, ep: Episode?, status: String?, modifier: Modifier) {
    val playing by PodcastPlayer.state.collectAsState()
    val isOn = playing.episode?.id == ep?.id && playing.deckId == deck.id && ep != null
    InkCard(modifier.fillMaxWidth(), border = if (isOn) NotesColor.copy(alpha = 0.6f) else Hairline) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ep?.title ?: title, color = Paper, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (ep != null) "$title · about ${ep.minutes} min" + (if (ep.listened) " · ✓ listened" else "") else sub,
                    color = if (ep?.listened == true) Good else Faint, fontSize = 12.sp, maxLines = 2,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            status != null && !status.startsWith("⚠") -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = NotesColor, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(status, color = Soft, fontSize = 13.sp)
            }
            status != null -> Text(
                status, color = Bad, fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        Podcasts.clearError(deck.id, section)
                        Podcasts.make(deck.id, section)
                    }
                    .padding(4.dp),
            )
            ep != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(
                    if (isOn && playing.playing) "⏸ Pause" else if (isOn) "▶ Resume" else "▶ Play",
                    {
                        if (isOn) PodcastPlayer.toggle() else PodcastPlayer.play(deck.id, ep)
                        if (!isOn) Nav.go(Route.Episode(deck.id, ep.id))
                    },
                    Modifier.weight(2f), color = NotesColor, textColor = Ink,
                )
                GhostButton("↻ Rewrite", { Podcasts.make(deck.id, section) }, Modifier.weight(1.2f))
            }
            else -> GhostButton("✨ Make episode", { Podcasts.make(deck.id, section) }, Modifier.fillMaxWidth())
        }
        if (ep != null && status == null) StudioRow(deck.id, ep)
    }
}

/** The hosts' voices: the on-device voice packs (download once) and a voice for each host (tap one to hear it). */
@Composable
private fun VoicesCard(senseiName: String, partnerName: String) {
    val s by Prefs.settings.collectAsState()
    val sample by OnDevice.sample.collectAsState()
    val kokoro by KokoroPack.status.collectAsState()
    val supertonic by SupertonicPack.status.collectAsState()
    var open by remember { mutableIntStateOf(-1) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { OnDevice.refresh(ctx) }
    InkCard(Modifier.fillMaxWidth()) {
        Text("🎙 Voices", color = Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(
            "The same voices as Yomiage: Kokoro and Supertonic, running right on your phone. Free, offline, no limits. " +
                "Each pack downloads once; until then, episodes use the phone's own voice.",
            color = Faint, fontSize = 12.sp, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))
        PackRow("Kokoro · 54 voices", "about 330 MB, once", kokoro, { KokoroPack.start(ctx) }, { KokoroPack.delete(ctx) })
        val wantsSupertonic = Voices.byId(s.podSensei).engine == VoiceEngine.SUPERTONIC || Voices.byId(s.podPartner).engine == VoiceEngine.SUPERTONIC
        if (wantsSupertonic || supertonic !is ModelStatus.Missing) {
            PackRow("Supertonic · 10 voices", "a smaller download", supertonic, { SupertonicPack.start(ctx) }, { SupertonicPack.delete(ctx) })
        }
        Spacer(Modifier.height(6.dp))
        HostVoice(senseiName, s.podSensei, open == 0) { open = if (open == 0) -1 else 0 }
        if (open == 0) VoicePicker(s.podSensei, sample, "Hi, I'm your sensei. Let's make this chapter simple.") { v -> Prefs.update { it.copy(podSensei = v) } }
        HostVoice(partnerName, s.podPartner, open == 1) { open = if (open == 1) -1 else 1 }
        if (open == 1) VoicePicker(s.podPartner, sample, "And I'm your partner. Let's do this!") { v -> Prefs.update { it.copy(podPartner = v) } }
    }
}

/** One voice pack: download it, watch it come in, or see that it's ready. */
@Composable
private fun PackRow(title: String, size: String, st: ModelStatus, onGet: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Paper, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    when (st) {
                        is ModelStatus.Ready -> "✓ Ready on this phone"
                        is ModelStatus.Downloading -> "Downloading… " + mb(st.bytes) + (if (st.total > 0) " of " + mb(st.total) else "")
                        is ModelStatus.Unpacking -> "Unpacking… ${(st.fraction * 100).toInt()}%"
                        is ModelStatus.Failed -> "⚠ " + st.message
                        else -> "Not downloaded · $size"
                    },
                    color = when (st) {
                        is ModelStatus.Ready -> Good
                        is ModelStatus.Failed -> Bad
                        else -> Faint
                    },
                    fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
            when (st) {
                is ModelStatus.Missing, is ModelStatus.Failed -> Text(
                    if (st is ModelStatus.Failed) "Retry" else "Download", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(NotesColor)
                        .clickable(onClick = onGet)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
                is ModelStatus.Ready -> Text(
                    "Remove", color = Faint, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onDelete).padding(horizontal = 10.dp, vertical = 6.dp),
                )
                else -> CircularProgressIndicator(Modifier.size(20.dp), color = NotesColor, strokeWidth = 2.dp)
            }
        }
        when (st) {
            is ModelStatus.Downloading -> if (st.total > 0) Bar(st.bytes.toFloat() / st.total, NotesColor, Modifier.padding(top = 4.dp), height = 4.dp)
            is ModelStatus.Unpacking -> Bar(st.fraction, NotesColor, Modifier.padding(top = 4.dp), height = 4.dp)
            else -> {}
        }
    }
}

private fun mb(b: Long) = "${b / 1_048_576} MB"

/** A voice's label: its name, where it's from, and how it sounds. */
private fun voiceLabel(v: Voice): String = buildString {
    append(v.name)
    append(" · ")
    append(
        when {
            v.engine == VoiceEngine.SUPERTONIC -> "Supertonic"
            v.accent == Accent.UK -> "British"
            v.accent == Accent.US -> "American"
            else -> v.accent.label
        },
    )
    append(if (v.female) ", female" else ", male")
}

@Composable
private fun HostVoice(host: String, voiceId: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(host, color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
            Text(voiceLabel(Voices.byId(voiceId)), color = Paper, fontWeight = FontWeight.SemiBold)
        }
        Text(if (open) "Done ▴" else "Change ▾", color = NotesColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Every English voice Yomiage has, best-liked first; tap one to pick it and hear it. */
@Composable
private fun VoicePicker(selected: Int, sample: String, line: String, onPick: (Int) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val groups = remember {
        val english = Voices.all.filter { it.accent == Accent.US || it.accent == Accent.UK }
        listOf(
            "TOP PICKS" to english.filter { it.top },
            "AMERICAN" to english.filter { it.accent == Accent.US && !it.top },
            "BRITISH" to english.filter { it.accent == Accent.UK && !it.top },
            "SUPERTONIC" to Voices.supertonic,
        )
    }
    Column(Modifier.padding(bottom = 8.dp)) {
        Text("Tap a voice to pick it and hear it. A voice needs its pack downloaded to be heard.", color = Faint, fontSize = 11.sp, lineHeight = 15.sp)
        groups.forEach { (label, list) ->
            Spacer(Modifier.height(8.dp))
            Text(label, style = Label)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { v ->
                    val on = v.id == selected
                    val installed = (if (v.engine == VoiceEngine.SUPERTONIC) SupertonicPack else KokoroPack).isReady(ctx)
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) NotesColor else CardHigh)
                            .clickable {
                                onPick(v.id)
                                if (installed) OnDevice.hear(v, line)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            (if (sample == v.code) "🔊 " else "") + v.name,
                            color = if (on) Ink else Paper, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            (if (v.accent == Accent.UK && v.engine == VoiceEngine.KOKORO) "British" else if (v.engine == VoiceEngine.SUPERTONIC) "Natural" else "American") +
                                (if (v.female) " · F" else " · M") + if (installed) "" else " · ⬇",
                            color = if (on) Ink.copy(alpha = 0.7f) else Faint, fontSize = 11.sp, lineHeight = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

/** On an episode card: whether it has studio voices, recording progress, or a button to record. */
@Composable
private fun StudioRow(deckId: String, ep: Episode) {
    val settings by Prefs.settings.collectAsState()
    if (!settings.podStudio || settings.geminiKey.isBlank()) return
    val rec by StudioAudio.recording.collectAsState()
    val version by StudioAudio.version.collectAsState()
    val done = remember(ep, version, settings.voiceSensei, settings.voicePartner) {
        StudioAudio.progress(deckId, ep) to StudioAudio.megabytes(deckId, ep.id)
    }
    val (count, mb) = done
    val (have, total) = count
    val status = rec["$deckId|${ep.id}"]
    Spacer(Modifier.height(8.dp))
    when {
        status != null && !status.startsWith("⚠") -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = NotesColor, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(status, color = Soft, fontSize = 12.sp, lineHeight = 16.sp)
        }
        status != null -> Text(
            "$status Tap to try again.", color = Bad, fontSize = 12.sp, lineHeight = 16.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    StudioAudio.clearError(deckId, ep.id)
                    StudioAudio.record(deckId, ep.id)
                }
                .padding(4.dp),
        )
        total > 0 && have == total -> Text(
            "🎙 Studio voices ready · " + String.format(java.util.Locale.US, "%.1f MB", mb),
            color = NotesColor, fontSize = 12.sp, lineHeight = 16.sp,
        )
        else -> GhostButton(
            if (have > 0) "🎙 Finish studio voices (${total - have} of $total parts left)" else "🎙 Record studio voices",
            { StudioAudio.record(deckId, ep.id) }, Modifier.fillMaxWidth(),
        )
    }
}

/** On the player: which voices are playing, and recording progress or a way to record. */
@Composable
private fun StudioStatus(deckId: String, ep: Episode) {
    val settings by Prefs.settings.collectAsState()
    val st by PodcastPlayer.state.collectAsState()
    val kokoro by KokoroPack.status.collectAsState()
    val sv = Voices.byId(settings.podSensei)
    val pv = Voices.byId(settings.podPartner)
    val text = when {
        st.studio -> "🎙 Studio recording"
        kokoro is ModelStatus.Ready || SupertonicPack.isReady(dev.shugyo.App.instance) -> "🎙 ${sv.name} & ${pv.name} · on-device voices"
        else -> "📱 Phone voice for now · download the Kokoro voices on the Podcasts screen"
    }
    Text(
        text, color = if (text.startsWith("📱")) Gold else NotesColor, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** What's playing, at the bottom of the podcast screens: tap to open the player. */
@Composable
private fun NowPlayingBar(deckId: String) {
    val s by PodcastPlayer.state.collectAsState()
    val ep = s.episode ?: return
    if (s.deckId != deckId) return
    Row(
        Modifier
            .fillMaxWidth()
            .background(Card)
            .clickable { Nav.go(Route.Episode(deckId, ep.id)) }
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(ep.title, color = Paper, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ep.segments.getOrNull(ep.segmentAt(s.line))?.title.orEmpty(), color = Faint, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Bar((s.line + 1f) / ep.lines.size.coerceAtLeast(1), NotesColor, height = 3.dp)
        }
        Spacer(Modifier.width(12.dp))
        RoundButton(if (s.playing) "⏸" else "▶", NotesColor, 46.dp) { PodcastPlayer.toggle() }
    }
}

@Composable
private fun RoundButton(icon: String, color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(icon, color = Ink, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Black) }
}

/**
 * The player: the two hosts (the one talking bounces), what's being said in a big bubble, the parts
 * of the episode, play controls and speed, and the transcript (tap any line to jump there).
 */
@Composable
fun EpisodeScreen(deckId: String, episodeId: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val s by PodcastPlayer.state.collectAsState()
    val version by Podcasts.version.collectAsState()
    val loaded = s.episode?.takeIf { it.id == episodeId && s.deckId == deckId }
    val ep = loaded ?: remember(deckId, episodeId, version) { Podcasts.episode(deckId, episodeId) } ?: return
    val line = if (loaded != null) s.line else 0
    val current = ep.lines.getOrNull(line)
    val seg = ep.segmentAt(line)
    val partner = remember { if (Creatures.hasPartner()) Creatures.partner() else null }
    val sensei = remember(deck.id) { deck.objectives.firstOrNull()?.let { Creatures.sensei(deck, it) } }
    val playing = loaded != null && s.playing
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            OnDevice.preload(dev.shugyo.App.instance, Voices.byId(Prefs.current.podSensei))
        }
    }
    // Keep the line being spoken in view.
    LaunchedEffect(line) { list.animateScrollToItem((line + seg).coerceAtLeast(0)) }

    Screen("🎧 Podcast", subtitle = ep.title) {
        // The hosts and the line being said.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Host(sensei?.name ?: "Sensei", talking = current?.who == 0 && playing, line) {
                if (sensei != null) CreatureView(sensei, Modifier.size(70.dp), stage = 2, cheerKey = if (current?.who == 0 && playing) line else 0)
            }
            Box(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Paper)
                    .padding(12.dp),
            ) {
                Text(
                    current?.plain ?: "",
                    color = Ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 6, overflow = TextOverflow.Ellipsis,
                )
            }
            Host(partner?.first?.name ?: "You", talking = current?.who == 1 && playing, line) {
                if (partner != null) CreatureView(partner.first, Modifier.size(70.dp), stage = partner.second, faceLeft = true, cheerKey = if (current?.who == 1 && playing) line else 0)
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Part ${seg + 1} of ${ep.segments.size} · ${ep.segments.getOrNull(seg)?.title.orEmpty()}", color = NotesColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = ep.lines.drop(line).sumOf { l -> l.plain.count { it == ' ' } + 1 } / 150f / s.speed
                Text("${Math.round(left).coerceAtLeast(if (left > 0) 1 else 0)} min left", color = Faint, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            Bar((line + 1f) / ep.lines.size.coerceAtLeast(1), NotesColor, height = 4.dp)
            StudioStatus(deckId, ep)
        }
        // The transcript.
        LazyColumn(
            Modifier.weight(1f),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ep.segments.forEachIndexed { k, sg ->
                item(key = "h$k") {
                    Text(sg.title, color = Gold, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
                sg.lines.forEachIndexed { n, l ->
                    val at = ep.starts[k] + n
                    item(key = "l$at") {
                        val on = at == line
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) NotesColor.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
                                .border(1.dp, if (on) NotesColor.copy(alpha = 0.6f) else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { if (loaded != null) PodcastPlayer.seek(at) else PodcastPlayer.play(deckId, ep, at) }
                                .padding(10.dp),
                        ) {
                            Text(
                                if (l.who == 0) (sensei?.name ?: "Sensei") else (partner?.first?.name ?: "You"),
                                color = if (l.who == 0) LearnColor else CardsColor, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                                modifier = Modifier.width(72.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(l.plain, color = if (on) Paper else Soft, fontSize = 14.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
        // Controls.
        Column(
            Modifier
                .fillMaxWidth()
                .background(Card)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                RoundButton("⏮", CardHigh, 44.dp) { if (loaded != null) PodcastPlayer.prevSegment() }
                RoundButton("↺", CardHigh, 44.dp) { if (loaded != null) PodcastPlayer.seek(line - 1) }
                RoundButton(if (playing) "⏸" else "▶", NotesColor, 64.dp) {
                    if (loaded != null) PodcastPlayer.toggle() else PodcastPlayer.play(deckId, ep)
                }
                RoundButton("↻", CardHigh, 44.dp) { if (loaded != null) PodcastPlayer.seek(line + 1) }
                RoundButton("⏭", CardHigh, 44.dp) { if (loaded != null) PodcastPlayer.nextSegment() }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { f ->
                    val on = s.speed == f
                    Text(
                        (if (f == 1f) "1" else f.toString().trimEnd('0').trimEnd('.')) + "×",
                        color = if (on) Ink else Soft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) NotesColor else CardHigh)
                            .clickable { PodcastPlayer.setSpeed(f) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            if (s.error.isNotEmpty()) Text(s.error, color = Bad, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Host(name: String, talking: Boolean, line: Int, sprite: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .clip(CircleShape)
                .border(3.dp, if (talking) NotesColor else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                .popOn(if (talking) line else 0, 0.08f),
        ) { sprite() }
        Text(name, color = if (talking) NotesColor else Faint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
