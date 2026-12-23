package ai.sourcereader.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ai.sourcereader.app.data.DocumentCleaner
import ai.sourcereader.app.data.SpeechChunker
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.ReaderDocument
import ai.sourcereader.app.model.SearchResult
import ai.sourcereader.app.voice.VoiceOption

@Composable
internal fun LibraryScreen(
    documents: List<ReaderDocument>,
    onOpen: (ReaderDocument) -> Unit,
    onPickFile: () -> Unit,
    onScan: () -> Unit,
    onPaste: () -> Unit,
    onUrl: () -> Unit,
    onDelete: (ReaderDocument) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(
            "SOURCE READER",
            style = TextStyle(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 42.sp,
                letterSpacing = 2.sp,
                textAlign = TextAlign.Start,
            ),
            color = DeepSunsetTokens.champagne,
        )
        Text("Studio reading intelligence", style = MaterialTheme.typography.titleMedium, color = DeepSunsetTokens.gold)
        Text("Bring a document, article, or thought. Choose how you want to hear it.", modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPickFile) { Text("Import file") }
            OutlinedButton(onClick = onPaste) { Text("Paste text") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onUrl) { Text("Read a URL") }
            OutlinedButton(onClick = onScan) { Text("Scan page") }
        }
        Spacer(Modifier.height(18.dp))
        Text("YOUR LIBRARY  ·  ${documents.size}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (documents.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("Your shelf is ready.", fontWeight = FontWeight.SemiBold)
                    Text("Import a PDF, EPUB, DOCX, TXT, Markdown, HTML, or web article to begin.")
                }
            }
        }
        documents.asReversed().forEach { document ->
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Column(Modifier.fillMaxWidth().clickable { onOpen(document) }.padding(14.dp)) {
                    Text(document.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOf(document.source, document.authors, document.published).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(document.text.take(180).replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        TextButton(onClick = { onOpen(document) }) { Text("Read") }
                        TextButton(onClick = { onDelete(document) }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiscoverScreen(
    query: String,
    results: List<SearchResult>,
    busy: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onQueue: (SearchResult) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Text("Research & discovery", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text("Search Crossref, OpenAlex, Semantic Scholar, arXiv, and optional web providers.")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Topic, author, DOI, or title") },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSearch, enabled = !busy) { Text("Search") }
        }
        Text(
            "Google Scholar opens its search page; structured results require a configured search provider.",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(results) { result ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(result.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOf(result.source, result.authors, result.published, result.doi).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        if (result.abstractText.isNotBlank()) {
                            Text(result.abstractText, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { onQueue(result) }) { Text("Queue to listen") }
                            if (result.url.isNotBlank()) TextButton(onClick = { onOpenUrl(result.url) }) { Text("Open source") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderScreen(
    document: ReaderDocument,
    voiceOptions: List<VoiceOption>,
    selectedVoiceId: String,
    cursor: Int,
    speed: Float,
    isPlaying: Boolean,
    busy: Boolean,
    dyslexiaFriendly: Boolean,
    onVoicePicker: () -> Unit,
    onVoicePreview: (VoiceOption) -> Unit,
    onLocalPlay: () -> Unit,
    onCloudPlay: () -> Unit,
    onStop: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSeek: (Int) -> Unit,
    onSkipSentence: (Boolean) -> Unit,
    onBookmark: () -> Unit,
    onHighlight: () -> Unit,
    onClip: () -> Unit,
    onPlayClip: (Int, Int) -> Unit,
    onNote: () -> Unit,
    onSpeakerVoices: (Map<String, String>) -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
    onSleep: (Int) -> Unit,
    onDocumentChange: (ReaderDocument) -> Unit,
) {
    var showCharacters by remember(document.id) { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }
    val selectedVoice = voiceOptions.firstOrNull { "${it.providerId}:${it.id}" == selectedVoiceId }
    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(document.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(document.source, document.authors, document.published).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            TextButton(onClick = onVoicePicker) { Text(selectedVoice?.name ?: "Choose voice") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            Button(onClick = onLocalPlay, enabled = !busy) { Text("Play offline") }
            OutlinedButton(onClick = onCloudPlay, enabled = !busy && selectedVoice?.providerId == "open-endpoint") { Text("Play endpoint") }
            OutlinedButton(onClick = onStop, enabled = isPlaying || busy) { Text("Stop") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Speed ${"%.2f".format(speed)}×", modifier = Modifier.width(96.dp), style = MaterialTheme.typography.labelMedium)
            Slider(value = speed, onValueChange = onSpeedChange, valueRange = 0.25f..4f, steps = 14)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onPreviousChapter) { Text("Previous chapter") }
            TextButton(onClick = onNextChapter) { Text("Next chapter") }
            BoxMenu(
                expanded = showSleepMenu,
                onExpanded = { showSleepMenu = it },
                onSelect = { onSleep(it); showSleepMenu = false },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onSkipSentence(false) }) { Text("Previous sentence") }
            TextButton(onClick = { onSkipSentence(true) }) { Text("Next sentence") }
            TextButton(onClick = onClip) { Text("Save audio clip") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onBookmark) { Text("Bookmark") }
            TextButton(onClick = onHighlight) { Text("Highlight sentence") }
            TextButton(onClick = onNote) { Text("Add note") }
            TextButton(onClick = { showCharacters = true }) { Text("Character voices") }
        }
        HorizontalDivider()
        SelectionContainer {
            val annotatedText = buildAnnotatedString {
                append(document.text)
                document.annotations.forEach { annotation ->
                    val start = annotation.start.coerceIn(0, document.text.length)
                    val end = annotation.end.coerceIn(start, document.text.length)
                    if (end > start) addStyle(
                        SpanStyle(background = if (annotation.kind == AnnotationKind.NOTE) Color(0xFFFFE6A3) else Color(0xFFFFF1B8)),
                        start,
                        end,
                    )
                }
                val word = DocumentCleaner.wordAt(document.text, cursor)
                if (word != null) {
                    addStyle(SpanStyle(background = highlightColor), word.first, word.last + 1)
                }
            }
            Text(
                text = annotatedText,
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                fontFamily = if (dyslexiaFriendly) FontFamily.SansSerif else FontFamily.Default,
                fontSize = 20.sp,
                lineHeight = 32.sp,
                letterSpacing = if (dyslexiaFriendly) 0.035.em else 0.em,
            )
        }
        if (document.bookmark > 0) {
            TextButton(onClick = { onSeek(document.bookmark) }) { Text("Resume at saved bookmark") }
        }
        val noteCount = document.annotations.count { it.kind == AnnotationKind.NOTE }
        if (noteCount > 0) Text("$noteCount saved note(s)", style = MaterialTheme.typography.labelSmall)
        document.annotations.filter { it.kind == AnnotationKind.CLIP }.takeLast(2).forEach { clip ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(clip.note.ifBlank { "Saved clip" }, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { onPlayClip(clip.start, clip.end) }) { Text("Play clip") }
            }
        }
    }
    if (showCharacters) CharacterVoicesDialog(
        text = document.text,
        voices = voiceOptions.filter { it.providerId == "android" },
        current = document.speakerVoices,
        onDismiss = { showCharacters = false },
        onSave = { onSpeakerVoices(it); showCharacters = false },
    )
}

@Composable
private fun BoxMenu(expanded: Boolean, onExpanded: (Boolean) -> Unit, onSelect: (Int) -> Unit) {
    androidx.compose.foundation.layout.Box {
        TextButton(onClick = { onExpanded(true) }) { Text("Sleep timer") }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpanded(false) }) {
            DropdownMenuItem(text = { Text("End of chapter") }, onClick = { onSelect(-1) })
            listOf(5, 15, 30, 60).forEach { minutes ->
                DropdownMenuItem(text = { Text("$minutes minutes") }, onClick = { onSelect(minutes) })
            }
        }
    }
}

@Composable
internal fun SettingsScreen(
    backendUrl: String,
    apiToken: String,
    highContrast: Boolean,
    dyslexiaFriendly: Boolean,
    removeCitations: Boolean,
    initialVoiceDesign: String,
    initialPronunciations: Map<String, String>,
    onSaveBackend: (String, String) -> Unit,
    onContrast: (Boolean) -> Unit,
    onDyslexia: (Boolean) -> Unit,
    onRemoveCitations: (Boolean) -> Unit,
    onSavePronunciations: (Map<String, String>) -> Unit,
    onSaveVoiceDesign: (String) -> Unit,
) {
    var url by remember(backendUrl) { mutableStateOf(backendUrl) }
    var token by remember(apiToken) { mutableStateOf(apiToken) }
    var dictionary by remember(initialPronunciations) {
        mutableStateOf(initialPronunciations.entries.joinToString("\n") { (word, pronunciation) -> "$word=$pronunciation" })
    }
    var voiceDesign by remember(initialVoiceDesign) { mutableStateOf(initialVoiceDesign) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Reader settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text("Cloud keys stay on your server. Local reading does not need an account.")
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Reader API base URL") },
            placeholder = { Text("https://reader-api.example.com") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Reader API bearer token") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
        )
        Button(onClick = { onSaveBackend(url, token) }, modifier = Modifier.padding(top = 6.dp)) { Text("Save API settings") }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        SettingSwitch("High contrast", "Increase foreground/background contrast.", highContrast, onContrast)
        SettingSwitch("Dyslexia-friendly spacing", "Use wider letter spacing and comfortable line height.", dyslexiaFriendly, onDyslexia)
        SettingSwitch("Remove numeric citation markers", "Optional import cleanup for bracketed references like [12].", removeCitations, onRemoveCitations)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Pronunciation dictionary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("One alias per line, written as word=pronunciation. Rules are stored on this device.")
        OutlinedTextField(
            value = dictionary,
            onValueChange = { dictionary = it },
            modifier = Modifier.fillMaxWidth().height(150.dp),
            label = { Text("e.g. arXiv=archive") },
        )
        Button(
            onClick = {
                val rules = dictionary.lineSequence().mapNotNull { line ->
                    val split = line.split('=', limit = 2)
                    if (split.size == 2 && split[0].isNotBlank() && split[1].isNotBlank()) split[0].trim() to split[1].trim() else null
                }.toMap()
                onSavePronunciations(rules)
            },
            modifier = Modifier.padding(top = 6.dp),
        ) { Text("Save dictionary") }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Voice design", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Describe warmth, cadence, register, accent, emotional range, and room presence. The profile is stored locally and can be used by compatible open endpoints.")
        OutlinedTextField(
            value = voiceDesign,
            onValueChange = { voiceDesign = it },
            label = { Text("Narrator profile prompt") },
            modifier = Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp),
        )
        GoldButton(
            text = "Save voice design",
            onClick = { onSaveVoiceDesign(voiceDesign.trim()) },
            modifier = Modifier.padding(top = 8.dp),
            enabled = voiceDesign.isNotBlank(),
        )
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(description, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
