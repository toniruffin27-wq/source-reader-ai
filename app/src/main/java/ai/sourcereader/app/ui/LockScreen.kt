package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.security.MessageDigest

/** Checks the four-digit PIN that opens the app on this device. */
object AppLock {
    const val LENGTH = 4
    private const val SALT = "source-ai-reader/lock"
    private const val DIGEST = "beaebb3161f8f78071733a6f85cebcfb3a6173c11d8ccfa05fd6fc8da3793863"

    fun accepts(pin: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest("$SALT:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(digest.toByteArray(), DIGEST.toByteArray())
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        if (AppLock.accepts(pin)) {
            keyboard?.hide()
            pin = ""
            onUnlock()
        } else {
            wrong = true
            pin = ""
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val short = maxHeight < 700.dp
        val emblem = if (short) 84.dp else 150.dp
        val lift = if (short) 16.dp else (maxHeight * 0.1f)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = lift),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.app_emblem), null, Modifier.size(emblem))
            Wordmark(Modifier.padding(top = 6.dp).widthIn(max = 520.dp).fillMaxWidth(), maxSize = if (short) 56f else 72f, centered = true)
            Column(
                Modifier.padding(top = if (short) 12.dp else 64.dp).widthIn(max = 440.dp).fillMaxWidth().stamped(Stamp.PLATE).padding(horizontal = 26.dp, vertical = 24.dp),
                Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally,
            ) {
                Text("Enter your password", style = Type.Heading.copy(fontWeight = FontWeight.Normal), color = Rose.Ink, textAlign = TextAlign.Center)
                BasicTextField(
                    pin, { value ->
                        pin = value.filter(Char::isDigit).take(AppLock.LENGTH)
                        if (pin.isNotEmpty()) wrong = false
                    },
                    Modifier.fillMaxWidth().height(58.dp).stamped(Stamp.RECESSED, 29.dp).semantics { contentDescription = "Password" },
                    textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                    singleLine = true, cursorBrush = SolidColor(Color.Transparent), visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                repeat(AppLock.LENGTH) { index ->
                                    if (index == pin.length && index > 0) Box(Modifier.width(1.5.dp).height(24.dp).background(Rose.Bronze))
                                    Box(Modifier.size(10.dp).background(if (index < pin.length) Rose.Bronze else Rose.Antique.copy(alpha = 0.55f), CircleShape))
                                }
                            }
                            Box(Modifier.size(1.dp)) { field() }
                        }
                    },
                )
                if (wrong) Text("That password is not right.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.Small, color = Rose.Alarm)
                GoldButton("UNLOCK", ::submit, Modifier.fillMaxWidth().heightIn(min = 58.dp), large = true)
            }
            Text("Private on this device", Modifier.padding(top = if (short) 14.dp else 80.dp), style = Type.Subheading.copy(fontWeight = FontWeight.Medium), color = Rose.Ink)
        }
    }
}
