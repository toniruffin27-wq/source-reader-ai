package ai.sourcereader.app.playback

import ai.sourcereader.app.voice.AlignedCharacter

data class WordSpan(val text: String, val startOffset: Int, val endOffset: Int, val startMs: Long, val endMs: Long)

object TimestampAligner {
    fun alignWords(text: String, offsets: Int = 0, alignment: List<AlignedCharacter>): List<WordSpan> {
        if (alignment.isEmpty()) return fallback(text, offsets)
        val spans = mutableListOf<WordSpan>()
        var localOffset = 0
        alignment.joinToString("") { it.character }.split(Regex("\\s+")).forEach { word ->
            if (word.isBlank()) return@forEach
            val start = text.indexOf(word, localOffset)
            if (start >= 0) {
                val end = start + word.length
                val first = alignment.indexOfFirst { it.character.isNotBlank() && it.startMs >= 0 }
                val startMs = alignment.getOrNull(first)?.startMs ?: 0L
                val endMs = alignment.getOrNull((first + word.length).coerceAtMost(alignment.lastIndex))?.endMs
                    ?: alignment.lastOrNull()?.endMs ?: startMs
                spans += WordSpan(word, offsets + start, offsets + end, startMs, endMs)
                localOffset = end
            }
        }
        return spans.ifEmpty { fallback(text, offsets) }
    }

    fun fallback(text: String, offsets: Int = 0, durationMs: Long = 0L): List<WordSpan> {
        val words = Regex("\\S+").findAll(text)
        val list = words.toList()
        return list.mapIndexed { index, match ->
            val startMs = if (durationMs <= 0L || list.isEmpty()) 0L else durationMs * index / list.size
            val endMs = if (durationMs <= 0L || list.isEmpty()) 0L else durationMs * (index + 1) / list.size
            WordSpan(match.value, offsets + match.range.first, offsets + match.range.last + 1, startMs, endMs)
        }
    }

    fun scrubOffset(positionMs: Long, alignment: List<AlignedCharacter>, fallbackTextLength: Int): Int {
        if (alignment.isEmpty()) return ((positionMs.coerceAtLeast(0L) * fallbackTextLength) / 4_000L).toInt().coerceIn(0, fallbackTextLength)
        val index = alignment.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
        return index.coerceIn(0, fallbackTextLength)
    }
}
