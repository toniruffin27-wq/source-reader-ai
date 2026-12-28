package ai.sourcereader.app.clean

object SentenceSplitter {
    private val abbreviations = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "rev", "gen", "col", "sgt", "capt", "lt", "hon", "gov", "sen", "rep",
        "vs", "etc", "e.g", "i.e", "cf", "al", "fig", "figs", "eq", "eqs", "sec", "ch", "vol", "no", "nos", "pp", "p", "ed", "eds", "approx",
        "inc", "ltd", "co", "corp", "dept", "est", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "a.m", "p.m", "viz", "ca",
    )
    /** Abbreviations that commonly end a sentence, so a following capital does split. */
    private val mayEnd = setOf("etc", "al", "a.m", "p.m", "inc", "ltd", "co", "corp", "jr", "sr")
    private val noteMarker = Regex("(?:\\[\\d{1,3}]|[¹²³⁴⁵⁶⁷⁸⁹⁰]{1,3})+")
    private const val CLOSERS = "\"'”’)]»"

    fun split(text: String, base: Int = 0): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var start = 0
        var i = 0
        fun push(endExclusive: Int) {
            var s = start
            var e = endExclusive
            while (s < e && text[s].isWhitespace()) s++
            while (e > s && text[e - 1].isWhitespace()) e--
            if (e > s) {
                if (text.substring(s, e).any(Char::isLetterOrDigit) || result.isEmpty()) result += (base + s) until (base + e)
                else result[result.lastIndex] = result.last().first until (base + e)
            }
            start = endExclusive
        }
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') {
                push(i)
            } else if (c in "。！？") {
                push(i + 1)
            } else if (c in ".!?…") {
                var end = i + 1
                while (end < text.length && text[end] in ".!?…") end++
                while (end < text.length && text[end] in CLOSERS) end++
                noteMarker.matchAt(text, end)?.let { end = it.range.last + 1 }
                while (end < text.length && text[end] in CLOSERS) end++
                val atBoundary = end >= text.length || text[end].isWhitespace()
                if (atBoundary && isSentenceEnd(text, i, end)) push(end)
                i = end - 1
            }
            i++
        }
        push(text.length)
        return result
    }

    private fun isSentenceEnd(text: String, dot: Int, end: Int): Boolean {
        val next = (end until text.length).firstOrNull { !text[it].isWhitespace() } ?: return true
        val following = text.substring(next, minOf(text.length, next + 2)).firstOrNull { it.isLetterOrDigit() }
        if (text[dot] == '.') {
            var wordStart = dot
            while (wordStart > 0 && (text[wordStart - 1].isLetterOrDigit() || text[wordStart - 1] == '.')) wordStart--
            val word = text.substring(wordStart, dot).lowercase()
            val isInitial = word.length == 1 && word != "i" && text[wordStart].isUpperCase()
            if (isInitial) return false
            if (word in abbreviations) return word in mayEnd && following?.isUpperCase() == true
        }
        // `"Who goes there?" he called` and `Yahoo! announced` continue the same sentence.
        return following == null || !following.isLowerCase()
    }
}
