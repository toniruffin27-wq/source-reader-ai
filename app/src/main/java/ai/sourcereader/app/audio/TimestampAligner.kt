package ai.sourcereader.app.audio

import ai.sourcereader.app.speech.MappedText
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** Timing for a range of spoken text, as reported by an engine that knows it. */
data class SpokenTiming(val start: Int, val end: Int, val startMs: Long, val endMs: Long)

/** Timing for a word on the page. Offsets are absolute document offsets, end-exclusive. */
@Serializable
data class WordSpan(val start: Int, val end: Int, val startMs: Long, val endMs: Long)

/**
 * Produces word timings for any engine. Engine timings are used when present. Otherwise pauses are
 * measured in the audio, matched to likely phrase boundaries, and words are laid out between them
 * by estimated spoken length, so errors cannot accumulate across a sentence.
 */
object TimestampAligner {
    private val word = Regex("\\S+")
    private const val FRAME_MS = 10
    private const val MIN_GAP_FRAMES = 7

    fun align(spoken: MappedText, source: String, pcm: Pcm, native: List<SpokenTiming> = emptyList()): List<WordSpan> {
        val tokens = word.findAll(spoken.text).map { it.range }.toList()
        if (tokens.isEmpty() || pcm.samples.isEmpty()) return emptyList()
        val timings = if (native.isNotEmpty()) fromNative(tokens, native, pcm.durationMs) else fromAudio(spoken.text, tokens, pcm)
        return toPage(spoken, source, tokens, timings)
    }

    private fun fromNative(tokens: List<IntRange>, native: List<SpokenTiming>, durationMs: Long): List<LongRange> {
        val sorted = native.sortedBy { it.startMs }
        val starts = tokens.map { token -> (sorted.lastOrNull { it.start <= token.first && it.end > token.first } ?: sorted.lastOrNull { it.start <= token.first })?.startMs ?: 0L }
        return tokens.indices.map { i ->
            val explicitEnd = sorted.lastOrNull { it.start <= tokens[i].first && it.end > tokens[i].first }?.endMs?.takeIf { it > starts[i] }
            val end = explicitEnd ?: starts.getOrNull(i + 1) ?: durationMs
            starts[i]..maxOf(starts[i], minOf(end, durationMs))
        }
    }

    private fun fromAudio(text: String, tokens: List<IntRange>, pcm: Pcm): List<LongRange> {
        val energy = Dsp.envelope(pcm)
        val threshold = (energy.maxOrNull() ?: 0f) * 0.045f
        val first = energy.indexOfFirst { it > threshold }.coerceAtLeast(0)
        val last = energy.indexOfLast { it > threshold }.coerceAtLeast(first)
        class Gap(val from: Int, val to: Int, val voicedBefore: Int)

        val gaps = mutableListOf<Gap>()
        var voiced = 0
        var f = first
        while (f <= last) {
            if (energy[f] > threshold) {
                voiced++
                f++
                continue
            }
            var e = f
            while (e <= last && energy[e] <= threshold) e++
            if (e - f >= MIN_GAP_FRAMES) gaps += Gap(f, e, voiced) else voiced += e - f
            f = e
        }

        val weights = tokens.map { weight(text.substring(it.first, it.last + 1)) }
        val cumulative = FloatArray(weights.size)
        weights.foldIndexed(0f) { i, sum, w -> (sum + w).also { cumulative[i] = it } }
        val framesPerUnit = voiced / cumulative.last()

        // Choose one word boundary per pause, in order, minimising drift; breaths inside a phrase may stay unmatched.
        val boundaries = tokens.size - 1
        val anchors = IntArray(gaps.size) { -1 }
        if (gaps.isNotEmpty() && boundaries > 0) {
            val best = Array(gaps.size + 1) { FloatArray(boundaries + 1) }
            val take = Array(gaps.size + 1) { BooleanArray(boundaries + 1) }
            for (g in 1..gaps.size) {
                val gap = gaps[g - 1]
                val length = (gap.to - gap.from) * FRAME_MS / 1000f
                val skip = 0.05f + length * 2.5f
                best[g][0] = best[g - 1][0] + skip
                for (b in 1..boundaries) {
                    val drift = abs(cumulative[b - 1] * framesPerUnit - gap.voicedBefore) * FRAME_MS / 1000f
                    val matched = best[g - 1][b - 1] + drift + boundaryPenalty(text[tokens[b - 1].last]) * length.coerceIn(0.08f, 0.4f)
                    val skipped = minOf(best[g - 1][b] + skip, Float.MAX_VALUE)
                    val carried = best[g][b - 1]
                    best[g][b] = minOf(matched, skipped, carried)
                    take[g][b] = matched <= skipped && matched <= carried
                }
            }
            var g = gaps.size
            var b = boundaries
            while (g > 0 && b > 0) {
                when {
                    take[g][b] -> {
                        anchors[g - 1] = b - 1
                        g--
                        b--
                    }
                    best[g][b] == best[g][b - 1] -> b--
                    else -> g--
                }
            }
        }

        val result = arrayOfNulls<LongRange>(tokens.size)
        var fromToken = 0
        var fromFrame = first
        fun layOut(toToken: Int, toFrame: Int) {
            val total = (fromToken..toToken).sumOf { weights[it].toDouble() }.toFloat()
            var at = fromFrame.toFloat()
            for (i in fromToken..toToken) {
                val next = at + (toFrame - fromFrame) * weights[i] / total
                result[i] = (at * FRAME_MS).toLong()..(next * FRAME_MS).toLong()
                at = next
            }
        }
        gaps.forEachIndexed { index, gap ->
            val anchor = anchors[index]
            if (anchor >= fromToken) {
                layOut(anchor, gap.from)
                fromToken = anchor + 1
                fromFrame = gap.to
            }
        }
        layOut(tokens.lastIndex, last + 1)
        return result.map { it!! }
    }

    private fun boundaryPenalty(c: Char): Float = when (c) {
        '.', '!', '?', ';', ':', '…' -> -0.6f
        ',', '"', '”', ')' -> -0.35f
        else -> 0.9f
    }

    /** Approximate spoken length: syllables dominate, consonants add a little, digits are read as words. */
    internal fun weight(token: String): Float {
        var total = 0.45f
        var vowelRun = false
        for (c in token.lowercase()) {
            when {
                c.isDigit() -> total += 1.7f
                c in "aeiouyáéíóúàèìòùäöüâêîôûåæøœ" -> {
                    if (!vowelRun) total += 1f
                    vowelRun = true
                    continue
                }
                c.isLetter() -> total += if (c.code > 0x2E80) 1.6f else 0.34f
            }
            vowelRun = false
        }
        return total
    }

    /** Projects spoken timings back onto the words printed on the page. */
    private fun toPage(spoken: MappedText, source: String, tokens: List<IntRange>, timings: List<LongRange>): List<WordSpan> {
        val spans = mutableListOf<WordSpan>()
        tokens.forEachIndexed { i, token ->
            val from = spoken.origin[token.first]
            val to = spoken.origin[token.last]
            var start = from
            var end = maxOf(from, to) + 1
            while (start > 0 && !source[start - 1].isWhitespace() && !source[start].isWhitespace()) start--
            while (end < source.length && !source[end].isWhitespace() && !source[end - 1].isWhitespace()) end++
            while (start < end - 1 && !source[start].isLetterOrDigit()) start++
            while (end > start + 1 && !source[end - 1].isLetterOrDigit()) end--
            val last = spans.lastOrNull()
            if (last != null && start < last.end) {
                spans[spans.lastIndex] = last.copy(end = maxOf(last.end, end), endMs = maxOf(last.endMs, timings[i].last))
            } else {
                spans += WordSpan(start, end, timings[i].first, timings[i].last)
            }
        }
        return spans
    }
}
