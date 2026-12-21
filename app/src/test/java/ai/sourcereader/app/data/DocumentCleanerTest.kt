package ai.sourcereader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentCleanerTest {
    @Test
    fun repairsBrokenLineWrapsAndRemovesPageNumbers() {
        assertEquals(
            "Interoperable systems\nA conclusion.",
            DocumentCleaner.cleanText("Inter-\noperable systems\n\nPage 12\nA conclusion."),
        )
    }

    @Test
    fun citationRemovalIsOptional() {
        val source = "A result [12] with context."
        assertEquals(source, DocumentCleaner.cleanText(source))
        assertEquals("A result with context.", DocumentCleaner.cleanText(source, removeCitationMarkers = true))
    }

    @Test
    fun removesRepeatedPageHeadersWithoutRemovingSectionHeadings() {
        val source = "A repeated running header\n\nChapter 1\n\nBody one.\n\nA repeated running header\n\nBody two.\n\nA repeated running header\n\nChapter 2"
        val cleaned = DocumentCleaner.cleanText(source)
        assertEquals(0, Regex("A repeated running header").findAll(cleaned).count())
        assertTrue(cleaned.contains("Chapter 1"))
        assertTrue(cleaned.contains("Chapter 2"))
    }

    @Test
    fun findsChaptersAndSentences() {
        val text = "Introduction\nFirst sentence. Second one!\n\nChapter 2\nNext section."
        assertTrue(DocumentCleaner.chapters(text).contains(text.indexOf("Chapter 2")))
        assertEquals("Second one!", text.substring(DocumentCleaner.sentenceAt(text, text.indexOf("Second"))!!).trim())
    }

    @Test
    fun pronunciationRulesUseWholeWords() {
        assertEquals(
            "Archive is not arXiv2.",
            DocumentCleaner.normalizeForSpeech("arXiv is not arXiv2.", mapOf("arXiv" to "Archive")),
        )
    }
}
