package ai.sourcereader.app.speech

import ai.sourcereader.app.model.Block
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.Sentence

/** A stretch of one sentence in one voice. */
data class SpokenSpan(val text: MappedText, val voiceId: String, val speaker: String)

/** Everything needed to render one sentence. */
data class Utterance(
    val sentence: Sentence,
    val spans: List<SpokenSpan>,
    val marks: List<ProsodyMark>,
    val leadPauseMs: Int,
    val tailPauseMs: Int,
)

data class NarrationUnit(val sentence: Sentence, val block: Block)

/**
 * Resolves a document plus the reader's choices into speakable sentences. Pure and cheap to
 * rebuild, so any change to voices, rules or prosody simply produces a new plan.
 */
class NarrationPlan(
    val content: DocumentContent,
    record: DocumentRecord,
    private val settings: ReaderSettings,
    attribution: Attribution,
) {
    private val narrator = record.narratorId ?: settings.narratorId
    private val voices = record.characters.associate { it.name to it.voiceId }
    private val multiVoice = record.multiVoice
    private val overrides = record.speakerOverrides
    private val turns = attribution.turns
    private val marks = (content.marks + record.marks).sortedBy { it.start }
    private val normalizer = SpeechNormalizer(record.rules + settings.rules, settings.skipCitations, settings.shortenLinks)
    private val readFootnotes = record.readFootnotes ?: settings.readFootnotes

    val units: List<NarrationUnit> = content.blocks
        .filter { it.kind != BlockKind.FOOTNOTE || readFootnotes }
        .flatMap { block -> block.sentences.map { NarrationUnit(it, block) } }
        .filter { unit -> speakable(unit) }

    private fun speakable(unit: NarrationUnit): Boolean {
        val length = unit.sentence.end - unit.sentence.start
        // Only short units can turn out to be nothing but a citation or a symbol.
        return length > 120 || !normalizer.normalize(MappedText.of(content.text, unit.sentence.start, unit.sentence.end), unit.block.kind).isBlank()
    }

    fun indexOfOffset(offset: Int): Int {
        if (units.isEmpty()) return -1
        val index = units.indexOfFirst { it.sentence.end > offset }
        return if (index < 0) units.lastIndex else index
    }

    fun indexOfSentence(id: String): Int = units.indexOfFirst { it.sentence.id == id }

    fun chapterOf(index: Int): Int = units.getOrNull(index)?.block?.chapter ?: 0

    fun firstOfChapter(chapter: Int): Int = units.indexOfFirst { it.block.chapter >= chapter }

    fun voiceFor(speaker: String): String = voices[speaker] ?: narrator

    /** Who is speaking at the start of the spoken part of a sentence, for display. */
    fun speakerOf(sentence: Sentence): String =
        overrides[sentence.id] ?: turns.firstOrNull { it.start < sentence.end && it.end > sentence.start }?.speaker ?: Role.NARRATOR

    fun utterance(index: Int): Utterance {
        val unit = units[index]
        val sentence = unit.sentence
        val sentenceMarks = marks.filter { it.start <= sentence.end && it.end >= sentence.start && (it.end > it.start || it.start < sentence.end || it.start == unit.block.end) }
        val spans = segments(sentence).flatMap { (range, speaker) ->
            val voice = if (multiVoice) voiceFor(speaker) else narrator
            val spoken = normalizer.normalize(MappedText.of(content.text, range.first, range.last + 1), unit.block.kind, sentenceMarks)
            if (spoken.isBlank()) emptyList() else listOf(SpokenSpan(spoken, voice, speaker))
        }
        val prosody = settings.prosody
        val isHeading = unit.block.kind == BlockKind.HEADING || unit.block.kind == BlockKind.TITLE
        val endsBlock = unit.block.sentences.last().id == sentence.id
        val tail = when {
            isHeading -> prosody.headingPauseMs
            endsBlock -> prosody.paragraphPauseMs
            else -> prosody.sentencePauseMs
        }
        return Utterance(
            sentence = sentence,
            spans = mergeAdjacent(spans),
            marks = sentenceMarks.filter { it.kind != MarkKind.SPELL && it.kind != MarkKind.SUBSTITUTE },
            leadPauseMs = if (isHeading && index > 0) prosody.headingPauseMs / 3 else 0,
            tailPauseMs = tail,
        )
    }

    private fun segments(sentence: Sentence): List<Pair<IntRange, String>> {
        val here = turns.filter { it.start < sentence.end && it.end > sentence.start }
        val override = overrides[sentence.id]
        if (override != null && here.none { it.speaker !in Role.reserved }) return listOf((sentence.start until sentence.end) to override)
        val result = mutableListOf<Pair<IntRange, String>>()
        var cursor = sentence.start
        for (turn in here) {
            val start = maxOf(turn.start, sentence.start)
            val end = minOf(turn.end, sentence.end)
            if (start > cursor) result += (cursor until start) to Role.NARRATOR
            if (end > maxOf(start, cursor)) result += (maxOf(start, cursor) until end) to (override ?: turn.speaker)
            cursor = maxOf(cursor, end)
        }
        if (cursor < sentence.end) result += (cursor until sentence.end) to Role.NARRATOR
        return result
    }

    private fun mergeAdjacent(spans: List<SpokenSpan>): List<SpokenSpan> {
        val result = mutableListOf<SpokenSpan>()
        for (span in spans) {
            val last = result.lastOrNull()
            if (last != null && last.voiceId == span.voiceId) {
                val join = last.text.origin.last()
                result[result.lastIndex] = last.copy(
                    text = MappedText("${last.text.text} ${span.text.text}", last.text.origin + intArrayOf(join) + span.text.origin),
                )
            } else {
                result += span
            }
        }
        return result
    }
}
