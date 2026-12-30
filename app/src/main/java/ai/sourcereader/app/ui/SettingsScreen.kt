package ai.sourcereader.app.ui

import ai.sourcereader.app.AppInfo
import ai.sourcereader.app.BuildConfig
import ai.sourcereader.app.R
import ai.sourcereader.app.ecosystem.EcoNotify
import ai.sourcereader.app.model.ProsodySettings
import ai.sourcereader.app.model.ReaderSettings
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(model: AppViewModel, breadth: Breadth) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { model.saveBackup(it) }
    val edge = if (breadth == Breadth.COMPACT) 12.dp else 24.dp
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(edge, 24.dp), Arrangement.spacedBy(20.dp)) {
        ScreenTitle("Settings", "Everything is unlocked. Nothing here needs an account.")
        val left: @Composable ColumnScope.() -> Unit = {
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { ReadingAppearance(model) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Cleaning(model, settings) }
        }
        val right: @Composable ColumnScope.() -> Unit = {
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Delivery(model, settings) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Storage(model, settings, onExport = { backup.launch("source-ai-reader-backup.json") }) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Research(model, settings) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { AppLockSettings(model) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { EcosystemSettings(model) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { About() }
        }
        if (breadth == Breadth.WIDE) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp), content = left)
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp), content = right)
        } else {
            left()
            right()
        }
    }
}

@Composable
private fun Delivery(model: AppViewModel, settings: ReaderSettings) {
    val prosody = settings.prosody
    fun change(edit: (ProsodySettings) -> ProsodySettings) = model.updateSettings { it.copy(prosody = edit(it.prosody)) }
    SectionTitle("Delivery", detail = "Applies to every voice and engine.")
    LabelledSlider("Pause after a sentence", prosody.sentencePauseMs.toFloat(), "${prosody.sentencePauseMs} ms", 0f..1500f, { value -> change { it.copy(sentencePauseMs = Math.round(value / 20) * 20) } })
    LabelledSlider("Pause after a paragraph", prosody.paragraphPauseMs.toFloat(), "${prosody.paragraphPauseMs} ms", 0f..2500f, { value -> change { it.copy(paragraphPauseMs = Math.round(value / 20) * 20) } })
    LabelledSlider("Pause around headings", prosody.headingPauseMs.toFloat(), "${prosody.headingPauseMs} ms", 0f..3000f, { value -> change { it.copy(headingPauseMs = Math.round(value / 50) * 50) } })
    LabelledSlider("Strength of emphasis", prosody.emphasis, "${(prosody.emphasis * 100).toInt()}%", 0f..1f, { value -> change { it.copy(emphasis = Math.round(value * 20) / 20f) } })
    ToggleRow("Even out cadence", "Brings fast and slow voices to a common pace.", prosody.normalizeCadence) { on -> change { it.copy(normalizeCadence = on) } }
    ToggleRow("Soften breaths", "Turns down audible intakes of breath.", prosody.softenBreaths) { on -> change { it.copy(softenBreaths = on) } }
    ToggleRow("Match loudness", "Keeps every speaker at the same level.", prosody.levelLoudness) { on -> change { it.copy(levelLoudness = on) } }
}

@Composable
private fun Cleaning(model: AppViewModel, settings: ReaderSettings) {
    SectionTitle("Cleaning", detail = "Headers, footers, page numbers, ads and menus are always removed on import.")
    ToggleRow("Read footnotes aloud", "Can be changed for each document.", settings.readFootnotes) { on -> model.updateSettings { it.copy(readFootnotes = on) } }
    ToggleRow("Skip citations", "Passes over [12] and (Smith, 2020). They stay on the page.", settings.skipCitations) { on -> model.updateSettings { it.copy(skipCitations = on) } }
    ToggleRow("Shorten web addresses", "Says the site name instead of the full link.", settings.shortenLinks) { on -> model.updateSettings { it.copy(shortenLinks = on) } }
    val cleanup = settings.cleanupModel
    ToggleRow("Second opinion from your own language model", "Optional. A model you run points out leftover page clutter. It can never rewrite text.", cleanup.enabled) { on -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(enabled = on)) } }
    if (cleanup.enabled) Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
        SavedField(cleanup.url, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(url = value.trim())) } }, "Address of a server with /v1/chat/completions", placeholder = "http://127.0.0.1:11434")
        SavedField(cleanup.model, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(model = value.trim())) } }, "Model name")
        SavedField(cleanup.token, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(token = value.trim())) } }, "Access token, if it needs one", secret = true)
    }
}

@Composable
private fun Storage(model: AppViewModel, settings: ReaderSettings, onExport: () -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    var used by remember { mutableLongStateOf(0L) }
    LaunchedEffect(refresh) { used = withContext(Dispatchers.IO) { model.cache.sizeBytes() } }
    SectionTitle("Saved audio", detail = "Sentences you have heard are kept so they play again instantly and offline.")
    Text("${used / 1_000_000} MB used, about ${clock(used / 48)} of speech", Modifier.padding(vertical = 8.dp))
    LabelledSlider("Space to use", settings.cacheLimitMb.toFloat(), if (settings.cacheLimitMb >= 1024) "%.1f GB".format(settings.cacheLimitMb / 1024f) else "${settings.cacheLimitMb} MB", 256f..8192f, { value -> model.updateSettings { it.copy(cacheLimitMb = Math.round(value / 256) * 256) } })
    GoldButton("Clear saved audio", {
        model.clearAudio()
        refresh++
    }, Modifier.padding(top = 8.dp), icon = R.drawable.ic_eraser, finish = Finish.BURNISHED, compact = true)
    SectionTitle("Before you uninstall", detail = "Android removes app data when you uninstall.", modifier = Modifier.padding(top = 18.dp))
    Text(AppInfo.UNINSTALL_NOTICE, Modifier.padding(vertical = 8.dp), style = Type.Small, color = LocalPalette.current.sand)
    GoldButton("Export library backup", onExport, Modifier.padding(top = 4.dp), icon = R.drawable.ic_export, finish = Finish.BURNISHED, compact = true)
}

@Composable
private fun AppLockSettings(model: AppViewModel) {
    val lockState = model.lock.state()
    var current by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableIntStateOf(0) }
    SectionTitle(
        "App lock",
        detail = if (lockState.hasCustomPin) "Your 6+ digit PIN protects the app. Failed tries and lockouts stay after restart." else "The default 4-digit PIN (0110) is still in use. Set a 6 to 12 digit PIN to upgrade it.",
    )
    if (lockState.lockoutUntil > System.currentTimeMillis()) {
        val seconds = ((lockState.lockoutUntil - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(1)
        Text("Locked for about $seconds more seconds. Restarting the app does not clear it.", Modifier.padding(top = 6.dp), style = Type.Small, color = Rose.Alarm)
    }
    GoldField(current, { current = it.filter(Char::isDigit).take(12) }, "Current PIN${if (lockState.hasCustomPin) "" else " (0110)"}", Modifier.padding(top = 8.dp), secret = true, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
    GoldField(fresh, { fresh = it.filter(Char::isDigit).take(12) }, "New PIN (6 to 12 digits)", Modifier.padding(top = 8.dp), secret = true, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
    GoldField(confirm, { confirm = it.filter(Char::isDigit).take(12) }, "Confirm new PIN", Modifier.padding(top = 8.dp), secret = true, keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
    message?.let { Text(it, Modifier.padding(top = 6.dp), style = Type.Small, color = Rose.Alarm) }
    if (saved > 0 && message == null) Text("PIN saved. The old 4-digit PIN no longer works.", Modifier.padding(top = 6.dp), style = Type.Small, color = Rose.Ink)
    FlowButtons {
        GoldButton("Set PIN", {
            val problem = model.changePin(current, fresh, confirm)
            message = problem
            if (problem == null) {
                current = ""; fresh = ""; confirm = ""; saved++
            }
        }, icon = R.drawable.ic_check, enabled = current.isNotBlank() && fresh.isNotBlank() && confirm.isNotBlank())
        GoldButton("Lock now", { model.unlocked = false }, icon = R.drawable.ic_close, finish = Finish.BURNISHED, compact = true)
    }
}

@Composable
private fun EcosystemSettings(model: AppViewModel) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var pat by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    SectionTitle("Ecosystem", detail = "Issue reports go to the Source Hub queue when you add a GitHub token.")
    Text(
        "Fine-grained token for only toniruffin27-wq/Source-Hub with Issues: read and write. It is stored encrypted by the Android Keystore, masked here and never logged. Leave it empty to keep reports on this tablet.",
        Modifier.padding(top = 6.dp), style = Type.Small, color = LocalPalette.current.sand,
    )
    Text(if (model.hasGithubPat) "A GitHub token is saved. Enter a new one to replace it, or save an empty field to remove it." else "No GitHub token is saved.", Modifier.padding(top = 4.dp), style = Type.Small, color = LocalPalette.current.sand)
    GoldField(pat, { pat = it.trim() }, "GitHub PAT (optional)", Modifier.padding(top = 8.dp), placeholder = if (model.hasGithubPat) "Saved — enter a new token to replace it" else "github_pat_...", secret = true)
    note?.let { Text(it, Modifier.padding(top = 6.dp), style = Type.Small, color = LocalPalette.current.sand) }
    FlowButtons {
        GoldButton("Save GitHub access", {
            if (model.saveGithubPat(pat)) {
                note = if (pat.isBlank()) "GitHub access removed. Reports stay local." else "Saved in the Android Keystore."
                pat = ""
            } else note = "Could not store the token securely."
        }, icon = R.drawable.ic_check, finish = Finish.BURNISHED, compact = true)
        GoldButton("Send saved reports", { model.flushIssues(); note = "Checked the issue outbox." }, icon = R.drawable.ic_pulse, finish = Finish.BURNISHED, compact = true)
    }
    Text(
        if (EcoNotify.hasPermission(context)) "Alerts are allowed on this tablet." else "Alerts are off. Allow notifications to hear about downloads, playback and issues. Reading still works if you say no.",
        Modifier.padding(top = 10.dp), style = Type.Small, color = LocalPalette.current.sand,
    )
    if (!EcoNotify.hasPermission(context)) GoldButton("Allow notifications", { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.padding(top = 6.dp), icon = R.drawable.ic_info, finish = Finish.BURNISHED, compact = true)
}

@Composable
private fun FlowButtons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), androidx.compose.ui.Alignment.CenterVertically) { content() }
}

@Composable
private fun Research(model: AppViewModel, settings: ReaderSettings) {
    SectionTitle("Research sources", detail = "Search works without keys. These two services give free keys that raise their shared limits.")
    SavedField(settings.openAlexKey, { value -> model.updateSettings { it.copy(openAlexKey = value.trim()) } }, "OpenAlex key (optional)", Modifier.padding(top = 10.dp), secret = true)
    SavedField(settings.semanticScholarKey, { value -> model.updateSettings { it.copy(semanticScholarKey = value.trim()) } }, "Semantic Scholar key (optional)", Modifier.padding(top = 10.dp), secret = true)
}

@Composable
private fun About() {
    SectionTitle("About")
    Text("Source AI Reader ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 6.dp))
    Text("English voices only. Studio Eight is built in; MUI, KAY and other English packs download on demand.", Modifier.padding(top = 4.dp), style = Type.Small, color = LocalPalette.current.sand)
    Text(
        "Your library, notes and audio stay on this tablet. The app connects only when you open a link, search, download a voice, or use a server you added.\n\n" +
            "Speech runs on sherpa-onnx with the open KittenTTS, Kokoro, Piper and Pocket TTS (Kyutai, CC BY 4.0) voices. MUI and KAY are cloned from recordings supplied by their creator. Type is set in Allura, Literata, Hanken Grotesk, Atkinson Hyperlegible and OpenDyslexic. Icons are from Phosphor.",
        Modifier.padding(top = 6.dp), style = Type.Small, color = LocalPalette.current.sand,
    )
}

/** Keeps what is being typed locally and saves alongside, so slow storage can never eat a keystroke. */
@Composable
private fun SavedField(initial: String, onSave: (String) -> Unit, label: String, modifier: Modifier = Modifier, placeholder: String = "", secret: Boolean = false) {
    var text by rememberSaveable { mutableStateOf(initial) }
    GoldField(text, {
        text = it
        onSave(it)
    }, label, modifier, placeholder, secret = secret)
}
