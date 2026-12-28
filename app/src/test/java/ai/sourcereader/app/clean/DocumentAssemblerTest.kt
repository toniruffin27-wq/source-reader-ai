package ai.sourcereader.app.clean

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.MarkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentAssemblerTest {
    private val source = listOf(
        RawBlock(BlockKind.HEADING, "Chapter One", 1), RawBlock(BlockKind.PARAGRAPH, "Café lamps glowed. “Good,” said Mira. It cost 3.50 euros."),
        RawBlock(BlockKind.FOOTNOTE, "[1] A note."), RawBlock(BlockKind.HEADING, "Chapter Two", 1), RawBlock(BlockKind.PARAGRAPH, "The end."),
    )

    @Test
    fun offsetsPointAtExactlyTheRightText() {
        val content = DocumentAssembler.assemble(source)
        content.blocks.zip(source).forEach { (block, raw) -> assertEquals(raw.text, content.text.substring(block.start, block.end)) }
        val bytes = content.text.toByteArray()
        content.blocks.zip(source).forEach { (block, raw) -> assertEquals(raw.text, String(bytes, block.byteStart, block.byteEnd - block.byteStart)) }
        assertTrue(content.blocks.last().byteStart > content.blocks.last().start)
        content.blocks.flatMap { it.sentences }.forEach { assertTrue(content.text.substring(it.start, it.end).isNotBlank()) }
    }

    @Test
    fun idsSurviveEditsElsewhereAndStayUniqueForRepeats() {
        val before = DocumentAssembler.assemble(source)
        val after = DocumentAssembler.assemble(listOf(RawBlock(BlockKind.PARAGRAPH, "A new opening.")) + source)
        assertEquals(before.blocks.map { it.id }, after.blocks.drop(1).map { it.id })
        assertNotEquals(before.blocks[1].start, after.blocks[2].start)
        val repeated = DocumentAssembler.assemble(List(3) { RawBlock(BlockKind.PARAGRAPH, "Yes. Yes. Yes.") })
        val ids = repeated.blocks.map { it.id } + repeated.blocks.flatMap { it.sentences }.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun chaptersCoverTheWholeDocument() {
        val content = DocumentAssembler.assemble(source)
        assertEquals(listOf("Chapter One", "Chapter Two"), content.chapters.map { it.title })
        assertEquals(0, content.chapters.first().firstBlock)
        assertEquals(content.blocks.lastIndex, content.chapters.last().lastBlock)
        assertEquals(1, content.blocks.last().chapter)
    }

    @Test
    fun chapterNamesIgnoreTheBookTitleAboveAndJoinTheNameBelow() {
        fun titles(vararg blocks: Pair<String, Int>) = DocumentAssembler.assemble(blocks.map { (text, level) -> RawBlock(if (level > 0) BlockKind.HEADING else BlockKind.PARAGRAPH, text, level) }).chapters.map { it.title }
        assertEquals(listOf("Chapter One: Lamps", "Chapter Two: Oil"), titles("The Book" to 1, "Chapter One: Lamps" to 2, "Text." to 0, "Chapter Two: Oil" to 2, "Text." to 0))
        assertEquals(listOf("Chapter 1 · Lamps", "Chapter 2 · Oil"), titles("Chapter 1" to 2, "Lamps" to 2, "Text." to 0, "Chapter 2" to 2, "Oil" to 2, "More." to 0))
    }

    @Test
    fun longTextWithoutHeadingsIsDividedIntoParts() {
        val content = DocumentAssembler.assemble(List(80) { RawBlock(BlockKind.PARAGRAPH, "word ".repeat(120) + "$it.") })
        assertTrue(content.chapters.size in 2..4)
        assertEquals("Part 1", content.chapters.first().title)
    }

    @Test
    fun sentencesRespectAbbreviationsDecimalsAndQuotedQuestions() {
        fun split(text: String) = SentenceSplitter.split(text).map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("Dr. Smith paid \$3.50 to J. R. Hartley.", "He left."), split("Dr. Smith paid \$3.50 to J. R. Hartley. He left."))
        assertEquals(listOf("“Who goes there?” he called.", "No one replied."), split("“Who goes there?” he called. No one replied."))
        assertEquals(listOf("He lit it for years.[1]", "He never hit it."), split("He lit it for years.[1] He never hit it."))
        assertEquals(listOf("Wait… what?!", "Yes."), split("Wait… what?! Yes."))
        assertEquals(listOf("See Fig. 3 and Sec. 2, e.g. the lamp.", "Done."), split("See Fig. 3 and Sec. 2, e.g. the lamp. Done."))
    }

    @Test
    fun markupBecomesMarksAndNeverReachesThePage() {
        val content = DocumentAssembler.assemble(listOf(RawBlock(BlockKind.PARAGRAPH, "Intro."), RawBlock(BlockKind.PARAGRAPH, "Wait [pause 900ms] for *it*. <prosody rate=\"slow\">Now go.</prosody>")), parseMarkup = true)
        assertEquals("Intro.\n\nWait  for it. Now go.", content.text)
        val emphasis = content.marks.single { it.kind == MarkKind.EMPHASIS }
        assertEquals("it", content.text.substring(emphasis.start, emphasis.end))
        assertEquals(900f, content.marks.single { it.kind == MarkKind.PAUSE }.value)
        val rate = content.marks.single { it.kind == MarkKind.RATE }
        assertEquals("Now go.", content.text.substring(rate.start, rate.end))
    }
}
