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
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Rose-gold colour tokens. Names stay, so every screen picks up the new metal. */
object Sunset {
    val Obsidian = Color(0xFFC47852)
    val Plum = Color(0xFFE7C2A4)
    val Indigo = Color(0xFFF3D7B8)
    val Wine = Color(0xFFB56A52)
    val Magenta = Color(0xFFC98478)
    val Crimson = Color(0xFFB56858)
    val Copper = Color(0xFFC4784A)
    val Ember = Color(0xFFD4895A)

    val Specular = Color(0xFFFFF8F2)
    val Champagne = Color(0xFFF6E0D0)
    val Gold = Color(0xFFC98978)
    val Antique = Color(0xFFA86B58)
    val Bronze = Color(0xFF7A4638)
    val Umber = Color(0xFF5A3028)

    val Ink = Color(0xFF4A241C)
    val Ivory = Color(0xFF4A241C)
    val Sand = Color(0xFF6E4034)
    val Alarm = Color(0xFF8C2E28)
}

@Immutable
data class Palette(val ivory: Color, val sand: Color, val glassTop: Color, val glassBottom: Color, val hairline: Color, val highContrast: Boolean)

private val standard = Palette(Sunset.Ink, Sunset.Sand, Color(0xCCF8E6D8), Color(0xB8E8C4AE), Color(0x99A86B58), false)
private val contrast = Palette(Color(0xFF2A120C), Color(0xFF3E221A), Color(0xF2FFF8F2), Color(0xF2F6E4D6), Color(0xFF6A382C), true)

val LocalPalette = staticCompositionLocalOf { standard }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Fixed weights rather than variable fonts, which older Android versions render at the wrong weight. */
object Type {
    val Gothic = FontFamily(Font(R.font.grenze_gotisch_600, FontWeight.SemiBold))
    val Script = FontFamily(Font(R.font.great_vibes, FontWeight.Normal))
    val Grotesk = FontFamily(
        Font(R.font.hanken_grotesk_400, FontWeight.Normal), Font(R.font.hanken_grotesk_500, FontWeight.Medium), Font(R.font.hanken_grotesk_600, FontWeight.SemiBold), Font(R.font.hanken_grotesk_700, FontWeight.Bold),
    )
    val Literata = FontFamily(Font(R.font.literata_400, FontWeight.Normal), Font(R.font.literata_600, FontWeight.SemiBold), Font(R.font.literata_italic_400, FontWeight.Normal, FontStyle.Italic))
    val Hyperlegible = FontFamily(Font(R.font.atkinson_hyperlegible_400, FontWeight.Normal), Font(R.font.atkinson_hyperlegible_600, FontWeight.SemiBold))
    val Dyslexic = FontFamily(Font(R.font.opendyslexic, FontWeight.Normal), Font(R.font.opendyslexic_bold, FontWeight.Bold))

    val Title = TextStyle(fontFamily = Script, fontWeight = FontWeight.Normal, fontSize = 52.sp, lineHeight = 58.sp)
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

/** Rose-gold metal, reused by text, surfaces and icons. */
object Metal {
    val Polished = Brush.verticalGradient(0f to Color(0xFFFFF6F0), 0.28f to Color(0xFFF0D0C0), 0.52f to Color(0xFFD4A090), 0.76f to Color(0xFFE8C0B0), 1f to Color(0xFFC48878))
    val Burnished = Brush.verticalGradient(0f to Color(0xFFE8C4B4), 0.45f to Color(0xFFD4A494), 0.72f to Color(0xFFC49080), 1f to Color(0xFFD8A898))
    val Rim = Brush.verticalGradient(0f to Color(0xFFFFF8F4), 0.42f to Color(0xFFC98978), 1f to Color(0xFF8A5044))
    val Lettering = Brush.verticalGradient(0f to Color(0xFF8A4E40), 0.45f to Color(0xFF6A342C), 1f to Color(0xFF4A241C))
    val Hero = Brush.verticalGradient(
        0.08f to Color(0xFFC98978), 0.42f to Color(0xFF8A4E42), 0.7f to Color(0xFFB56A58), 1f to Color(0xFF6E3A30),
    )
}

@Composable
fun SourceTheme(highContrast: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val palette = if (highContrast) contrast else standard
    val scheme = lightColorScheme(
        primary = Sunset.Bronze, onPrimary = Color(0xFFFFF8F2), primaryContainer = Sunset.Champagne, onPrimaryContainer = Sunset.Ink,
        secondary = Sunset.Antique, onSecondary = Color(0xFFFFF8F2),
        background = Color(0xFFF3D2B4), onBackground = palette.ivory, surface = Color(0xFFF6E0CC), onSurface = palette.ivory,
        surfaceVariant = Color(0xFFE8C8B0), onSurfaceVariant = palette.sand, outline = Sunset.Antique, error = Sunset.Alarm,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides palette, LocalReduceMotion provides reduceMotion, LocalContentColor provides palette.ivory, LocalTextStyle provides Type.Body.copy(color = palette.ivory),
            content = content,
        )
    }
}

/** Fine mineral dust. */
private val grain: ShaderBrush by lazy {
    val size = 128
    val random = java.util.Random(11)
    val pixels = IntArray(size * size) {
        val value = 160 + random.nextInt(70)
        (random.nextInt(18) shl 24) or (value shl 16) or ((value - 20).coerceAtLeast(0) shl 8) or (value - 40).coerceAtLeast(0)
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
}

/** Champagne at the top, copper at the bottom, with sacred geometry held still behind every screen. */
@Composable
fun SunsetBackdrop(glow: Float = 1f, content: @Composable BoxScope.() -> Unit) {
    val highContrast = LocalPalette.current.highContrast
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val sky = Brush.verticalGradient(
                0f to Color(0xFFF6E2C4), 0.28f to Color(0xFFF0D0B0), 0.58f to Color(0xFFE4B08C), 0.82f to Color(0xFFD4926C), 1f to Color(0xFFC47852),
            )
            val ink = Color(0xFFB56A48).copy(alpha = if (highContrast) 0.18f else 0.34f)
            onDrawBehind {
                if (highContrast) {
                    drawRect(Color(0xFFFFF8F2))
                } else {
                    drawRect(sky)
                    drawRect(grain, blendMode = BlendMode.Multiply, alpha = 0.22f)
                }
                val step = min(size.width, size.height) * 0.085f
                drawGeometry(ink, step)
            }
        },
        content = content,
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGeometry(ink: Color, step: Float) {
    val stroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
    fun circle(cx: Float, cy: Float, r: Float) = drawCircle(ink, r, Offset(cx, cy), style = stroke)
    fun flower(cx: Float, cy: Float, r: Float) {
        circle(cx, cy, r)
        for (i in 0 until 6) {
            val a = Math.toRadians(i * 60.0)
            circle(cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat(), r)
        }
    }
    fun hex(cx: Float, cy: Float, r: Float) {
        val path = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians(60.0 * i - 30.0)
            val x = cx + (cos(a) * r).toFloat()
            val y = cy + (sin(a) * r).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, ink, style = stroke)
    }
    fun star(cx: Float, cy: Float, r: Float) {
        val path = Path()
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90.0)
            val radius = if (i % 2 == 0) r else r * 0.46f
            val x = cx + (cos(a) * radius).toFloat()
            val y = cy + (sin(a) * radius).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, ink, style = stroke)
    }
    fun cube(cx: Float, cy: Float, r: Float) {
        val pts = listOf(
            Offset(cx, cy - r), Offset(cx + r * 0.86f, cy - r * 0.4f), Offset(cx + r * 0.86f, cy + r * 0.5f),
            Offset(cx, cy + r), Offset(cx - r * 0.86f, cy + r * 0.5f), Offset(cx - r * 0.86f, cy - r * 0.4f),
        )
        for (i in pts.indices) drawLine(ink, pts[i], pts[(i + 1) % pts.size], strokeWidth = stroke.width)
        drawLine(ink, pts[0], Offset(cx, cy), strokeWidth = stroke.width)
        drawLine(ink, pts[2], Offset(cx, cy), strokeWidth = stroke.width)
        drawLine(ink, pts[4], Offset(cx, cy), strokeWidth = stroke.width)
    }
    flower(size.width * 0.16f, size.height * 0.16f, step)
    flower(size.width * 0.50f, size.height * 0.08f, step * 0.72f)
    hex(size.width * 0.88f, size.height * 0.14f, step * 1.15f)
    flower(size.width * 0.50f, size.height * 0.52f, step * 1.55f)
    star(size.width * 0.14f, size.height * 0.86f, step * 1.05f)
    cube(size.width * 0.86f, size.height * 0.84f, step * 1.2f)
    // Quiet lattice so the field stays continuous without covering the figures.
    var y = step
    while (y < size.height) {
        var x = step
        while (x < size.width) {
            drawLine(ink.copy(alpha = ink.alpha * 0.35f), Offset(x, y), Offset(x + step * 0.5f, y + step * 0.28f), strokeWidth = 0.7.dp.toPx())
            x += step * 1.7f
        }
        y += step * 1.7f
    }
}
