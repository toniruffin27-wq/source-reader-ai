package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.ReadingFont
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Rose-gold colour tokens, sampled from the emblem and wallpaper references. */
object Rose {
    val Champagne = Color(0xFFE2C581)
    val Peach = Color(0xFFF0CAA6)
    val Copper = Color(0xFFDC936A)
    val Terracotta = Color(0xFFB6592E)

    val Specular = Color(0xFFFFF6EF)
    val Blush = Color(0xFFF8E2D5)
    val Petal = Color(0xFFEFCFBE)
    val Dust = Color(0xFFDDAF9C)
    val Metal = Color(0xFFC98F7C)
    val Antique = Color(0xFFA86C5A)
    val Bronze = Color(0xFF7A4334)
    val Umber = Color(0xFF5C2E22)

    /** Espresso ink for every label and glyph. */
    val Ink = Color(0xFF3E1B12)
    val Muted = Color(0xFF5E3125)
    val Alarm = Color(0xFF8A1C14)
}

@Immutable
data class Palette(val ivory: Color, val sand: Color, val highContrast: Boolean)

private val standard = Palette(Rose.Ink, Rose.Muted, false)
private val contrast = Palette(Color(0xFF1E0B06), Color(0xFF3A1A10), true)

val LocalPalette = staticCompositionLocalOf { standard }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Fixed weights rather than variable fonts, which older Android versions render at the wrong weight. */
object Type {
    val Script = FontFamily(Font(R.font.allura, FontWeight.Normal))
    val Grotesk = FontFamily(
        Font(R.font.hanken_grotesk_400, FontWeight.Normal), Font(R.font.hanken_grotesk_500, FontWeight.Medium), Font(R.font.hanken_grotesk_600, FontWeight.SemiBold), Font(R.font.hanken_grotesk_700, FontWeight.Bold),
    )
    val Literata = FontFamily(Font(R.font.literata_400, FontWeight.Normal), Font(R.font.literata_600, FontWeight.SemiBold), Font(R.font.literata_italic_400, FontWeight.Normal, FontStyle.Italic))
    val Hyperlegible = FontFamily(Font(R.font.atkinson_hyperlegible_400, FontWeight.Normal), Font(R.font.atkinson_hyperlegible_600, FontWeight.SemiBold))
    val Dyslexic = FontFamily(Font(R.font.opendyslexic, FontWeight.Normal), Font(R.font.opendyslexic_bold, FontWeight.Bold))

    val Title = TextStyle(fontFamily = Script, fontWeight = FontWeight.Normal, fontSize = 56.sp, lineHeight = 62.sp)
    val Heading = TextStyle(fontFamily = Literata, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp)
    val Subheading = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    val Body = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp)
    val Small = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val Control = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp)

    fun reading(font: ReadingFont) = when (font) {
        ReadingFont.LITERATA -> TextStyle(fontFamily = Literata)
        ReadingFont.GROTESK -> TextStyle(fontFamily = Grotesk)
        ReadingFont.HYPERLEGIBLE -> TextStyle(fontFamily = Hyperlegible, letterSpacing = 0.01.em)
        ReadingFont.DYSLEXIC -> TextStyle(fontFamily = Dyslexic, letterSpacing = 0.02.em)
    }
}

/** The one metal every surface is stamped from. */
object Metal {
    val Corner = 22.dp
    val Shape = RoundedCornerShape(Corner)

    val Plate = Brush.linearGradient(0f to Color(0xFFFBE9DE), 0.3f to Color(0xFFF1D3C3), 0.55f to Color(0xFFE6BCA9), 0.78f to Color(0xFFF0D0BF), 1f to Color(0xFFDDAF9B))
    val Polished = Brush.verticalGradient(0f to Color(0xFFFFF3EB), 0.22f to Color(0xFFF4D6C7), 0.5f to Color(0xFFE2B19E), 0.74f to Color(0xFFEDC8B6), 1f to Color(0xFFD6A08C))
    val Burnished = Brush.verticalGradient(0f to Color(0xFFF8E1D4), 0.3f to Color(0xFFEDCBB9), 0.62f to Color(0xFFE0B4A1), 1f to Color(0xFFE8C2AF))
    val Recess = Brush.verticalGradient(0f to Color(0xFFE2BBA8), 0.18f to Color(0xFFF0D5C6), 1f to Color(0xFFF8E5DA))
    val Rim = Brush.linearGradient(0f to Color(0xFFFFF8F3), 0.35f to Color(0xFFD9A592), 0.65f to Color(0xFFB47866), 1f to Color(0xFFF6D8C8))
    val Edge = Color(0xFF9A5E4C)
    val Shadow = Color(0xFF6E2F1A)
    val Lettering = Brush.verticalGradient(0f to Color(0xFF6A3426), 0.5f to Color(0xFF4A2218), 1f to Color(0xFF3E1B12))
    val Hero = Brush.verticalGradient(0.2f to Color(0xFFB8725E), 0.45f to Color(0xFF8A4A39), 0.6f to Color(0xFFC0806B), 0.85f to Color(0xFF7A3E2E))
    val Fill = Brush.horizontalGradient(listOf(Color(0xFF8A4A39), Color(0xFFB57460), Color(0xFFD9A08C)))

    /** Brushed grain, running vertically like the emblem's plate. */
    val grain: ShaderBrush by lazy {
        val w = 96
        val h = 256
        val random = java.util.Random(5)
        val columns = IntArray(w) { random.nextInt(256) }
        val pixels = IntArray(w * h) { i ->
            val v = (columns[i % w] + random.nextInt(40) - 20).coerceIn(0, 255)
            val alpha = 3 + random.nextInt(5)
            (alpha shl 24) or (if (v > 128) 0xFFFFFF else 0x6E3A2C)
        }
        ShaderBrush(BitmapShader(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }
}

enum class Stamp { PLATE, RAISED, PRESSED, RECESSED }

/** Draws one stamped rose-gold surface: ambient shadow, metal body, grain, bevel and specular trim. */
fun DrawScope.stamp(kind: Stamp, radius: Float, depth: Float = 1f, opaque: Boolean = false) {
    val r = CornerRadius(radius.coerceAtMost(size.minDimension / 2))
    fun inset(by: Float) = CornerRadius((r.x - by).coerceAtLeast(0f))
    if (kind != Stamp.RECESSED && depth > 0f) {
        val drop = (if (kind == Stamp.PLATE) 7.dp else 3.5.dp).toPx() * depth
        for (i in 4 downTo 1) {
            val grow = i * 1.1.dp.toPx()
            drawRoundRect(Metal.Shadow.copy(alpha = 0.07f), Offset(-grow * 0.6f, drop * i / 4f), Size(size.width + grow * 1.2f, size.height + grow * 0.4f), CornerRadius(r.x + grow * 0.5f))
        }
    }
    when (kind) {
        Stamp.PLATE -> drawRoundRect(Metal.Plate, cornerRadius = r, alpha = if (opaque) 1f else 0.93f)
        Stamp.RAISED -> drawRoundRect(Metal.Polished, cornerRadius = r)
        Stamp.PRESSED -> drawRoundRect(Metal.Burnished, cornerRadius = r)
        Stamp.RECESSED -> drawRoundRect(Metal.Recess, cornerRadius = r)
    }
    drawRoundRect(Metal.grain, cornerRadius = r, alpha = if (kind == Stamp.RECESSED) 0.5f else 1f)
    val trim = (if (kind == Stamp.PLATE) 3.dp else 1.8.dp).toPx()
    if (kind == Stamp.RECESSED) {
        drawRoundRect(Brush.verticalGradient(0f to Metal.Edge.copy(alpha = 0.35f), 0.25f to Color.Transparent), cornerRadius = r)
        drawRoundRect(Brush.verticalGradient(listOf(Metal.Edge, Rose.Specular)), Offset(trim / 2, trim / 2), Size(size.width - trim, size.height - trim), inset(trim / 2), style = Stroke(trim * 0.8f))
        return
    }
    // Outer edge, bright rim, then an inner bevel line.
    drawRoundRect(Metal.Edge.copy(alpha = 0.75f), cornerRadius = r, style = Stroke(1.dp.toPx()))
    drawRoundRect(Metal.Rim, Offset(trim / 2 + 0.6.dp.toPx(), trim / 2 + 0.6.dp.toPx()), Size(size.width - trim - 1.2.dp.toPx(), size.height - trim - 1.2.dp.toPx()), inset(trim / 2), style = Stroke(trim))
    val bevel = trim + 1.6.dp.toPx()
    if (size.minDimension > bevel * 3) {
        drawRoundRect(
            Brush.verticalGradient(0f to Rose.Specular.copy(alpha = 0.9f), 0.5f to Rose.Metal.copy(alpha = 0.35f), 1f to Metal.Edge.copy(alpha = 0.45f)),
            Offset(bevel, bevel), Size(size.width - bevel * 2, size.height - bevel * 2), inset(bevel), style = Stroke(1.dp.toPx()),
        )
    }
    if (kind == Stamp.RAISED) {
        drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.55f), 0.45f to Color.Transparent), Offset(bevel, bevel), Size(size.width - bevel * 2, size.height - bevel * 2), inset(bevel))
    }
}

/** A still stamped surface for rails, cards, panels and dialogs. */
@Composable
fun Modifier.stamped(kind: Stamp = Stamp.PLATE, corner: Dp = Metal.Corner, opaque: Boolean = false): Modifier {
    val solid = opaque || LocalPalette.current.highContrast
    return drawWithCache {
        val radius = corner.toPx()
        onDrawBehind { stamp(kind, radius, opaque = solid) }
    }
}

@Composable
fun SourceTheme(highContrast: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val palette = if (highContrast) contrast else standard
    val scheme = lightColorScheme(
        primary = Rose.Bronze, onPrimary = Rose.Specular, primaryContainer = Rose.Petal, onPrimaryContainer = Rose.Ink,
        secondary = Rose.Antique, onSecondary = Rose.Specular,
        background = Rose.Peach, onBackground = palette.ivory, surface = Rose.Blush, onSurface = palette.ivory,
        surfaceVariant = Rose.Petal, onSurfaceVariant = palette.sand, surfaceContainer = Rose.Blush, surfaceContainerHigh = Rose.Blush,
        outline = Rose.Antique, error = Rose.Alarm,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides palette, LocalReduceMotion provides reduceMotion, LocalContentColor provides palette.ivory, LocalTextStyle provides Type.Body.copy(color = palette.ivory),
            content = content,
        )
    }
}

/** The champagne-to-terracotta wallpaper with its sacred geometry. It never moves or changes between screens. */
@Composable
fun Wallpaper(content: @Composable BoxScope.() -> Unit) {
    val highContrast = LocalPalette.current.highContrast
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val image = ImageBitmap(w, h)
            CanvasDrawScope().draw(this, layoutDirection, Canvas(image), size) { drawWallpaper(highContrast) }
            onDrawBehind { drawImage(image) }
        },
        content = content,
    )
}
