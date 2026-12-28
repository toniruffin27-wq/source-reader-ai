package ai.sourcereader.app.clean

import ai.sourcereader.app.model.Block
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.Chapter
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.Sentence
import ai.sourcereader.app.speech.ProsodyMarkup
import java.security.MessageDigest

/**
 * Turns cleaned blocks into the canonical text plus chapter/paragraph/sentence units.
 *
 * Ids are derived from content and occurrence rather than position, so annotations, speaker
 * overrides and cached audio survive edits elsewhere in the document.
 */
object DocumentAssembler {
    private const val SEPARATOR = "\n\n"
    private const val UNTITLED_CHAPTER_WORDS = 3_500

    fun assemble(source: List<RawBlock>, parseMarkup: Boolean = false): DocumentContent {
        val text = StringBuilder()
        var bytes = 0
        val occurrences = mutableMapOf<String, Int>()
        val marks = mutableListOf<ai.sourcereader.app.model.ProsodyMark>()
        fun stableId(prefix: String, value: String): String {
            val hash = hash(value)
            val count = occurrences.merge("$prefix$hash", 1, Int::plus)!!
            return if (count == 1) "$prefix$hash" else "$prefix$hash-$count"
        }

        val blocks = source.mapNotNull { raw ->
            val parsed = if (parseMarkup && raw.kind != BlockKind.CODE) ProsodyMarkup.parse(raw.text) else ProsodyMarkup.Parsed(raw.text, emptyList())
            if (parsed.text.isBlank()) return@mapNotNull null
            if (text.isNotEmpty()) {
                text.append(SEPARATOR)
                bytes += SEPARATOR.length
            }
            val start = text.length
            val byteStart = bytes
            text.append(parsed.text)
            bytes += parsed.text.toByteArray(Charsets.UTF_8).size
            marks += parsed.marks.map { it.copy(start = it.start + start, end = it.end + start) }
            val ranges = if (raw.kind == BlockKind.TITLE || raw.kind == BlockKind.HEADING) listOf(start until text.length)
            else SentenceSplitter.split(parsed.text, start)
            Block(
                id = stableId("b", "${raw.kind}|${parsed.text}"),
                kind = raw.kind,
                start = start,
                end = text.length,
                byteStart = byteStart,
                byteEnd = bytes,
                level = raw.level,
                sentences = ranges.map { Sentence(stableId("s", text.substring(it.first, it.last + 1)), it.first, it.last + 1) },
            )
        }
        val canonical = text.toString()
        val chapters = chapters(blocks, canonical)
        val numbered = blocks.mapIndexed { index, block -> block.copy(chapter = chapters.indexOfFirst { index in it.firstBlock..it.lastBlock }.coerceAtLeast(0)) }
        return DocumentContent(canonical, numbered, chapters, marks)
    }

    private fun chapters(blocks: List<Block>, text: String): List<Chapter> {
        if (blocks.isEmpty()) return emptyList()
        val headings = blocks.withIndex().filter { it.value.kind == BlockKind.HEADING || it.value.kind == BlockKind.TITLE }
        val counts = headings.groupingBy { it.value.level }.eachCount()
        val level = counts.keys.sorted().firstOrNull { counts.getValue(it) >= 2 } ?: counts.keys.minOrNull()
        val starts = if (level != null) headings.filter { it.value.level <= level }.map { it.index }.toMutableList() else mutableListOf()
        // A heading directly under another (title page, "Chapter One" + chapter name) opens one chapter, not two.
        starts.removeAll { it - 1 in starts && blocks[it - 1].kind != BlockKind.PARAGRAPH }
        if (starts.isEmpty()) {
            var words = 0
            blocks.forEachIndexed { index, block ->
                if (index == 0 || words >= UNTITLED_CHAPTER_WORDS && block.kind == BlockKind.PARAGRAPH) {
                    starts += index
                    words = 0
                }
                words += countWords(text.substring(block.start, block.end))
            }
        } else if (starts.first() != 0) {
            starts.add(0, 0)
        }
        return starts.mapIndexed { i, first ->
            val last = (starts.getOrNull(i + 1) ?: blocks.size) - 1
            val opening = blocks[first]
            val heading = opening.kind == BlockKind.HEADING || opening.kind == BlockKind.TITLE
            val next = blocks.getOrNull(first + 1)?.takeIf { heading && it.kind == BlockKind.HEADING && first + 1 <= last }
            // "Chapter One" + "The Lamp" read as one name; a book title directly above its first chapter does not.
            val named = if (next == null) listOf(opening) else if (level != null && opening.level < level && next.level == level) listOf(next) else if (opening.end - opening.start < 24) listOf(opening, next) else listOf(opening)
            val title = when {
                heading -> named.joinToString(" · ") { text.substring(it.start, it.end) }
                level == null && starts.size > 1 -> "Part ${i + 1}"
                else -> "Opening"
            }
            Chapter("c${hash("$title|$i")}", title.take(120), opening.start, blocks[last].end, first, last)
        }
    }

    fun countWords(text: String): Int {
        var count = 0
        var inside = false
        for (c in text) {
            val word = c.isLetterOrDigit()
            if (word && !inside) count++
            inside = word || inside && (c == '\'' || c == '’' || c == '-')
        }
        return count
    }

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        .take(6).joinToString("") { "%02x".format(it) }
}
