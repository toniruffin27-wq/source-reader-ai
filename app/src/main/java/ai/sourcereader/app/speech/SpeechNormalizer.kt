package ai.sourcereader.app.speech

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.RuleKind

/** Decides what is said for what is written. Never changes the page, only the spoken form. */
class SpeechNormalizer(
    rules: List<PronunciationRule>,
    private val skipCitations: Boolean = true,
    private val shortenLinks: Boolean = true,
) {
    private class Compiled(val rule: PronunciationRule, val pattern: Regex)

    private val compiled = rules.filter { it.enabled && it.pattern.isNotBlank() }
        .sortedByDescending { it.pattern.length }
        .mapNotNull { rule -> compile(rule).getOrNull()?.let { Compiled(rule, it) } }

    fun normalize(input: MappedText, kind: BlockKind = BlockKind.PARAGRAPH, marks: List<ProsodyMark> = emptyList()): MappedText {
        var text = applyMarks(input, marks)
        if (skipCitations) {
            text = text.replace(numericCitation) { "" }.replace(superscript) { "" }.replace(authorCitation) { "" }
        }
        if (shortenLinks) text = text.replace(link) { "link to ${it.groupValues[1]}" }.replace(doi) { "D O I reference" }
        for (entry in compiled) {
            text = runCatching { text.replace(entry.pattern, RULE_BUDGET_MS) { spoken(entry.rule, it) } }.getOrDefault(text)
        }
        if (kind == BlockKind.HEADING || kind == BlockKind.TITLE) {
            text = text.replace(shouting) { it.value.first() + it.value.drop(1).lowercase() }
        }
        return text
            .replace(leadingBullet) { "" }
            .replace(dash) { ", " }
            .replace(ampersand) { " and " }
            .replace(decoration) { " " }
            .replace(spaceBeforePunctuation) { it.groupValues[1] }
            .replace(whitespace) { " " }
            .trim()
    }

    private fun applyMarks(input: MappedText, marks: List<ProsodyMark>): MappedText {
        var text = input
        for (mark in marks) {
            if (mark.kind != MarkKind.SPELL && mark.kind != MarkKind.SUBSTITUTE) continue
            val first = text.origin.indexOfFirst { it >= mark.start }
            val last = text.origin.indexOfLast { it < mark.end }
            if (first < 0 || last < first) continue
            val original = text.text.substring(first, last + 1)
            val spoken = if (mark.kind == MarkKind.SPELL) original.filter(Char::isLetterOrDigit).toList().joinToString(" ") else mark.text
            val origin = IntArray(spoken.length) { text.origin[first + it * (last - first + 1) / spoken.length] }
            text = MappedText(
                text.text.substring(0, first) + spoken + text.text.substring(last + 1),
                text.origin.copyOfRange(0, first) + origin + text.origin.copyOfRange(last + 1, text.origin.size),
            )
        }
        return text
    }

    companion object {
        private const val RULE_BUDGET_MS = 60L
        private val numericCitation = Regex("\\s?\\[\\^?\\d{1,3}(?:\\s*[-–,;]\\s*\\d{1,3})*]")
        private val superscript = Regex("[¹²³⁴⁵⁶⁷⁸⁹⁰]+")
        private val authorCitation = Regex("\\s?\\((?:e\\.g\\.,? |see |cf\\. )?\\p{Lu}[^()]{1,80}?,? (?:19|20)\\d{2}[a-z]?(?:[;,] [^()]{2,80}? ?(?:19|20)\\d{2}[a-z]?)*(?:, pp?\\. ?[\\d–-]+)?\\)")
        private val link = Regex("(?:https?://)(?:www\\.)?([\\w-]+(?:\\.[\\w-]+)+)(?:[^\\s)\\]>\"”]*[^\\s)\\]>\"”.,;:!?])?", RegexOption.IGNORE_CASE)
        private val doi = Regex("\\b(?:doi:\\s*)?10\\.\\d{4,9}/[^\\s)\\]]+", RegexOption.IGNORE_CASE)
        private val shouting = Regex("\\b\\p{Lu}{5,}\\b")
        private val leadingBullet = Regex("^\\s*[•◦▪‣·●○■–*]\\s+")
        private val dash = Regex("\\s*(?:—|–(?=\\s)|\\s--?\\s|--)\\s*")
        private val ampersand = Regex("\\s*&\\s*")
        private val decoration = Regex("[*_#~|<>\\\\^`{}]+")
        private val spaceBeforePunctuation = Regex("\\s+([,.;:!?])")
        private val whitespace = Regex("\\s+")

        fun compile(rule: PronunciationRule): Result<Regex> = runCatching {
            val literal = "(?<![\\p{L}\\p{N}])${Regex.escape(rule.pattern.trim())}(?![\\p{L}\\p{N}])"
            when (rule.kind) {
                RuleKind.WORD -> Regex(literal, RegexOption.IGNORE_CASE)
                RuleKind.PROPER_NOUN, RuleKind.ACRONYM -> Regex(literal)
                RuleKind.REGEX -> Regex(rule.pattern)
            }
        }

        private fun spoken(rule: PronunciationRule, match: MatchResult): String = when {
            rule.kind == RuleKind.ACRONYM && rule.replacement.isBlank() -> match.value.filter(Char::isLetterOrDigit).toList().joinToString(" ")
            rule.kind == RuleKind.REGEX -> Regex("\\$(\\d)").replace(rule.replacement) { match.groupValues.getOrElse(it.groupValues[1].toInt()) { "" } }
            else -> rule.replacement
        }
    }
}
