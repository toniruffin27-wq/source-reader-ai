package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The PIN stays on this device. It is the one the owner set, and it is not a paid gate. */
object AppLock {
    const val PIN = "0110"
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    fun submit() {
        if (pin == AppLock.PIN) onUnlock() else {
            wrong = true
            pin = ""
        }
    }
    SunsetBackdrop {
        Column(Modifier.fillMaxSize().padding(28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.app_emblem), null, Modifier.size(92.dp))
            Text("Source AI Reader", Modifier.padding(top = 10.dp), style = TextStyle(fontFamily = Type.Script, fontSize = 46.sp, brush = Metal.Hero), textAlign = TextAlign.Center)
            Column(
                Modifier.padding(top = 28.dp).widthIn(max = 420.dp).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xF2FFF8F2), Color(0xE6F3DCCB))), RoundedCornerShape(28.dp))
                    .border(1.5.dp, Metal.Rim, RoundedCornerShape(28.dp)).padding(horizontal = 26.dp, vertical = 24.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                Text("Enter your password", style = Type.Heading, color = Sunset.Ink)
                BasicTextField(
                    pin, { value -> pin = value.filter(Char::isDigit).take(4); wrong = false },
                    Modifier.fillMaxWidth().height(52.dp).background(Color(0x66E8C8B4), RoundedCornerShape(26.dp)).padding(horizontal = 22.dp, vertical = 14.dp)
                        .semantics { contentDescription = "Password" },
                    textStyle = Type.Heading.copy(color = Sunset.Ink, textAlign = TextAlign.Center, letterSpacing = 10.sp),
                    singleLine = true, cursorBrush = SolidColor(Sunset.Bronze), visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                if (wrong) Text("That password is not right.", style = Type.Small, color = Sunset.Alarm)
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫")).forEach { row ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        row.forEach { key ->
                            if (key.isEmpty()) Spacer(Modifier.weight(1f))
                            else GoldButton(key, {
                                pin = if (key == "⌫") pin.dropLast(1) else (pin + key).take(4)
                                wrong = false
                            }, Modifier.weight(1f), finish = Finish.BURNISHED, compact = true)
                        }
                    }
                }
                GoldButton("Unlock", ::submit, modifier = Modifier.fillMaxWidth(), enabled = pin.length == 4)
            }
            Text("Private on this device", Modifier.padding(top = 22.dp), style = Type.Subheading.copy(fontWeight = FontWeight.Medium), color = Sunset.Ink)
        }
    }
}
