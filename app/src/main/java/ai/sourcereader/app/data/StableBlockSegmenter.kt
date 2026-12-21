package ai.sourcereader.app.data

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.DocumentBlock
import java.util.UUID

object StableBlockSegmenter {
    fun segment(text: String): List<DocumentBlock> {
        if (text.isBlank()) return emptyList()
        val blocks = mutableListOf<DocumentBlock>()
        var start = 0
        text.split(Regex("\\n\\s*\\n")).forEach { paragraph ->
            val absoluteStart = text.indexOf(paragraph, start).coerceAtLeast(0)
            val absoluteEnd = (absoluteStart + paragraph.length).coerceAtMost(text.length)
            val trimmed = paragraph.trim()
            if (trimmed.isNotBlank()) {
                val heading = Regex("^#{1,6}\\s+(.+)$").matchEntire(trimmed)
                val chapter = Regex("^(chapter|part|section)\\s+[\\p{N}\\p{Lu}]+\\b.*$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
                val kind = when {
                    heading != null -> BlockKind.HEADING
                    chapter != null -> BlockKind.HEADING
                    Regex("^\\[\\d+\\]\\s+.+$").matches(trimmed) -> BlockKind.FOOTNOTE
                    Regex("^([^:]{1,40}):\\s+.+$").matches(trimmed) -> BlockKind.DIALOGUE
                    else -> BlockKind.PARAGRAPH
                }
                val level = heading?.let { trimmed.takeWhile { char -> char == '#' }.length } ?: 0
                val stableId = UUID.nameUUIDFromBytes(
                    "$absoluteStart:$absoluteEnd:$kind:$trimmed".toByteArray(Charsets.UTF_8),
                ).toString()
                blocks += DocumentBlock(
                    id = stableId,
                    kind = kind,
                    text = trimmed,
                    startOffset = absoluteStart,
                    endOffset = absoluteEnd,
                    headingLevel = level,
                )
            }
            start = absoluteEnd
        }
        return blocks
    }
}
