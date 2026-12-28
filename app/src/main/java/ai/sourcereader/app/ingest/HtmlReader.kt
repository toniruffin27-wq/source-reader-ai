package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.RawBlock
import ai.sourcereader.app.model.BlockKind
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

class WebArticle(val title: String, val authors: List<String>, val published: String, val language: String, val blocks: List<RawBlock>)

/** Finds the article inside a web page and converts HTML into structural blocks. */
object HtmlReader {
    private val junk = Regex(
        "(?:^|[\\s_-])(?:comments?|disqus|sidebar|side-?bar|share|sharing|social|promo(?:tion)?|advert(?:isement)?s?|ads?|adslot|banner|cookies?|consent|newsletter|related|recommend(?:ed|ations)?|" +
            "breadcrumbs?|popup|modal|overlay|subscribe|subscription|paywall|signup|login|nav|navbar|navigation|menu|footer|masthead|toolbar|pagination|pager|tags|" +
            "skip-link|sponsor(?:ed)?|outbrain|taboola|editsection|mw-editsection|navbox|infobox|toc|hatnote|metadata|ambox|reflist|references|mw-references-wrap|refbegin|mw-jump-link|noprint|sr-only|visually-hidden)(?:$|[\\s_-])",
        RegexOption.IGNORE_CASE,
    )
    private val article = Regex("(?:^|[\\s_-])(?:article|post|entry|story|content|main|body|text)(?:$|[\\s_-])", RegexOption.IGNORE_CASE)
    private val blankLine = Regex("\\n[ \\u00A0]*\\n")
    private val sourceWhitespace = Regex("[\\n\\r\\t ]+")
    private const val ALWAYS_REMOVE = "script,style,noscript,template,svg,canvas,iframe,object,embed,form,button,input,select,textarea,nav,aside,footer,dialog,audio,video,picture source," +
        "[hidden],[aria-hidden=true],[role=navigation],[role=banner],[role=contentinfo],[role=complementary],[role=search],[role=dialog]"
    private val blockTags = setOf("p", "div", "section", "article", "main", "ul", "ol", "li", "blockquote", "pre", "table", "h1", "h2", "h3", "h4", "h5", "h6", "dl", "dt", "dd", "figure", "header", "body", "hr", "tr", "td", "figcaption", "details", "aside")

    fun readPage(html: String, address: String): WebArticle {
        val page = Jsoup.parse(html, address)
        val title = title(page)
        val authors = listOf("meta[name=author]", "meta[property=article:author]", "meta[name=citation_author]").firstNotNullOfOrNull { selector ->
            page.select(selector).map { it.attr("content").trim() }.filter { it.isNotEmpty() && !it.startsWith("http") }.takeIf { it.isNotEmpty() }
        }.orEmpty()
        val published = listOf("meta[property=article:published_time]", "meta[name=citation_publication_date]", "meta[name=date]", "time[datetime]")
            .firstNotNullOfOrNull { selector -> page.selectFirst(selector)?.let { it.attr("content").ifBlank { it.attr("datetime") } }?.takeIf(String::isNotBlank) }.orEmpty().take(10)
        val language = page.selectFirst("html")?.attr("lang").orEmpty()
        page.select("$ALWAYS_REMOVE,figcaption").remove()
        page.select("*").filter { it.parent() != null && it.tagName() !in setOf("html", "body", "article", "main") && isJunk(it) }.forEach { it.remove() }
        page.select("header").filter { it.closest("article,main") == null || it.select("p").isEmpty() && it.select("h1,h2").isEmpty() }.forEach { it.remove() }
        val root = articleRoot(page)
        // Lead pictures and their credits often sit above the headline; the article starts at its title.
        val blocks = blocks(root).let { all -> all.take(8).indexOfFirst { it.text.trim().equals(title, true) }.let { at -> if (at > 0 && all.take(at).none { it.text.length > 400 }) all.drop(at) else all } }
        val opening = if (blocks.take(3).none { it.text.equals(title, true) }) listOf(RawBlock(BlockKind.TITLE, title)) else emptyList()
        return WebArticle(title, authors, published, language, opening + blocks)
    }

    /** Whole-document conversion for local HTML and EPUB chapters, where nothing needs to be guessed. */
    fun readDocument(html: String): Pair<String, List<RawBlock>> {
        val page = Jsoup.parse(html)
        page.select("script,style,noscript,template,svg,iframe,form,button,[hidden],#pg-header,#pg-footer").remove()
        return title(page) to blocks(page.body())
    }

    private fun title(page: Document): String {
        val candidates = listOf(page.selectFirst("meta[property=og:title]")?.attr("content"), page.selectFirst("article h1, main h1, h1")?.text(), page.title())
        val raw = candidates.firstOrNull { !it.isNullOrBlank() }.orEmpty().trim()
        return raw.split(Regex("\\s+[|–—]\\s+| - (?=[^-]{2,30}$)")).first().trim().ifBlank { raw }
    }

    private fun isJunk(element: Element): Boolean {
        val names = "${element.className()} ${element.id()}"
        if (names.isBlank() || !junk.containsMatchIn(names)) return false
        // A wrapper named "content-sidebar-layout" may still hold the whole article.
        return element.select("p").sumOf { it.text().length } < 1_500 || linkDensity(element) > 0.5
    }

    private fun articleRoot(page: Document): Element {
        page.select("article").maxByOrNull { it.text().length }?.takeIf { it.text().length > 400 }?.let { best ->
            val total = page.select("p").sumOf { it.text().length }
            if (best.select("p").sumOf { it.text().length } * 2 > total) return best
        }
        val scores = mutableMapOf<Element, Double>()
        for (paragraph in page.select("p, pre, blockquote, li")) {
            val length = paragraph.text().length
            if (length < 40) continue
            val score = (1 + paragraph.text().count { it == ',' } + minOf(length / 100, 4)) * (1 - linkDensity(paragraph))
            paragraph.parent()?.let { scores.merge(it, score + bonus(it), Double::plus) }
            paragraph.parent()?.parent()?.let { scores.merge(it, score / 2, Double::plus) }
        }
        var best = scores.maxByOrNull { (element, score) -> score * (1 - linkDensity(element)) }?.key
        // Pages that wrap every section separately need the wrapper that holds them all.
        var above = best?.parent()
        while (above != null && above.normalName() != "html") {
            if (above.select("p a").sumOf { it.text().length } * 5 > prose(above) * 2) break
            if (prose(above) >= prose(best!!) * 1.2) best = above
            above = above.parent()
        }
        return best ?: page.selectFirst("main, [role=main]") ?: page.body()
    }

    private fun prose(element: Element) = element.select("p").sumOf { it.text().length }

    private fun bonus(element: Element) = if (article.containsMatchIn("${element.className()} ${element.id()}")) 3.0 else 0.0

    private fun linkDensity(element: Element): Double {
        val length = element.text().length
        return if (length == 0) 0.0 else element.select("a").sumOf { it.text().length }.toDouble() / length
    }

    private fun headingText(node: Element, into: StringBuilder) {
        node.select("br").forEach { it.replaceWith(TextNode(" ")) }
        into.append(node.text())
    }

    fun blocks(root: Element): List<RawBlock> {
        val out = mutableListOf<RawBlock>()
        val inline = StringBuilder()

        fun flush(kind: BlockKind, level: Int = 0) {
            // Two line breaks in a row are how older pages separate paragraphs.
            if (inline.isNotBlank()) inline.split(blankLine).filter(String::isNotBlank).forEach { out += RawBlock(kind, it, level) }
            inline.clear()
        }

        fun visit(node: Node, kind: BlockKind) {
            when (node) {
                is TextNode -> inline.append(node.wholeText.replace(sourceWhitespace, " "))
                is Element -> {
                    val tag = node.normalName().substringAfter(':')
                    val role = "${node.attr("epub:type")} ${node.attr("role")} ${node.className()} ${node.id()}".lowercase()
                    val isNote = kind == BlockKind.FOOTNOTE || tag != "a" && tag != "sup" && Regex("\\b(?:footnotes?|endnotes?|doc-footnote|doc-endnotes?|rearnotes?)\\b").containsMatchIn(role)
                    val next = if (isNote) BlockKind.FOOTNOTE else kind
                    when {
                        tag == "br" -> inline.append('\n')
                        tag == "img" -> Unit
                        tag == "sup" -> node.text().trim().let { inline.append(if (it.matches(Regex("\\[?\\d{1,3}]?"))) "[${it.trim('[', ']')}]" else it) }
                        tag == "a" && role.contains("noteref") -> inline.append("[${node.text().trim('[', ']', ' ')}]")
                        tag.length == 2 && tag[0] == 'h' && tag[1].isDigit() -> {
                            flush(kind)
                            node.select("[class*=caption], figure").remove()
                            headingText(node, inline)
                            flush(BlockKind.HEADING, tag[1].digitToInt())
                        }
                        tag == "pre" -> {
                            flush(kind)
                            out += RawBlock(BlockKind.CODE, node.wholeText())
                        }
                        // Older sites lay whole pages out in tables; only short cells are data.
                        tag == "tr" && node.text().length < 900 && node.select("br, p, table").isEmpty() -> {
                            flush(kind)
                            val cells = node.select("> th, > td").map { it.text() }.filter(String::isNotBlank)
                            if (cells.isNotEmpty()) out += RawBlock(next, cells.joinToString(", ") + ".")
                        }
                        tag == "li" || tag == "blockquote" || tag in blockTags -> {
                            flush(kind)
                            val inner = when {
                                isNote -> BlockKind.FOOTNOTE
                                tag == "li" -> BlockKind.LIST_ITEM
                                tag == "blockquote" -> BlockKind.QUOTE
                                else -> kind
                            }
                            node.childNodes().forEach { visit(it, inner) }
                            flush(inner)
                        }
                        else -> node.childNodes().forEach { visit(it, next) }
                    }
                }
            }
        }
        root.childNodes().forEach { visit(it, BlockKind.PARAGRAPH) }
        flush(BlockKind.PARAGRAPH)
        return out
    }
}
