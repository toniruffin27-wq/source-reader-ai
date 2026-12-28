package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.DocumentRecord
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun HomeScreen(model: AppViewModel, breadth: Breadth, actions: ImportActions) {
    val records by model.records.collectAsStateWithLifecycle()
    val queue by model.queue.collectAsStateWithLifecycle()
    val edge = if (breadth == Breadth.COMPACT) 18.dp else 32.dp
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = edge, vertical = if (breadth == Breadth.COMPACT) 18.dp else 18.dp), Arrangement.spacedBy(18.dp)) {
        Hero(breadth)
        val recent = records.filter { it.playback != null && it.playback.progress < 0.999f }.maxByOrNull { it.playback?.updatedAt ?: 0 } ?: records.firstOrNull()
        if (breadth == Breadth.WIDE) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(22.dp)) {
                Composer(model, false, Modifier.weight(1.55f))
                Column(Modifier.weight(1f), Arrangement.spacedBy(18.dp)) {
                    recent?.let { Continue(it, model) }
                    QueueSummary(queue.documentIds.size, records.firstOrNull { it.id == queue.documentIds.firstOrNull() }, model)
                }
            }
            Sources(actions, 5)
        } else {
            Composer(model, breadth == Breadth.COMPACT, Modifier.fillMaxWidth())
            Sources(actions, if (breadth == Breadth.MEDIUM) 5 else 2)
            recent?.let { Continue(it, model) }
            QueueSummary(queue.documentIds.size, records.firstOrNull { it.id == queue.documentIds.firstOrNull() }, model)
        }
    }
}

/** The name in sculpted gold, sized to fill whatever width the screen offers. */
@Composable
private fun Hero(breadth: Breadth) {
    val name = "Source A.I Reader"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val emblem: Dp = when (breadth) { Breadth.WIDE -> 136.dp; Breadth.MEDIUM -> 112.dp; Breadth.COMPACT -> 0.dp }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val room = with(density) { (maxWidth - emblem - if (emblem > 0.dp) 26.dp else 0.dp).toPx() }
        val base = TextStyle(
            fontFamily = Type.Gothic, fontWeight = FontWeight.SemiBold, fontSize = 100.sp, platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
        val measured = remember(density) { measurer.measure(name, base, maxLines = 1, softWrap = false).size.width }
        val size = (100f * room / measured * 0.985f).coerceIn(38f, 148f)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(26.dp), Alignment.CenterVertically) {
            if (emblem > 0.dp) Image(painterResource(R.drawable.app_emblem), null, Modifier.size(emblem))
            Column {
                androidx.compose.foundation.layout.Box {
                    val sized = base.copy(fontSize = size.sp, lineHeight = (size * 1.02f).sp)
                    // A cut edge above and a cast shadow below give the letters depth without an image.
                    Text(name, Modifier.clearAndSetSemantics { }, style = sized.copy(color = Color(0xFF2B1206), shadow = Shadow(Color(0xCC000000), Offset(0f, size * 0.09f), size * 0.22f)), maxLines = 1, softWrap = false)
                    Text(name, Modifier.clearAndSetSemantics { }.padding(bottom = 1.dp), style = sized.copy(color = Color(0xFFFFFBEA), shadow = Shadow(Color(0x66FFD98A), Offset(0f, -1.5f), 6f)), maxLines = 1, softWrap = false)
                    Text(name, Modifier.padding(top = 1.5.dp).semantics { heading() }, style = sized.copy(brush = Metal.Hero), maxLines = 1, softWrap = false)
                }
                Text(
                    "Turn anything you can read into something you can hear.",
                    style = Type.Heading.copy(fontWeight = FontWeight.Medium, fontSize = if (breadth == Breadth.COMPACT) 16.sp else 20.sp), color = LocalPalette.current.ivory,
                )
            }
        }
    }
}

@Composable
private fun Composer(model: AppViewModel, compact: Boolean, modifier: Modifier) {
    var body by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val clipboard = LocalClipboardManager.current
    val ready = body.text.any(Char::isLetterOrDigit)

    fun wrap(before: String, after: String) {
        val selection = body.selection
        val chosen = body.text.substring(selection.min, selection.max)
        val text = body.text.replaceRange(selection.min, selection.max, before + chosen + after)
        val cursor = selection.min + before.length + chosen.length + if (chosen.isEmpty()) 0 else after.length
        body = TextFieldValue(text, TextRange(cursor))
    }

    fun submit(play: Boolean) {
        model.compose("", body.text, play)
        body = TextFieldValue("")
    }

    GlassCard(modifier) {
        GoldEditor(body, { body = it }, "Paste or write something to hear", "A letter, an essay, a chapter, a script with characters…", minHeight = if (compact) 150.dp else 118.dp)
        FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            GoldButton("Paste", { clipboard.getText()?.let { wrap(it.text, "") } ?: model.say("The clipboard is empty.") }, icon = R.drawable.ic_paste, finish = Finish.BURNISHED, compact = true)
            GoldButton("Pause", { wrap(" [pause 700ms] ", "") }, icon = R.drawable.ic_timer, finish = Finish.BURNISHED, compact = true)
            GoldButton("Emphasis", { wrap("*", "*") }, icon = R.drawable.ic_pulse, finish = Finish.BURNISHED, compact = true)
            GoldButton("Slow", { wrap("[slow]", "[/slow]") }, icon = R.drawable.ic_speed, finish = Finish.BURNISHED, compact = true)
            GoldButton("Soft", { wrap("[soft]", "[/soft]") }, icon = R.drawable.ic_ear, finish = Finish.BURNISHED, compact = true)
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(10.dp)) {
            GoldButton("Listen now", { submit(true) }, icon = R.drawable.ic_play, enabled = ready)
            GoldButton("Save for later", { submit(false) }, icon = R.drawable.ic_library, finish = Finish.BURNISHED, enabled = ready)
        }
    }
}

@Composable
private fun Sources(actions: ImportActions, columns: Int) {
    data class Source(@DrawableRes val icon: Int, val title: String, val detail: String, val open: () -> Unit)
    val sources = listOf(
        Source(R.drawable.ic_file, "Open a file", "PDF, EPUB, Word, text, HTML", actions.file),
        Source(R.drawable.ic_link, "Web page", "Just the article", actions.link),
        Source(R.drawable.ic_scan, "Scan pages", "Photograph a book", actions.scan),
        Source(R.drawable.ic_image, "Photos", "Text in pictures", actions.photos),
        Source(R.drawable.ic_search, "Research", "Open-access papers", actions.research),
    )
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        sources.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                row.forEach { source ->
                    GlassCard(Modifier.weight(1f), corner = 22.dp, onClick = source.open, padding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GoldIconButton(source.icon, source.title, source.open, size = 44.dp, finish = Finish.POLISHED)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(source.title, style = Type.Subheading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(source.detail, style = Type.Small, color = LocalPalette.current.sand, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Continue(record: DocumentRecord, model: AppViewModel) {
    GlassCard(Modifier.fillMaxWidth(), onClick = { model.openDocument(record.id) }) {
        val started = record.playback != null && record.playback.progress > 0f
        Text(if (started) "Pick up where you left off" else "Start here", style = Type.Small, color = Sunset.Champagne)
        Text(record.title, Modifier.padding(top = 4.dp), style = Type.Heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(record.excerpt, Modifier.padding(top = 6.dp), style = Type.Small, color = LocalPalette.current.sand, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            GoldButton(if (started) "Resume" else "Listen", { model.openDocument(record.id, play = true) }, icon = R.drawable.ic_play, compact = true)
            Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                GoldProgress(record.playback?.progress ?: 0f, "Read", Modifier.fillMaxWidth())
                Text("${listeningTime(record.wordCount, 1 - (record.playback?.progress ?: 0f))} left", style = Type.Small, color = LocalPalette.current.sand)
            }
        }
    }
}

@Composable
private fun QueueSummary(count: Int, next: DocumentRecord?, model: AppViewModel) {
    GlassCard(Modifier.fillMaxWidth(), onClick = { model.sheet(Sheet.QUEUE) }, padding = 16.dp) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            GoldIconButton(R.drawable.ic_queue, "Open listening queue", { model.sheet(Sheet.QUEUE) }, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(if (count == 0) "Listening queue" else "$count in your queue", style = Type.Subheading)
                Text(next?.let { "Next: ${it.title}" } ?: "Line up documents to play one after another.", style = Type.Small, color = LocalPalette.current.sand, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

fun listeningTime(words: Int, fraction: Float = 1f): String {
    val minutes = (words * fraction / 165f).toInt()
    return when { minutes < 1 -> "Under a minute"; minutes < 60 -> "$minutes min"; else -> "${minutes / 60} h ${minutes % 60} min" }
}
