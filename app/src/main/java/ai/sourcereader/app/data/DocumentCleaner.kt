package ai.sourcereader.app.data

import android.text.Html
import android.text.Spanned
import java.util.Locale

object DocumentCleaner {
    private val pageNumber = Regex("(?m)^\\s*(?:page\\s+)?\\d{1,4}\\s*$", RegexOption.IGNORE_CASE)
    private val citation = Regex("\\[(?:\\d{1,3}(?:\\s*[-,]\\s*\\d{1,3})*)\\]")

    fun cleanText(raw: String, removeCitationMarkers: Boolean = false): String {
        var text = raw
            .replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("(?m)(?<=\\p{L})-\\n(?=\\p{Ll})"), "")
            .replace(Regex("[\\t\\x0B\\f]+"), " ")
            .replace(Regex("(?m)^[\\p{Zs} ]+|[\\p{Zs} ]+$"), "")
            .replace(Regex("(?m)\\n{3,}"), "\n\n")

        val sourceLines = text.lineSequence().toList()
        val repeatedHeaders = sourceLines
            .filter { it.trim().length >= 8 }
            .groupingBy { it.trim().lowercase(Locale.ROOT) }
            .eachCount()
            .filterValues { it >= 3 }
            .keys
        val cleanedLines = mutableListOf<String>()
        var afterPageNumber = false
        sourceLines.forEach { line ->
            if (pageNumber.matches(line)) {
                while (cleanedLines.lastOrNull()?.isBlank() == true) cleanedLines.removeAt(cleanedLines.lastIndex)
                afterPageNumber = true
            } else if (line.trim().lowercase(Locale.ROOT) in repeatedHeaders) {
                afterPageNumber = false
            } else if (afterPageNumber && line.isBlank()) {
                Unit
            } else {
                cleanedLines += line
                afterPageNumber = false
            }
        }
        text = cleanedLines.joinToString("\n")

        if (removeCitationMarkers) {
            text = text.replace(citation, "").replace(Regex("[ \\t]{2,}"), " ")
        }
        return text.trim()
    }

    fun cleanHtml(html: String): String {
        val main = html
            .replace(Regex("(?is)<(head|script|style|noscript|svg|iframe|nav|header|footer|aside|form)\\b[^>]*>.*?</\\1\\s*>"), " ")
            .replace(Regex("(?is)<!--.*?-->"), " ")
            .replace(Regex("(?is)<(br|/p|/div|/article|/section|/h[1-6]|/li|/tr)\\b[^>]*>"), "\n")
            .replace(Regex("(?is)<[^>]+>"), " ")
        val decoded: Spanned = Html.fromHtml(main, Html.FROM_HTML_MODE_COMPACT)
        return cleanText(decoded.toString())
    }

    fun chapters(text: String): List<Int> {
        val headings = Regex("(?m)^\\s*(?:#{1,6}\\s+|(?:chapter|part|section)\\s+[\\divxlcdm]+\\b|[A-Z][^.!?]{2,80})\\s*$", RegexOption.IGNORE_CASE)
        val offsets = headings.findAll(text).map { match ->
            match.range.first + match.value.indexOfFirst { !it.isWhitespace() }
        }.toList()
        return (listOf(0) + offsets.dropWhile { it == 0 }).distinct().sorted()
    }

    fun nextChapter(text: String, cursor: Int, forward: Boolean): Int {
        val positions = chapters(text)
        return if (forward) positions.firstOrNull { it > cursor } ?: text.length
        else positions.lastOrNull { it < cursor } ?: 0
    }

    fun sentenceAt(text: String, offset: Int): IntRange? {
        if (text.isEmpty()) return null
        val cursor = offset.coerceIn(0, text.lastIndex)
        val start = (text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), cursor - 1) + 1)
            .coerceAtMost(text.lastIndex)
        val end = text.indexOfAny(charArrayOf('.', '!', '?', '\n'), cursor)
            .let { if (it < 0) text.lastIndex else it }
        return start..end
    }

    fun wordAt(text: String, offset: Int): IntRange? {
        if (text.isEmpty()) return null
        val cursor = offset.coerceIn(0, text.lastIndex)
        if (!text[cursor].isLetterOrDigit()) return null
        var start = cursor
        var end = cursor
        while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '\'')) start--
        while (end < text.lastIndex && (text[end + 1].isLetterOrDigit() || text[end + 1] == '\'')) end++
        return start..end
    }

    fun normalizeForSpeech(text: String, pronunciationRules: Map<String, String>): String {
        var result = text
        pronunciationRules.entries
            .sortedByDescending { it.key.length }
            .forEach { (word, pronunciation) ->
                if (word.isNotBlank()) {
                    result = result.replace(
                        Regex("(?i)(?<![\\p{L}\\p{N}])${Regex.escape(word)}(?![\\p{L}\\p{N}])"),
                        pronunciation,
                    )
                }
            }
        return result
            .replace(Regex("<break\\s+time=['\"](\\d+(?:\\.\\d+)?)s?['\"]\\s*/?>", RegexOption.IGNORE_CASE), ", ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun languageTag(text: String): String = Locale.getDefault().toLanguageTag()
}
