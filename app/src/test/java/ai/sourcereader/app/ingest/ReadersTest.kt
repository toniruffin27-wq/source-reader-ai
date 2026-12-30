package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.TextCleaner
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.voice.VoiceLanguages
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadersTest {
    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }.toByteArray()

    private val paragraph = "The keeper climbed the stairs slowly, as he had every evening for forty years, and lit the great lamp at the top. "

    @Test
    fun readerModeFindsTheArticle() {
        val page = """<html lang="en-GB"><head><title>The Keeper | Harbour News</title><meta property="og:title" content="The Keeper"><meta name="author" content="M. Harker"><meta property="article:published_time" content="2024-05-01T08:00:00Z"></head>
            <body><nav><a href="/">Home</a><a href="/news">News</a></nav><div class="cookie-banner">We value your privacy</div><header><h1>Harbour News</h1></header>
            <div class="layout"><div class="sidebar"><p>Most popular stories this week, chosen for you.</p></div><div class="article-body"><h1>The Keeper</h1><p>${paragraph.repeat(3)}</p><aside>Subscribe!</aside><h2>Forty years</h2><p>${paragraph.repeat(2)}<sup><a href="#n1">1</a></sup></p>
            <div class="related-stories"><p>Another story you may enjoy.</p></div><ul><li>Oil</li><li>Wick</li></ul></div></div><footer><p>Copyright</p></footer><script>alert(1)</script></body></html>"""
        val article = HtmlReader.readPage(page, "https://harbour.example/keeper")
        assertEquals("The Keeper", article.title)
        assertEquals(listOf("M. Harker"), article.authors)
        assertEquals("2024-05-01", article.published)
        val text = article.blocks.joinToString("\n") { it.text }
        listOf("Most popular", "privacy", "Subscribe", "Another story", "Copyright", "alert").forEach { assertFalse(it, text.contains(it)) }
        assertEquals(listOf("The Keeper", "Forty years"), article.blocks.filter { it.kind == BlockKind.HEADING }.map { it.text.trim() })
        assertEquals(2, article.blocks.count { it.kind == BlockKind.LIST_ITEM })
        assertTrue(text.contains("[1]"))
    }

    @Test
    fun sectionedPagesKeepTheirIntroductionAndHeadings() {
        val sections = (1..3).joinToString("") { "<section><div class=\"mw-heading\"><h2>Part $it</h2></div><section><p>${paragraph.repeat(3 * it)}</p></section></section>" }
        val article = HtmlReader.readPage("<html><head><title>Lamps</title></head><body><nav>Menu</nav><div id=\"content\"><section><p>Lead. $paragraph</p></section>$sections</div></body></html>", "https://a.example")
        assertTrue(article.blocks[1].text.startsWith("Lead."))
        assertEquals(3, article.blocks.count { it.kind == BlockKind.HEADING })
    }

    @Test
    fun doubleBreaksSeparateParagraphsAndHeadingCaptionsAreDropped() {
        val (_, blocks) = HtmlReader.readDocument("<body><h2><img/><span class=\"caption\">A black horse.</span> CHAPTER<br/>III.</h2>One line<br>same paragraph.<br><br>Second\nparagraph.</body>")
        assertEquals(listOf("CHAPTER III.", "One line\nsame paragraph.", "Second paragraph."), blocks.map { it.text.trim() })
    }

    @Test
    fun epubFollowsTheSpineAndSeparatesFootnotes() {
        val book = EpubReader.read(
            zip(
                "META-INF/container.xml" to """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>""",
                "OPS/book.opf" to """<package xmlns:dc="http://purl.org/dc/elements/1.1/"><metadata><dc:title>Two Lamps</dc:title><dc:creator>A. Writer</dc:creator><dc:language>en</dc:language></metadata>
                    <manifest><item id="nav" href="nav.xhtml" properties="nav"/><item id="b" href="text/two%20b.xhtml"/><item id="a" href="text/one.xhtml"/></manifest><spine><itemref idref="nav"/><itemref idref="a"/><itemref idref="b"/></spine></package>""",
                "OPS/nav.xhtml" to "<html><body><p>Contents</p></body></html>",
                "OPS/text/two b.xhtml" to "<html><body><h1>Second</h1><p>Later.</p></body></html>",
                "OPS/text/one.xhtml" to """<html xmlns:epub="e"><body><h1>First</h1><p>Earlier.<a epub:type="noteref" href="#n">1</a></p><aside epub:type="footnote"><p>A quiet note.</p></aside></body></html>""",
            ),
        )
        assertEquals("Two Lamps", book.title)
        assertEquals(listOf("First", "Earlier.[1]", "A quiet note.", "Second", "Later."), book.blocks.map { it.text.trim() })
        assertEquals(BlockKind.FOOTNOTE, book.blocks[2].kind)
    }

    @Test
    fun docxKeepsHeadingsListsTablesAndNotes() {
        val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        fun p(text: String, style: String = "") = "<w:p>${if (style.isEmpty()) "" else "<w:pPr><w:pStyle w:val=\"$style\"/></w:pPr>"}<w:r><w:t>$text</w:t></w:r></w:p>"
        val document = DocxReader.read(
            zip(
                "word/document.xml" to "<w:document $w><w:body>${p("My Report", "Title")}${p("Findings", "Heading1")}<w:p><w:r><w:t xml:space=\"preserve\">Lamps </w:t></w:r><w:r><w:t>glow.</w:t><w:footnoteReference w:id=\"2\"/></w:r><w:del><w:r><w:delText>gone</w:delText></w:r></w:del></w:p>" +
                    "<w:tbl><w:tr><w:tc>${p("Oil")}</w:tc><w:tc>${p("4 litres")}</w:tc></w:tr></w:tbl></w:body></w:document>",
                "word/styles.xml" to "<w:styles $w><w:style w:styleId=\"Title\"><w:name w:val=\"Title\"/></w:style><w:style w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/></w:style></w:styles>",
                "word/footnotes.xml" to "<w:footnotes $w><w:footnote w:id=\"2\">${p("Mostly.")}</w:footnote></w:footnotes>",
            ),
        )
        assertEquals(
            listOf(BlockKind.TITLE to "My Report", BlockKind.HEADING to "Findings", BlockKind.PARAGRAPH to "Lamps glow.[2]", BlockKind.FOOTNOTE to "[2] Mostly.", BlockKind.PARAGRAPH to "Oil, 4 litres."), document.blocks.map { it.kind to it.text },
        )
    }

    @Test
    fun markdownSyntaxDisappears() {
        val blocks = MarkdownReader.read("# Title\n\nSome **bold** and [a link](https://x.y) with `code`.\nStill the same paragraph.[^1]\n\n- one\n- two\n\n> quoted\n\n```\nval x = 1\n```\n\n[^1]: The note.").blocks
        assertEquals("Some bold and a link with code. Still the same paragraph.[1]", blocks[1].text.trim())
        assertEquals(listOf(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.LIST_ITEM, BlockKind.LIST_ITEM, BlockKind.QUOTE, BlockKind.CODE, BlockKind.FOOTNOTE), blocks.map { it.kind })
    }

    @Test
    fun jatsFullTextLosesItsCitationMarkers() {
        val article = JatsReader.read("""<article xml:lang="en"><front><article-meta><title-group><article-title>Lamps</article-title></title-group><abstract><p>Short.</p></abstract></article-meta></front><body><sec><title>Aims</title><p>Known <xref ref-type="bibr">12</xref> [<xref ref-type="bibr">3</xref>, <xref ref-type="bibr">4</xref>] facts.</p></sec></body></article>""")
        assertEquals("Known facts.", article.blocks.last().text)
        assertEquals("Aims", article.blocks[3].text)
    }

    @Test
    fun importedDocumentsUseEnglishVoicesOnly() {
        assertEquals("en", VoiceLanguages.normalize("de-DE"))
        assertEquals("en", VoiceLanguages.normalize("fr-FR"))
        assertEquals("en", VoiceLanguages.normalize("en-GB"))
        assertTrue(VoiceLanguages.isEnglish("en-US"))
        assertTrue(VoiceLanguages.isEnglish("en_GB"))
        assertFalse(VoiceLanguages.isEnglish("de-DE"))
        assertFalse(VoiceLanguages.isEnglish("fr"))
    }

    @Test
    fun cleaningRunsOnReaderOutput() {
        assertEquals(listOf("Kept."), TextCleaner.cleanBlocks(HtmlReader.readDocument("<p>Advertisement</p><p>Kept.</p>").second).blocks.map { it.text })
    }
}
