package dev.shugyo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Bag
import dev.shugyo.data.Gear
import dev.shugyo.data.Goals
import dev.shugyo.game.Creatures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.shugyo.game.Sound

/** Today's three quests, your coins, and the shop: battle items and stage themes. */
@Composable
fun ShopScreen() {
    val bag by Bag.state.collectAsState()
    var preview by remember { mutableStateOf("") }
    Screen("🎯 Quests & Shop", subtitle = "🪙 ${bag.coins} coins") {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InkCard(Modifier.fillMaxWidth(), tint = Gold) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🪙", fontSize = 34.sp, modifier = Modifier.floaty())
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${bag.coins} coins", color = Paper, fontWeight = FontWeight.Black, fontSize = 24.sp)
                            Text("Earn them from quests, battles you win (+5) and exams you pass (+50).", color = Faint, fontSize = 13.sp)
                        }
                    }
                    if (bag.teaLeft > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("🍵 Focus Tea: double XP for ${bag.teaLeft} more right answers", color = Good, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
            item { GearPreview(preview) }
            for (slot in Gear.Slot.entries) {
                item { SectionLabel("Gear · ${slot.label}") }
                items(Gear.items.filter { it.slot == slot }, key = { it.id }) { g ->
                    GearRow(g, g.id in bag.worn, Bag.owns(g), bag.coins, preview == g.id) { preview = if (preview == g.id) "" else g.id }
                }
            }
            item { SectionLabel("Dojo record") }
            item { RecordCard() }
            item { SectionLabel("Today's quests") }
            items(bag.quests.mapNotNull { Bag.quest(it) }, key = { it.id }) { q ->
                val n = bag.progress[q.id] ?: 0
                val done = q.id in bag.done
                InkCard(Modifier.fillMaxWidth().enter(1), border = if (done) Good.copy(alpha = 0.5f) else Hairline) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (done) "✅" else q.emoji, fontSize = 26.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(q.title, color = Paper, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Bar(n.toFloat() / q.target, if (done) Good else Gold, height = 7.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(if (done) "Done!" else "$n / ${q.target}", color = Faint, fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("+${q.coins} 🪙", color = if (done) Good else Gold, fontWeight = FontWeight.Bold)
                    }
                }
            }
            item {
                Text(
                    if (bag.bonus) "🏆 All three done today: +${Bag.BONUS} 🪙 bonus earned. New quests tomorrow!"
                    else "Finish all three for a +${Bag.BONUS} 🪙 bonus. New quests every day.",
                    color = if (bag.bonus) Good else Faint, fontSize = 13.sp,
                )
            }

            item { SectionLabel("Battle items") }
            items(Bag.items, key = { it.id }) { item ->
                val have = Bag.count(item.id)
                InkCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.emoji, fontSize = 28.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${item.name} · you have $have", color = Paper, fontWeight = FontWeight.SemiBold)
                            Text(item.what, color = Faint, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item.id == "tea") {
                            GhostButton("Drink one", {
                                if (Bag.use("tea")) {
                                    Sound.play(Sound.Fx.LEVEL)
                                    Fx.pop("🍵 Double XP for 10 right answers!", Good, center = true)
                                }
                            }, Modifier.weight(1f), enabled = have > 0)
                        }
                        BigButton("Buy · ${item.price} 🪙", {
                            if (Bag.buy(item)) Sound.play(Sound.Fx.COIN)
                        }, Modifier.weight(1f), color = Gold, textColor = Ink, enabled = bag.coins >= item.price)
                    }
                }
            }

            item { SectionLabel("Battle stages") }
            items(Bag.themes, key = { it.id }) { t ->
                val owned = t.id in bag.themes
                val wearing = bag.theme == t.id
                InkCard(Modifier.fillMaxWidth(), border = if (wearing) Gold.copy(alpha = 0.6f) else Hairline) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.emoji, fontSize = 28.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(t.name, color = Paper, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        when {
                            wearing -> Text("In use", color = Gold, fontWeight = FontWeight.Bold)
                            owned -> GhostButton("Use", { Bag.wear(t) })
                            else -> BigButton("${t.price} 🪙", {
                                if (Bag.buyTheme(t)) Sound.play(Sound.Fx.WIN)
                            }, color = Gold, textColor = Ink, enabled = bag.coins >= t.price)
                        }
                    }
                }
            }
            item { Spacer(Modifier.padding(8.dp)) }
        }
    }
}

/** Your partner in its gear (and trying on [preview]). */
@Composable
private fun GearPreview(preview: String) {
    val bag by Bag.state.collectAsState()
    if (!Creatures.hasPartner()) return
    val (partner, stage) = Creatures.partner()
    val p = Gear.item(preview)
    val outfit = if (p == null) bag.worn else bag.worn.filter { Gear.item(it)?.slot != p.slot }.toSet() + p.id
    InkCard(Modifier.fillMaxWidth(), tint = Seal) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            dev.shugyo.game.CreatureView(partner, Modifier.size(120.dp), stage = stage, outfit = outfit)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${partner.name}'s gear", color = Paper, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text(
                    if (p != null) "Trying on: ${p.emoji} ${p.name}" else "Headbands, masks and blades. Tap one to try it on; earn the rare ones with streaks and bosses.",
                    color = Faint, fontSize = 13.sp, lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun GearRow(g: Gear.Item, worn: Boolean, owned: Boolean, coins: Int, trying: Boolean, onTry: () -> Unit) {
    val record by Goals.state.collectAsState()
    InkCard(
        Modifier.fillMaxWidth(),
        border = if (worn) Gold.copy(alpha = 0.7f) else if (trying) Seal.copy(alpha = 0.7f) else Hairline,
        onClick = onTry,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.emoji, fontSize = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.name, color = Paper, fontWeight = FontWeight.SemiBold)
                val goal = Goals.goals[g.goal]
                val line = if (goal != null && !owned) {
                    val (have, need) = goal.progress(record)
                    "🔒 ${goal.text}" + if (need > 1) " ($have/$need)" else ""
                } else {
                    g.what + (Weapons.describe(g.id)?.let { "\n⚔️ $it" } ?: "")
                }
                Text(line, color = Faint, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(8.dp))
            when {
                owned -> GhostButton(if (worn) "Take off" else "Wear", { Bag.wear(g) })
                g.goal.isNotEmpty() -> Text("Earn it", color = Faint, fontSize = 12.sp)
                else -> BigButton("${g.price} 🪙", {
                    if (Bag.buyGear(g)) {
                        Sound.play(Sound.Fx.WIN)
                        Fx.pop("${g.emoji} ${g.name}!", Gold, center = true)
                    }
                }, color = Gold, textColor = Ink, enabled = coins >= g.price)
            }
        }
    }
}

/** Your streaks and totals, what the next evolution needs, and your partner's supers (and what unlocks them). */
@Composable
private fun RecordCard() {
    val r by Goals.state.collectAsState()
    val settings by dev.shugyo.data.Prefs.settings.collectAsState()
    val level = dev.shugyo.data.Stats.level(settings.xp)
    InkCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, v) in listOf("Best streak" to "🔥 ${r.bestStreak}", "Right" to "✅ ${r.right}", "Trials" to "🏯 ${r.trials}", "Shihans" to "👹 ${r.bosses}")) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(v, color = Paper, fontWeight = FontWeight.Black, fontSize = 15.sp)
                    Text(label, color = Faint, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Streak rewards: 10 in a row +25 🪙 · 15 +50 🪙 and the Blazing Headband · 20 +80 🪙 and the Dragon Katana", color = Faint, fontSize = 12.sp, lineHeight = 16.sp)
        if (Creatures.hasPartner()) {
            val needs = Goals.nextEvolution(level)
            Spacer(Modifier.height(10.dp))
            Text(if (needs.isEmpty()) "✨ Fully evolved" else "Next evolution needs:", color = Paper, fontWeight = FontWeight.SemiBold)
            for ((what, done) in needs) Text((if (done) "✅ " else "⬜ ") + what, color = if (done) Good else Faint, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Text("Supers", color = Paper, fontWeight = FontWeight.SemiBold)
            val stage = Creatures.partner().second
            for (sup in Supers.all(settings.partner)) {
                val ready = sup.stage <= stage && Goals.met(sup.goal)
                val why = buildList {
                    if (sup.stage > stage) add("evolve to stage ${sup.stage}")
                    Goals.goals[sup.goal]?.let { if (!it.met(r)) add(it.text.replaceFirstChar { c -> c.lowercase() }) }
                }
                Text(
                    (if (ready) "⚡ " else "🔒 ") + sup.name + if (why.isEmpty()) "" else " · " + why.joinToString(" and "),
                    color = if (ready) Gold else Faint, fontSize = 13.sp, lineHeight = 17.sp,
                )
            }
        }
    }
}

/** The home screen's line to the quests: how many are done, and your coins. */
@Composable
fun QuestsCard() {
    val bag by Bag.state.collectAsState()
    val done = bag.quests.count { it in bag.done }
    InkCard(Modifier.fillMaxWidth(), tint = Gold, onClick = { Nav.go(Route.Shop) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🎯", fontSize = 28.sp, modifier = Modifier.floaty())
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Today's quests · $done of ${bag.quests.size}", color = Paper, fontWeight = FontWeight.SemiBold)
                Text(
                    bag.quests.mapNotNull { Bag.quest(it) }.firstOrNull { it.id !in bag.done }?.let { "Next: ${it.title}" } ?: "All done! Visit the shop",
                    color = Faint, fontSize = 13.sp,
                )
            }
            Text("🪙 ${bag.coins}", color = Gold, fontWeight = FontWeight.Black, fontSize = 17.sp)
        }
    }
}
