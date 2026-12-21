package ai.sourcereader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechChunkerTest {
    @Test
    fun chunksLongTextWithoutDroppingCharacters() {
        val source = ("A sentence. ").repeat(600)
        val chunks = SpeechChunker.split(source, 300)
        assertTrue(chunks.size > 1)
        assertEquals(source, chunks.joinToString("") { it.text })
        assertTrue(chunks.all { it.text.length <= 300 })
    }

    @Test
    fun detectsNamedDialogueAndOffsets() {
        val source = "Mira: Hello.\nJon: Good morning."
        val segments = SpeechChunker.dialogue(source)
        assertEquals(listOf("Mira", "Jon"), segments.mapNotNull { it.speaker })
        assertEquals("Hello.", segments.first().text)
        assertEquals(source.indexOf("Good morning"), segments.last().start)
    }
}
