package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.voice.SignatureVoices
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.research.FullText
import ai.sourcereader.app.research.ResearchResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ColumnScope.SearchPanel(model: AppViewModel) {
    val state by model.search.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    fun run() {
        focus.clearFocus()
        model.runSearch()
    }
    GoldField(
        model.query, { model.query = it }, "Topic, author, title, DOI or a link", placeholder = "sleep and memory consolidation", onDone = ::run, keyboard = KeyboardOptions(imeAction = ImeAction.Search),
        trailing = { GoldIconButton(R.drawable.ic_search, "Search", ::run, size = 40.dp, finish = Finish.POLISHED, enabled = model.query.isNotBlank()) },
    )
    FlowRow(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        model.connectors.forEach { name -> GoldChip(name, name in state.enabled, { model.toggleConnector(name) }) }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 10.dp), color = Rose.Bronze, trackColor = Rose.Dust)
    val outcome = state.outcome
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (outcome == null && !state.busy) item {
            EmptyNote("Search open research", "Results come straight from open scholarly indexes. Where the full text is free it is fetched, cleaned and queued. Otherwise the abstract is. The citation is always kept.")
        }
        if (outcome != null && outcome.problems.isNotEmpty()) item {
            Text(outcome.problems.entries.joinToString("\n") { "${it.key}: ${it.value}" }, style = Type.Small, color = Rose.Alarm)
        }
        if (outcome != null && outcome.results.isEmpty()) item { EmptyNote("Nothing found", "Try fewer or broader words, or turn on more sources.") }
        items(outcome?.results.orEmpty(), key = { "${it.citation.connector}|${it.title}|${it.citation.doi}" }) { result ->
            ResultCard(result, result.title in state.fetching, state.queued.containsKey(result.title), model)
        }
    }
}

@Composable
private fun ResultCard(result: ResearchResult, fetching: Boolean, queued: Boolean, model: AppViewModel) {
    var open by rememberSaveable(result.title) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    val usable = result.fullText != FullText.NONE
    GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, padding = 16.dp, onClick = { open = !open }) {
        Text(result.title, style = Type.Subheading.copy(fontFamily = Type.Literata))
        Text(
            listOf(result.citation.authors.take(3).joinToString(", ") + if (result.citation.authors.size > 3) " and others" else "", result.citation.year, result.citation.venue).filter(String::isNotBlank).joinToString(" · "),
            Modifier.padding(top = 4.dp), style = Type.Small, color = LocalPalette.current.sand,
        )
        Text("${result.fullText.label} · ${result.connectors.joinToString(", ")}", Modifier.padding(top = 2.dp), style = Type.Small, color = if (result.fullText <= FullText.WEB) Rose.Bronze else LocalPalette.current.sand)
        if (result.abstract.isNotBlank()) Text(result.abstract, Modifier.padding(top = 8.dp), style = Type.Body.copy(fontSize = Type.Small.fontSize * 1.06f), maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            GoldButton(
                if (fetching) "Fetching…" else if (queued) "Queued" else "Queue to listen", { model.queueResult(result, false) },
                icon = if (queued) R.drawable.ic_check else R.drawable.ic_queue, compact = true, enabled = usable && !fetching && !queued,
            )
            GoldButton("Listen now", { model.queueResult(result, true) }, icon = R.drawable.ic_play, finish = Finish.BURNISHED, compact = true, enabled = usable && !fetching)
            if (result.citation.url.isNotBlank()) GoldButton("Source", { runCatching { uri.openUri(result.citation.url) } }, icon = R.drawable.ic_open, finish = Finish.BURNISHED, compact = true)
        }
    }
}

@Composable
fun ColumnScope.QueuePanel(model: AppViewModel) {
    val queue by model.queue.collectAsStateWithLifecycle()
    val records by model.records.collectAsStateWithLifecycle()
    val player by model.player.state.collectAsStateWithLifecycle()
    val documents = queue.documentIds.mapNotNull { id -> records.firstOrNull { it.id == id } }
    ToggleRow("Play the next one automatically", "When a document finishes, the one below it starts.", queue.autoAdvance, model::setAutoAdvance)
    val catalog by model.router.catalog.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    FlowRow(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        Text("Narrator", Modifier.align(Alignment.CenterVertically), style = Type.Subheading)
        SignatureVoices.ids.mapNotNull { id -> catalog.firstOrNull { it.id == id } }.forEach { voice ->
            GoldChip(voice.name, settings.narratorId == voice.id, { model.chooseNarrator(voice, null) }, icon = R.drawable.ic_voices)
        }
        if (settings.narratorId !in SignatureVoices.ids) catalog.firstOrNull { it.id == settings.narratorId }?.let { GoldChip(it.name, true, { model.sheet(null); model.show(Screen.VOICES) }, icon = R.drawable.ic_voices) }
    }
    if (documents.isNotEmpty()) Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        GoldButton("Play from the top", { model.playQueue() }, icon = R.drawable.ic_play, compact = true)
        Text("${listeningTime(documents.sumOf { it.wordCount })} in all", style = Type.Small, color = LocalPalette.current.sand)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (documents.isEmpty()) item {
            EmptyNote("Your queue is empty", "Add documents from the library or from research, and they will play one after another.") {
                GoldButton("Go to library", {
                    model.sheet(null)
                    model.show(Screen.LIBRARY)
                }, icon = R.drawable.ic_library, finish = Finish.BURNISHED)
            }
        }
        itemsIndexed(documents, key = { _, it -> it.id }) { index, record -> QueueRow(record, index, documents.size, player.documentId == record.id, model, Modifier.animateItem()) }
    }
}

@Composable
private fun QueueRow(record: DocumentRecord, index: Int, count: Int, current: Boolean, model: AppViewModel, modifier: Modifier) {
    GlassCard(modifier.fillMaxWidth(), corner = 20.dp, padding = 12.dp, onClick = { model.openDocument(record.id) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            GoldIconButton(R.drawable.ic_play, "Play ${record.title}", { model.openDocument(record.id, play = true) }, size = 42.dp, finish = if (current) Finish.POLISHED else Finish.BURNISHED)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(record.title, style = Type.Subheading)
                Text(if (current) "Playing now" else listeningTime(record.wordCount, 1 - (record.playback?.progress ?: 0f)), style = Type.Small, color = if (current) Rose.Bronze else LocalPalette.current.sand)
                val settings by model.settings.collectAsStateWithLifecycle()
                val catalog by model.router.catalog.collectAsStateWithLifecycle()
                catalog.firstOrNull { it.id == (record.narratorId ?: settings.narratorId) }?.let { Text("Read by ${it.name}", style = Type.Small, color = LocalPalette.current.sand) }
            }
            GoldIconButton(R.drawable.ic_up, "Move ${record.title} up", { model.moveInQueue(record.id, -1) }, size = 38.dp, enabled = index > 0)
            GoldIconButton(R.drawable.ic_down, "Move ${record.title} down", { model.moveInQueue(record.id, 1) }, size = 38.dp, enabled = index < count - 1)
            GoldIconButton(R.drawable.ic_close, "Remove ${record.title} from queue", { model.dequeue(record.id) }, size = 38.dp)
        }
    }
}
