package ai.sourcereader.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object DeepSunsetTokens {
    val obsidian = Color(0xFF120A18)
    val midnight = Color(0xFF17102A)
    val plum = Color(0xFF24112C)
    val amber = Color(0xFFB97A45)
    val gold = Color(0xFFE0B873)
    val champagne = Color(0xFFF2D999)
    val copper = Color(0xFF9D673A)
    val crimson = Color(0xFF8F314D)
    val magenta = Color(0xFF642B58)
}

val DeepSunsetColors = darkColorScheme(
    primary = DeepSunsetTokens.gold,
    onPrimary = DeepSunsetTokens.obsidian,
    primaryContainer = DeepSunsetTokens.copper,
    onPrimaryContainer = DeepSunsetTokens.champagne,
    secondary = DeepSunsetTokens.amber,
    onSecondary = DeepSunsetTokens.obsidian,
    tertiary = DeepSunsetTokens.magenta,
    background = DeepSunsetTokens.obsidian,
    onBackground = Color(0xFFF8F1DE),
    surface = DeepSunsetTokens.plum,
    onSurface = Color(0xFFF8F1DE),
    surfaceVariant = DeepSunsetTokens.midnight,
    outline = DeepSunsetTokens.copper,
)

@Composable
fun GoldButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DeepSunsetTokens.gold,
            contentColor = DeepSunsetTokens.obsidian,
        ),
    ) { androidx.compose.material3.Text(text) }
}

@Composable
fun GoldOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DeepSunsetTokens.copper),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = DeepSunsetTokens.champagne,
        ),
    ) { androidx.compose.material3.Text(text) }
}
