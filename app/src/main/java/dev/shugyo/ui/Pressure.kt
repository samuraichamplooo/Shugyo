package dev.shugyo.ui

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.game.Sound
import kotlinx.coroutines.delay

/**
 * Pressure mode (trials and boss exams, optional): every question is timed. Enough time to read it and
 * think, not enough to dawdle. Running out counts as a miss; answering in the first third of the time is
 * a Swift Strike (super effective); hints are off; an enraged boss gives you less time.
 */
object Pressure {
    /** Seconds for a question: 15–40 to pick (more for longer questions and choices), 25–50 to type. */
    fun seconds(prompt: String, choices: List<String>, typed: Boolean): Int {
        val chars = prompt.length + choices.sumOf { it.length }
        return if (typed) (22 + chars / 20).coerceIn(25, 50) else (12 + chars / 22).coerceIn(15, 40)
    }

    /** Whether an answer [ms] into a question of [seconds] was fast enough for a Swift Strike. */
    fun swift(ms: Long, seconds: Int) = seconds > 0 && ms * 3 < seconds * 1000L
}

/**
 * The countdown over a question: green, then gold, then red and pulsing, ticking for the last five
 * seconds. Stops when [stopped]; calls [onTimeout] once when it runs out.
 */
@Composable
fun PressureBar(key: Any, seconds: Int, stopped: Boolean, enraged: Boolean = false, onTimeout: () -> Unit) {
    val total = (seconds * (if (enraged) 0.8f else 1f) * 1000).toLong().coerceAtLeast(3000)
    var left by remember(key) { mutableLongStateOf(total) }
    val stop by rememberUpdatedState(stopped)
    val timeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(key) {
        val start = SystemClock.uptimeMillis()
        var lastTick = -1
        while (true) {
            delay(50)
            if (stop) return@LaunchedEffect
            left = (total - (SystemClock.uptimeMillis() - start)).coerceAtLeast(0)
            val s = ((left + 999) / 1000).toInt()
            if (s in 1..5 && s != lastTick) {
                lastTick = s
                Sound.play(Sound.Fx.BLIP_FOE, 0.7f, if (s <= 2) 1.9f else 1.5f)
            }
            if (left == 0L) {
                Sound.play(Sound.Fx.WRONG)
                timeout()
                return@LaunchedEffect
            }
        }
    }
    val f = (left.toFloat() / total).coerceIn(0f, 1f)
    val color = when {
        f > 0.5f -> Good
        f > 0.25f -> Gold
        else -> Bad
    }
    val pulse by rememberInfiniteTransition(label = "hurry").animateFloat(1f, 1.06f, infiniteRepeatable(tween(260), RepeatMode.Reverse), label = "pulse")
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = if (f < 0.25f && !stopped) pulse else 1f
                scaleX = p
                scaleY = p
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (stopped) "⏱ —" else "⏱ ${(left + 999) / 1000}s",
            color = if (stopped) Faint else color, fontWeight = FontWeight.Black, fontSize = 14.sp,
            modifier = Modifier.width(54.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(CardHigh),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (stopped) f else f).background(if (stopped) Faint else color))
        }
        if (enraged) {
            Spacer(Modifier.width(8.dp))
            Text("😡", fontSize = 14.sp)
        }
    }
}

/** The Pressure mode switch, with what it does. */
@Composable
fun PressureToggle() {
    val settings by dev.shugyo.data.Prefs.settings.collectAsState()
    androidx.compose.foundation.layout.Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (settings.pressure) Bad.copy(alpha = 0.16f) else CardHigh)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text("⏱ Pressure mode", color = Paper, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Every question is timed (15–40 s, 25–50 s to type). Time out and you take the hit. No hints. " +
                        "Answer in the first third of the time for a Swift Strike; an enraged boss gives you less time.",
                    color = Faint, fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Switch(
                settings.pressure, { v -> dev.shugyo.data.Prefs.update { it.copy(pressure = v) } },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Bad),
            )
        }
    }
}
