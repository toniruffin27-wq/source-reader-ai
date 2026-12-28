package ai.sourcereader.app.ui

import ai.sourcereader.app.BuildConfig
import ai.sourcereader.app.R
import ai.sourcereader.app.model.ProsodySettings
import ai.sourcereader.app.model.ReaderSettings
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(model: AppViewModel, breadth: Breadth) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val edge = if (breadth == Breadth.COMPACT) 12.dp else 24.dp
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(edge, 24.dp), Arrangement.spacedBy(20.dp)) {
        ScreenTitle("Settings", "Everything is unlocked. Nothing here needs an account.")
        val left: @Composable ColumnScope.() -> Unit = {
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { ReadingAppearance(model) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Cleaning(model, settings) }
        }
        val right: @Composable ColumnScope.() -> Unit = {
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Delivery(model, settings) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Storage(model, settings) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) { Research(model, settings) }
            GlassCard(Modifier.fillMaxWidth(), spacing = 9.dp) {
                SectionTitle("App lock", detail = "The app asks for your PIN when it opens and after a minute away.")
                GoldButton("Lock now", { model.unlocked = false }, Modifier.padding(top = 6.dp), icon = R.drawable.ic_close, finish = Finish.BURNISHED, compact = true)
            }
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
        SavedField(cleanup.url, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(url = value.trim())) } }, "Address of a server with /v1/chat/completions", placeholder = "http://192.168.1.20:11434")
        SavedField(cleanup.model, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(model = value.trim())) } }, "Model name")
        SavedField(cleanup.token, { value -> model.updateSettings { it.copy(cleanupModel = it.cleanupModel.copy(token = value.trim())) } }, "Access token, if it needs one", secret = true)
    }
}

@Composable
private fun Storage(model: AppViewModel, settings: ReaderSettings) {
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
