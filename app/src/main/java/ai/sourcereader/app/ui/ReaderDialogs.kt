package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.RuleKind
import ai.sourcereader.app.model.RuleScope
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.playback.ExportFormat
import ai.sourcereader.app.playback.PlayerController
import ai.sourcereader.app.playback.SleepTimer
import ai.sourcereader.app.speech.SpeechNormalizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun VoicePicker(model: AppViewModel, title: String, selected: String, onDismiss: () -> Unit, onReset: (() -> Unit)? = null, onChoose: (VoiceProfile) -> Unit) {
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val audition by model.auditions.state.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    fun leave(action: () -> Unit) {
        model.auditions.stop()
        action()
    }
    val terms = query.lowercase().split(' ').filter(String::isNotBlank)
    val shown = catalog.filter { voice -> voice.installed && terms.all { it in voice.searchText } }.sortedBy { if (it.id == selected) 0 else if (it.id in ai.sourcereader.app.voice.SignatureVoices.ids) 1 else if (it.id in settings.favoriteVoices) 2 else 3 }
    GoldDialog(title, { leave(onDismiss) }, actions = {
        if (onReset != null) GoldButton("Same as narrator", { leave(onReset) }, finish = Finish.BURNISHED)
        GoldButton("More voices", {
            leave(onDismiss)
            model.show(Screen.VOICES)
        }, icon = R.drawable.ic_download, finish = Finish.BURNISHED)
        GoldButton("Close", { leave(onDismiss) })
    }) {
        GoldField(query, { query = it }, "Search voices", placeholder = "warm, deep, British, measured…")
        audition.problem?.let { Text(it, color = Rose.Alarm, style = Type.Small) }
        if (shown.isEmpty()) Text("No installed voice matches that.")
        shown.take(60).forEach { voice ->
            GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, padding = 11.dp, onClick = { leave { onChoose(voice) } }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    AuditionButton(voice, audition) { model.auditions.toggle(voice, settings.prosody) }
                    Column(Modifier.weight(1f)) {
                        Text(voice.name, style = Type.Subheading)
                        Text(describe(voice), style = Type.Small, color = LocalPalette.current.sand)
                    }
                    GoldButton(if (voice.id == selected) "Selected" else "Use", { leave { onChoose(voice) } }, finish = if (voice.id == selected) Finish.POLISHED else Finish.BURNISHED, compact = true)
                }
            }
        }
    }
}

@Composable
fun SpeedDialog(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    GoldDialog("Reading speed", onDismiss, actions = { GoldButton("Done", onDismiss) }) {
        GoldText(speedLabel(speed), Type.Title.copy(fontFamily = Type.Grotesk))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            GoldIconButton(R.drawable.ic_minus, "Slower", { onSpeed(speed - 0.05f) }, size = 44.dp, enabled = speed > PlayerController.MIN_SPEED)
            GoldSlider(speed, onSpeed, "Reading speed", Modifier.weight(1f), PlayerController.MIN_SPEED..PlayerController.MAX_SPEED, speedLabel(speed))
            GoldIconButton(R.drawable.ic_plus, "Faster", { onSpeed(speed + 0.05f) }, size = 44.dp, enabled = speed < PlayerController.MAX_SPEED)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f).forEach { GoldChip(speedLabel(it), it == speed, { onSpeed(it) }) }
        }
        Text("Pitch stays natural at every speed.", style = Type.Small, color = LocalPalette.current.sand)
    }
}

@Composable
fun SleepDialog(current: SleepTimer?, onDismiss: () -> Unit, onChoose: (SleepTimer?) -> Unit) {
    var minutes by rememberSaveable { mutableFloatStateOf(25f) }
    GoldDialog("Sleep timer", onDismiss, actions = {
        if (current != null) GoldButton("Turn off", { onChoose(null) }, finish = Finish.BURNISHED)
        GoldButton("Start ${minutes.toInt()} min", { onChoose(SleepTimer.Countdown(minutes.toInt() * 60_000L)) }, icon = R.drawable.ic_moon)
    }) {
        if (current is SleepTimer.Countdown) Text("Stops in ${clock(current.remainingMs)}.")
        if (current == SleepTimer.EndOfChapter) Text("Stops at the end of this section.")
        GoldButton("End of this section", { onChoose(SleepTimer.EndOfChapter) }, icon = R.drawable.ic_contents, finish = Finish.BURNISHED)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15, 30, 45, 60).forEach { choice -> GoldChip("$choice min", false, { onChoose(SleepTimer.Countdown(choice * 60_000L)) }) }
        }
        LabelledSlider("Or choose a time", minutes, "${minutes.toInt()} min", 1f..180f, { minutes = it })
        Text("The voice fades out over the last ten seconds.", style = Type.Small, color = LocalPalette.current.sand)
    }
}

@Composable
fun NoteDialog(quote: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf(initial) }
    GoldDialog(if (initial.isEmpty()) "Add a note" else "Edit note", onDismiss, actions = {
        GoldButton("Cancel", onDismiss, finish = Finish.BURNISHED)
        GoldButton("Save note", { onSave(note.trim()) }, enabled = note.isNotBlank())
    }) {
        Text("“$quote”", style = Type.Body.copy(fontFamily = Type.Literata), color = LocalPalette.current.sand, maxLines = 4, overflow = TextOverflow.Ellipsis)
        GoldField(note, { note = it }, "Your note", singleLine = false, minHeight = 110.dp)
    }
}

/** Per-passage delivery: the same controls SSML offers, without writing tags. */
@Composable
fun ProsodyDialog(onDismiss: () -> Unit, onClear: () -> Unit, onApply: (MarkKind, Float) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(MarkKind.EMPHASIS) }
    var value by rememberSaveable { mutableFloatStateOf(0.6f) }
    val choices = listOf(MarkKind.EMPHASIS to "Emphasis", MarkKind.PAUSE to "Pause before", MarkKind.RATE to "Speed", MarkKind.PITCH to "Pitch", MarkKind.VOLUME to "Volume", MarkKind.SPELL to "Spell out")
    GoldDialog("Delivery of this passage", onDismiss, actions = {
        GoldButton("Clear all", onClear, icon = R.drawable.ic_eraser, finish = Finish.BURNISHED)
        GoldButton("Apply", { onApply(kind, value) }, icon = R.drawable.ic_check)
    }) {
        GoldSegments(choices, kind, {
            kind = it
            value = when (it) { MarkKind.PAUSE -> 700f; MarkKind.RATE -> 0.85f; MarkKind.PITCH -> 1.5f; MarkKind.VOLUME -> 3f; else -> 0.6f }
        })
        when (kind) {
            MarkKind.EMPHASIS -> LabelledSlider("Strength", value, if (value < 0) "Softer" else if (value > 0.8f) "Strong" else "Moderate", -0.5f..1f, { value = it })
            MarkKind.PAUSE -> LabelledSlider("Length", value, "%.1f s".format(value / 1000), 100f..4000f, { value = Math.round(it / 50) * 50f })
            MarkKind.RATE -> LabelledSlider("Speed of these words", value, speedLabel(value), 0.5f..1.8f, { value = Math.round(it * 20) / 20f })
            MarkKind.PITCH -> LabelledSlider("Pitch", value, "%+.1f semitones".format(value), -5f..5f, { value = Math.round(it * 2) / 2f })
            MarkKind.VOLUME -> LabelledSlider("Volume", value, "%+.0f dB".format(value), -12f..6f, { value = Math.round(it).toFloat() })
            else -> Text("Each letter is read separately.")
        }
        Text("Marked words get a dotted gold underline.", style = Type.Small, color = LocalPalette.current.sand)
    }
}

@Composable
fun SpeakerDialog(characters: List<String>, current: String?, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    GoldDialog("Who says this?", onDismiss, actions = {
        GoldButton("Detect again", { onChoose(null) }, icon = R.drawable.ic_undo, finish = Finish.BURNISHED)
        GoldButton("Add speaker", { onChoose(name.trim()) }, icon = R.drawable.ic_plus, enabled = name.isNotBlank())
    }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(Role.NARRATOR) + characters.filter { it !in Role.reserved }).forEach { GoldChip(it, it == current, { onChoose(it) }) }
        }
        GoldField(name, { name = it.take(40) }, "Someone new", placeholder = "Name")
    }
}

@Composable
fun ExportDialog(initialName: String, onDismiss: () -> Unit, onExport: (String, ExportFormat, Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initialName.replace('\n', ' ').trim()) }
    var format by rememberSaveable { mutableStateOf(ExportFormat.M4A) }
    var keep by rememberSaveable { mutableStateOf(true) }
    GoldDialog("Save as audio", onDismiss, actions = {
        GoldButton("Cancel", onDismiss, finish = Finish.BURNISHED)
        GoldButton("Make file", { onExport(name.ifBlank { "Clip" }, format, keep) }, icon = R.drawable.ic_export)
    }) {
        GoldField(name, { name = it }, "File name")
        GoldSegments(ExportFormat.entries.map { it to if (it == ExportFormat.M4A) "M4A, small" else "WAV, lossless" }, format, { format = it })
        ToggleRow("Remember this clip", "Lists it under Marks.", keep) { keep = it }
    }
}

@Composable
fun RuleDialog(initial: PronunciationRule, documentId: String?, model: AppViewModel, isNew: Boolean, onDismiss: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    var rule by remember { mutableStateOf(initial) }
    val problem = if (rule.pattern.isBlank()) null else SpeechNormalizer.compile(rule).exceptionOrNull()?.let { "That pattern is not valid: ${it.message?.lineSequence()?.first()}" }
    val complete = rule.pattern.isNotBlank() && problem == null && (rule.replacement.isNotBlank() || rule.kind == RuleKind.ACRONYM || rule.kind == RuleKind.REGEX)
    GoldDialog(if (isNew) "New pronunciation" else "Edit pronunciation", onDismiss, actions = {
        GoldButton("Cancel", onDismiss, finish = Finish.BURNISHED)
        GoldButton("Save", {
            model.saveRule(rule, documentId)
            onDismiss()
        }, icon = R.drawable.ic_check, enabled = complete)
    }) {
        GoldSegments(RuleKind.entries.map { it to it.label }, rule.kind, { rule = rule.copy(kind = it) })
        Text(rule.kind.hint, style = Type.Small, color = LocalPalette.current.sand)
        GoldField(rule.pattern, { rule = rule.copy(pattern = it) }, if (rule.kind == RuleKind.REGEX) "Pattern to match" else "Written as", placeholder = if (rule.kind == RuleKind.REGEX) "(\\d+)\\s?km/h" else "Saoirse")
        GoldField(
            rule.replacement, { rule = rule.copy(replacement = it) }, "Say it like", placeholder = when (rule.kind) { RuleKind.REGEX -> "\$1 kilometres an hour"; RuleKind.ACRONYM -> "Leave empty to spell it out"; else -> "Seer-sha" },
            trailing = {
                val voice = model.router.find(settings.narratorId)
                GoldIconButton(R.drawable.ic_play, "Hear it", { voice?.let { model.auditions.toggle(it, settings.prosody, rule.replacement.ifBlank { rule.pattern.toList().joinToString(" ") }) } }, size = 38.dp, enabled = voice != null && rule.kind != RuleKind.REGEX && rule.pattern.isNotBlank())
            },
        )
        problem?.let { Text(it, color = Rose.Alarm, style = Type.Small) }
        if (documentId != null) GoldSegments(listOf(RuleScope.GLOBAL to "Everywhere", RuleScope.DOCUMENT to "Only this document"), rule.scope, { rule = rule.copy(scope = it) }, Modifier.padding(top = 4.dp))
    }
}
