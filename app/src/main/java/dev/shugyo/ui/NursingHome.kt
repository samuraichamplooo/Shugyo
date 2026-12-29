package dev.shugyo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shugyo.data.MedMath
import dev.shugyo.data.MedMathStats
import dev.shugyo.data.NursingRef
import androidx.compose.foundation.layout.PaddingValues

/** The nursing toolkit on the home screen: tools that need no scanning. */
@Composable
fun NursingToolkit() {
    LaunchedEffect(Unit) { MedMathStats.load() }
    val stats by MedMathStats.state.collectAsState()
    val stars = MedMath.Topic.entries.sumOf { stats[it.id]?.stars ?: 0 }
    val total = MedMath.Topic.entries.size * 3
    TermPanel("Nursing drills", tag = "看護", accent = Gold) {
        val next = MedMathStats.next()
        MenuRow(
            "Med Math Dojo", "★ $stars/$total", Gold,
            sub = "One method for every problem · next: ${next.title}",
        ) { Nav.go(Route.MedMath()) }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = 0.6f)))
        NursingRef.drills.forEach { d ->
            MenuRow(d.title, "${d.emoji} ▶", Seal, sub = d.blurb) { Nav.go(Route.Cram(d.id)) }
        }
    }
}
