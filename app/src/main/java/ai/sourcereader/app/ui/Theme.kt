package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.ReadingFont
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Deep Sunset Gold colour tokens. */
object Sunset {
    val Obsidian = Color(0xFF0D0613)
    val Plum = Color(0xFF1D0C26)
    val Indigo = Color(0xFF14112F)
    val Wine = Color(0xFF43142F)
    val Magenta = Color(0xFF7B2A5C)
    val Crimson = Color(0xFF9B3237)
    val Copper = Color(0xFFC0592F)
    val Ember = Color(0xFFE38A3C)

    val Specular = Color(0xFFFFFAE6)
    val Champagne = Color(0xFFF6DFA6)
    val Gold = Color(0xFFDDAE55)
    val Antique = Color(0xFFB27D33)
    val Bronze = Color(0xFF7D4E20)
    val Umber = Color(0xFF4A2A10)

    val Ink = Color(0xFF291104)
    val Ivory = Color(0xFFF9EFDD)
    val Sand = Color(0xFFD3BDA2)
    val Alarm = Color(0xFFFFB49A)
}

@Immutable
data class Palette(val ivory: Color, val sand: Color, val glassTop: Color, val glassBottom: Color, val hairline: Color, val highContrast: Boolean)

private val standard = Palette(Sunset.Ivory, Sunset.Sand, Color(0x4D5A2A55), Color(0x73170B22), Color(0x66DDAE55), false)
private val contrast = Palette(Color.White, Color(0xFFF1E4CF), Color(0xF2140A1A), Color(0xF20A0510), Color(0xFFF6DFA6), true)

val LocalPalette = staticCompositionLocalOf { standard }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Fixed weights rather than variable fonts, which older Android versions render at the wrong weight. */
object Type {
    val Gothic = FontFamily(Font(R.font.grenze_gotisch_600, FontWeight.SemiBold))
    val Grotesk = FontFamily(
        Font(R.font.hanken_grotesk_400, FontWeight.Normal), Font(R.font.hanken_grotesk_500, FontWeight.Medium), Font(R.font.hanken_grotesk_600, FontWeight.SemiBold), Font(R.font.hanken_grotesk_700, FontWeight.Bold),
    )
    val Literata = FontFamily(Font(R.font.literata_400, FontWeight.Normal), Font(R.font.literata_600, FontWeight.SemiBold), Font(R.font.literata_italic_400, FontWeight.Normal, FontStyle.Italic))
    val Hyperlegible = FontFamily(Font(R.font.atkinson_hyperlegible_400, FontWeight.Normal), Font(R.font.atkinson_hyperlegible_600, FontWeight.SemiBold))
    val Dyslexic = FontFamily(Font(R.font.opendyslexic, FontWeight.Normal), Font(R.font.opendyslexic_bold, FontWeight.Bold))

    val Title = TextStyle(fontFamily = Gothic, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 44.sp)
    val Heading = TextStyle(fontFamily = Literata, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp)
    val Subheading = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    val Body = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val Small = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val Control = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp)

    fun reading(font: ReadingFont) = when (font) {
        ReadingFont.LITERATA -> TextStyle(fontFamily = Literata)
        ReadingFont.GROTESK -> TextStyle(fontFamily = Grotesk)
        ReadingFont.HYPERLEGIBLE -> TextStyle(fontFamily = Hyperlegible, letterSpacing = 0.01.em)
        ReadingFont.DYSLEXIC -> TextStyle(fontFamily = Dyslexic, letterSpacing = 0.02.em)
    }
}

/** Metal gradients, reused by text, surfaces and icons. */
object Metal {
    val Polished = Brush.verticalGradient(0f to Color(0xFFFFF4CF), 0.32f to Color(0xFFF1CF86), 0.56f to Color(0xFFD29F48), 0.78f to Color(0xFFDDB161), 1f to Color(0xFFC08C3C))
    val Burnished = Brush.verticalGradient(0f to Color(0xFF9A6A31), 0.45f to Color(0xFF7C5023), 0.7f to Color(0xFF66401B), 1f to Color(0xFF7A4F24))
    val Rim = Brush.verticalGradient(0f to Color(0xFFFFF9E4), 0.4f to Color(0xFFD8A750), 1f to Color(0xFF6A4119))
    val Lettering = Brush.verticalGradient(0f to Color(0xFFFFF7DA), 0.45f to Color(0xFFF3D592), 1f to Color(0xFFD6A34C))
    val Hero = Brush.verticalGradient(
        0.14f to Color(0xFFFFFBE9), 0.3f to Color(0xFFF9E3A9), 0.44f to Color(0xFFDDAC55), 0.51f to Color(0xFFA06E2E), 0.55f to Color(0xFFEBCB80), 0.7f to Color(0xFFD9A54D), 0.88f to Color(0xFF9A6528),
    )
}

@Composable
fun SourceTheme(highContrast: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val palette = if (highContrast) contrast else standard
    val scheme = darkColorScheme(
        primary = Sunset.Gold, onPrimary = Sunset.Ink, primaryContainer = Sunset.Bronze, onPrimaryContainer = Sunset.Champagne, secondary = Sunset.Antique, onSecondary = Sunset.Ink,
        background = Sunset.Obsidian, onBackground = palette.ivory, surface = Sunset.Plum, onSurface = palette.ivory, surfaceVariant = Sunset.Indigo, onSurfaceVariant = palette.sand,
        surfaceContainer = Color(0xFF27122F), surfaceContainerHigh = Color(0xFF2D1636), outline = Sunset.Antique, error = Sunset.Alarm,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides palette, LocalReduceMotion provides reduceMotion, LocalContentColor provides palette.ivory, LocalTextStyle provides Type.Body.copy(color = palette.ivory),
            content = content,
        )
    }
}

/** Fine monochrome noise. Eight-bit displays band badly in dark gradients without it. */
private val grain: ShaderBrush by lazy {
    val size = 128
    val random = java.util.Random(7)
    val pixels = IntArray(size * size) {
        val value = random.nextInt(256)
        (random.nextInt(11) shl 24) or (value shl 16) or (value shl 8) or value
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
}

/** The evening sky behind every screen. [glow] lowers the sun for reading views. */
@Composable
fun SunsetBackdrop(glow: Float = 1f, content: @Composable BoxScope.() -> Unit) {
    val highContrast = LocalPalette.current.highContrast
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val sky = Brush.verticalGradient(
                0f to Sunset.Obsidian, 0.3f to Sunset.Indigo, 0.55f to Color(0xFF24102F), 0.78f to Sunset.Wine, 0.93f to Color(0xFF6E2432), 1f to Color(0xFF8E3D2B),
            )
            val sun = Offset(size.width * 0.78f, size.height * 1.04f)
            val halo = Brush.radialGradient(
                0f to Sunset.Ember.copy(alpha = 0.62f * glow), 0.18f to Sunset.Copper.copy(alpha = 0.42f * glow), 0.45f to Sunset.Magenta.copy(alpha = 0.24f * glow), 1f to Color.Transparent,
                center = sun, radius = size.maxDimension * 0.62f,
            )
            val dusk = Brush.radialGradient(0f to Sunset.Magenta.copy(alpha = 0.26f), 1f to Color.Transparent, center = Offset(size.width * 0.08f, size.height * 0.62f), radius = size.maxDimension * 0.5f)
            val veil = Brush.verticalGradient(0f to Sunset.Obsidian.copy(alpha = 0.78f * (1 - glow) + 0.08f), 1f to Sunset.Obsidian.copy(alpha = 0.72f * (1 - glow)))
            onDrawBehind {
                if (highContrast) {
                    drawRect(Color(0xFF060309))
                    return@onDrawBehind
                }
                drawRect(sky)
                drawRect(dusk)
                drawRect(halo)
                for (i in 0 until 5) {
                    val y = size.height * (0.86f + i * 0.032f)
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 0.62f + i * 0.04f to Sunset.Ember.copy(alpha = (0.16f - i * 0.022f) * glow), 1f to Color.Transparent),
                        Offset(0f, y), Size(size.width, (1.2f + i * 1.6f).dp.toPx()),
                    )
                }
                drawRect(veil)
                drawRect(grain, blendMode = BlendMode.Overlay)
                drawRect(grain, alpha = 0.5f)
            }
        },
        content = content,
    )
}
