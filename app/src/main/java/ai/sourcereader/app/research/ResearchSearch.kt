package ai.sourcereader.app.research

import ai.sourcereader.app.data.Http
import ai.sourcereader.app.data.HttpFailure
import ai.sourcereader.app.model.Citation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

enum class FullText(val label: String) { PDF("Full text"), JATS("Full text"), WEB("Full article"), ABSTRACT("Abstract"), NONE("Details only") }

data class ResearchResult(
    val title: String,
    val citation: Citation,
    val abstract: String,
    val fullText: FullText,
    val fullTextUrl: String = "",
    val connectors: List<String> = listOf(citation.connector),
)

data class SearchOutcome(val results: List<ResearchResult>, val problems: Map<String, String>)

interface ResearchConnector {
    val name: String
    suspend fun search(query: String, limit: Int): List<ResearchResult>
}

/** Queries open scholarly indexes directly from the tablet. No server or account is needed. */
class ResearchSearch(private val connectors: List<ResearchConnector>) {
    val names: List<String> = connectors.map { it.name }

    suspend fun search(query: String, enabled: Set<String>, limit: Int = 12): SearchOutcome = coroutineScope {
        val problems = java.util.concurrent.ConcurrentHashMap<String, String>()
        val lists = connectors.filter { it.name in enabled }.map { connector ->
            async(Dispatchers.IO) {
                try {
                    try {
                        connector.search(query.trim(), limit)
                    } catch (busy: HttpFailure) {
                        if (busy.status != 429 && busy.status != 503) throw busy
                        // Shared free tiers often clear within a few seconds.
                        delay(3_200)
                        connector.search(query.trim(), limit)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    problems[connector.name] = failure.message ?: "No reply"
                    emptyList()
                }
            }
        }.awaitAll()
        SearchOutcome(merge(lists), problems)
    }

    companion object {
        /**
         * Interleaves by rank, then folds duplicates together keeping the fullest version of each paper.
         * A shared title is not enough: an encyclopedia entry called "Attention" must never be read under the citation of a chapter called "Attention".
         */
        fun merge(lists: List<List<ResearchResult>>): List<ResearchResult> {
            val merged = mutableListOf<ResearchResult>()
            for (rank in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
                for (list in lists) {
                    val item = list.getOrNull(rank) ?: continue
                    if (item.title.isBlank()) continue
                    val same = merged.indexOfFirst { sameWork(it, item) }
                    if (same < 0) merged += item else merged[same] = combine(merged[same], item)
                }
            }
            return merged
        }

        private fun sameWork(a: ResearchResult, b: ResearchResult): Boolean {
            if (a.citation.doi.isNotBlank() && a.citation.doi.equals(b.citation.doi, ignoreCase = true)) return true
            return titleKey(a) == titleKey(b) && surnames(a).any(surnames(b)::contains)
        }

        private fun titleKey(item: ResearchResult) = item.title.lowercase().filter(Char::isLetterOrDigit)

        private fun surnames(item: ResearchResult) = item.citation.authors.map { name ->
            (if (',' in name) name.substringBefore(',') else name.trim().substringAfterLast(' ')).trim().lowercase()
        }.filter(String::isNotEmpty).toSet()

        private fun combine(a: ResearchResult, b: ResearchResult): ResearchResult {
            val best = if (b.fullText.ordinal < a.fullText.ordinal) b else a
            return a.copy(
                abstract = if (b.abstract.length > a.abstract.length) b.abstract else a.abstract,
                fullText = best.fullText,
                fullTextUrl = best.fullTextUrl,
                connectors = (a.connectors + b.connectors).distinct(),
                citation = a.citation.copy(
                    doi = a.citation.doi.ifBlank { b.citation.doi },
                    venue = a.citation.venue.ifBlank { b.citation.venue },
                    year = a.citation.year.ifBlank { b.citation.year },
                    authors = a.citation.authors.ifEmpty { b.citation.authors },
                    url = a.citation.url.ifBlank { b.citation.url },
                ),
            )
        }
    }
}

internal fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
internal fun JsonElement?.arr(key: String): JsonArray = (this as? JsonObject)?.get(key) as? JsonArray ?: JsonArray(emptyList())
internal fun JsonElement?.str(key: String): String = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
private fun plain(value: String) = if (value.isBlank()) "" else Jsoup.parse(value).text().trim()
private fun bareDoi(value: String) = value.removePrefix("https://doi.org/").removePrefix("http://dx.doi.org/")

class OpenAlexConnector(private val key: () -> String) : ResearchConnector {
    override val name = "OpenAlex"

    override suspend fun search(query: String, limit: Int): List<ResearchResult> {
        val auth = key().takeIf(String::isNotBlank)?.let { "&api_key=${Http.encode(it)}" }.orEmpty()
        return parse(Http.json("https://api.openalex.org/works?search=${Http.encode(query)}&per-page=$limit$auth"))
    }

    fun parse(response: JsonElement): List<ResearchResult> = response.arr("results").map { work ->
        val location = work.obj("best_oa_location") ?: work.obj("primary_location")
        val pdf = location.str("pdf_url")
        val abstract = rebuildAbstract(work.obj("abstract_inverted_index"))
        ResearchResult(
            title = plain(work.str("title").ifBlank { work.str("display_name") }),
            citation = Citation(
                authors = work.arr("authorships").map { it.obj("author").str("display_name") }.filter(String::isNotBlank),
                year = work.str("publication_year"),
                venue = work.obj("primary_location").obj("source").str("display_name"),
                doi = bareDoi(work.str("doi")),
                url = location.str("landing_page_url").ifBlank { work.str("doi") },
                connector = name,
            ),
            abstract = abstract,
            fullText = when { pdf.isNotBlank() -> FullText.PDF; abstract.isNotBlank() -> FullText.ABSTRACT; else -> FullText.NONE },
            fullTextUrl = pdf,
        )
    }

    private fun rebuildAbstract(index: JsonObject?): String {
        val words = sortedMapOf<Int, String>()
        index?.forEach { (word, places) -> (places as? JsonArray)?.forEach { place -> (place as? JsonPrimitive)?.intOrNull?.let { words[it] = word } } }
        return plain(words.values.joinToString(" ")).removePrefix("Abstract").trim()
    }
}

class CrossrefConnector : ResearchConnector {
    override val name = "Crossref"

    /** Crossref also registers single figures, grants and peer reviews. Only things people read are wanted. */
    private val readable = listOf("journal-article", "proceedings-article", "posted-content", "book-chapter", "book", "monograph", "reference-entry", "report", "dissertation").joinToString(",") { "type:$it" }

    override suspend fun search(query: String, limit: Int) = parse(Http.json("https://api.crossref.org/works?query.bibliographic=${Http.encode(query)}&rows=$limit&filter=$readable"))

    fun parse(response: JsonElement): List<ResearchResult> = response.obj("message").arr("items").map { item ->
        val date = item.obj("published") ?: item.obj("issued") ?: item.obj("created")
        val abstract = plain(item.str("abstract")).removePrefix("Abstract").trim()
        ResearchResult(
            title = plain((item.arr("title").firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()),
            citation = Citation(
                authors = item.arr("author").map { listOf(it.str("given"), it.str("family")).filter(String::isNotBlank).joinToString(" ").ifBlank { it.str("name") } }.filter(String::isNotBlank),
                year = ((date.arr("date-parts").firstOrNull() as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty(),
                venue = plain((item.arr("container-title").firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()),
                doi = item.str("DOI"),
                url = item.str("URL"),
                connector = name,
            ),
            abstract = abstract,
            fullText = if (abstract.isNotBlank()) FullText.ABSTRACT else FullText.NONE,
        )
    }
}

class SemanticScholarConnector(private val key: () -> String) : ResearchConnector {
    override val name = "Semantic Scholar"

    override suspend fun search(query: String, limit: Int): List<ResearchResult> {
        val headers = key().takeIf(String::isNotBlank)?.let { mapOf("x-api-key" to it) }.orEmpty()
        return parse(Http.json("https://api.semanticscholar.org/graph/v1/paper/search?query=${Http.encode(query)}&limit=$limit&fields=title,authors,year,venue,abstract,url,externalIds,openAccessPdf", headers = headers))
    }

    fun parse(response: JsonElement): List<ResearchResult> = response.arr("data").map { paper ->
        val pdf = paper.obj("openAccessPdf").str("url")
        val abstract = paper.str("abstract")
        ResearchResult(
            title = plain(paper.str("title")),
            citation = Citation(paper.arr("authors").map { it.str("name") }.filter(String::isNotBlank), paper.str("year"), paper.str("venue"), paper.obj("externalIds").str("DOI"), paper.str("url"), name),
            abstract = abstract,
            fullText = when { pdf.isNotBlank() -> FullText.PDF; abstract.isNotBlank() -> FullText.ABSTRACT; else -> FullText.NONE },
            fullTextUrl = pdf,
        )
    }
}

class ArxivConnector : ResearchConnector {
    override val name = "arXiv"

    override suspend fun search(query: String, limit: Int): List<ResearchResult> {
        val terms = query.split(Regex("\\s+")).filter(String::isNotBlank).joinToString(" AND ") { "all:${it.filter { c -> c.isLetterOrDigit() || c == '-' }}" }
        val xml = String(Http.bytes("https://export.arxiv.org/api/query?search_query=${Http.encode(terms)}&max_results=$limit&sortBy=relevance"))
        return parse(xml)
    }

    fun parse(xml: String): List<ResearchResult> = Jsoup.parse(xml, "", Parser.xmlParser()).select("entry").map { entry ->
        val address = entry.selectFirst("id")?.text().orEmpty().replace("http://", "https://")
        ResearchResult(
            title = entry.selectFirst("title")?.text().orEmpty(),
            citation = Citation(entry.select("author > name").map { it.text() }, entry.selectFirst("published")?.text().orEmpty().take(4), "arXiv", entry.getElementsByTag("arxiv:doi").text(), address, name),
            abstract = entry.selectFirst("summary")?.text().orEmpty(),
            fullText = FullText.PDF,
            fullTextUrl = address.replace("/abs/", "/pdf/"),
        )
    }
}

class EuropePmcConnector : ResearchConnector {
    override val name = "Europe PMC"

    override suspend fun search(query: String, limit: Int) =
        parse(Http.json("https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=${Http.encode(query)}&format=json&resultType=core&pageSize=$limit"))

    fun parse(response: JsonElement): List<ResearchResult> = response.obj("resultList").arr("result").map { item ->
        val open = item.str("isOpenAccess") == "Y" && item.str("pmcid").isNotBlank()
        val abstract = plain(item.str("abstractText"))
        ResearchResult(
            title = plain(item.str("title")).trimEnd('.'),
            citation = Citation(
                item.str("authorString").trimEnd('.').split(", ").filter(String::isNotBlank), item.str("pubYear"), item.obj("journalInfo").obj("journal").str("title"), item.str("doi"),
                "https://europepmc.org/article/${item.str("source")}/${item.str("id")}", name,
            ),
            abstract = abstract,
            fullText = when { open -> FullText.JATS; abstract.isNotBlank() -> FullText.ABSTRACT; else -> FullText.NONE },
            fullTextUrl = if (open) "https://www.ebi.ac.uk/europepmc/webservices/rest/${item.str("pmcid")}/fullTextXML" else "",
        )
    }
}

/** General-reference web search. Results open through the same reader mode as any link. */
class WikipediaConnector : ResearchConnector {
    override val name = "Web reference"

    override suspend fun search(query: String, limit: Int) =
        parse(Http.json("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=${Http.encode(query)}&format=json&srlimit=${minOf(limit, 8)}"))

    fun parse(response: JsonElement): List<ResearchResult> = response.obj("query").arr("search").map { item ->
        val address = "https://en.wikipedia.org/wiki/${Http.encode(item.str("title").replace(' ', '_'))}"
        ResearchResult(
            title = item.str("title"),
            citation = Citation(listOf("Wikipedia contributors"), item.str("timestamp").take(4), "Wikipedia", "", address, name),
            abstract = plain(item.str("snippet")) + "…",
            fullText = FullText.WEB,
            fullTextUrl = address,
        )
    }
}
