package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.RawBlock
import ai.sourcereader.app.model.BlockKind
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

class StructuredText(val title: String, val authors: List<String>, val language: String, val blocks: List<RawBlock>)

private const val MAX_UNPACKED = 120 * 1024 * 1024
private const val MAX_ENTRIES = 6_000

private fun unzipText(bytes: ByteArray, wanted: (String) -> Boolean): Map<String, String> {
    val result = linkedMapOf<String, String>()
    var total = 0L
    var entries = 0
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            require(++entries <= MAX_ENTRIES) { "This file contains too many parts." }
            if (entry.isDirectory || !wanted(entry.name)) continue
            val content = ai.sourcereader.app.data.Http.readBounded(zip, (MAX_UNPACKED - total).coerceAtLeast(1).toInt())
            total += content.size
            result[entry.name] = content.decodeToString()
        }
    }
    return result
}

object EpubReader {
    fun read(bytes: ByteArray): StructuredText {
        val files = unzipText(bytes) { it.substringAfterLast('.').lowercase() in setOf("xml", "opf", "xhtml", "html", "htm") }
        require(files.keys.none { it.equals("META-INF/rights.xml", true) }) { "This EPUB is copy-protected, so its text cannot be read." }
        val container = files["META-INF/container.xml"]?.let { Jsoup.parse(it, "", Parser.xmlParser()) }
        val packagePath = container?.selectFirst("rootfile")?.attr("full-path") ?: files.keys.firstOrNull { it.endsWith(".opf") } ?: error("This file is not a valid EPUB.")
        val book = Jsoup.parse(files[packagePath] ?: error("This EPUB has no contents file."), "", Parser.xmlParser())
        val folder = packagePath.substringBeforeLast('/', "")
        val manifest = book.select("manifest > item, opf|manifest > opf|item").associateBy { it.id() }
        val order = book.select("spine > itemref, opf|spine > opf|itemref").filter { it.attr("linear") != "no" }.mapNotNull { manifest[it.attr("idref")] }
            .filterNot { "nav" in it.attr("properties").split(' ') }
        fun find(href: String): String? {
            val path = resolve(folder, URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8"))
            return files[path] ?: files.entries.firstOrNull { it.key.equals(path, true) }?.value
        }
        val chapters = order.mapNotNull { find(it.attr("href")) }.ifEmpty { files.filterKeys { it.endsWith("html", true) || it.endsWith("htm", true) }.toSortedMap().values.toList() }
        val blocks = chapters.flatMap { chapter ->
            val (chapterTitle, found) = HtmlReader.readDocument(chapter)
            // Chapters without a heading of their own keep the name from their document title.
            if (found.sumOf { it.text.length } > 1_200 && found.none { it.kind == BlockKind.HEADING } && chapterTitle.isNotBlank()) {
                listOf(RawBlock(BlockKind.HEADING, chapterTitle, 2)) + found
            } else {
                found
            }
        }
        require(blocks.isNotEmpty()) { "This EPUB has no readable text." }
        fun meta(name: String) = book.getElementsByTag("dc:$name").map { it.text().trim() }.filter(String::isNotEmpty)
        return StructuredText(meta("title").firstOrNull().orEmpty(), meta("creator"), meta("language").firstOrNull().orEmpty(), blocks)
    }

    private fun resolve(folder: String, href: String): String {
        val parts = (if (folder.isEmpty()) emptyList() else folder.split('/')).toMutableList()
        for (part in href.split('/')) when (part) {
            "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts += part
        }
        return parts.joinToString("/")
    }
}

object DocxReader {
    fun read(bytes: ByteArray): StructuredText {
        val files = unzipText(bytes) { it in setOf("word/document.xml", "word/footnotes.xml", "word/endnotes.xml", "word/styles.xml", "docProps/core.xml") }
        val document = parse(files["word/document.xml"] ?: error("This Word file has no text."))
        val styles = files["word/styles.xml"]?.let(::parse)?.getElementsByTag("w:style").orEmpty().associate { style ->
            style.attr("w:styleId") to (style.getElementsByTag("w:name").firstOrNull()?.attr("w:val").orEmpty().lowercase() to
                style.getElementsByTag("w:outlineLvl").firstOrNull()?.attr("w:val")?.toIntOrNull())
        }
        val notes = listOfNotNull(files["word/footnotes.xml"], files["word/endnotes.xml"]).flatMap { parse(it).select("w|footnote, w|endnote") }
            .filter { it.attr("w:type").isBlank() }.associate { it.attr("w:id") to text(it, mutableListOf()) }
        val blocks = mutableListOf<RawBlock>()
        for (paragraph in document.getElementsByTag("w:p")) {
            // Table cells are read with their row, below.
            if (paragraph.parents().any { it.tagName() == "w:tbl" }) {
                val row = paragraph.parents().first { it.tagName() == "w:tr" }
                if (row.getElementsByTag("w:p").first() !== paragraph) continue
                val cells = row.getElementsByTag("w:tc").map { text(it, mutableListOf()).trim() }.filter(String::isNotBlank)
                if (cells.isNotEmpty()) blocks += RawBlock(BlockKind.PARAGRAPH, cells.joinToString(", ") + ".")
                continue
            }
            val references = mutableListOf<String>()
            val content = text(paragraph, references).trim()
            if (content.isEmpty()) continue
            val properties = paragraph.getElementsByTag("w:pPr").firstOrNull()
            val styleId = properties?.getElementsByTag("w:pStyle")?.firstOrNull()?.attr("w:val").orEmpty()
            val (styleName, outline) = styles[styleId] ?: (styleId.lowercase() to null)
            val headingLevel = Regex("heading\\s*(\\d)").find(styleName)?.groupValues?.get(1)?.toInt() ?: outline?.plus(1)
            blocks += when {
                styleName == "title" -> RawBlock(BlockKind.TITLE, content)
                headingLevel != null && headingLevel <= 6 -> RawBlock(BlockKind.HEADING, content, headingLevel)
                styleName.contains("quote") -> RawBlock(BlockKind.QUOTE, content)
                properties?.getElementsByTag("w:numPr")?.isNotEmpty() == true -> RawBlock(BlockKind.LIST_ITEM, content)
                else -> RawBlock(BlockKind.PARAGRAPH, content)
            }
            references.forEach { id -> notes[id]?.takeIf(String::isNotBlank)?.let { blocks += RawBlock(BlockKind.FOOTNOTE, "[$id] ${it.trim()}") } }
        }
        require(blocks.isNotEmpty()) { "This Word file has no readable text." }
        val core = files["docProps/core.xml"]?.let(::parse)
        fun meta(name: String) = core?.getElementsByTag(name)?.firstOrNull()?.text()?.trim().orEmpty()
        return StructuredText(meta("dc:title"), listOf(meta("dc:creator")).filter(String::isNotBlank), meta("dc:language"), blocks)
    }

    private fun parse(xml: String) = Jsoup.parse(xml, "", Parser.xmlParser())

    private fun text(root: Element, references: MutableList<String>): String {
        val out = StringBuilder()
        fun visit(element: Element) {
            when (element.tagName()) {
                "w:t" -> out.append(element.wholeText())
                "w:tab", "w:br", "w:cr" -> out.append(' ')
                "w:del", "w:instrText" -> Unit
                "w:footnoteReference", "w:endnoteReference" -> {
                    references += element.attr("w:id")
                    out.append("[${element.attr("w:id")}]")
                }
                else -> element.children().forEach(::visit)
            }
        }
        visit(root)
        return out.toString()
    }
}

object MarkdownReader {
    private val fence = Regex("^\\s*(```|~~~)")
    private val footnote = Regex("^\\[\\^([^]]+)]:\\s*(.*)$")
    private val item = Regex("^\\s*(?:[-*+]|\\d+[.)])\\s+(?:\\[[ xX]]\\s+)?(.*)$")

    fun read(source: String): StructuredText {
        val blocks = mutableListOf<RawBlock>()
        val paragraph = StringBuilder()
        var kind = BlockKind.PARAGRAPH
        var title = ""
        fun flush() {
            if (paragraph.isNotBlank()) blocks += RawBlock(kind, inline(paragraph.toString()))
            paragraph.clear()
            kind = BlockKind.PARAGRAPH
        }
        var lines = source.replace("\r\n", "\n").split('\n')
        if (lines.firstOrNull()?.trim() == "---") {
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" }
            if (end >= 0) {
                title = lines.subList(1, end + 1).firstOrNull { it.startsWith("title:") }?.substringAfter(':')?.trim()?.trim('"', '\'').orEmpty()
                lines = lines.drop(end + 2)
            }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                fence.containsMatchIn(line) -> {
                    flush()
                    val code = lines.drop(i + 1).takeWhile { !fence.containsMatchIn(it) }
                    if (code.isNotEmpty()) blocks += RawBlock(BlockKind.CODE, code.joinToString("\n"))
                    i += code.size + 1
                }
                trimmed.isEmpty() -> flush()
                Regex("^#{1,6}\\s").containsMatchIn(trimmed) -> {
                    flush()
                    blocks += RawBlock(BlockKind.HEADING, inline(trimmed.trimStart('#').trim().trimEnd('#').trim()), trimmed.takeWhile { it == '#' }.length)
                }
                Regex("^(?:=+|-+)$").matches(trimmed) && paragraph.isNotBlank() && kind == BlockKind.PARAGRAPH -> {
                    blocks += RawBlock(BlockKind.HEADING, inline(paragraph.toString()), if (trimmed[0] == '=') 1 else 2)
                    paragraph.clear()
                }
                Regex("^(?:[-*_]\\s*){3,}$").matches(trimmed) -> flush()
                footnote.matches(trimmed) -> {
                    flush()
                    val match = footnote.find(trimmed)!!
                    kind = BlockKind.FOOTNOTE
                    paragraph.append("[${match.groupValues[1]}] ${match.groupValues[2]}")
                }
                item.matches(line) -> {
                    flush()
                    kind = BlockKind.LIST_ITEM
                    paragraph.append(item.find(line)!!.groupValues[1])
                }
                trimmed.startsWith(">") -> {
                    if (kind != BlockKind.QUOTE) flush()
                    kind = BlockKind.QUOTE
                    paragraph.append(' ').append(trimmed.trimStart('>', ' '))
                }
                trimmed.startsWith("|") -> {
                    flush()
                    val cells = trimmed.trim('|').split('|').map { inline(it).trim() }.filter(String::isNotBlank)
                    if (cells.any { cell -> cell.any(Char::isLetterOrDigit) }) blocks += RawBlock(BlockKind.PARAGRAPH, cells.joinToString(", ") + ".")
                }
                else -> paragraph.append(' ').append(trimmed)
            }
            i++
        }
        flush()
        return StructuredText(title.ifBlank { blocks.firstOrNull { it.kind == BlockKind.HEADING && it.level == 1 }?.text.orEmpty() }, emptyList(), "", blocks)
    }

    private fun inline(text: String): String = text
        .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
        .replace(Regex("\\[\\^([^]]+)]"), "[$1]")
        .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\[([^]]+)]\\[[^]]*]"), "$1")
        .replace(Regex("<(https?://[^>]+)>"), "$1")
        .replace(Regex("</?[a-zA-Z][^>]*>"), "")
        .replace(Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1"), "$2")
        .replace(Regex("(?<![\\w*])\\*(?=\\S)([^*]+?)(?<=\\S)\\*(?![\\w*])"), "$1")
        .replace(Regex("(?<![\\w_])_(?=\\S)([^_]+?)(?<=\\S)_(?![\\w_])"), "$1")
        .replace(Regex("~~(.+?)~~"), "$1")
        .replace(Regex("`([^`]+)`"), "$1")
        .replace(Regex("\\\\([\\\\`*_{}\\[\\]()#+.!-])"), "$1")
}

/** Open-access full text from life-science repositories arrives as JATS XML. */
object JatsReader {
    fun read(xml: String): StructuredText {
        val article = Jsoup.parse(xml, "", Parser.xmlParser())
        val blocks = mutableListOf<RawBlock>()
        val title = article.selectFirst("article-meta article-title")?.text().orEmpty()
        if (title.isNotBlank()) blocks += RawBlock(BlockKind.TITLE, title)
        article.select("xref[ref-type=bibr]").forEach { it.text("") }
        article.select("article-meta > abstract:not([abstract-type])").firstOrNull()?.let { abstract ->
            blocks += RawBlock(BlockKind.HEADING, "Abstract", 2)
            abstract.select("p").forEach { blocks += RawBlock(BlockKind.PARAGRAPH, it.text()) }
        }
        fun visit(element: Element, depth: Int) {
            for (child in element.children()) when (child.tagName()) {
                "sec" -> visit(child, depth + 1)
                "title" -> blocks += RawBlock(BlockKind.HEADING, child.text(), depth.coerceIn(2, 6))
                "p" -> blocks += RawBlock(BlockKind.PARAGRAPH, tidyCitations(child.text()))
                "list" -> child.select("list-item").forEach { blocks += RawBlock(BlockKind.LIST_ITEM, tidyCitations(it.text())) }
                "disp-quote" -> blocks += RawBlock(BlockKind.QUOTE, child.text())
            }
        }
        article.selectFirst("article > body, body")?.let { visit(it, 1) }
        val authors = article.select("article-meta contrib[contrib-type=author] name").map { "${it.select("given-names").text()} ${it.select("surname").text()}".trim() }
        return StructuredText(title, authors, article.selectFirst("article")?.attr("xml:lang").orEmpty(), blocks)
    }

    private fun tidyCitations(text: String) = text.replace(Regex("\\s*[\\[(][\\s,;–-]*[])]"), "").replace(Regex("\\s+([,.;:])"), "$1")
}
