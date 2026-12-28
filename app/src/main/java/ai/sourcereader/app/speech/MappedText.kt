package ai.sourcereader.app.speech

/**
 * Text that remembers where every character came from. Pronunciation rules change what is spoken,
 * so [origin] is what lets a spoken word light up the word that is actually on the page.
 */
class MappedText(val text: String, val origin: IntArray) {
    init {
        require(text.length == origin.size)
    }

    fun isBlank() = text.none(Char::isLetterOrDigit)

    fun slice(start: Int, end: Int) = MappedText(text.substring(start, end), origin.copyOfRange(start, end))

    fun trim(): MappedText {
        val first = text.indexOfFirst { !it.isWhitespace() }
        if (first < 0) return MappedText("", IntArray(0))
        return slice(first, text.indexOfLast { !it.isWhitespace() } + 1)
    }

    fun replace(pattern: Regex, budgetMs: Long = 0, transform: (MatchResult) -> String): MappedText {
        val input: CharSequence = if (budgetMs > 0) DeadlineSequence(text, System.nanoTime() + budgetMs * 1_000_000) else text
        val out = StringBuilder()
        val map = ArrayList<Int>(text.length)
        var cursor = 0
        for (match in pattern.findAll(input)) {
            if (match.range.isEmpty()) continue
            for (i in cursor until match.range.first) {
                out.append(text[i])
                map += origin[i]
            }
            val replacement = transform(match)
            val length = match.range.last - match.range.first + 1
            replacement.forEachIndexed { i, c ->
                out.append(c)
                map += origin[match.range.first + i * length / replacement.length]
            }
            cursor = match.range.last + 1
        }
        if (cursor == 0) return this
        for (i in cursor until text.length) {
            out.append(text[i])
            map += origin[i]
        }
        return MappedText(out.toString(), map.toIntArray())
    }

    companion object {
        fun of(source: String, start: Int, end: Int) = MappedText(source.substring(start, end), IntArray(end - start) { start + it })
    }

    /** Aborts pathological user regexes instead of freezing narration. */
    private class DeadlineSequence(private val inner: CharSequence, private val deadline: Long) : CharSequence {
        override val length get() = inner.length
        override fun get(index: Int): Char {
            if (System.nanoTime() > deadline) throw RegexTimeout()
            return inner[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int) = DeadlineSequence(inner.subSequence(startIndex, endIndex), deadline)
        override fun toString() = inner.toString()
    }
}

class RegexTimeout : RuntimeException("That pattern takes too long to match. Try a simpler one.")
