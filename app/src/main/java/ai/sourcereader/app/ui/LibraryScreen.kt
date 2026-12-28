package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.SourceKind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Sort(val label: String) { RECENT("Recent"), ADDED("Newest"), TITLE("Title"), LENGTH("Longest") }

@Composable
fun LibraryScreen(model: AppViewModel, breadth: Breadth, actions: ImportActions) {
    val records by model.records.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.RECENT) }
    var kind by rememberSaveable { mutableStateOf<SourceKind?>(null) }
    var inspecting by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = records.filter { record ->
        (kind == null || record.source == kind) &&
            (query.isBlank() || listOf(record.title, record.excerpt, record.citation?.authors?.joinToString(" ").orEmpty()).any { it.contains(query.trim(), true) })
    }.let { list ->
        when (sort) {
            Sort.RECENT -> list.sortedByDescending { maxOf(it.playback?.updatedAt ?: 0, it.addedAt) }
            Sort.ADDED -> list.sortedByDescending { it.addedAt }
            Sort.TITLE -> list.sortedBy { it.title.lowercase() }
            Sort.LENGTH -> list.sortedByDescending { it.wordCount }
        }
    }
    val edge = if (breadth == Breadth.COMPACT) 18.dp else 32.dp
    LazyVerticalGrid(GridCells.Adaptive(262.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(edge, 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                ScreenTitle("Library", if (records.isEmpty()) "Nothing here yet." else "${records.size} ${if (records.size == 1) "document" else "documents"}, all stored on this tablet.") {
                    GoldButton("Add file", actions.file, icon = R.drawable.ic_plus, compact = true)
                    GoldButton("Web page", actions.link, icon = R.drawable.ic_link, finish = Finish.BURNISHED, compact = true)
                }
                if (records.isNotEmpty()) {
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Arrangement.spacedBy(12.dp)) {
                        GoldField(query, { query = it }, "Search your library", Modifier.widthIn(max = 420.dp), "Title, author or text")
                        GoldSegments(Sort.entries.map { it to it.label }, sort, { sort = it }, Modifier.padding(top = 24.dp))
                    }
                    val kinds = records.map { it.source }.distinct()
                    if (kinds.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldChip("Everything", kind == null, { kind = null })
                        kinds.sorted().forEach { option -> GoldChip(option.label, kind == option, { kind = if (kind == option) null else option }) }
                    }
                }
            }
        }
        items(shown, key = { it.id }) { record -> DocumentCard(record, model, Modifier.animateItem()) { inspecting = record.id } }
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            if (records.isEmpty()) EmptyNote("Add your first document", "Bring in a PDF, book, article or photo and it will be cleaned up for listening.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GoldButton("Open a file", actions.file, icon = R.drawable.ic_file)
                    GoldButton("Research", actions.research, icon = R.drawable.ic_search, finish = Finish.BURNISHED)
                }
            } else EmptyNote("No matches", "Try a different word or clear the filters.") {
                GoldButton("Clear filters", {
                    query = ""
                    kind = null
                }, finish = Finish.BURNISHED)
            }
        }
    }
    records.firstOrNull { it.id == inspecting }?.let { DetailsDialog(it, model) { inspecting = null } }
}

@Composable
private fun DocumentCard(record: DocumentRecord, model: AppViewModel, modifier: Modifier, onDetails: () -> Unit) {
    GlassCard(modifier.fillMaxWidth(), corner = 22.dp, onClick = { model.openDocument(record.id) }, padding = 0.dp) {
        Cover(record, Modifier.fillMaxWidth().height(128.dp))
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(record.title, style = Type.Subheading.copy(fontFamily = Type.Literata, fontSize = 17.sp, lineHeight = 22.sp), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(record.citation?.authors?.firstOrNull()?.let { if (record.citation.authors.size > 1) "$it and others" else it }, listeningTime(record.wordCount)).joinToString(" · "),
                style = Type.Small, color = LocalPalette.current.sand, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            GoldProgress(record.playback?.progress ?: 0f, "Read", Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                GoldIconButton(R.drawable.ic_play, "Listen to ${record.title}", { model.openDocument(record.id, play = true) }, finish = Finish.POLISHED, size = 44.dp)
                GoldIconButton(R.drawable.ic_queue, "Add ${record.title} to queue", { model.enqueue(record.id) }, size = 40.dp)
                GoldIconButton(R.drawable.ic_info, "Details of ${record.title}", onDetails, size = 40.dp)
                Box(Modifier.weight(1f), Alignment.CenterEnd) { GoldIconButton(R.drawable.ic_trash, "Delete ${record.title}", { model.delete(record) }, size = 40.dp) }
            }
        }
    }
}

/** A faceted sunset drawn from the document's id, so every title is recognisable at a glance. */
@Composable
fun Cover(record: DocumentRecord, modifier: Modifier) {
    val seed = record.id.hashCode()
    Box(
        modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).drawWithCache {
            val random = kotlin.random.Random(seed)
            val hues = listOf(Sunset.Magenta, Sunset.Crimson, Sunset.Copper, Sunset.Wine, Color(0xFF35245F), Color(0xFF4F1D4F))
            val first = hues[random.nextInt(hues.size)]
            val second = (hues - first)[random.nextInt(hues.size - 1)]
            val horizon = size.height * (0.5f + random.nextFloat() * 0.2f)
            val peaks = (0..4).map { Offset(size.width * it / 4f, horizon - random.nextFloat() * size.height * 0.34f) }
            val facets = peaks.zipWithNext().flatMap { (a, b) ->
                val foot = Offset((a.x + b.x) / 2, size.height)
                listOf(Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(foot.x, foot.y); close() } to random.nextFloat())
            }
            val ridge = Path().apply {
                moveTo(peaks[0].x, peaks[0].y)
                peaks.drop(1).forEach { lineTo(it.x, it.y) }
            }
            val sun = Offset(size.width * (0.25f + random.nextFloat() * 0.5f), horizon - size.height * 0.12f)
            onDrawBehind {
                drawRect(Brush.verticalGradient(listOf(Sunset.Indigo, first, Sunset.Ember)))
                drawCircle(Brush.radialGradient(listOf(Sunset.Champagne, Sunset.Ember.copy(alpha = 0.5f), Color.Transparent), sun, size.height * 0.55f), size.height * 0.55f, sun)
                drawCircle(Sunset.Champagne, size.height * 0.13f, sun)
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Transparent, 1f to Sunset.Obsidian.copy(alpha = 0.9f)))
                facets.forEach { (path, tone) -> drawPath(path, Brush.verticalGradient(listOf(second.copy(alpha = 0.95f), Sunset.Obsidian), startY = horizon - size.height * 0.3f), alpha = 0.7f + 0.3f * tone) }
                drawPath(ridge, Metal.Rim, style = Stroke(1.4.dp.toPx()))
            }
        },
        Alignment.TopStart,
    ) {
        Text(
            record.source.label, Modifier.padding(12.dp).background(Color(0xB30D0613), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            style = Type.Small.copy(fontSize = 12.sp), color = Sunset.Champagne,
        )
    }
}

/** Source, citation and a plain account of what the cleaner removed. */
@Composable
fun DetailsDialog(record: DocumentRecord, model: AppViewModel, onDismiss: () -> Unit) {
    var title by rememberSaveable(record.id) { mutableStateOf(record.title) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    GoldDialog("Document details", onDismiss, actions = {
        if (record.url.isNotBlank()) GoldButton("Open source", { runCatching { uri.openUri(record.url) } }, icon = R.drawable.ic_open, finish = Finish.BURNISHED)
        GoldButton("Done", {
            model.rename(record.id, title)
            onDismiss()
        })
    }) {
        GoldField(title, { title = it }, "Title")
        Text("${record.wordCount} words · ${record.chapterCount} ${if (record.chapterCount == 1) "section" else "sections"} · about ${listeningTime(record.wordCount)}", color = LocalPalette.current.sand)
        record.citation?.let { citation ->
            SectionTitle("Citation")
            androidx.compose.foundation.text.selection.SelectionContainer { Text(formatCitation(record.title, citation)) }
        }
        SectionTitle("What was cleaned up", detail = "Removed text is listed so nothing disappears without you knowing.")
        val report = record.report
        if (report.removed.isEmpty() && report.joinedLines == 0) Text("This text was already clean.")
        if (report.joinedLines > 0) Text("${report.joinedLines} broken lines rejoined, ${report.repairedHyphens} split words repaired.")
        if (report.footnotes > 0) Text("${report.footnotes} footnotes separated from the main text.")
        report.removed.groupBy { it.reason }.forEach { (reason, items) ->
            Column {
                Text("${reason.label} (${items.size})", style = Type.Subheading)
                items.groupingBy { it.text }.eachCount().entries.take(8).forEach { (text, count) ->
                    Text(if (count > 1) "“$text” × $count" else "“$text”", style = Type.Small, color = LocalPalette.current.sand, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

fun formatCitation(title: String, citation: ai.sourcereader.app.model.Citation): String = buildString {
    if (citation.authors.isNotEmpty()) append(citation.authors.take(6).joinToString(", ")).append(if (citation.authors.size > 6) ", et al. " else ". ")
    if (citation.year.isNotBlank()) append("(${citation.year}). ")
    append(title.trimEnd('.')).append(". ")
    if (citation.venue.isNotBlank()) append(citation.venue).append(". ")
    append(if (citation.doi.isNotBlank()) "https://doi.org/${citation.doi}" else citation.url)
}.trim()
