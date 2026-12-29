package dev.shugyo.ui

import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Neo-Tokyo terminal: black glass, hot orange, amber and alarm red, with a few signal colors for data.
val Ink = Color(0xFF07080A)
val Card = Color(0xFF0E1013)
val CardHigh = Color(0xFF171A1F)
val Line = Color(0xFF2B2F37)
val Hairline = Color(0x40FF6A1F)
val Paper = Color(0xFFF2EEE6)
val Soft = Color(0xFFC6C1B8)
val Faint = Color(0xFF7E7A73)
val Seal = Color(0xFFFF5F1F)
val SealDeep = Color(0xFF451505)
val Gold = Color(0xFFFFB627)
val Good = Color(0xFF39F5A0)
val GoodDeep = Color(0xFF0A2B1E)
val Bad = Color(0xFFFF3B4E)
val BadDeep = Color(0xFF3A0B12)

// One signal color per way of studying.
val LearnColor = Color(0xFF4FD6FF)
val CardsColor = Gold
val QuizColor = Seal
val NotesColor = Color(0xFF2EE6C5)
val BattleColor = Color(0xFFFF3D8B)

/** Big display type and kanji: a Mincho serif, like Evangelion's title cards. */
val Mincho = FontFamily.Serif

/** Headings and menus: tall condensed capitals. */
val Condensed: FontFamily = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))

/** Labels, status and numbers: terminal monospace. */
val Mono: FontFamily = FontFamily.Monospace

private val scheme = darkColorScheme(
    primary = Seal,
    onPrimary = Ink,
    primaryContainer = SealDeep,
    onPrimaryContainer = Color(0xFFFFD9C7),
    secondary = Gold,
    onSecondary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Card,
    onSurface = Paper,
    surfaceVariant = CardHigh,
    onSurfaceVariant = Soft,
    surfaceContainer = Card,
    surfaceContainerHigh = CardHigh,
    surfaceContainerHighest = CardHigh,
    surfaceContainerLow = Card,
    outline = Line,
    outlineVariant = Hairline,
    error = Bad,
)

@Composable
fun ShugyoTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val heading = { s: TextStyle -> s.copy(fontFamily = Condensed, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp) }
    val type = base.copy(
        headlineLarge = heading(base.headlineLarge),
        headlineMedium = heading(base.headlineMedium),
        headlineSmall = heading(base.headlineSmall),
        titleLarge = heading(base.titleLarge),
        titleMedium = heading(base.titleMedium),
        bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
        labelLarge = base.labelLarge.copy(fontFamily = Condensed, fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

/** Small terminal labels: monospace capitals, spaced out. */
val Label = TextStyle(fontFamily = Mono, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, color = Faint)
