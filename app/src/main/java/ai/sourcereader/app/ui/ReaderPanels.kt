package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.voice.SignatureVoices
import ai.sourcereader.app.model.Annotation
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.ReadingFont
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.playback.OpenDocument
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PanelContent(model: AppViewModel, document: OpenDocument, panel: ReaderPanel, onExport: (Int, Int, String) -> Unit) {
    val records by model.records.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == document.id } ?: return
    when (panel) {
        ReaderPanel.CONTENTS -> Contents(model, document, record, onExport)
        ReaderPanel.CAST -> CastPanel(model, document, record)
        ReaderPanel.MARKS -> Marks(model, document, record, onExport)
        ReaderPanel.PAGE -> PageLook(model)
    }
}

@Composable
private fun Contents(model: AppViewModel, document: OpenDocument, record: DocumentRecord, onExport: (Int, Int, String) -> Unit) {
    val state by model.player.state.collectAsStateWithLifecycle()
    val preparation by model.player.preparation.collectAsStateWithLifecycle()
    val chapters = document.content.chapters
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Column(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(10.dp)) {
                SectionTitle("Keep it for offline")
                val progress = preparation
                if (progress == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoldButton("Prepare section", { model.player.prepareOffline(state.chapterIndex) }, icon = R.drawable.ic_download, finish = Finish.BURNISHED, compact = true)
                    GoldButton("Prepare all", { model.player.prepareOffline(null) }, icon = R.drawable.ic_download, finish = Finish.BURNISHED, compact = true)
                    GoldButton("Export section", { chapters.getOrNull(state.chapterIndex)?.let { onExport(it.start, it.end, it.title) } }, icon = R.drawable.ic_export, finish = Finish.BURNISHED, compact = true)
                    GoldButton("Export all", { onExport(0, document.content.text.length, record.title) }, icon = R.drawable.ic_export, finish = Finish.BURNISHED, compact = true)
                } else {
                    GoldProgress(progress.done.toFloat() / progress.total.coerceAtLeast(1), "Prepared", Modifier.fillMaxWidth(), 9.dp)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(if (progress.done == progress.total) "This ${progress.label} is ready offline." else "${progress.done} of ${progress.total} sentences", style = Type.Small)
                        if (progress.done < progress.total) GoldButton("Stop", model.player::cancelPreparation, finish = Finish.BURNISHED, compact = true)
                    }
                }
                SectionTitle("Contents", Modifier.padding(top = 8.dp))
            }
        }
        itemsIndexed(chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
            val current = index == state.chapterIndex
            GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, padding = 11.dp, onClick = { model.player.seekToChapter(index) }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    GoldIconButton(R.drawable.ic_play, "Listen to ${chapter.title}", { model.player.seekToChapter(index, play = true) }, size = 38.dp, finish = if (current) Finish.POLISHED else Finish.BURNISHED)
                    Column(Modifier.weight(1f)) {
                        Text(chapter.title, style = Type.Subheading.copy(fontSize = Type.Body.fontSize), color = if (current) Rose.Bronze else LocalPalette.current.ivory)
                        Text(listeningTime((chapter.end - chapter.start) / 6), style = Type.Small, color = LocalPalette.current.sand)
                    }
                }
            }
        }
    }
}

@Composable
private fun CastPanel(model: AppViewModel, document: OpenDocument, record: DocumentRecord) {
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    val narrator = record.narratorId ?: settings.narratorId
    val characters = record.characters.filter { it.name !in Role.reserved }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Column {
                ToggleRow("Different voice for each speaker", if (characters.isEmpty()) "No dialogue was found, so one narrator reads." else "${characters.size} speakers were found.", record.multiVoice) { on -> model.update(record.id) { it.copy(multiVoice = on) } }
                ToggleRow("Read footnotes aloud", "Each is read after its paragraph.", record.readFootnotes ?: settings.readFootnotes) { on -> model.update(record.id) { it.copy(readFootnotes = on) } }
                FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    GoldButton("Assign voices for me", { model.recast(record.id) }, icon = R.drawable.ic_sparkle, compact = true, enabled = characters.isNotEmpty())
                    GoldButton("MUI and ZAY duet", { model.duet(record.id, if (narrator == SignatureVoices.MUI) SignatureVoices.ZAY else SignatureVoices.MUI) }, icon = R.drawable.ic_cast, finish = Finish.BURNISHED, compact = true)
                }
            }
        }
        @Composable
        fun Speaker(name: String, detail: String, voiceId: String?) {
            val voice = catalog.firstOrNull { it.id == (voiceId ?: narrator) }
            GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, padding = 12.dp, onClick = { choosing = name }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = Type.Subheading)
                        Text(detail, style = Type.Small, color = LocalPalette.current.sand)
                    }
                    GoldButton(if (voiceId == null && name != Role.NARRATOR) "Narrator" else voice?.name ?: "Missing", { choosing = name }, icon = R.drawable.ic_voices, finish = Finish.BURNISHED, compact = true)
                }
            }
        }
        item { Speaker(Role.NARRATOR, "Everything outside dialogue", narrator) }
        items(characters, key = { it.name }) { character ->
            val kind = when (character.register) { Register.FEMININE -> "Feminine · "; Register.MASCULINE -> "Masculine · "; Register.NEUTRAL -> "" }
            Speaker(character.name, "$kind${character.lines} ${if (character.lines == 1) "line" else "lines"}", character.voiceId)
        }
        item { Speaker(Role.HEADING, "Titles and section names", record.characters.firstOrNull { it.name == Role.HEADING }?.voiceId) }
        item { Speaker(Role.FOOTNOTE, "Notes at the foot of the page", record.characters.firstOrNull { it.name == Role.FOOTNOTE }?.voiceId) }
        item { Text("To correct a line, touch and hold it in the text and choose Speaker.", style = Type.Small, color = LocalPalette.current.sand) }
    }
    choosing?.let { name ->
        val current = if (name == Role.NARRATOR) narrator else document.plan.voiceFor(name)
        VoicePicker(model, "Voice for $name", current, { choosing = null }, onReset = if (name == Role.NARRATOR) null else ({
            model.assignVoice(record.id, name, null)
            choosing = null
        })) { voice ->
            if (name == Role.NARRATOR) model.chooseNarrator(voice, record.id) else model.assignVoice(record.id, name, voice.id)
            choosing = null
        }
    }
}

@Composable
private fun Marks(model: AppViewModel, document: OpenDocument, record: DocumentRecord, onExport: (Int, Int, String) -> Unit) {
    var filter by rememberSaveable { mutableStateOf<AnnotationKind?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val text = document.content.text
    val shown = record.annotations.filter { filter == null || it.kind == filter }.sortedBy { it.start }
    fun quote(annotation: Annotation) = text.substring(annotation.start.coerceIn(0, text.length), annotation.end.coerceIn(0, text.length))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Column(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(10.dp)) {
                SectionTitle("Bookmarks, highlights and notes")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GoldChip("All", filter == null, { filter = null })
                    AnnotationKind.entries.forEach { kind -> GoldChip(plural(kind), filter == kind, { filter = kind }) }
                }
                if (record.annotations.isNotEmpty()) GoldButton("Copy all as text", {
                    clipboard.setText(AnnotatedString(record.annotations.sortedBy { it.start }.joinToString("\n\n", "${record.title}\n\n") { "“${quote(it)}”" + if (it.note.isBlank() || it.kind == AnnotationKind.CLIP) "" else "\n${it.note}" }))
                    model.say("Copied ${record.annotations.size} marks.")
                }, icon = R.drawable.ic_export, finish = Finish.BURNISHED, compact = true)
            }
        }
        if (shown.isEmpty()) item { EmptyNote("Nothing marked yet", "Touch and hold a word, then drag to select. You can highlight it, add a note, bookmark it, or save it as audio.") }
        items(shown, key = { it.id }) { annotation ->
            GlassCard(Modifier.fillMaxWidth().animateItem(), corner = 18.dp, padding = 12.dp, onClick = { model.player.seekToOffset(annotation.start) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(if (annotation.kind == AnnotationKind.HIGHLIGHT) tintColor(annotation.tint) else Rose.Bronze, CircleShape))
                    Text(plural(annotation.kind).dropLast(1), style = Type.Small, color = Rose.Bronze)
                }
                Text(quote(annotation), Modifier.padding(top = 5.dp), style = Type.Body.copy(fontFamily = Type.Literata), maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (annotation.note.isNotBlank() && annotation.kind == AnnotationKind.NOTE) Text(annotation.note, Modifier.padding(top = 5.dp), color = Rose.Bronze)
                Row(Modifier.fillMaxWidth().padding(top = 9.dp), Arrangement.spacedBy(7.dp)) {
                    GoldIconButton(R.drawable.ic_play, "Listen from here", { model.player.seekToOffset(annotation.start, play = true) }, size = 38.dp, finish = Finish.POLISHED)
                    if (annotation.kind == AnnotationKind.NOTE) GoldIconButton(R.drawable.ic_edit, "Edit note", { editing = annotation.id }, size = 38.dp)
                    GoldIconButton(R.drawable.ic_export, "Save as audio", { onExport(annotation.start, annotation.end, quote(annotation).take(36)) }, size = 38.dp)
                    GoldIconButton(R.drawable.ic_trash, "Delete", { model.removeAnnotation(record.id, annotation.id) }, size = 38.dp)
                }
            }
        }
    }
    record.annotations.firstOrNull { it.id == editing }?.let { annotation ->
        NoteDialog(quote(annotation), annotation.note, { editing = null }) {
            model.editNote(record.id, annotation.id, it)
            editing = null
        }
    }
}

private fun plural(kind: AnnotationKind) = when (kind) { AnnotationKind.BOOKMARK -> "Bookmarks"; AnnotationKind.HIGHLIGHT -> "Highlights"; AnnotationKind.NOTE -> "Notes"; AnnotationKind.CLIP -> "Clips" }

@Composable
private fun PageLook(model: AppViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { ReadingAppearance(model) }
}

/** Shared by the reader's Page panel and by Settings. */
@Composable
fun ReadingAppearance(model: AppViewModel) {
    val settings by model.settings.collectAsStateWithLifecycle()
    SectionTitle("Typeface")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReadingFont.entries.forEach { font -> GoldChip(font.label, settings.font == font, { model.updateSettings { it.copy(font = font) } }) }
    }
    LabelledSlider("Text size", settings.fontSize, "${settings.fontSize.toInt()} pt", 14f..40f, { size -> model.updateSettings { it.copy(fontSize = Math.round(size).toFloat()) } })
    LabelledSlider("Line spacing", settings.lineHeight, "%.2f".format(settings.lineHeight), 1.2f..2.4f, { height -> model.updateSettings { it.copy(lineHeight = Math.round(height * 20) / 20f) } })
    ToggleRow("Highlight each word", "A rose-gold glow follows the voice.", settings.highlightWords) { on -> model.updateSettings { it.copy(highlightWords = on) } }
    ToggleRow("Tint the sentence", "Marks the whole sentence being read.", settings.highlightSentences) { on -> model.updateSettings { it.copy(highlightSentences = on) } }
    ToggleRow("Scroll with the voice", "Keeps the current line in view.", settings.autoScroll) { on -> model.updateSettings { it.copy(autoScroll = on) } }
    ToggleRow("High contrast", "Dark text on a near-white page.", settings.highContrast) { on -> model.updateSettings { it.copy(highContrast = on) } }
    ToggleRow("Reduce motion", "Turns off slides, springs and glides.", settings.reduceMotion) { on -> model.updateSettings { it.copy(reduceMotion = on) } }
    ToggleRow("Keep the screen on", "While something is playing.", settings.keepScreenOn) { on -> model.updateSettings { it.copy(keepScreenOn = on) } }
}
