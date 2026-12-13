package dev.shugyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.Bag
import dev.shugyo.data.Question
import dev.shugyo.data.shuffledChoices
import dev.shugyo.game.Sound

// ================================================================ battle items, knockouts, bonus questions

/** How much a Potion restores: about 40% of your HP (at least one miss's worth). */
private fun potionHp(max: Int) = ((max * 2 / 5 + 9) / 10 * 10).coerceAtLeast(10)

/** How much a Revival Herb brings back: half your HP (at least one miss's worth). */
private fun herbHp(max: Int) = ((max / 2 + 9) / 10 * 10).coerceIn(10, max.coerceAtLeast(10))

/**
 * The items you can use mid-fight, under the battle stage: Potion, Antidote, Power Scroll and Guard Charm.
 * One you're out of can be bought on the spot with coins. [onHealed] hears HP a Potion gave back (for screens
 * that keep their own HP count).
 */
@Composable
fun ItemBar(bout: Bout, modifier: Modifier = Modifier, onHealed: (Int) -> Unit = {}) {
    val bag by Bag.state.collectAsState()
    var buying by remember { mutableStateOf<Bag.Item?>(null) }
    val down = bout.myHp == 0
    fun use(id: String) {
        when (id) {
            "potion" -> {
                if (down || bout.myHp >= bout.myMax || !Bag.use("potion")) return
                val got = bout.heal(potionHp(bout.myMax), "🧪 ${bout.me.first.name} drank a Potion!")
                onHealed(got)
            }
            "antidote" -> {
                if (down || bout.meStatus == Status.NONE || !Bag.use("antidote")) return
                bout.cure("💊 The Antidote worked: ${bout.me.first.name} is ${bout.meStatus.noun.ifBlank { "status" }}-free!")
            }
            "power" -> {
                if (down || bout.specialReady || !Bag.use("power")) return
                bout.charge()
            }
            "guard" -> {
                if (down || bout.guarded || !Bag.use("guard")) return
                bout.guarded = true
                Sound.play(Sound.Fx.CHARGE, 0.7f)
                bout.say(Who.SYS, "🛡️ Guard Charm raised: the next counterattack will be blocked.")
            }
        }
    }
    val chips = listOf(
        Triple("potion", bag.potion, !down && bout.myHp < bout.myMax),
        Triple("antidote", bag.antidote, !down && bout.meStatus != Status.NONE),
        Triple("power", bag.power, !down && !bout.specialReady),
        Triple("guard", bag.guard, !down && !bout.guarded),
    )
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("ITEMS", style = Label)
        chips.forEach { (id, n, useful) ->
            val item = Bag.items.first { it.id == id }
            val on = id == "guard" && bout.guarded
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) Color3.guard else CardHigh)
                    .border(1.dp, if (useful && n > 0) Gold.copy(alpha = 0.6f) else Color3.none, RoundedCornerShape(50))
                    .clickable {
                        if (useful) {
                            if (n > 0) use(id) else buying = item
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.emoji, fontSize = 15.sp)
                Spacer(Modifier.padding(start = 4.dp))
                Text(
                    if (on) "up" else "×$n",
                    color = if (useful || on) Paper else Faint, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                )
            }
        }
    }
    buying?.let { item ->
        BuyDialog(item, bag.coins, onBuy = {
            if (Bag.buy(item)) use(item.id)
            buying = null
        }) { buying = null }
    }
}

private object Color3 {
    val guard = androidx.compose.ui.graphics.Color(0xFF2B5A7A)
    val none = androidx.compose.ui.graphics.Color.Transparent
}

@Composable
private fun BuyDialog(item: Bag.Item, coins: Int, onBuy: () -> Unit, onClose: () -> Unit) {
    val can = coins >= item.price
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Card,
        title = { Text("${item.emoji} ${item.name}", color = Paper) },
        text = {
            Text(
                item.what + "\n\nYou're out. " + if (can) "Buy one for ${item.price} 🪙 and use it now? (You have $coins 🪙.)"
                else "One costs ${item.price} 🪙 and you have $coins 🪙. Get right answers and quests done to earn more.",
                color = Soft,
            )
        },
        confirmButton = {
            if (can) TextButton(onClick = onBuy) { Text("Buy & use (${item.price} 🪙)", color = Gold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(if (can) "Not now" else "OK", color = Paper) } },
    )
}

/**
 * Your partner is knocked out: the fight can't go on until it's revived with a Revival Herb (bought on the
 * spot if you're out and have the coins), or you start over. [onRevived] gets the HP it came back with.
 */
@Composable
fun KnockedOut(bout: Bout, restartLabel: String, modifier: Modifier = Modifier, onRevived: (Int) -> Unit = {}, onRestart: () -> Unit) {
    val bag by Bag.state.collectAsState()
    val herb = Bag.items.first { it.id == "herb" }
    fun revive() {
        val to = herbHp(bout.myMax)
        bout.revive(to)
        bout.say(Who.SYS, "🌿 ${bout.me.first.name} ate a Revival Herb and is back in the fight!")
        onRevived(to)
    }
    InkCard(modifier.fillMaxWidth(), border = Bad.copy(alpha = 0.6f)) {
        Text("💥 ${bout.me.first.name} is knocked out!", color = Bad, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            "You can't go on until your partner is back up. Use a Revival Herb, or start over.",
            color = Soft, fontSize = 14.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(12.dp))
        when {
            bag.herb > 0 -> BigButton("🌿 Use a Revival Herb (×${bag.herb})", {
                if (Bag.use("herb")) revive()
            }, Modifier.fillMaxWidth(), color = Good, textColor = Ink)
            bag.coins >= herb.price -> BigButton("🌿 Buy a Revival Herb & use it (${herb.price} 🪙)", {
                if (Bag.buy(herb) && Bag.use("herb")) revive()
            }, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
            else -> Text(
                "No Revival Herbs, and one costs ${herb.price} 🪙 (you have ${bag.coins}). 15 right in a row earns one.",
                color = Faint, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        GhostButton("↻ $restartLabel", onRestart, Modifier.fillMaxWidth())
    }
}

/**
 * After a wrong answer: an optional bonus question on the same idea. Right wins back [heal] HP; wrong costs
 * nothing more. One per miss ([key]).
 */
@Composable
fun BonusRound(key: Any, pool: List<Question>, heal: Int, onWin: () -> Unit) {
    val q = remember(key) { pool.randomOrNull()?.shuffledChoices() } ?: return
    val st = remember(key) { QState() }
    var open by remember(key) { mutableStateOf(false) }
    var result by remember(key) { mutableStateOf<Boolean?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        when {
            result == true -> Text("🎉 Bonus won: +$heal HP back!", color = Good, fontWeight = FontWeight.Bold)
            !open -> GhostButton("🎲 Bonus question: win back $heal HP", { open = true }, Modifier.fillMaxWidth(), color = Gold)
            else -> {
                Text("🎲 BONUS QUESTION · right wins back $heal HP", style = Label)
                Spacer(Modifier.height(6.dp))
                QuestionCard(q, st) { ok ->
                    result = ok
                    if (ok) onWin()
                }
                if (result == false) Text("No bonus this time, but no extra damage either. The explanation shows why.", color = Faint, fontSize = 13.sp)
            }
        }
    }
}
