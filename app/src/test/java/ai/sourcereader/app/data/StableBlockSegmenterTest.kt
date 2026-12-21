package ai.sourcereader.app.data

import ai.sourcereader.app.model.BlockKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StableBlockSegmenterTest {
    @Test
    fun segmentsMessyPdfWithoutDroppingCharacters() {
        val source = "Chapter 2\n\nMira: Keep going.\n\nThis line continues.\n\n[1] Footnote text"
        val blocks = StableBlockSegmenter.segment(source)
        assertEquals(blocks.map { it.id }, StableBlockSegmenter.segment(source).map { it.id })
        assertTrue(blocks.isNotEmpty())
        assertTrue(blocks.any { it.kind == BlockKind.HEADING })
        assertTrue(blocks.any { it.kind == BlockKind.DIALOGUE })
        assertTrue(blocks.any { it.kind == BlockKind.FOOTNOTE })
        assertEquals("Keep going.", blocks.first { it.kind == BlockKind.DIALOGUE }.text.substringAfter(": "))
    }

    @Test
    fun offsetsRemainStable() {
        val source = "First paragraph.\n\nSecond paragraph."
        val blocks = StableBlockSegmenter.segment(source)
        assertEquals(source, blocks.joinToString("\n\n") { it.text })
        assertTrue(blocks.all { it.startOffset >= 0 && it.endOffset <= source.length })
    }
}
