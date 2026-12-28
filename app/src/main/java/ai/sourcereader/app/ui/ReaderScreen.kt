package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.HighlightTint
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.playback.OpenDocument
import ai.sourcereader.app.playback.PlayerState
import ai.sourcereader.app.playback.SleepTimer
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.filterNotNull

enum class ReaderPanel(val label: String, val icon: Int) {
    CONTENTS("Contents", R.drawable.ic_contents),
    CAST("Cast", R.drawable.ic_cast),
    MARKS("Marks", R.drawable.ic_bookmark),
    PAGE("Page", R.drawable.ic_font),
}

private sealed interface ReaderDialog {
    data object Narrator : ReaderDialog
    data object Speed : ReaderDialog
    data object Sleep : ReaderDialog
    data class Note(val range: TextRange) : ReaderDialog
    data class Prosody(val range: TextRange) : ReaderDialog
    data class Speaker(val range: TextRange) : ReaderDialog
    data class Export(val range: TextRange, val name: String) : ReaderDialog
    data class Pronounce(val word: String) : ReaderDialog
}

@Composable
fun ReaderScreen(model: AppViewModel, breadth: Breadth) {
    val state by model.player.state.collectAsStateWithLifecycle()
    val document by model.player.open.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    var panel by rememberSaveable { mutableStateOf(if (breadth == Breadth.WIDE) ReaderPanel.CONTENTS else null) }
    var dialog by remember { mutableStateOf<ReaderDialog?>(null) }
    val selection = remember(state.documentId) { mutableStateOf<TextRange?>(null) }
    var following by remember(state.documentId) { mutableStateOf(true) }

    val activity = LocalActivity.current
    DisposableEffect(state.playing, settings.keepScreenOn) {
        if (state.playing && settings.keepScreenOn) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        ReaderBar(model, state, panel, breadth) { panel = if (panel == it) null else it }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(start = if (breadth == Breadth.COMPACT) 8.dp else 18.dp, end = if (breadth == Breadth.COMPACT) 8.dp else 18.dp, bottom = 12.dp).stamped()) {
                val current = document
                if (current == null) {
                    Column(Modifier.align(Alignment.Center).padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                        if (state.opening) CircularProgressIndicator(color = Rose.Bronze) else Text(state.problem ?: "Nothing is open.", textAlign = TextAlign.Center)
                        if (!state.opening) GoldButton("Back to library", { model.show(Screen.LIBRARY) }, finish = Finish.BURNISHED)
                    }
                } else {
                    Page(model, current, selection, following, breadth, { following = it })
                    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        AnimatedVisibility(!following && selection.value == null, enter = fadeIn(), exit = fadeOut()) {
                            GoldButton("Return to narration", { following = true }, icon = R.drawable.ic_follow, compact = true)
                        }
                        AnimatedVisibility(selection.value != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
                            SelectionBar(model, current, selection, { dialog = it }) { following = true }
                        }
                    }
                }
            }
            if (breadth == Breadth.WIDE) AnimatedVisibility(panel != null) {
                Column(
                    Modifier.padding(end = 18.dp, bottom = 12.dp).width(364.dp).fillMaxHeight().stamped().padding(18.dp),
                ) { document?.let { PanelContent(model, it, panel ?: ReaderPanel.CONTENTS) { start, end, name -> dialog = ReaderDialog.Export(TextRange(start, end), name) } } }
            }
        }
        document?.let { current ->
            PlayerDeck(model, state, current, breadth, { dialog = it as ReaderDialog }) {
                val sentence = model.player.activeSentence.value ?: return@PlayerDeck
                dialog = ReaderDialog.Export(selection.value ?: TextRange(sentence.start, sentence.end), current.content.text.substring(sentence.start, minOf(sentence.end, sentence.start + 36)))
            }
        }
    }

    if (breadth != Breadth.WIDE) Box(Modifier.fillMaxSize()) {
        val shown = remember { mutableStateOf(ReaderPanel.CONTENTS) }.also { panel?.let { value -> it.value = value } }.value
        SideSheet(panel != null && document != null, { panel = null }, shown.label, breadth == Breadth.MEDIUM) {
            Column(Modifier.weight(1f).padding(bottom = 16.dp)) {
                document?.let {
                    PanelContent(model, it, shown) { start, end, name ->
                        panel = null
                        dialog = ReaderDialog.Export(TextRange(start, end), name)
                    }
                }
            }
        }
    }
    document?.let { ReaderDialogs(model, it, state, dialog, selection) { next -> dialog = next } }
}

@Composable
private fun ReaderBar(model: AppViewModel, state: PlayerState, panel: ReaderPanel?, breadth: Breadth, onPanel: (ReaderPanel) -> Unit) {
    val document by model.player.open.collectAsStateWithLifecycle()
    val compact = breadth == Breadth.COMPACT
    val tabs: @Composable () -> Unit = {
        ReaderPanel.entries.forEach { entry ->
            if (breadth == Breadth.WIDE) GoldChip(entry.label, panel == entry, { onPanel(entry) }, icon = entry.icon)
            else GoldIconButton(entry.icon, entry.label, { onPanel(entry) }, size = 40.dp, finish = if (panel == entry) Finish.POLISHED else Finish.BURNISHED, selected = panel == entry)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 18.dp, vertical = 10.dp).stamped().padding(10.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            GoldIconButton(R.drawable.ic_back, "Back", model::closeReader)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                GoldText(state.title, Type.Heading.copy(fontSize = Type.Heading.fontSize * if (compact) 0.82f else 1f))
                val chapter = document?.content?.chapters?.getOrNull(state.chapterIndex)?.title
                Text(listOf(state.author, chapter.orEmpty()).filter(String::isNotBlank).joinToString(" · "), style = Type.Small, color = LocalPalette.current.sand)
            }
            if (!compact) tabs()
        }
        if (compact) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) { tabs() }
    }
}

@Composable
private fun Page(model: AppViewModel, document: OpenDocument, selection: androidx.compose.runtime.MutableState<TextRange?>, following: Boolean, breadth: Breadth, onFollowing: (Boolean) -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val records by model.records.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == document.id } ?: return
    val sentence = model.player.activeSentence.collectAsState()
    val word = model.player.activeWord.collectAsState()
    val blocks = document.content.blocks
    val list = rememberLazyListState(remember(document.id) { document.plan.units.getOrNull(model.player.state.value.sentenceIndex)?.block?.let { block -> blocks.indexOfFirst { it.id == block.id } }?.coerceAtLeast(0) ?: 0 })
    val layouts = remember(document.id) { mutableStateMapOf<Int, TextLayoutResult>() }
    val readsNotes = record.readFootnotes ?: settings.readFootnotes

    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) onFollowing(false) } }
    Follow(document, list, layouts, sentence, word, following && settings.autoScroll, settings.reduceMotion)

    LazyColumn(
        Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(18.dp)).semantics { contentDescription = "Document text" }, list,
        contentPadding = PaddingValues(start = if (breadth == Breadth.COMPACT) 22.dp else 40.dp, end = if (breadth == Breadth.COMPACT) 18.dp else 40.dp, top = 14.dp, bottom = 150.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(blocks, key = { _, block -> block.id }) { index, block ->
            ReadingText(
                block, document.content.text, settings,
                annotations = remember(record.annotations, block.id) { record.annotations.filter { it.start < block.end && it.end > block.start } },
                marks = remember(record.marks, block.id) { (record.marks + document.content.marks).filter { it.start < block.end && it.end >= block.start && it.start >= block.start } },
                sentence = sentence, word = word, selection = selection,
                onTap = { offset ->
                    if (selection.value != null) selection.value = null else {
                        onFollowing(true)
                        model.player.seekToOffset(offset, play = true)
                    }
                },
                onSelect = { selection.value = it },
                onLayout = { layouts[index] = it },
                modifier = Modifier.widthIn(max = 740.dp).graphicsLayer { alpha = if (block.kind == BlockKind.FOOTNOTE && !readsNotes) 0.72f else 1f },
            )
        }
    }
}

/** Keeps the spoken line in the upper middle of the page, moving only when it leaves that zone. */
@Composable
private fun Follow(
    document: OpenDocument, list: LazyListState, layouts: Map<Int, TextLayoutResult>, sentence: androidx.compose.runtime.State<ai.sourcereader.app.model.Sentence?>, word: androidx.compose.runtime.State<ai.sourcereader.app.audio.WordSpan?>, enabled: Boolean, still: Boolean,
) {
    val topPadding = with(LocalDensity.current) { 26.dp.toPx() }
    val anchor = remember { derivedStateOf { word.value?.start ?: sentence.value?.start } }
    LaunchedEffect(document.id, enabled, still) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { anchor.value }.filterNotNull().collect { offset ->
            val index = document.content.blocks.indexOfLast { it.start <= offset }.coerceAtLeast(0)
            val view = list.layoutInfo
            val height = (view.viewportEndOffset - view.viewportStartOffset).toFloat()
            if (height <= 0) return@collect
            if (view.visibleItemsInfo.none { it.index == index }) {
                if (still || kotlin.math.abs(list.firstVisibleItemIndex - index) > 6) list.scrollToItem(index, -(height * 0.26f).toInt()) else list.animateScrollToItem(index, -(height * 0.26f).toInt())
                return@collect
            }
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return@collect
            val layout = layouts[index] ?: return@collect
            val local = (offset - document.content.blocks[index].start).coerceIn(0, layout.layoutInput.text.length)
            val y = item.offset + topPadding * 0.3f + layout.getLineTop(layout.getLineForOffset(local))
            if (y < height * 0.07f || y > height * 0.6f) {
                val distance = y - height * 0.26f
                if (still) list.scroll { scrollBy(distance) } else list.animateScrollBy(distance, spring(1f, 90f))
            }
        }
    }
}

@Composable
private fun SelectionBar(model: AppViewModel, document: OpenDocument, selection: androidx.compose.runtime.MutableState<TextRange?>, onDialog: (ReaderDialog) -> Unit, onListen: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val range = selection.value ?: remember { TextRange(0, 1) }
    val text = document.content.text
    fun finish(action: () -> Unit) {
        action()
        selection.value = null
    }
    FlowRow(
        Modifier.padding(horizontal = 12.dp).widthIn(max = 760.dp).stamped(opaque = true).padding(12.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp),
    ) {
        GoldButton("Listen", {
            finish { model.player.seekToOffset(range.min, play = true) }
            onListen()
        }, icon = R.drawable.ic_play, compact = true)
        GoldButton("Whole sentence", {
            val units = document.content.blocks.flatMap { it.sentences }.filter { it.start < range.max && it.end > range.min }
            if (units.isNotEmpty()) selection.value = TextRange(units.first().start, units.last().end)
        }, finish = Finish.BURNISHED, compact = true)
        Row(Modifier.padding(horizontal = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            HighlightTint.entries.forEach { tint ->
                Box(
                    Modifier.size(38.dp).background(Brush.verticalGradient(listOf(tintColor(tint), tintColor(tint).copy(alpha = 0.7f))), CircleShape).border(2.dp, Metal.Rim, CircleShape)
                        .clickable { finish { model.annotate(document.id, AnnotationKind.HIGHLIGHT, range.min, range.max, tint = tint) } }.semantics { contentDescription = "Highlight in ${tint.name.lowercase()}" },
                )
            }
        }
        GoldButton("Note", { onDialog(ReaderDialog.Note(range)) }, icon = R.drawable.ic_note, finish = Finish.BURNISHED, compact = true)
        GoldButton("Bookmark", { finish { model.toggleBookmark(document.id, range.min, range.max) } }, icon = R.drawable.ic_bookmark, finish = Finish.BURNISHED, compact = true)
        GoldButton("Save audio", { onDialog(ReaderDialog.Export(range, text.substring(range.min, minOf(range.max, range.min + 36)))) }, icon = R.drawable.ic_clip, finish = Finish.BURNISHED, compact = true)
        GoldButton("Speaker", { onDialog(ReaderDialog.Speaker(range)) }, icon = R.drawable.ic_person, finish = Finish.BURNISHED, compact = true)
        GoldButton("Delivery", { onDialog(ReaderDialog.Prosody(range)) }, icon = R.drawable.ic_pulse, finish = Finish.BURNISHED, compact = true)
        GoldButton("Pronounce", { onDialog(ReaderDialog.Pronounce(text.substring(range.min, range.max).trim())) }, icon = R.drawable.ic_dictionary, finish = Finish.BURNISHED, compact = true, enabled = range.length <= 60)
        GoldButton("Copy", { finish { clipboard.setText(AnnotatedString(text.substring(range.min, range.max))) } }, finish = Finish.BURNISHED, compact = true)
        GoldIconButton(R.drawable.ic_close, "Clear selection", { selection.value = null }, size = 40.dp)
    }
}

@Composable
private fun PlayerDeck(model: AppViewModel, state: PlayerState, document: OpenDocument, breadth: Breadth, onDialog: (Any) -> Unit, onClip: () -> Unit) {
    val player = model.player
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val records by model.records.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val sentence by player.activeSentence.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == document.id } ?: return
    var dragging by remember { mutableStateOf<Float?>(null) }
    val total = state.totalMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.elapsedMs.toFloat() / total).coerceIn(0f, 1f)
    val shownMs = (fraction * total).toLong()
    val narrator = record.narratorId ?: settings.narratorId
    val speaker = sentence?.let(document.plan::speakerOf) ?: Role.NARRATOR
    val voice = catalog.firstOrNull { it.id == if (record.multiVoice) document.plan.voiceFor(speaker) else narrator }
    val bookmarked = sentence?.let { here -> record.annotations.any { it.kind == AnnotationKind.BOOKMARK && it.start < here.end && it.end > here.start } } == true

    GlassCard(Modifier.fillMaxWidth().padding(horizontal = if (breadth == Breadth.COMPACT) 8.dp else 18.dp).padding(bottom = 10.dp), padding = if (breadth == Breadth.COMPACT) 12.dp else 16.dp) {
        state.problem?.let { problem ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(problem, Modifier.weight(1f), color = Rose.Alarm, style = Type.Small)
                GoldButton("Try again", player::play, compact = true)
            }
        }
        if (state.problem == null && state.standIn != null) Text("A stand-in voice is reading: ${state.standIn}", Modifier.padding(bottom = 6.dp), color = Rose.Alarm, style = Type.Small)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(clock(shownMs), style = Type.Small, color = LocalPalette.current.sand)
            GoldSlider(
                fraction, { dragging = it }, "Position", Modifier.weight(1f), readout = "${clock(shownMs)} of ${clock(total)}",
                onFinished = {
                    dragging?.let { player.seekToMs((it * total).toLong()) }
                    dragging = null
                },
            )
            Text("${clock(((total - shownMs) / state.speed).toLong())} left", style = Type.Small, color = LocalPalette.current.sand)
        }
        val transport: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(if (breadth == Breadth.COMPACT) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                GoldIconButton(R.drawable.ic_chapter_prev, "Previous chapter", { player.skipChapter(-1) }, size = 44.dp, round = true)
                GoldIconButton(R.drawable.ic_skip_back, "Previous sentence", { player.skipSentence(-1) }, size = 50.dp, round = true)
                Box(contentAlignment = Alignment.Center) {
                    GoldIconButton(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play, if (state.playing) "Pause" else "Play", player::toggle, size = 68.dp, finish = Finish.POLISHED, round = true)
                    if (state.waiting) CircularProgressIndicator(Modifier.size(78.dp).semantics { contentDescription = "Preparing speech" }, Rose.Bronze, 3.dp)
                }
                GoldIconButton(R.drawable.ic_skip_forward, "Next sentence", { player.skipSentence(1) }, size = 50.dp, round = true)
                GoldIconButton(R.drawable.ic_chapter_next, "Next chapter", { player.skipChapter(1) }, size = 44.dp, enabled = state.chapterIndex < document.content.chapters.lastIndex, round = true)
            }
        }
        val left: @Composable () -> Unit = {
            GoldButton(
                listOfNotNull(voice?.name ?: "Choose voice", speaker.takeIf { record.multiVoice && it != Role.NARRATOR && it != Role.HEADING }?.let { "as $it" }).joinToString(" "),
                { onDialog(ReaderDialog.Narrator) }, Modifier.widthIn(max = 260.dp), icon = R.drawable.ic_voices, finish = Finish.BURNISHED, compact = true,
            )
        }
        val right: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GoldButton(speedLabel(state.speed), { onDialog(ReaderDialog.Speed) }, Modifier.semantics { contentDescription = "Speed ${speedLabel(state.speed)}" }, icon = R.drawable.ic_speed, finish = Finish.BURNISHED, compact = true)
                val sleep = state.sleep
                GoldButton(
                    when (sleep) { null -> "Sleep"; SleepTimer.EndOfChapter -> "Chapter"; is SleepTimer.Countdown -> clock(sleep.remainingMs) }, { onDialog(ReaderDialog.Sleep) }, icon = R.drawable.ic_moon,
                    finish = if (sleep != null) Finish.POLISHED else Finish.BURNISHED, compact = true,
                )
                GoldIconButton(R.drawable.ic_bookmark, if (bookmarked) "Remove bookmark" else "Bookmark this sentence", { sentence?.let { model.toggleBookmark(document.id, it.start, it.end) } }, size = 42.dp, finish = if (bookmarked) Finish.POLISHED else Finish.BURNISHED, selected = bookmarked)
                GoldIconButton(R.drawable.ic_clip, "Save this as audio", onClip, size = 42.dp)
            }
        }
        if (breadth == Breadth.WIDE) Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.CenterStart)) { left() }
            Box(Modifier.align(Alignment.Center)) { transport() }
            Box(Modifier.align(Alignment.CenterEnd)) { right() }
        } else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            transport()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                left()
                right()
            }
        }
    }
}

@Composable
private fun ReaderDialogs(model: AppViewModel, document: OpenDocument, state: PlayerState, dialog: ReaderDialog?, selection: androidx.compose.runtime.MutableState<TextRange?>, onDialog: (ReaderDialog?) -> Unit) {
    fun close() {
        onDialog(null)
        selection.value = null
    }
    val records by model.records.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == document.id } ?: return
    when (dialog) {
        null -> Unit
        ReaderDialog.Narrator -> VoicePicker(model, "Who should narrate this?", record.narratorId ?: settings.narratorId, { onDialog(null) }) {
            model.chooseNarrator(it, document.id)
            onDialog(null)
        }
        ReaderDialog.Speed -> SpeedDialog(state.speed, model.player::setSpeed) { onDialog(null) }
        ReaderDialog.Sleep -> SleepDialog(state.sleep, { onDialog(null) }) {
            model.player.setSleep(it)
            onDialog(null)
        }
        is ReaderDialog.Note -> NoteDialog(document.content.text.substring(dialog.range.min, dialog.range.max), "", { onDialog(null) }) {
            model.annotate(document.id, AnnotationKind.NOTE, dialog.range.min, dialog.range.max, it)
            close()
        }
        is ReaderDialog.Prosody -> ProsodyDialog(
            { onDialog(null) },
            onClear = {
                model.clearMarks(document.id, dialog.range.min, dialog.range.max)
                close()
            },
        ) { kind, value ->
            model.addMark(document.id, kind, dialog.range.min, if (kind == MarkKind.PAUSE) dialog.range.min else dialog.range.max, value)
            close()
            model.say("Delivery updated.", "Hear it") { model.player.seekToOffset(document.content.blocks.flatMap { it.sentences }.firstOrNull { it.end > dialog.range.min }?.start ?: dialog.range.min, play = true) }
        }
        is ReaderDialog.Speaker -> {
            val sentences = document.content.blocks.flatMap { it.sentences }.filter { it.start < dialog.range.max && it.end > dialog.range.min }
            SpeakerDialog(record.characters.map { it.name }, sentences.firstOrNull()?.let(document.plan::speakerOf), { onDialog(null) }) { name ->
                model.setSpeaker(document.id, sentences.map { it.id }, name)
                if (name != null && name !in Role.reserved && record.characters.none { it.name == name }) model.assignVoice(document.id, name, null)
                close()
            }
        }
        is ReaderDialog.Export -> ExportDialog(dialog.name, { onDialog(null) }) { name, format, keep ->
            model.export(dialog.range.min, dialog.range.max, name, format, keep)
            close()
        }
        is ReaderDialog.Pronounce -> RuleDialog(PronunciationRule(pattern = dialog.word, replacement = ""), document.id, model, isNew = true) { close() }
    }
}

fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
}

fun speedLabel(speed: Float): String = "%.2f".format(speed).trimEnd('0').trimEnd('.') + "×"
