package dev.shugyo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Bag
import dev.shugyo.data.Stats
import dev.shugyo.data.Store
import dev.shugyo.game.Creatures

/** A set's minigames: pick one, play as often as you like, beat your best. */
@Composable
fun ArcadeScreen(deckId: String) {
    val decks by Store.decks.collectAsState()
    val deck = decks.firstOrNull { it.id == deckId } ?: return
    val kit = remember(deck) { GameKit.forScope(deck) }
    val foe = remember(deck.id) { Creatures.shihan(deck) }
    var playing by remember { mutableStateOf<Game?>(null) }
    var saved by remember { mutableIntStateOf(0) }

    val game = playing
    if (game != null) {
        Screen(game.title, onBack = { playing = null }, subtitle = deck.title) {
            MiniGame(game, kit, foe, Modifier.weight(1f).navigationBarsPadding(), again = true) { won, score ->
                val best = ArcadeScores.save(deck.id, game, score, won)
                if (won) {
                    Stats.award(20)
                    Bag.earn(5, "🕹 ${game.title} win")
                } else {
                    Stats.award(score * 2)
                }
                if (best && score > 0) Fx.pop("🏆 New best: $score!", Gold, center = true)
                saved++
                playing = null
            }
        }
        return
    }

    Screen("Arcade", subtitle = deck.title) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Party games made from this set's key terms. Quick, a little chaotic, and every point is a term you recognized.",
                color = Soft, fontSize = 14.sp, lineHeight = 19.sp,
            )
            if (!kit.usable) {
                InkCard(Modifier.fillMaxWidth()) {
                    Text("This set needs at least 3 key terms for the minigames.", color = Paper)
                }
            }
            Game.entries.forEach { g ->
                val best = remember(saved) { ArcadeScores.best(deck.id, g) }
                val wins = remember(saved) { ArcadeScores.wins(deck.id, g) }
                InkCard(
                    Modifier.fillMaxWidth(),
                    border = BattleColor.copy(alpha = 0.35f),
                    onClick = if (kit.usable) ({ playing = g }) else null,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.emoji, fontSize = 34.sp, modifier = Modifier.floaty())
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.title, color = Paper, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(g.how, color = Faint, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3)
                        }
                    }
                    Spacer(Modifier.padding(top = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(if (best > 0) "best $best/${g.goal}" else "new", Gold)
                        if (wins > 0) Pill("🏆 ×$wins", Good)
                    }
                }
            }
            Text("A win: +20 XP and 5 🪙. Surprise rounds also pop up in dojo spars and Section Trials.", color = Faint, fontSize = 12.sp)
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
