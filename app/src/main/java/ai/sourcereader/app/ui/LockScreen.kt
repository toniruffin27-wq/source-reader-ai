package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.lock.LockPolicy
import ai.sourcereader.app.lock.LockResult
import ai.sourcereader.app.lock.LockStore
import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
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
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.delay

/** PIN entry. Attempts and lockout deadlines come from persistent storage, never from memory. */
@Composable
fun LockScreen(lock: LockStore, onUnlock: (legacyPin: Boolean) -> Unit) {
    val initial = remember { lock.state() }
    var pin by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    var lockoutUntil by remember { mutableLongStateOf(initial.lockoutUntil) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val remainingSeconds = ((lockoutUntil - now + 999) / 1000).coerceAtLeast(0)
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val biometricAvailable = remember(context, activity) {
        activity != null && BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun biometricUnlock() {
        if (activity == null || remainingSeconds > 0) return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (lock.unlockWithBiometrics()) {
                        keyboard?.hide()
                        pin = ""
                        notice = null
                        detail = null
                        onUnlock(false)
                    } else {
                        val left = ((lock.state().lockoutUntil - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(1)
                        lockoutUntil = lock.state().lockoutUntil
                        notice = "Too many tries. Try again in $left seconds."
                        detail = "This lock lasts after the app restarts."
                    }
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Source Reader AI")
                .setSubtitle("Use your device biometrics")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build(),
        )
    }

    LaunchedEffect(lockoutUntil) {
        while (true) {
            now = System.currentTimeMillis()
            if (now >= lockoutUntil) break
            delay(500)
        }
        if (notice?.startsWith("Too many tries") == true) {
            notice = null
            detail = null
        }
    }

    fun submit() {
        if (remainingSeconds > 0) return
        val decision = lock.unlock(pin)
        lockoutUntil = decision.state.lockoutUntil
        now = System.currentTimeMillis()
        when (decision.result) {
            LockResult.SUCCESS, LockResult.SUCCESS_LEGACY -> {
                keyboard?.hide()
                pin = ""
                notice = null
                detail = null
                onUnlock(decision.result == LockResult.SUCCESS_LEGACY)
            }
            LockResult.WRONG -> {
                pin = ""
                notice = "That password is not right."
                detail = "${decision.remainingTries} ${if (decision.remainingTries == 1) "try" else "tries"} left before a short lock."
            }
            LockResult.LOCKED -> {
                pin = ""
                notice = "Too many tries. Try again in ${remainingSeconds.coerceAtLeast(1)} seconds."
                detail = "This lock lasts after the app restarts."
            }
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
                        pin = value.filter(Char::isDigit).take(LockPolicy.MAX_DIGITS)
                        if (pin.isNotEmpty()) {
                            notice = null
                            detail = null
                        }
                    },
                    Modifier.fillMaxWidth().height(58.dp).stamped(Stamp.RECESSED, 29.dp).semantics { contentDescription = "Password" },
                    textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                    singleLine = true, cursorBrush = SolidColor(Color.Transparent), visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            val slots = maxOf(LockPolicy.MIN_DIGITS, pin.length)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                repeat(slots) { index ->
                                    if (index == pin.length && index > 0) Box(Modifier.width(1.5.dp).height(24.dp).background(Rose.Bronze))
                                    Box(Modifier.size(10.dp).background(if (index < pin.length) Rose.Bronze else Rose.Antique.copy(alpha = 0.55f), CircleShape))
                                }
                            }
                            Box(Modifier.size(1.dp)) { field() }
                        }
                    },
                )
                notice?.let { message ->
                    Text(
                        if (remainingSeconds > 0) "Too many tries. Try again in ${remainingSeconds.coerceAtLeast(1)} seconds." else message,
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.Small, color = Rose.Alarm, textAlign = TextAlign.Center,
                    )
                }
                detail?.let { message -> Text(message, style = Type.Small, color = Rose.Ink, textAlign = TextAlign.Center) }
                GoldButton(if (remainingSeconds > 0) "LOCKED FOR ${remainingSeconds}s" else "UNLOCK", ::submit, Modifier.fillMaxWidth().heightIn(min = 58.dp), large = true, enabled = remainingSeconds == 0L)
                if (biometricAvailable) {
                    GoldButton("USE BIOMETRICS", { biometricUnlock() }, Modifier.fillMaxWidth().heightIn(min = 58.dp), large = true, enabled = remainingSeconds == 0L)
                }
            }
            Text("Private on this device", Modifier.padding(top = if (short) 14.dp else 80.dp), style = Type.Subheading.copy(fontWeight = FontWeight.Medium), color = Rose.Ink)
        }
    }
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return null
}
