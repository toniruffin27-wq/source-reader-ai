package ai.sourcereader.app.speech

import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.ProsodyMark

/**
 * Reads the supported SSML subset and a lighter shorthand, returning clean text plus prosody marks.
 *
 * SSML: `<break>`, `<emphasis>`, `<prosody rate pitch volume>`, `<say-as interpret-as="characters">`, `<sub alias>`.
 * Shorthand: `[pause 800ms]`, `[slow]…[/slow]`, `[fast]…[/fast]`, `[soft]…[/soft]`, `[loud]…[/loud]`, `*emphasis*`.
 */
object ProsodyMarkup {
    data class Parsed(val text: String, val marks: List<ProsodyMark>)

    private val token = Regex(
        "</?(?:speak|break|emphasis|prosody|say-as|sub|p|s|voice|phoneme)\\b[^>]*>" +
            "|\\[pause(?:\\s+(\\d+(?:\\.\\d+)?)\\s*(ms|s))?]|\\[(/?)(slow|fast|soft|loud|whisper)]" +
            "|(?<![\\w*])\\*(?=\\S)([^*\\n]{1,200}?)(?<=\\S)\\*(?![\\w*])",
        RegexOption.IGNORE_CASE,
    )
    private val attribute = Regex("([\\w-]+)\\s*=\\s*[\"']([^\"']*)[\"']")

    private class Open(val tag: String, val start: Int, val marks: List<Triple<MarkKind, Float, String>>)

    fun parse(source: String): Parsed {
        if (source.none { it == '<' || it == '[' || it == '*' }) return Parsed(source, emptyList())
        val out = StringBuilder()
        val marks = mutableListOf<ProsodyMark>()
        val open = ArrayDeque<Open>()
        var cursor = 0

        fun add(kind: MarkKind, start: Int, end: Int, value: Float, text: String = "") {
            marks += ProsodyMark("m${marks.size}-$start", kind, start, end, value, text)
        }

        fun close(tag: String) {
            val index = open.indexOfLast { it.tag == tag }
            if (index < 0) return
            val entry = open.removeAt(index)
            if (out.length > entry.start) entry.marks.forEach { (kind, value, text) -> add(kind, entry.start, out.length, value, text) }
        }

        for (match in token.findAll(source)) {
            out.append(source, cursor, match.range.first)
            cursor = match.range.last + 1
            val raw = match.value
            when {
                raw.startsWith("*") -> {
                    val start = out.length
                    out.append(match.groupValues[5])
                    add(MarkKind.EMPHASIS, start, out.length, 0.6f)
                }
                raw.startsWith("[pause", true) -> {
                    val amount = match.groupValues[1].toFloatOrNull() ?: 700f
                    add(MarkKind.PAUSE, out.length, out.length, if (match.groupValues[2].equals("s", true)) amount * 1000 else amount)
                }
                raw.startsWith("[") -> {
                    val name = match.groupValues[4].lowercase()
                    if (match.groupValues[3] == "/") close(name) else open += Open(name, out.length, shorthand(name))
                }
                raw.startsWith("</") -> close(raw.drop(2).takeWhile { it.isLetter() || it == '-' }.lowercase())
                else -> {
                    val name = raw.drop(1).takeWhile { it.isLetter() || it == '-' }.lowercase()
                    val attributes = attribute.findAll(raw).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    if (name == "break") {
                        add(MarkKind.PAUSE, out.length, out.length, breakMs(attributes))
                    } else if (!raw.endsWith("/>")) {
                        open += Open(name, out.length, ssml(name, attributes))
                    }
                }
            }
        }
        out.append(source, cursor, source.length)
        while (open.isNotEmpty()) close(open.last().tag)

        val leading = out.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val text = out.toString().trim()
        return Parsed(text, marks.map {
            it.copy(start = (it.start - leading).coerceIn(0, text.length), end = (it.end - leading).coerceIn(0, text.length))
        })
    }

    private fun shorthand(name: String) = when (name) {
        "slow" -> listOf(Triple(MarkKind.RATE, 0.78f, ""))
        "fast" -> listOf(Triple(MarkKind.RATE, 1.25f, ""))
        "soft" -> listOf(Triple(MarkKind.VOLUME, -5f, ""))
        "whisper" -> listOf(Triple(MarkKind.VOLUME, -8f, ""), Triple(MarkKind.RATE, 0.9f, ""))
        else -> listOf(Triple(MarkKind.VOLUME, 4f, ""))
    }

    private fun ssml(name: String, attributes: Map<String, String>): List<Triple<MarkKind, Float, String>> = when (name) {
        "emphasis" -> listOf(
            Triple(
                MarkKind.EMPHASIS,
                when (attributes["level"]?.lowercase()) { "strong" -> 1f; "reduced" -> -0.5f; "none" -> 0f; else -> 0.6f },
                "",
            ),
        )
        "prosody" -> listOfNotNull(
            attributes["rate"]?.let { Triple(MarkKind.RATE, rate(it), "") },
            attributes["pitch"]?.let { Triple(MarkKind.PITCH, pitch(it), "") },
            attributes["volume"]?.let { Triple(MarkKind.VOLUME, volume(it), "") },
        )
        "say-as" -> if (attributes["interpret-as"]?.lowercase() in setOf("characters", "spell-out", "verbatim")) listOf(Triple(MarkKind.SPELL, 1f, "")) else emptyList()
        "sub" -> attributes["alias"]?.takeIf(String::isNotBlank)?.let { listOf(Triple(MarkKind.SUBSTITUTE, 1f, it)) }.orEmpty()
        else -> emptyList()
    }

    private fun breakMs(attributes: Map<String, String>): Float {
        val time = attributes["time"]?.trim()?.lowercase()
        val number = time?.trimEnd('m', 's')?.trim()?.toFloatOrNull()
        if (number != null) return (if (time.endsWith("ms")) number else number * 1000).coerceIn(0f, 10_000f)
        return when (attributes["strength"]?.lowercase()) {
            "none" -> 0f; "x-weak" -> 120f; "weak" -> 240f; "strong" -> 900f; "x-strong" -> 1400f; else -> 500f
        }
    }

    private fun rate(value: String): Float = when (value.lowercase()) {
        "x-slow" -> 0.6f; "slow" -> 0.8f; "fast" -> 1.2f; "x-fast" -> 1.5f; "medium", "default" -> 1f
        else -> value.trimEnd('%').toFloatOrNull()?.let { if (value.endsWith("%")) (if (value.first() in "+-") 100 + it else it) / 100 else it } ?: 1f
    }.coerceIn(0.4f, 2.5f)

    private fun pitch(value: String): Float = when (value.lowercase()) {
        "x-low" -> -4f; "low" -> -2f; "high" -> 2f; "x-high" -> 4f; "medium", "default" -> 0f
        else -> when {
            value.endsWith("st") -> value.dropLast(2).toFloatOrNull() ?: 0f
            value.endsWith("%") -> value.dropLast(1).toFloatOrNull()?.let { (12 * kotlin.math.log2(1 + it.coerceIn(-50f, 100f) / 100)) } ?: 0f
            else -> 0f
        }
    }.coerceIn(-6f, 6f)

    private fun volume(value: String): Float = when (value.lowercase()) {
        "silent" -> -60f; "x-soft" -> -9f; "soft" -> -5f; "loud" -> 4f; "x-loud" -> 7f; "medium", "default" -> 0f
        else -> value.lowercase().removeSuffix("db").toFloatOrNull() ?: 0f
    }.coerceIn(-60f, 8f)
}
