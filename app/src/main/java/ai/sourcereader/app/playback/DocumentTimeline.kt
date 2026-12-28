package ai.sourcereader.app.playback

import ai.sourcereader.app.audio.WordSpan
import ai.sourcereader.app.speech.NarrationPlan
import kotlin.math.roundToLong

/**
 * A scrubber for audio that mostly does not exist yet. Unrendered sentences are estimated from
 * their length and corrected by the average error of the sentences already rendered.
 */
class DocumentTimeline(private val estimates: LongArray) {
    private val actual = LongArray(estimates.size) { -1 }
    private var starts = LongArray(estimates.size + 1)
    private var dirty = true

    fun record(index: Int, durationMs: Long) {
        if (index in actual.indices && actual[index] != durationMs) {
            actual[index] = durationMs
            dirty = true
        }
    }

    val totalMs: Long get() = starts().last()

    fun startOf(index: Int): Long = starts()[index.coerceIn(0, estimates.size)]

    fun durationOf(index: Int): Long = startOf(index + 1) - startOf(index)

    fun isMeasured(index: Int) = actual.getOrElse(index) { -1 } >= 0

    /** Returns the sentence at a document position and the offset inside it. */
    fun locate(positionMs: Long): Pair<Int, Long> {
        if (estimates.isEmpty()) return 0 to 0
        val table = starts()
        val target = positionMs.coerceIn(0, (table.last() - 1).coerceAtLeast(0))
        var low = 0
        var high = estimates.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (table[middle] <= target) low = middle else high = middle - 1
        }
        return low to target - table[low]
    }

    private fun starts(): LongArray {
        if (!dirty) return starts
        var known = 0L
        var guessed = 0L
        for (i in actual.indices) if (actual[i] >= 0) {
            known += actual[i]
            guessed += estimates[i]
        }
        val correction = if (guessed == 0L) 1.0 else (known.toDouble() / guessed).coerceIn(0.4, 2.5)
        val table = LongArray(estimates.size + 1)
        for (i in estimates.indices) table[i + 1] = table[i] + if (actual[i] >= 0) actual[i] else (estimates[i] * correction).roundToLong()
        starts = table
        dirty = false
        return table
    }

    companion object {
        private const val MS_PER_CHARACTER = 62L

        fun estimate(plan: NarrationPlan, pauseMs: Int): DocumentTimeline =
            DocumentTimeline(LongArray(plan.units.size) { i -> plan.units[i].sentence.let { (it.end - it.start) * MS_PER_CHARACTER + pauseMs } })

        /** The word being spoken at a clip position, holding the last word through pauses. */
        fun wordAt(words: List<WordSpan>, positionMs: Long): Int {
            var low = 0
            var high = words.lastIndex
            if (high < 0 || positionMs < words[0].startMs) return -1
            while (low < high) {
                val middle = (low + high + 1) / 2
                if (words[middle].startMs <= positionMs) low = middle else high = middle - 1
            }
            return low
        }
    }
}
