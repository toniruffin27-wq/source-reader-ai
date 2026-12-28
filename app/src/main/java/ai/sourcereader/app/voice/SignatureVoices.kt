package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Dsp
import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceTone
import kotlin.math.abs
import kotlin.math.ln

/**
 * MUI and KAY. Each is cloned on the device from its own reference recording in assets/voices.
 * Both recordings were supplied by their creator.
 */
object SignatureVoices {
    const val PACK = "signature"
    const val MUI = "${NeuralVoiceProvider.ID}:$PACK/0"
    const val KAY = "${NeuralVoiceProvider.ID}:$PACK/1"
    val ids = listOf(MUI, KAY)

    fun reference(speaker: Int) = if (speaker == 0) "voices/mui.wav" else "voices/kay.wav"

    /** Long enough for the whole of either recording. */
    const val REFERENCE_SECONDS = 14

    /** Left uncoloured so each voice keeps the sound of its recording. */
    fun tone(speaker: Int) = VoiceTone(pauseScale = if (speaker == 0) 1.08f else 1.04f)

    val voices = listOf(
        PackVoice(0, "MUI", Register.MASCULINE, "Deep, resonant baritone", 170, "Balanced", "American", "en-US"),
        PackVoice(1, "KAY", Register.FEMININE, "Smooth, steady alto", 165, "Balanced", "American", "en-US"),
    )

    /** The cloning model stumbles over quotation marks, symbols and text that stops without punctuation. */
    fun prepare(text: String): String {
        val clean = text.trim()
            .replace(quotes, "")
            .replace('’', '\'').replace('‘', '\'')
            .replace(money) { m -> listOf(m.groupValues[1], m.groupValues[2], "dollars").filter(String::isNotEmpty).joinToString(" ") }
            .replace("%", " percent")
            .replace(brackets, ", ")
            .replace(colon, ", ")
            .replace(innerStop, ", ")
            .replace(number, ::spell)
            .replace(repeatedComma, "$1")
            .replace(spaces, " ")
            .trim(' ', ',', ';')
        if (clean.isEmpty()) return clean
        val sentence = clean.replaceFirstChar(Char::uppercaseChar)
        return if (sentence.last() in ".!?…") sentence else "$sentence."
    }

    /** Long sentences are read in shorter pieces, which the cloning model is less likely to repeat or drop. */
    fun pieces(text: String, limit: Int = 90): List<String> {
        val result = mutableListOf<String>()
        var rest = text
        while (rest.length > limit) {
            val window = rest.substring(0, minOf(limit, rest.length - 20))
            val cut = listOf(Regex("[,.!?]\\s"), Regex("\\s(?=(?:and|but|or|which|that|because|while|when|where|who|long)\\s)"), Regex("\\s"))
                .firstNotNullOfOrNull { pattern -> pattern.findAll(window).lastOrNull { it.range.first >= limit / 3 }?.range?.last?.plus(1) } ?: limit
            val piece = rest.substring(0, cut).trim()
            result += if (piece.last() in ",.!?") piece else "$piece,"
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) result += rest
        return result
    }

    /** Upper bound on frames at 12.5 per second, so a runaway generation cannot run for half a minute. */
    fun maxFrames(text: String) = (12.5 * (1.5 + text.length / 8.0)).toInt().coerceIn(20, 500)

    /** How far a take strays from a natural reading of [text]; 0 is typical and anything up to 1 is acceptable. */
    fun strain(text: String, pcm: Pcm, speaker: Int = 0): Float {
        val letters = text.count(Char::isLetterOrDigit).coerceAtLeast(1)
        val energy = Dsp.envelope(pcm)
        val peak = energy.maxOrNull() ?: 0f
        if (peak < 0.02f) return Float.MAX_VALUE
        val floor = maxOf(0.006f, peak * 0.06f)
        val first = energy.indexOfFirst { it > floor }
        val last = energy.indexOfLast { it > floor }
        var voiced = 0
        var gap = 0
        var run = 0
        for (i in first..last) {
            if (energy[i] > floor) {
                voiced++
                run = 0
            } else {
                run++
                gap = maxOf(gap, run)
            }
        }
        // Short words carry a fixed overhead, so the expected length has a constant part.
        val perLetter = if (speaker == 0) 46f else 58f
        val expected = 100f + letters * perLetter
        val tolerance = if (letters < 20) 2f else 1.55f
        val length = abs(ln((voiced * 10f + 60f) / expected)) / ln(tolerance)
        val pause = gap * 10f / 1_800f
        val capped = if (pcm.durationMs >= maxFrames(text) * 80L - 160) 2f else 0f
        return maxOf(length, pause, capped)
    }

    fun plausible(text: String, pcm: Pcm) = strain(text, pcm) <= 1f

    /** Shortens any silence inside a take to [limitMs]. */
    fun tighten(pcm: Pcm, limitMs: Int = 450): Pcm {
        val energy = Dsp.envelope(pcm)
        val floor = maxOf(0.006f, (energy.maxOrNull() ?: 0f) * 0.06f)
        val frame = pcm.rate / 100
        val keep = limitMs / 10
        val parts = mutableListOf<Pcm>()
        var from = 0
        var i = energy.indexOfFirst { it > floor }
        if (i < 0) return pcm
        while (i < energy.size) {
            if (energy[i] > floor) {
                i++
                continue
            }
            var end = i
            while (end < energy.size && energy[end] <= floor) end++
            if (end < energy.size && end - i > keep) {
                parts += pcm.slice(from, (i + keep / 2) * frame)
                from = (end - keep / 2) * frame
            }
            i = end
        }
        if (parts.isEmpty()) return pcm
        parts += pcm.slice(from, pcm.samples.size)
        return Pcm.concat(parts, pcm.rate)
    }

    private fun spell(match: MatchResult): String {
        val digits = match.value.replace(",", "")
        val whole = digits.substringBefore('.')
        val fraction = digits.substringAfter('.', "")
        if (whole.length > 9) return whole.map { ones[it - '0'] }.joinToString(" ")
        val n = whole.toInt()
        if (match.value.length == 4 && fraction.isEmpty() && (n in 1100..1999 || n in 2010..2099)) {
            val tail = n % 100
            return "${words(n / 100)} ${if (tail == 0) "hundred" else if (tail < 10) "oh ${ones[tail]}" else words(tail)}"
        }
        return if (fraction.isEmpty()) words(n) else "${words(n)} point ${fraction.map { ones[it - '0'] }.joinToString(" ")}"
    }

    private fun words(n: Int): String = when {
        n < 20 -> ones[n]
        n < 100 -> tens[n / 10] + if (n % 10 == 0) "" else "-${ones[n % 10]}"
        n < 1_000 -> "${ones[n / 100]} hundred" + if (n % 100 == 0) "" else " ${words(n % 100)}"
        n < 1_000_000 -> "${words(n / 1_000)} thousand" + if (n % 1_000 == 0) "" else " ${words(n % 1_000)}"
        else -> "${words(n / 1_000_000)} million" + if (n % 1_000_000 == 0) "" else " ${words(n % 1_000_000)}"
    }

    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val quotes = Regex("[\"“”«»]")
    private val money = Regex("\\$(\\d+(?:,\\d{3})*(?:\\.\\d+)?)(?:\\s+(thousand|million|billion|trillion))?", RegexOption.IGNORE_CASE)
    private val brackets = Regex("\\s*[()\\[\\]]\\s*")
    private val colon = Regex("(?<=\\p{L})\\s*[:;]\\s+")
    private val number = Regex("(?<![\\p{L}\\d.:])(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?(?![\\p{L}\\d:])")
    private val innerStop = Regex("(?<=\\p{Ll}{3})[.!?]+\\s+(?=\\p{L})")
    private val repeatedComma = Regex(",\\s*([,.!?])")
    private val spaces = Regex("\\s+")
}
