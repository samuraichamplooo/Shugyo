package dev.shugyo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.shugyo.data.Prefs
import dev.shugyo.game.CreatureView
import dev.shugyo.game.Creatures
import dev.shugyo.game.Sound
import kotlin.math.sin
import kotlin.random.Random

/** An evolution waiting to be shown (from stage, to stage). */
object Evolve {
    var pending by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    fun start(from: Int, to: Int) {
        pending = from to to
    }

    fun done() {
        pending = null
    }
}

/**
 * "What? Hinoko is evolving!": your partner glows white and flickers between its old and new forms,
 * faster and faster, then a flash, and the new form with its new special move.
 */
@Composable
fun EvolutionOverlay() {
    val e = Evolve.pending ?: return
    val (from, to) = e
    val st = Creatures.starters[Prefs.current.partner.coerceIn(0, Creatures.starters.size - 1)]
    val custom = Prefs.current.partnerName
    val oldName = custom.ifBlank { st.stages[(from - 1).coerceIn(0, 2)] }
    val newName = custom.ifBlank { st.stages[(to - 1).coerceIn(0, 2)] }
    val t = remember(e) { Animatable(0f) }
    val flash = remember(e) { Animatable(0f) }
    var revealed by remember(e) { mutableStateOf(false) }
    var cheer by remember(e) { mutableIntStateOf(0) }
    LaunchedEffect(e) {
        Sound.play(Sound.Fx.EVOLVE)
        t.animateTo(3.6f, tween(3600, easing = LinearEasing))
        flash.snapTo(1f)
        revealed = true
        cheer++
        Sound.play(Sound.Fx.WIN)
        Fx.burst(null, Gold, big = true)
        flash.animateTo(0f, tween(700))
    }
    val time = t.value
    // Flicker between the forms, faster and faster.
    val showNew = when {
        revealed -> true
        time < 0.9f -> false
        else -> {
            val k = ((time - 0.9f) / 2.6f).coerceIn(0f, 1f)
            val period = 0.42f * (1 - k) + 0.05f
            ((time - 0.9f) / period).toInt() % 2 == 1
        }
    }
    val white = !revealed && time >= 0.7f
    val pulse by rememberInfiniteTransition(label = "evo").animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "glow")
    val sparks = remember(e) { List(28) { Triple(Random.nextFloat(), Random.nextFloat(), 0.3f + Random.nextFloat() * 0.7f) } }

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(50f)
            .background(Brush.radialGradient(listOf(Color(0xFF2A1440), Color(0xFF05020A))))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height * 0.42f)
            val r = size.width * 0.42f * pulse
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.32f), Color.Transparent), c, r), r, c)
            for ((x, y0, sp) in sparks) {
                val y = (y0 - time * sp * 0.25f).let { it - kotlin.math.floor(it) }
                drawCircle(
                    if (x < 0.5f) Color(0xFFFFD84D) else Color.White, 2.5f * density,
                    Offset(x * size.width, y * size.height), alpha = 0.35f + 0.35f * sin(time * 6 + x * 10),
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                if (!revealed) "What? $oldName is evolving!"
                else if (oldName == newName) "Congratulations! $oldName evolved!"
                else "Congratulations! $oldName evolved into $newName!",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            CreatureView(
                st.species.copy(name = if (showNew) newName else oldName),
                Modifier
                    .size(210.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (white) drawRect(Color.White, blendMode = BlendMode.SrcAtop)
                    },
                stage = if (showNew) to else from,
                cheerKey = cheer,
            )
            Spacer(Modifier.height(18.dp))
            if (revealed) {
                Text("New special move: ${specialMoveName(to)}", color = Color(0xFFFFD84D), fontWeight = FontWeight.Black, fontSize = 17.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("A new look and more power. Keep training!", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                BigButton("Continue", { Evolve.done() }, Modifier.fillMaxWidth(), color = Gold, textColor = Ink)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = flash.value }
                .background(Color.White),
        )
    }
}
