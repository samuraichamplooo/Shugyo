package dev.shugyo.ui

import androidx.compose.foundation.layout.Arrangement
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Nursing toolkit")
        InkCard(Modifier.fillMaxWidth(), border = Gold.copy(alpha = 0.6f), onClick = { Nav.go(Route.MedMath()) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🧮", fontSize = 30.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Med Math Dojo", color = Paper, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    val next = MedMathStats.next()
                    Text("One method for every problem · up next: ${next.emoji} ${next.title}", color = Soft, fontSize = 13.sp)
                }
                Text("★ $stars/$total", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        // The built-in drills, two to a row.
        NursingRef.drills.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { d ->
                    InkCard(Modifier.weight(1f), onClick = { Nav.go(Route.Cram(d.id)) }, padding = PaddingValues(12.dp)) {
                        Text("${d.emoji} ${d.title}", color = Paper, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
                        Text(d.blurb, color = Faint, fontSize = 12.sp, lineHeight = 15.sp)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
