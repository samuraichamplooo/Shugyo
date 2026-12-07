package dev.shugyo.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.shugyo.scan.Images
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A screen with a back arrow, a title, optional actions, and its content below. The app's backdrop shows
 * through; a line in the mode's colours runs under the title. [buddy] puts your partner in the corner,
 * reacting to your answers.
 */
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)? = { Nav.back() },
    subtitle: String = "",
    actions: @Composable RowScope.() -> Unit = {},
    buddy: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mood = LocalMood.current
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Paper)
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.titleLarge, color = Paper,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(subtitle, fontSize = 13.sp, color = Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
            if (buddy) PartnerBuddy(44.dp, Modifier.padding(start = 2.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(mood.main.copy(alpha = 0.85f), mood.second.copy(alpha = 0.45f), Color.Transparent),
                    ),
                ),
        )
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
    }
    if (buddy) BuddyBubble(Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 14.dp))
    }
}

@Composable
fun InkCard(
    modifier: Modifier = Modifier,
    color: Color = Card,
    border: Color = Hairline,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    tint: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val src = remember { MutableInteractionSource() }
    // A card with a coloured border gets a wash of that colour from its top corner.
    val wash = tint ?: if (border != Hairline && border.alpha >= 0.2f) border.copy(alpha = 1f) else null
    val base = color.copy(alpha = color.alpha * 0.92f)
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressBounce(src, 0.025f) else Modifier)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(base, Color.White.copy(alpha = base.alpha), 0.04f), base)))
            .then(
                if (wash != null) {
                    Modifier.background(Brush.linearGradient(listOf(wash.copy(alpha = 0.16f), Color.Transparent), Offset.Zero, Offset(700f, 520f)))
                } else Modifier,
            )
            .border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(interactionSource = src, indication = LocalIndication.current, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color else color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (filled) Ink else color)
    }
}

@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp, track: Color = CardHigh) {
    val f by androidx.compose.animation.core.animateFloatAsState(fraction.coerceIn(0f, 1f), androidx.compose.animation.core.tween(700), label = "bar")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(f)
                .height(height)
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(lerp(color, Ink, 0.25f), color, lerp(color, Color.White, 0.25f)))),
        )
    }
}

/** A progress ring with something in the middle. */
@Composable
fun Ring(
    fraction: Float,
    color: Color,
    size: Dp = 64.dp,
    stroke: Dp = 6.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val f by androidx.compose.animation.core.animateFloatAsState(fraction.coerceIn(0f, 1f), androidx.compose.animation.core.tween(900), label = "ring")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            drawArc(CardHigh, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
            drawArc(
                color, -90f, 360f * f, false, Offset(inset, inset), arcSize,
                style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Seal,
    textColor: Color = Paper,
    enabled: Boolean = true,
) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .pressBounce(src)
            .height(52.dp)
            .then(if (enabled) Modifier.shadow(8.dp, shape, ambientColor = color, spotColor = color) else Modifier),
        shape = shape,
        interactionSource = src,
        colors = ButtonDefaults.buttonColors(
            containerColor = color, contentColor = textColor,
            disabledContainerColor = CardHigh, disabledContentColor = Faint,
        ),
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Paper, enabled: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.pressBounce(src).height(48.dp),
        interactionSource = src,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color, disabledContentColor = Faint),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Label, modifier = modifier.padding(top = 18.dp, bottom = 8.dp))
}

/** Bright colors for key terms on dark screens: each term always gets the same one. */
private val TermBright = listOf(
    Color(0xFFFFD166), Color(0xFF7FE0FF), Color(0xFFFF9EC7), Color(0xFFA6F28B),
    Color(0xFFFFA65C), Color(0xFFC9A7FF), Color(0xFF6FF0C8), Color(0xFFFF8A8A),
)

/** The same colors, deep enough to read on a light card. */
private val TermDeep = listOf(
    Color(0xFF8A5A00), Color(0xFF006A87), Color(0xFFAD2A62), Color(0xFF2F6E12),
    Color(0xFFA84300), Color(0xFF5631A8), Color(0xFF00705C), Color(0xFFB0222A),
)

/** A key term's color (a deep one when the lettering sits on something light). */
fun termColor(term: String, light: Boolean = false): Color {
    val i = (term.trim().lowercase().hashCode() and 0x7fffffff) % TermBright.size
    return if (light) TermDeep[i] else TermBright[i]
}

/** Whether lettering in [text] color means the background is light (dark lettering on a light card). */
fun onLight(text: Color) = text.luminance() < 0.4f

/**
 * Text where **this** comes out bold. Key terms get their own bright color ([boldColor] to force one);
 * [light]: the text sits on a light background, so the colors go deep.
 */
fun rich(text: String, boldColor: Color? = null, light: Boolean = false): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        val start = text.indexOf("**", i)
        if (start < 0) {
            append(text.substring(i))
            break
        }
        val end = text.indexOf("**", start + 2)
        if (end < 0) {
            append(text.substring(i))
            break
        }
        append(text.substring(i, start))
        val term = text.substring(start + 2, end)
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor ?: termColor(term, light)))
        append(term)
        pop()
        i = end + 2
    }
}

@Composable
fun RichText(text: String, modifier: Modifier = Modifier, color: Color = Soft, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    Text(rich(text, light = onLight(color)), modifier = modifier, color = color, style = style)
}

// ---------------------------------------------------------------- pictures

private val bitmapCache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** A picture from a file, loaded in the background. */
@Composable
fun LocalImage(
    file: File,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    maxSide: Int = 1600,
) {
    val key = file.absolutePath + "@" + maxSide
    val bmp by produceState<Bitmap?>(bitmapCache.get(key), key) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { Images.decodeFile(file, maxSide) }?.also { bitmapCache.put(key, it) }
        }
    }
    val b = bmp
    if (b == null) {
        Box(modifier.heightIn(min = 180.dp).background(CardHigh), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Faint, strokeWidth = 2.dp)
        }
    } else {
        Image(b.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = contentScale)
    }
}

/** Decodes pictures into the cache ahead of time (off the main thread), so they show instantly later. */
suspend fun preloadImages(files: List<File>, maxSide: Int = 1600) = withContext(Dispatchers.IO) {
    for (f in files) {
        val key = f.absolutePath + "@" + maxSide
        if (bitmapCache.get(key) != null || !f.exists()) continue
        runCatching { Images.decodeFile(f, maxSide) }.getOrNull()?.let { bitmapCache.put(key, it) }
    }
}

/** Full-screen picture you can pinch to zoom. */
@Composable
fun ZoomImage(file: File, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF0000000))
                .clickable { onDismiss() }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale <= 1f) Offset.Zero else offset + pan
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LocalImage(
                file,
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .background(Color.White),
                maxSide = 2200,
            )
            Text(
                "Pinch to zoom · tap to close", color = Faint, fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            )
        }
    }
}

@Composable
fun EmptyNote(emoji: String, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(emoji, fontSize = 44.sp)
        Text(title, style = MaterialTheme.typography.titleLarge, color = Paper)
        Text(body, color = Faint, fontSize = 15.sp, lineHeight = 21.sp)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}
