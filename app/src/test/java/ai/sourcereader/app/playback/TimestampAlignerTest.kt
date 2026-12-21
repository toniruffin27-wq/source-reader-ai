package ai.sourcereader.app.playback

import ai.sourcereader.app.voice.AlignedCharacter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampAlignerTest {
    @Test
    fun scrubbingAtThreeAndFourTimesStaysInsideText() {
        val speedPoints = listOf(3f, 4f)
        speedPoints.forEach { speed ->
            val position = (12_000f / speed).toLong()
            val offset = TimestampAligner.scrubOffset(position, emptyList(), 500)
            assertTrue(offset in 0..500)
        }
    }

    @Test
    fun characterAlignmentProducesWordSpans() {
        val text = "Gold reader"
        val alignment = listOf(
            AlignedCharacter("G", 0, 100),
            AlignedCharacter("o", 100, 180),
            AlignedCharacter("l", 180, 220),
            AlignedCharacter("d", 220, 300),
            AlignedCharacter(" ", 300, 320),
            AlignedCharacter("r", 320, 400),
        )
        val spans = TimestampAligner.alignWords(text, 10, alignment)
        assertEquals("Gold", spans.first().text)
        assertEquals(10, spans.first().startOffset)
        assertEquals(0L, spans.first().startMs)
        assertEquals(300L, spans.first().endMs)
    }
}
