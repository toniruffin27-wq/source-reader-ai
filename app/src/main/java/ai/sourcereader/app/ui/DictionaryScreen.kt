package ai.sourcereader.app.ui

import ai.sourcereader.app.R
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.RuleKind
import ai.sourcereader.app.speech.MappedText
import ai.sourcereader.app.speech.SpeechNormalizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
fun DictionaryScreen(model: AppViewModel, breadth: Breadth) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val records by model.records.collectAsStateWithLifecycle()
    val player by model.player.state.collectAsStateWithLifecycle()
    val open = records.firstOrNull { it.id == player.documentId }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<PronunciationRule, String?>?>(null) }
    var isNew by remember { mutableStateOf(false) }
    val entries: List<Pair<PronunciationRule, DocumentRecord?>> = settings.rules.map { it to null } + records.flatMap { record -> record.rules.map { it to record } }
    val shown = entries.filter { (rule, _) -> query.isBlank() || rule.pattern.contains(query, true) || rule.replacement.contains(query, true) }.sortedBy { it.first.pattern.lowercase() }
    val edge = if (breadth == Breadth.COMPACT) 18.dp else 32.dp

    LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(edge, 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ScreenTitle("Dictionary", "Teach the narrator names, acronyms and anything it says wrong.") {
                    GoldButton("Add a word", {
                        isNew = true
                        editing = PronunciationRule(pattern = "", replacement = "") to open?.id
                    }, icon = R.drawable.ic_plus, compact = true)
                }
                Bench(model, open)
                if (entries.size > 6) GoldField(query, { query = it }, "Search the dictionary")
            }
        }
        items(shown, key = { (rule, record) -> "${record?.id}-${rule.id}" }) { (rule, record) ->
            GlassCard(Modifier.fillMaxWidth().animateItem(), corner = 20.dp, padding = 15.dp) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(rule.pattern, style = Type.Subheading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(rule.replacement.ifBlank { "Spelled out" }, color = Sunset.Champagne, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${rule.kind.label} · ${record?.let { "Only in ${it.title}" } ?: "Everywhere"}", style = Type.Small, color = LocalPalette.current.sand, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GoldSwitch(rule.enabled, { model.saveRule(rule.copy(enabled = it), record?.id) }, "Use ${rule.pattern}")
                }
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                    GoldIconButton(R.drawable.ic_play, "Hear ${rule.pattern}", {
                        model.router.find(settings.narratorId)?.let { model.auditions.toggle(it, settings.prosody, rule.replacement.ifBlank { rule.pattern.toList().joinToString(" ") }) }
                    }, size = 38.dp, enabled = rule.kind != RuleKind.REGEX, finish = Finish.POLISHED)
                    GoldIconButton(R.drawable.ic_edit, "Edit ${rule.pattern}", {
                        isNew = false
                        editing = rule to (record?.id ?: open?.id)
                    }, size = 38.dp)
                    GoldIconButton(R.drawable.ic_trash, "Delete ${rule.pattern}", { model.deleteRule(rule, record?.id) }, size = 38.dp)
                }
            }
        }
        if (entries.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyNote("No entries yet", "Add one here, or select a word while reading and choose Pronounce.") }
    }
    editing?.let { (rule, documentId) -> RuleDialog(rule, documentId, model, isNew) { editing = null } }
}

/** Shows exactly what the voice will be asked to say. */
@Composable
private fun Bench(model: AppViewModel, open: DocumentRecord?) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val audition by model.auditions.state.collectAsStateWithLifecycle()
    var line by rememberSaveable { mutableStateOf("Dr. Nguyen's arXiv paper [12] measured 42 km/h winds — see https://example.org/data.") }
    val rules = open?.rules.orEmpty() + settings.rules
    val spoken = remember(line, rules, settings.skipCitations, settings.shortenLinks) { SpeechNormalizer(rules, settings.skipCitations, settings.shortenLinks).normalize(MappedText.of(line, 0, line.length)).text }
    GlassCard(Modifier.fillMaxWidth()) {
        GoldField(line, { line = it.take(300) }, "Try a sentence", singleLine = false)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            val voice = model.router.find(settings.narratorId)
            if (voice != null) AuditionButton(voice, audition) { model.auditions.toggle(voice, settings.prosody, spoken) }
            Column(Modifier.weight(1f)) {
                Text("The narrator will say", style = Type.Small, color = LocalPalette.current.sand)
                Text(spoken.ifBlank { "Nothing" }, style = Type.Body.copy(fontFamily = Type.Literata), color = Sunset.Champagne)
            }
        }
        audition.problem?.let { Text(it, color = Sunset.Alarm, style = Type.Small) }
    }
}
