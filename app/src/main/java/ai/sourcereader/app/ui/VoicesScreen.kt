package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.EndpointProtocol
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.SpeechEndpoint
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone
import ai.sourcereader.app.playback.AuditionPlayer
import ai.sourcereader.app.playback.AuditionState
import ai.sourcereader.app.voice.DeviceVoiceProvider
import ai.sourcereader.app.voice.EndpointVoiceProvider
import ai.sourcereader.app.voice.NeuralVoiceProvider
import ai.sourcereader.app.voice.PackState
import ai.sourcereader.app.voice.SignatureVoices
import ai.sourcereader.app.voice.VoiceDesigner
import ai.sourcereader.app.voice.VoicePack
import ai.sourcereader.app.voice.VoicePacks
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

private enum class VoiceTab(val label: String) { CATALOGUE("Catalogue"), DESIGN("Voice design"), ENGINES("Engines") }

fun describe(voice: VoiceProfile): String = listOf(
    if (voice.isDesigned) "Your design" else voice.accent.ifBlank { Locale.forLanguageTag(voice.language).displayLanguage }, voice.timbre, voice.pace, voice.emotionalRange,
).filter(String::isNotBlank).joinToString(" · ")

@Composable
fun AuditionButton(voice: VoiceProfile, audition: AuditionState, onToggle: () -> Unit) {
    val active = audition.voiceId == voice.id
    Box(contentAlignment = Alignment.Center) {
        GoldIconButton(if (active && !audition.preparing) R.drawable.ic_stop else R.drawable.ic_play, if (active) "Stop ${voice.name}" else "Hear ${voice.name}", onToggle, size = 44.dp, finish = if (active) Finish.POLISHED else Finish.BURNISHED, round = true)
        if (active && audition.preparing) CircularProgressIndicator(Modifier.size(50.dp), Rose.Bronze, 2.dp)
    }
}

@Composable
fun VoicesScreen(model: AppViewModel, breadth: Breadth) {
    var tab by rememberSaveable { mutableStateOf(VoiceTab.CATALOGUE) }
    var editing by remember { mutableStateOf<VoiceProfile?>(null) }
    val edge = if (breadth == Breadth.COMPACT) 12.dp else 24.dp
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Column(Modifier.padding(horizontal = edge), Arrangement.spacedBy(16.dp)) {
            ScreenTitle("Voices", "Every voice is free, and the ones you install speak without a connection.")
            GoldSegments(VoiceTab.entries.map { it to it.label }, tab, {
                tab = it
                model.auditions.stop()
            })
        }
        when (tab) {
            VoiceTab.CATALOGUE -> Catalogue(model, PaddingValues(edge, 18.dp)) {
                editing = it
                tab = VoiceTab.DESIGN
            }
            VoiceTab.DESIGN -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(edge, 18.dp)) { DesignStudio(model, editing, breadth) { editing = null } }
            VoiceTab.ENGINES -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(edge, 18.dp), Arrangement.spacedBy(16.dp)) { Engines(model) }
        }
    }
}

@Composable
private fun Catalogue(model: AppViewModel, padding: PaddingValues, onEdit: (VoiceProfile) -> Unit) {
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val audition by model.auditions.state.collectAsStateWithLifecycle()
    val packStates by model.packs.states.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var register by rememberSaveable { mutableStateOf<Register?>(null) }
    var pace by rememberSaveable { mutableStateOf<String?>(null) }
    var range by rememberSaveable { mutableStateOf<String?>(null) }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var readyOnly by rememberSaveable { mutableStateOf(false) }
    var favorites by rememberSaveable { mutableStateOf(false) }
    val terms = query.lowercase().split(' ').filter(String::isNotBlank)
    fun languageName(voice: VoiceProfile) = Locale.forLanguageTag(voice.language).displayLanguage
    val shown = catalog.filter { voice ->
        terms.all { it in voice.searchText || it in languageName(voice).lowercase() } && (register == null || voice.register == register) && (pace == null || voice.pace == pace) &&
            (range == null || voice.emotionalRange == range) && (language == null || languageName(voice) == language) && (!readyOnly || voice.installed) && (!favorites || voice.id in settings.favoriteVoices)
    }.sortedBy { if (it.id == settings.narratorId) 0 else if (it.isDesigned) 1 else if (it.installed && it.providerId == NeuralVoiceProvider.ID) 2 else if (!it.installed) 3 else 4 }
    val signature = SignatureVoices.ids.mapNotNull { id -> catalog.firstOrNull { it.id == id } }
    val others = shown.filter { it.id !in SignatureVoices.ids }

    LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.fillMaxSize(), contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) { SectionTitle("Signature narrators", detail = "MUI and ZAY are cloned on this device and work offline.") } }
        items(signature, key = { it.id }) { voice ->
            VoiceCard(voice, voice.id == settings.narratorId, voice.id in settings.favoriteVoices, audition, null, null, model, onEdit)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            GlassCard(Modifier.fillMaxWidth().padding(top = 10.dp), padding = 16.dp, spacing = 12.dp) {
                SectionTitle("All voices")
                GoldField(query, { query = it }, "Search by accent, timbre, pace, language or range", Modifier.widthIn(max = 620.dp), "deep British storyteller")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoldChip("Ready to use", readyOnly, { readyOnly = !readyOnly }, icon = R.drawable.ic_check)
                    GoldChip("Favourites", favorites, { favorites = !favorites }, icon = R.drawable.ic_bookmark)
                    GoldChip("Feminine", register == Register.FEMININE, { register = if (register == Register.FEMININE) null else Register.FEMININE })
                    GoldChip("Masculine", register == Register.MASCULINE, { register = if (register == Register.MASCULINE) null else Register.MASCULINE })
                    listOf("Unhurried", "Measured", "Conversational", "Brisk").forEach { GoldChip(it, pace == it, { pace = if (pace == it) null else it }) }
                    listOf("Expressive", "Balanced", "Even").forEach { GoldChip(it, range == it, { range = if (range == it) null else it }) }
                    catalog.map(::languageName).distinct().sorted().take(16).forEach { GoldChip(it, language == it, { language = if (language == it) null else it }) }
                }
                Text("${others.size} voices", style = Type.Small, color = LocalPalette.current.ivory)
                audition.problem?.let { Text(it, color = Rose.Alarm) }
            }
        }
        items(others, key = { it.id }) { voice ->
            val pack = VoicePacks.find(voice.packId)
            VoiceCard(voice, voice.id == settings.narratorId, voice.id in settings.favoriteVoices, audition, pack, packStates[voice.packId], model, onEdit)
        }
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyNote("No voice matches all of that", "Remove a filter, or describe the voice you want under Voice design.") }
        item(span = { GridItemSpan(maxLineSpan) }) { GlassCard(Modifier.fillMaxWidth().padding(top = 10.dp), padding = 14.dp) { SectionTitle("Voice packs", detail = "Open-weight models, downloaded once from their public release page.") } }
        items(VoicePacks.all, key = { "pack-${it.id}" }) { PackCard(it, packStates[it.id] ?: PackState.Available, model) }
    }
}

@Composable
private fun VoiceCard(voice: VoiceProfile, narrating: Boolean, favorite: Boolean, audition: AuditionState, pack: VoicePack?, state: PackState?, model: AppViewModel, onEdit: (VoiceProfile) -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    GlassCard(Modifier.fillMaxWidth(), corner = 22.dp, padding = 15.dp) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            AuditionButton(voice, audition) { model.auditions.toggle(voice, settings.prosody) }
            Column(Modifier.weight(1f)) {
                Text(voice.name, style = Type.Heading.copy(fontSize = Type.Heading.fontSize * 0.92f))
                Text(describe(voice), style = Type.Small, color = LocalPalette.current.sand, minLines = 2)
                if (pack != null && !voice.installed) Text("Licence: ${pack.license}", style = Type.Small, color = LocalPalette.current.sand)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            when {
                narrating -> StatusLabel("Your narrator")
                voice.installed -> GoldButton("Make narrator", { model.chooseNarrator(voice, null) }, finish = Finish.BURNISHED, compact = true)
                state is PackState.Working -> GoldButton("Downloading ${(state.progress * 100).toInt()}%", { pack?.let(model::cancelPack) }, icon = R.drawable.ic_close, finish = Finish.BURNISHED, compact = true)
                pack != null -> GoldButton("Get · ${pack.sizeMb} MB", { model.installPack(pack) }, icon = R.drawable.ic_download, compact = true)
            }
            Box(Modifier.weight(1f))
            if (voice.isDesigned) {
                GoldIconButton(R.drawable.ic_edit, "Edit ${voice.name}", { onEdit(voice) }, size = 38.dp)
                GoldIconButton(R.drawable.ic_trash, "Delete ${voice.name}", { model.deleteDesign(voice) }, size = 38.dp)
            }
            GoldIconButton(R.drawable.ic_bookmark, if (favorite) "Remove ${voice.name} from favourites" else "Add ${voice.name} to favourites", { model.toggleFavorite(voice) }, size = 38.dp, finish = if (favorite) Finish.POLISHED else Finish.BURNISHED, selected = favorite)
        }
    }
}

@Composable
private fun PackCard(pack: VoicePack, state: PackState, model: AppViewModel) {
    GlassCard(Modifier.fillMaxWidth(), corner = 22.dp, padding = 15.dp) {
        Text(pack.title, style = Type.Subheading)
        Text("${pack.summary} · ${pack.sizeMb} MB", style = Type.Small, color = LocalPalette.current.sand, minLines = 2)
        Text("Licence: ${pack.license}", style = Type.Small, color = LocalPalette.current.sand)
        Box(Modifier.padding(top = 10.dp)) {
            when (state) {
                PackState.Installed -> if (pack.bundled) StatusLabel("Built in") else GoldButton("Remove", { model.removePack(pack) }, icon = R.drawable.ic_trash, finish = Finish.BURNISHED, compact = true)
                PackState.Available -> GoldButton(if (pack.bundled) "Unpack" else "Download", { model.installPack(pack) }, icon = R.drawable.ic_download, compact = true)
                is PackState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.message, color = Rose.Alarm, style = Type.Small)
                    GoldButton("Try again", { model.installPack(pack) }, icon = R.drawable.ic_download, compact = true)
                }
                is PackState.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoldProgress(state.progress, if (state.unpacking) "Unpacked" else "Downloaded", Modifier.fillMaxWidth(), 9.dp)
                    if (!pack.bundled) GoldButton("Cancel", { model.cancelPack(pack) }, finish = Finish.BURNISHED, compact = true)
                }
            }
        }
    }
}

@Composable
private fun DesignStudio(model: AppViewModel, editing: VoiceProfile?, breadth: Breadth, onDone: () -> Unit) {
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val audition by model.auditions.state.collectAsStateWithLifecycle()
    val initialBase = editing?.baseVoiceId ?: settings.narratorId.takeIf { id -> catalog.any { it.id == id && !it.isDesigned } } ?: ai.sourcereader.app.model.ReaderSettings.DEFAULT_NARRATOR
    var prompt by rememberSaveable(editing?.id) { mutableStateOf(editing?.prompt.orEmpty()) }
    var name by rememberSaveable(editing?.id) { mutableStateOf(editing?.name.orEmpty()) }
    var baseId by rememberSaveable(editing?.id) { mutableStateOf(initialBase) }
    var tone by remember(editing?.id) { mutableStateOf(editing?.tone ?: VoiceTone()) }
    var understood by remember(editing?.id) { mutableStateOf<List<String>?>(null) }
    var line by rememberSaveable { mutableStateOf(AuditionPlayer.SAMPLE) }
    var choosingBase by rememberSaveable { mutableStateOf(false) }
    val base = catalog.firstOrNull { it.id == baseId }

    fun profile(id: String) = VoiceProfile(
        id = id, providerId = "designed", name = name.trim().ifBlank { "My narrator" }, language = base?.language ?: "en-US", accent = base?.accent.orEmpty(), register = base?.register ?: Register.NEUTRAL,
        timbre = base?.timbre.orEmpty(), pace = if (tone.rate < 0.93f) "Unhurried" else if (tone.rate > 1.07f) "Brisk" else base?.pace.orEmpty(), emotionalRange = base?.emotionalRange.orEmpty(), description = prompt.take(120),
        offline = base?.offline ?: true, installed = base?.installed ?: false, wordsPerMinute = base?.wordsPerMinute ?: 165, baseVoiceId = baseId, tone = tone, prompt = prompt,
    )

    fun shape() {
        val design = VoiceDesigner.design(prompt, catalog)
        tone = design.tone
        design.base?.let { baseId = it.id }
        understood = design.understood
    }

    val describeCard: @Composable (Modifier) -> Unit = { modifier ->
        GlassCard(modifier) {
            SectionTitle(if (editing == null) "Describe a narrator" else "Edit ${editing.name}", detail = "Warmth, cadence, register, age, accent, and the room they are sitting in.")
            GoldField(prompt, { prompt = it.take(500) }, "Description", Modifier.padding(top = 12.dp), "A warm, unhurried older man reading by the fire in a small wooden room", singleLine = false, minHeight = 104.dp)
            FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                listOf("warm", "hushed and close", "measured", "very bright", "deep", "slightly dramatic", "in a stone cathedral", "formal", "British", "older woman").forEach { idea ->
                    GoldChip(idea, false, { prompt = (prompt.trim().trimEnd(',') + if (prompt.isBlank()) idea else ", $idea").take(500) })
                }
            }
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                GoldButton("Shape the voice", ::shape, icon = R.drawable.ic_sparkle, enabled = prompt.isNotBlank())
                if (editing != null) GoldButton("New voice", onDone, finish = Finish.BURNISHED)
            }
            understood?.let { found ->
                Text(
                    if (found.isEmpty()) "None of those words change the sound yet. Try warmth, pace, age, accent or a room." else "Heard: ${found.joinToString(", ")}. Adjust anything by hand.",
                    Modifier.padding(top = 12.dp), color = if (found.isEmpty()) Rose.Alarm else Rose.Bronze,
                )
            }
        }
    }
    val tuneCard: @Composable (Modifier) -> Unit = { modifier ->
        GlassCard(modifier) {
            SettingRow("Starts from ${base?.name ?: "no voice"}", base?.let(::describe) ?: "Choose an installed voice.") { GoldButton("Change", { choosingBase = true }, finish = Finish.BURNISHED, compact = true) }
            LabelledSlider("Pace", tone.rate, speedLabel(tone.rate), 0.7f..1.35f, { tone = tone.copy(rate = Math.round(it * 50) / 50f) })
            LabelledSlider("Pitch", tone.pitchSemitones, "%+.1f semitones".format(tone.pitchSemitones), -4f..4f, { tone = tone.copy(pitchSemitones = Math.round(it * 5) / 5f) })
            LabelledSlider("Warmth", tone.warmth, percent(tone.warmth), -1f..1f, { tone = tone.copy(warmth = it) })
            LabelledSlider("Brightness", tone.brightness, percent(tone.brightness), -1f..1f, { tone = tone.copy(brightness = it) })
            LabelledSlider("Closeness", tone.intimacy, percent(tone.intimacy), 0f..1f, { tone = tone.copy(intimacy = it) })
            LabelledSlider("Room", tone.room, if (tone.room < 0.03f) "None" else percent(tone.room), 0f..1f, { tone = tone.copy(room = it) })
            LabelledSlider("Pauses", tone.pauseScale, speedLabel(tone.pauseScale), 0.5f..2f, { tone = tone.copy(pauseScale = Math.round(it * 20) / 20f) })
            GoldField(line, { line = it.take(240) }, "Line to try", Modifier.padding(top = 6.dp))
            GoldField(name, { name = it.take(32) }, "Name", Modifier.padding(top = 12.dp), "My narrator")
            audition.problem?.let { Text(it, Modifier.padding(top = 8.dp), color = Rose.Alarm, style = Type.Small) }
            FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                val busy = audition.voiceId == "designed:preview"
                GoldButton(if (busy && audition.preparing) "Preparing…" else if (busy) "Stop" else "Hear it", { model.auditions.toggle(profile("designed:preview"), settings.prosody, line.ifBlank { AuditionPlayer.SAMPLE }) }, icon = if (busy) R.drawable.ic_stop else R.drawable.ic_play, enabled = base?.installed == true)
                GoldButton("Save voice", {
                    model.saveDesign(profile(editing?.id ?: "designed:${UUID.randomUUID()}"))
                    onDone()
                }, icon = R.drawable.ic_save, finish = Finish.BURNISHED, enabled = base?.installed == true)
            }
        }
    }
    if (breadth == Breadth.WIDE) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
        describeCard(Modifier.weight(1f))
        tuneCard(Modifier.weight(1f))
    } else Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        describeCard(Modifier.fillMaxWidth())
        tuneCard(Modifier.fillMaxWidth())
    }
    if (choosingBase) VoicePicker(model, "Start from which voice?", baseId, { choosingBase = false }) {
        baseId = it.baseVoiceId ?: it.id
        choosingBase = false
    }
}

private fun percent(value: Float) = "%+d%%".format((value * 100).toInt())

@Composable
private fun Engines(model: AppViewModel) {
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val problems by model.router.problems.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<SpeechEndpoint?>(null) }
    GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) { SectionTitle("Where speech comes from", detail = "If an engine fails mid-document, an offline voice carries on in its place.") }

    @Composable
    fun Engine(title: String, detail: String, id: String, actions: @Composable () -> Unit = {}) {
        GlassCard(Modifier.fillMaxWidth(), corner = 22.dp, padding = 16.dp) {
            SettingRow(title, detail) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() } }
            val count = catalog.count { it.providerId == id && it.installed }
            Text(problems[id] ?: "$count ${if (count == 1) "voice" else "voices"} ready", style = Type.Small, color = if (id in problems) Rose.Alarm else Rose.Bronze)
        }
    }
    Engine("Neural voices on this tablet", "Open-weight models. No connection, nothing leaves the device.", NeuralVoiceProvider.ID)
    Engine("The tablet's own voices", "Whatever speech engine your system has installed.", DeviceVoiceProvider.ID)
    settings.endpoints.forEach { endpoint ->
        Engine(endpoint.name, "${endpoint.protocol.label} · ${endpoint.url}", EndpointVoiceProvider.PREFIX + endpoint.id) {
            GoldIconButton(R.drawable.ic_undo, "Refresh ${endpoint.name}", { scope.launch { model.router.refresh(EndpointVoiceProvider.PREFIX + endpoint.id) } }, size = 40.dp)
            GoldIconButton(R.drawable.ic_edit, "Edit ${endpoint.name}", { editing = endpoint }, size = 40.dp)
            GoldIconButton(R.drawable.ic_trash, "Remove ${endpoint.name}", { model.removeEndpoint(endpoint) }, size = 40.dp)
        }
    }
    GlassCard(Modifier.fillMaxWidth(), corner = 22.dp, padding = 16.dp) {
        Text("Your own voice server", style = Type.Subheading)
        Text("Run a larger open model on a computer at home and use its voices here. Text is sent only to the address you enter.", style = Type.Small, color = LocalPalette.current.sand)
        GoldButton("Add a server", { editing = SpeechEndpoint(UUID.randomUUID().toString().take(8), "", "") }, Modifier.padding(top = 12.dp), icon = R.drawable.ic_server, compact = true)
    }
    editing?.let { EndpointDialog(it, model) { editing = null } }
}

@Composable
private fun EndpointDialog(initial: SpeechEndpoint, model: AppViewModel, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var result by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val complete = draft.name.isNotBlank() && draft.url.isNotBlank()
    GoldDialog(if (initial.name.isBlank()) "Add a voice server" else "Edit ${initial.name}", onDismiss, actions = {
        GoldButton("Cancel", onDismiss, finish = Finish.BURNISHED)
        GoldButton(if (testing) "Testing…" else "Test", {
            testing = true
            scope.launch {
                model.testEndpoint(draft).onSuccess {
                    result = "Connected. $it voices found."
                    failed = false
                }.onFailure {
                    result = it.message ?: "No reply."
                    failed = true
                }
                testing = false
            }
        }, icon = R.drawable.ic_pulse, finish = Finish.BURNISHED, enabled = complete && !testing)
        GoldButton("Save", {
            model.saveEndpoint(draft)
            onDismiss()
        }, icon = R.drawable.ic_check, enabled = complete)
    }) {
        GoldSegments(EndpointProtocol.entries.map { it to it.label }, draft.protocol, { draft = draft.copy(protocol = it) })
        Text(draft.protocol.description, style = Type.Small, color = LocalPalette.current.sand)
        GoldField(draft.name, { draft = draft.copy(name = it) }, "Name", placeholder = "Study computer")
        GoldField(draft.url, { draft = draft.copy(url = it.trim()) }, "Address", placeholder = "http://192.168.1.20:8880")
        GoldField(draft.token, { draft = draft.copy(token = it.trim()) }, "Access token, if it needs one", secret = true)
        if (draft.protocol == EndpointProtocol.SPEECH_API) GoldField(draft.model, { draft = draft.copy(model = it.trim()) }, "Model name, if it needs one")
        LabelledSlider("Most requests in a minute", draft.requestsPerMinute.toFloat(), "${draft.requestsPerMinute}", 5f..240f, { draft = draft.copy(requestsPerMinute = it.toInt()) })
        LabelledSlider("Most characters in a day", draft.charactersPerDay / 10_000f, if (draft.charactersPerDay == 0) "No limit" else "${draft.charactersPerDay / 1000}k", 0f..100f, { draft = draft.copy(charactersPerDay = it.toInt() * 10_000) })
        result?.let { Text(it, color = if (failed) Rose.Alarm else Rose.Bronze) }
    }
}
