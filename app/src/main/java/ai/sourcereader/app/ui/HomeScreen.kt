package ai.sourcereader.app.ui

import ai.sourcereader.app.AppInfo
import ai.sourcereader.app.R
import ai.sourcereader.app.model.DocumentRecord
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

const val APP_NAME = "Source AI Reader"

@Composable
fun HomeScreen(model: AppViewModel, breadth: Breadth, actions: ImportActions) {
    val records by model.records.collectAsStateWithLifecycle()
    val queue by model.queue.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { model.saveBackup(it) }
    val edge = if (breadth == Breadth.COMPACT) 12.dp else 24.dp
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 980.dp).fillMaxWidth().padding(horizontal = edge, vertical = 18.dp), Arrangement.spacedBy(18.dp)) {
            Hero(breadth)
            val recent = records.filter { it.playback != null && it.playback.progress < 0.999f }.maxByOrNull { it.playback?.updatedAt ?: 0 } ?: records.firstOrNull()
            Composer(model, breadth == Breadth.COMPACT)
            Sources(actions, breadth == Breadth.COMPACT)
            recent?.let { Continue(it, model) }
            QueueSummary(queue.documentIds.size, records.firstOrNull { it.id == queue.documentIds.firstOrNull() }, model)
            if (!settings.uninstallNoticeSeen) {
                GlassCard(Modifier.fillMaxWidth(), padding = 16.dp, spacing = 8.dp) {
                    Text("Keep a backup before uninstalling", style = Type.Subheading)
                    Text(AppInfo.UNINSTALL_NOTICE, style = Type.Small, color = LocalPalette.current.sand)
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        GoldButton("Export backup", { backup.launch("source-ai-reader-backup.json") }, icon = R.drawable.ic_export, finish = Finish.BURNISHED, compact = true)
                        GoldButton("Dismiss", model::dismissUninstallNotice, finish = Finish.BURNISHED, compact = true)
                    }
                }
            }
        }
    }
}

/** The app's name in raised rose-gold script, sized to the width it is given. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, maxSize: Float = 84f, centered: Boolean = false) {
    BoxWithConstraints(modifier, if (centered) Alignment.Center else Alignment.CenterStart) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val base = TextStyle(
            fontFamily = Type.Script, fontSize = 100.sp, platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
        val measured = remember(density) { measurer.measure(APP_NAME, base, maxLines = 1, softWrap = false).size.width }
        val room = with(density) { maxWidth.toPx() }
        val size = (100f * room / measured * 0.96f).coerceAtMost(maxSize)
        val sized = base.copy(fontSize = size.sp, lineHeight = (size * 1.15f).sp)
        Box {
            Text(APP_NAME, Modifier.clearAndSetSemantics { }, style = sized.copy(color = Rose.Umber, shadow = Shadow(Color(0x806E2F1A), Offset(0f, size * 0.06f), size * 0.12f)), maxLines = 1, softWrap = false)
            Text(APP_NAME, Modifier.clearAndSetSemantics { }.padding(bottom = 1.dp), style = sized.copy(color = Rose.Specular), maxLines = 1, softWrap = false)
            Text(APP_NAME, Modifier.padding(top = 1.dp).semantics { heading() }, style = sized.copy(brush = Metal.Hero), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Hero(breadth: Breadth) {
    val emblem: Dp = when (breadth) { Breadth.WIDE -> 116.dp; Breadth.MEDIUM -> 100.dp; Breadth.COMPACT -> 64.dp }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (breadth == Breadth.COMPACT) 10.dp else 18.dp), Alignment.CenterVertically) {
        Image(painterResource(R.drawable.app_emblem), null, Modifier.size(emblem))
        Column(Modifier.weight(1f)) {
            Wordmark(Modifier.fillMaxWidth(), maxSize = 84f)
            Text(
                "Turn anything you can read into something you can hear.",
                style = Type.Heading.copy(fontWeight = FontWeight.Normal, fontSize = if (breadth == Breadth.COMPACT) 14.sp else 18.sp, lineHeight = if (breadth == Breadth.COMPACT) 19.sp else 24.sp),
                color = LocalPalette.current.ivory,
            )
        }
    }
}

@Composable
private fun Composer(model: AppViewModel, compact: Boolean) {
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

    GlassCard(Modifier.fillMaxWidth(), padding = if (compact) 14.dp else 22.dp) {
        GoldEditor(body, { body = it }, "Paste or write something to hear", "A letter, an essay, a chapter, a script with characters…", minHeight = if (compact) 130.dp else 140.dp)
        FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(10.dp)) {
            GoldButton("Paste", { clipboard.getText()?.let { wrap(it.text, "") } ?: model.say("The clipboard is empty.") }, icon = R.drawable.ic_paste, finish = Finish.BURNISHED, compact = true)
            GoldButton("Pause", { wrap(" [pause 700ms] ", "") }, icon = R.drawable.ic_timer, finish = Finish.BURNISHED, compact = true)
            GoldButton("Emphasis", { wrap("*", "*") }, icon = R.drawable.ic_pulse, finish = Finish.BURNISHED, compact = true)
            GoldButton("Slow", { wrap("[slow]", "[/slow]") }, icon = R.drawable.ic_speed, finish = Finish.BURNISHED, compact = true)
            GoldButton("Soft", { wrap("[soft]", "[/soft]") }, icon = R.drawable.ic_ear, finish = Finish.BURNISHED, compact = true)
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(12.dp)) {
            GoldButton("Paste & listen", {
                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                if (pasted.isBlank()) model.say("The clipboard is empty.")
                else {
                    body = TextFieldValue("")
                    model.compose("", pasted, true)
                }
            }, icon = R.drawable.ic_paste, finish = Finish.BURNISHED)
            GoldButton("Listen now", { submit(true) }, icon = R.drawable.ic_play, enabled = ready)
            GoldButton("Save for later", { submit(false) }, icon = R.drawable.ic_bookmark, finish = Finish.BURNISHED, enabled = ready)
        }
    }
}

@Composable
private fun Sources(actions: ImportActions, compact: Boolean) {
    data class Source(@DrawableRes val icon: Int, val title: String, val open: () -> Unit)
    var openChoice by remember { mutableStateOf(false) }
    val sources = listOf(
        Source(R.drawable.ic_file, "PDF, EPUB, Documents", actions.file),
        Source(R.drawable.ic_link, "Just the text", actions.link),
        Source(R.drawable.ic_scan, "Photograph", actions.scan),
        Source(R.drawable.ic_image, "Text in image", actions.photos),
        Source(R.drawable.ic_web, "Open file / link", { openChoice = true }),
    )
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(12.dp)) {
        sources.forEach { source -> GoldButton(source.title, source.open, icon = source.icon, finish = Finish.BURNISHED, compact = compact) }
    }
    if (openChoice) GoldDialog("Open a file or a link", { openChoice = false }, actions = {
        GoldButton("Cancel", { openChoice = false }, finish = Finish.BURNISHED)
        GoldButton("A link", { openChoice = false; actions.link() }, icon = R.drawable.ic_link, finish = Finish.BURNISHED)
        GoldButton("A file", { openChoice = false; actions.file() }, icon = R.drawable.ic_file)
    }) { Text("Choose a document on this device, or paste a web address.") }
}

@Composable
private fun Continue(record: DocumentRecord, model: AppViewModel) {
    GlassCard(Modifier.fillMaxWidth(), onClick = { model.openDocument(record.id) }) {
        val started = record.playback != null && record.playback.progress > 0f
        Text(if (started) "Pick up where you left off" else "Start here", style = Type.Small, color = LocalPalette.current.sand)
        Text(record.title, Modifier.padding(top = 4.dp), style = Type.Heading.copy(fontWeight = FontWeight.Normal))
        Text(record.excerpt, Modifier.padding(top = 6.dp), style = Type.Small, color = LocalPalette.current.sand)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            GoldButton(if (started) "Resume" else "Listen", { model.openDocument(record.id, play = true) }, icon = R.drawable.ic_play, compact = true)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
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
            GoldIconButton(R.drawable.ic_queue, "Open listening queue", { model.sheet(Sheet.QUEUE) }, size = 44.dp, round = true)
            Column(Modifier.weight(1f)) {
                Text(if (count == 0) "Listening queue" else "$count in your queue", style = Type.Subheading)
                Text(next?.let { "Next: ${it.title}" } ?: "Line up documents to play one after another.", style = Type.Small, color = LocalPalette.current.sand)
            }
        }
    }
}

fun listeningTime(words: Int, fraction: Float = 1f): String {
    val minutes = (words * fraction / 165f).toInt()
    return when { minutes < 1 -> "Under a minute"; minutes < 60 -> "$minutes min"; else -> "${minutes / 60} h ${minutes % 60} min" }
}
