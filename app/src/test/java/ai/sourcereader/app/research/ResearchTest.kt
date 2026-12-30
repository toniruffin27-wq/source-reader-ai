package ai.sourcereader.app.research

import ai.sourcereader.app.data.Http
import ai.sourcereader.app.model.Citation
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchTest {
    private fun json(text: String) = Http.json.parseToJsonElement(text)

    @Test
    fun openAlexAbstractsAreRebuiltInOrder() {
        val result = OpenAlexConnector { "" }.parse(
            json("""{"results":[{"title":"Lamps &amp; light","publication_year":2021,"doi":"https://doi.org/10.1/x","authorships":[{"author":{"display_name":"A. Writer"}}],"abstract_inverted_index":{"glow":[1,3],"Lamps":[0],"and":[2]},"best_oa_location":{"pdf_url":"https://a.b/c.pdf","landing_page_url":"https://a.b"}}]}"""),
        ).single()
        assertEquals("Lamps & light", result.title)
        assertEquals("Lamps glow and glow", result.abstract)
        assertEquals("10.1/x", result.citation.doi)
        assertEquals(FullText.PDF, result.fullText)
    }

    @Test
    fun crossrefDatesAreYearsNotObjects() {
        val result = CrossrefConnector().parse(json("""{"message":{"items":[{"title":["Lamps"],"DOI":"10.2/y","URL":"https://doi.org/10.2/y","published":{"date-parts":[[2019,4]]},"author":[{"given":"Ann","family":"Lee"}],"abstract":"<jats:p>Bright.</jats:p>"}]}}""")).single()
        assertEquals("2019", result.citation.year)
        assertEquals(listOf("Ann Lee"), result.citation.authors)
        assertEquals("Bright.", result.abstract)
    }

    @Test
    fun arxivLinksPointAtTheFullText() {
        val result = ArxivConnector().parse("""<feed><entry><id>http://arxiv.org/abs/1706.03762v5</id><published>2017-06-12T00:00:00Z</published><title>Attention</title><summary>Text.</summary><author><name>A. V.</name></author></entry></feed>""").single()
        assertEquals("https://arxiv.org/pdf/1706.03762v5", result.fullTextUrl)
        assertEquals("2017", result.citation.year)
    }

    @Test
    fun duplicatesMergeKeepingFullTextAndCitation() {
        val sparse = ResearchResult("Attention Is All You Need", Citation(listOf("A. V."), "2017", "NeurIPS", "10.5/z", "https://doi", "Crossref"), "", FullText.NONE)
        val rich = ResearchResult("Attention is all you need.", Citation(listOf("Ashish V."), "", "", "", "https://arxiv.org/abs/1", "arXiv"), "The abstract.", FullText.PDF, "https://arxiv.org/pdf/1")
        val merged = ResearchSearch.merge(listOf(listOf(sparse), listOf(rich))).single()
        assertEquals(FullText.PDF, merged.fullText)
        assertEquals("The abstract.", merged.abstract)
        assertEquals("NeurIPS", merged.citation.venue)
        assertEquals(listOf("Crossref", "arXiv"), merged.connectors)
    }

    @Test
    fun differentWorksWithTheSameTitleStayApart() {
        val chapter = ResearchResult("Attention", Citation(listOf("Richard Schmidt"), "2001", "Cambridge", "10.1/a", "https://doi", "OpenAlex"), "The chapter.", FullText.NONE)
        val encyclopedia = ResearchResult("Attention", Citation(emptyList(), "", "Wikipedia", "", "https://en.wikipedia.org/wiki/Attention", "Wikipedia"), "The entry.", FullText.WEB, "https://en.wikipedia.org/wiki/Attention")
        val merged = ResearchSearch.merge(listOf(listOf(chapter), listOf(encyclopedia)))
        assertEquals(listOf("10.1/a", ""), merged.map { it.citation.doi })
        assertEquals(FullText.NONE, merged.first().fullText)
    }

    @Test
    fun plainHttpIsOnlyForLoopback() {
        listOf("http://127.0.0.1:8880", "http://localhost:1", "http://[::1]:11434", "https://example.org").forEach { Http.requireAllowed(URL(it)) }
        listOf("http://192.168.1.4:8880", "http://10.0.2.2", "http://studio.local", "http://100.100.1.1", "http://example.org", "http://8.8.8.8", "http://172.32.0.1", "ftp://192.168.1.4", "http://192.168.1.4.evil.com").forEach { address ->
            assertThrows(address, IllegalArgumentException::class.java) { Http.requireAllowed(URL(address)) }
        }
        assertTrue(Http.isLoopbackHost("127.0.0.1"))
        assertTrue(Http.isLoopbackHost("localhost"))
        assertFalse(Http.isLoopbackHost("172.16.0.9"))
        assertFalse(Http.isLoopbackHost("11.0.0.1"))
    }
}
