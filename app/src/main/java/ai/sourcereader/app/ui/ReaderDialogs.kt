package ai.sourcereader.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ai.sourcereader.app.data.SpeechChunker
import ai.sourcereader.app.voice.VoiceOption

@Composable
internal fun PasteDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    fun pasteClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val pasted = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (pasted.isNotBlank()) {
            text = pasted
            if (title.isBlank()) {
                title = pasted.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(60).orEmpty()
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paste or compose text") },
        text = {
            Column {
                OutlinedButton(onClick = { pasteClipboard() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Paste from clipboard")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(title, { title = it }, label = { Text("Title (optional)") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    text,
                    { text = it },
                    label = { Text("Text to read") },
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                )
            }
        },
        confirmButton = { Button(onClick = { if (text.isNotBlank()) onCreate(title, text) }, enabled = text.isNotBlank()) { Text("Add & listen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun UrlDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Read a web article") },
        text = {
            Column {
                Text("Reader mode removes navigation, sidebars, scripts, and repeated page chrome. HTTPS URLs only.")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(url, { url = it }, label = { Text("https://…") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { onImport(url.trim()) }, enabled = url.startsWith("https://")) { Text("Import article") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun VoicePickerDialog(
    voices: List<VoiceOption>,
    selectedId: String,
    onDismiss: () -> Unit,
    onChoose: (VoiceOption) -> Unit,
    onPreview: (VoiceOption) -> Unit,
    onRefreshCloud: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = voices.filter {
        listOf(it.name, it.language, it.description, it.providerId, it.accent, it.timbre, it.pace)
            .plus(it.emotionalRange)
            .any { value -> value.contains(query, true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice library") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(query, { query = it }, label = { Text("Search voices and languages") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    OutlinedButton(onClick = onRefreshCloud) { Text("Refresh cloud voices") }
                    Text("Offline voices are labeled.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterVertically))
                }
                LazyColumn(Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered) { voice ->
                        Card {
                            Row(
                                Modifier.fillMaxWidth().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(voice.name, fontWeight = FontWeight.Medium)
                                    Text(
                                        listOf(voice.providerId, voice.language, voice.accent, voice.timbre, voice.pace)
                                            .filter(String::isNotBlank).joinToString(" · ")
                                            .ifBlank { if (voice.offline) "Offline" else "Online endpoint" },
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                TextButton(onClick = { onPreview(voice) }) { Text("Preview") }
                                TextButton(onClick = { onChoose(voice) }) { Text(if ("${voice.providerId}:${voice.id}" == selectedId) "Selected" else "Use") }
                            }
                        }
                    }
                    if (filtered.isEmpty()) item { Text("No matching voices.") }
                }
                Spacer(Modifier.height(6.dp))
                Text("Narrator profiles can be designed and saved in Settings.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
internal fun CharacterVoicesDialog(
    text: String,
    voices: List<VoiceOption>,
    current: Map<String, String>,
    onDismiss: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
) {
    val speakers = remember(text) { SpeechChunker.dialogue(text).mapNotNull { it.speaker }.distinct() }
    var assignments by remember(current) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Character voices") },
        text = {
            if (speakers.isEmpty()) {
                Text("No dialogue labels detected. Add lines like “Narrator: …” or “Mira: …” to assign local voices.")
            } else {
                LazyColumn(Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(speakers) { speaker ->
                        CharacterVoiceRow(
                            speaker = speaker,
                            voices = voices,
                            selected = assignments[speaker].orEmpty(),
                            onSelect = { assignments = assignments + (speaker to it) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(assignments) }) { Text("Save voices") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CharacterVoiceRow(
    speaker: String,
    voices: List<VoiceOption>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(speaker, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { expanded = true }) {
                Text(voices.firstOrNull { "${it.providerId}:${it.id}" == selected }?.name ?: "Choose local voice")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                voices.forEach { voice ->
                    DropdownMenuItem(
                        text = { Text("${voice.name}${if (voice.offline) " · offline" else ""}") },
                        onClick = {
                            onSelect("${voice.providerId}:${voice.id}")
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun NoteDialog(
    note: String,
    onNoteChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note on current sentence") },
        text = { OutlinedTextField(note, onNoteChange, label = { Text("Your note") }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(onClick = onSave, enabled = note.isNotBlank()) { Text("Save note") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
