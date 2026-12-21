package ai.sourcereader.app.data

import ai.sourcereader.app.model.SpeechSegment

object SpeechChunker {
    fun split(text: String, maxChars: Int = 2_500): List<SpeechSegment> {
        require(maxChars >= 100) { "Speech chunks must be at least 100 characters." }
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<SpeechSegment>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + maxChars, text.length)
            if (end < text.length) {
                val sentence = text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), end - 1)
                val whitespace = text.lastIndexOf(' ', end - 1)
                val boundary = maxOf(sentence, whitespace)
                if (boundary > start + maxChars / 2) end = boundary + 1
            }
            val segment = text.substring(start, end)
            if (segment.isNotBlank()) result += SpeechSegment(segment, start)
            start = end
        }
        return result
    }

    fun dialogue(text: String): List<SpeechSegment> {
        val lines = text.splitToSequence('\n')
        val result = mutableListOf<SpeechSegment>()
        var offset = 0
        val speakerLine = Regex("^\\s*([^:\\n]{1,40}):\\s+(.+)$")
        for (line in lines) {
            val match = speakerLine.matchEntire(line)
            if (match == null) {
                if (line.isNotBlank()) result += SpeechSegment(line, offset)
            } else {
                result += SpeechSegment(match.groupValues[2], offset + match.groups[2]!!.range.first, match.groupValues[1].trim())
            }
            offset += line.length + 1
        }
        return result
    }
}
