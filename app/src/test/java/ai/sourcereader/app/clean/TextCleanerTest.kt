package ai.sourcereader.app.clean

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.RemovalReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCleanerTest {
    private fun texts(result: CleanResult) = result.blocks.map { it.text }

    private fun line(text: String, top: Float, size: Float = 10f, gap: Float = 1.2f) = PageLine(text, top, size, gap)

    /** Three pages with alternating headers, a footer, a hyphenated break, and a footnote that splits a paragraph. */
    private val messyPdf = listOf(
        listOf(
            line("Journal of Coastal Studies", 0.04f, 8f), line("On the Behaviour of Lamps", 0.12f, 18f, 3f), line("Introduction", 0.2f, 13f, 2.4f),
            line("The harbour lamps were first studied by an inter-", 0.25f, gap = 2f), line("national group whose members disagreed about al-", 0.27f), line("most everything, including the number of lamps and", 0.29f),
            line("1 The group met only", 0.89f, 7f, 3f), line("twice.", 0.9f, 7f), line("Copyright 2024 Coastal Press", 0.95f, 7f, 2f), line("1", 0.97f, 8f, 2f),
        ),
        listOf(
            line("M. Harker et al.", 0.04f, 8f), line("the colour of the sea at night.", 0.1f), line("A second paragraph begins here and it is long enough", 0.16f, gap = 2.4f), line("to wrap onto another line.", 0.18f),
            line("Copyright 2024 Coastal Press", 0.95f, 7f, 2f), line("2", 0.97f, 8f, 2f),
        ),
        listOf(
            line("Journal of Coastal Studies", 0.04f, 8f), line("Results", 0.12f, 13f, 2.4f), line("Forty-two lamps were lit.", 0.18f, gap = 2f),
            line("Copyright 2024 Coastal Press", 0.95f, 7f, 2f), line("3", 0.97f, 8f, 2f),
        ),
        listOf(
            line("M. Harker et al.", 0.04f, 8f), line("Nothing else of note happened that year.", 0.12f, gap = 2f),
            line("Copyright 2024 Coastal Press", 0.95f, 7f, 2f), line("4", 0.97f, 8f, 2f),
        ),
    )

    @Test
    fun messyPdfLosesItsFurnitureAndKeepsItsStructure() {
        val result = TextCleaner.cleanPages(messyPdf, "On the Behaviour of Lamps")
        val text = texts(result).joinToString("\n")
        assertFalse(text.contains("Journal of Coastal"))
        assertFalse(text.contains("Copyright"))
        assertFalse(text.contains("Harker"))
        assertTrue(result.blocks.none { it.text.toIntOrNull() != null })
        assertEquals(listOf("On the Behaviour of Lamps", "Introduction", "Results"), result.blocks.filter { it.kind == BlockKind.HEADING }.map { it.text })
        assertEquals(4, result.report.removed.count { it.reason == RemovalReason.PAGE_NUMBER })
        assertEquals(2, result.report.repairedHyphens)
    }

    @Test
    fun paragraphRunsAcrossThePageBreakWithItsFootnoteAfterwards() {
        val blocks = TextCleaner.cleanPages(messyPdf).blocks
        val paragraph = blocks.first { it.text.startsWith("The harbour lamps") }
        assertEquals("The harbour lamps were first studied by an international group whose members disagreed about almost everything, including the number of lamps and the colour of the sea at night.", paragraph.text)
        val note = blocks[blocks.indexOf(paragraph) + 1]
        assertEquals(BlockKind.FOOTNOTE, note.kind)
        assertEquals("1 The group met only twice.", note.text)
    }

    @Test
    fun pastedTextRepairsWrapsAndDropsExplicitPageNumbers() {
        val result = TextCleaner.cleanPlain("This sentence was bro-\nken over two lines and carries on until it\nfinally stops here.\n\nPage 12 of 40\n\nA new paragraph.")
        assertEquals(listOf("This sentence was broken over two lines and carries on until it finally stops here.", "A new paragraph."), texts(result))
    }

    @Test
    fun repeatedHeaderInPastedTextIsFurnitureButRepeatedDialogueIsNot() {
        val source = (1..4).joinToString("\n\n") { "The Long Road Home\n\nParagraph number $it has something to say.\n\n\"No,\" said Mira." }
        val result = texts(TextCleaner.cleanPlain(source))
        assertFalse(result.contains("The Long Road Home"))
        assertEquals(4, result.count { it == "\"No,\" said Mira." })
    }

    @Test
    fun aLoneNumberThatIsNotAPageNumberSurvives() {
        assertTrue(texts(TextCleaner.cleanPlain("The answer was simple.\n\n42\n\nNobody asked what the question had been.")).contains("42"))
    }

    @Test
    fun adsAndNavigationAreRemovedAndReported() {
        val result = TextCleaner.cleanBlocks(
            listOf("Home", "Advertisement", "The story starts here.", "Sign up for our free newsletter today", "Share this article", "The story ends here.", "Related articles", "We use cookies to improve things").map { RawBlock(BlockKind.PARAGRAPH, it) },
        )
        assertEquals(listOf("The story starts here.", "The story ends here."), texts(result))
        assertEquals(2, result.report.removed.count { it.reason == RemovalReason.ADVERTISEMENT })
        assertEquals(4, result.report.removed.count { it.reason == RemovalReason.NAVIGATION })
    }

    @Test
    fun sentencesThatMerelyMentionNavigationWordsAreKept() {
        val lines = listOf("Home is where the lamp is lit.", "The next chapter of her life began at sea.", "Search as she might, she never found it.", "Previous attempts had failed.")
        assertEquals(lines, texts(TextCleaner.cleanBlocks(lines.map { RawBlock(BlockKind.PARAGRAPH, it) })))
    }

    @Test
    fun duplicateTitlesCollapse() {
        val result = TextCleaner.cleanBlocks(listOf(RawBlock(BlockKind.TITLE, "The Lamp"), RawBlock(BlockKind.HEADING, "The Lamp", 1), RawBlock(BlockKind.PARAGRAPH, "It glowed.")), "The Lamp")
        assertEquals(listOf("The Lamp", "It glowed."), texts(result))
        assertEquals(RemovalReason.DUPLICATE_TITLE, result.report.removed.single().reason)
    }

    @Test
    fun realHyphensSurviveLineBreaks() {
        val source = "They built a high-\nlevel plan for English-\nto-German work. The high tide and the level sea were remark-\nable that day, everyone in the town agreed."
        assertEquals("They built a high-level plan for English-to-German work. The high tide and the level sea were remarkable that day, everyone in the town agreed.", texts(TextCleaner.cleanPlain(source)).single())
    }

    @Test
    fun largeFigureLabelsAreNotHeadings() {
        val page = listOf(line("Input-Input Layer5", 0.2f, 14f, 3f), line("1+2n 2n 2n # 16 32", 0.3f, 14f, 3f), line("The caption explains the figure in an ordinary sentence of body text.", 0.4f, gap = 3f))
        val headings = TextCleaner.cleanPages(List(3) { page }).blocks.filter { it.kind == BlockKind.HEADING }
        assertEquals(emptyList<RawBlock>(), headings)
    }

    @Test
    fun aSinglePhotographedPageLosesItsHeaderAndNumber() {
        val page = listOf(line("THE HARBOUR LIGHTS", 0.04f, 6f), line("The Keeper", 0.15f, 16f, 3f), line("Every evening he climbed the steps.", 0.3f, gap = 3f), line("He never hurried.", 0.36f), line("42", 0.94f, 10f, 9f))
        assertEquals(listOf("The Keeper", "Every evening he climbed the steps. He never hurried."), texts(TextCleaner.cleanPages(listOf(page))))
    }

    @Test
    fun poetryAndScriptsKeepTheirLineBreaksWhenSeparated() {
        assertEquals(listOf("MIRA: Who is there?", "JONAH: Only me."), texts(TextCleaner.cleanPlain("MIRA: Who is there?\n\nJONAH: Only me.")))
    }

    @Test
    fun ligaturesAndInvisibleCharactersAreNormalised() {
        assertEquals("The first office file.", TextCleaner.tidy("The \uFB01rst\u00A0o\uFB03ce \uFB01\u00ADle.\u200B"))
    }

    @Test
    fun cleanupModelCanOnlyPointAtKnownBlocks() {
        assertEquals(listOf(3, 7), CleanupModelClient.parseIndices("Sure! Here you go: [3, 7, 99]", setOf(1, 3, 7)))
        assertEquals(emptyList<Int>(), CleanupModelClient.parseIndices("I would rewrite this as: The lamp.", setOf(1, 3)))
    }
}
