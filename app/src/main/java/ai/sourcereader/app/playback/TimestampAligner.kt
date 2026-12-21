package ai.sourcereader.app.playback

import ai.sourcereader.app.voice.AlignedCharacter

data class WordSpan(val text: String, val startOffset: Int, val endOffset: Int, val startMs: Long, val endMs: Long)

object TimestampAligner {
    fun alignWords(text: String, offsets: Int = 0, alignment: List<AlignedCharacter>): List<WordSpan> {
        if (alignment.isEmpty()) return fallback(text, offsets)
        val spans = Regex("\\S+").findAll(text).mapNotNull { match ->
            val start = match.range.first
            val endExclusive = match.range.last + 1
            val first = alignment.getOrNull(start) ?: return@mapNotNull null
            val last = alignment.getOrNull(endExclusive - 1) ?: return@mapNotNull null
            WordSpan(match.value, offsets + start, offsets + endExclusive, first.startMs, last.endMs)
        }
        return spans.toList().ifEmpty { fallback(text, offsets) }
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
