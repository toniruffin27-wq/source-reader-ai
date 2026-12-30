package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.CleanResult
import ai.sourcereader.app.clean.CleanupModelClient
import ai.sourcereader.app.clean.DocumentAssembler
import ai.sourcereader.app.clean.RawBlock
import ai.sourcereader.app.clean.TextCleaner
import ai.sourcereader.app.data.Http
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.Citation
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.SourceKind
import ai.sourcereader.app.research.FullText
import ai.sourcereader.app.research.ResearchResult
import ai.sourcereader.app.voice.VoiceLanguages
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.nio.charset.Charset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ImportedDocument(val record: DocumentRecord, val content: DocumentContent, val notice: String? = null)

/** The single entrance to the library: every source ends up as cleaned blocks with stable ids. */
class DocumentImporter(private val context: Context, private val settings: () -> ReaderSettings) {
    private val ocr = OcrReader(context)

    suspend fun text(title: String, body: String): ImportedDocument = withContext(Dispatchers.Default) {
        require(body.any(Char::isLetterOrDigit)) { "There is nothing to read yet. Type or paste some text first." }
        val looksLikeMarkdown = Regex("(?m)^#{1,6} \\S|^\\s*[-*] \\S.*\\n\\s*[-*] \\S|\\[[^]]+]\\(https?://").containsMatchIn(body)
        val looksLikeHtml = Regex("^\\s*<(?:!doctype|html|body|article|div|p|h1)\\b", RegexOption.IGNORE_CASE).containsMatchIn(body)
        val name = title.trim().ifBlank { body.lineSequence().map { it.trim().trimStart('#', ' ') }.first { it.any(Char::isLetterOrDigit) }.let { if (it.length > 64) it.take(60).substringBeforeLast(' ') + "…" else it } }
        val cleaned = when {
            looksLikeHtml -> TextCleaner.cleanBlocks(HtmlReader.readDocument(body).second, title)
            looksLikeMarkdown -> TextCleaner.cleanBlocks(MarkdownReader.read(body).blocks, title)
            else -> TextCleaner.cleanPlain(body, title)
        }
        finish(name, SourceKind.TEXT, cleaned, markup = true)
    }

    suspend fun url(address: String): ImportedDocument = withContext(Dispatchers.IO) {
        val response = Http.open(address, accept = "text/html,application/xhtml+xml,application/pdf,application/epub+zip,text/plain;q=0.8,*/*;q=0.5", readTimeoutMs = 30_000)
        val link = response.url.toString()
        val bytes = response.stream.use { Http.readBounded(it, MAX_BYTES) }
        val type = response.contentType.lowercase()
        val name = link.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { response.url.host }
        when {
            type.contains("html") || type.isBlank() && bytes.decodeToString(0, minOf(bytes.size, 400)).contains("<html", true) -> {
                val article = HtmlReader.readPage(decode(bytes, type), link)
                require(article.blocks.sumOf { it.text.length } > 80) { "No readable article was found there. The page may need a sign-in or build itself with scripts." }
                val citation = Citation(article.authors, article.published.take(4), response.url.host.removePrefix("www."), url = link, connector = "Web")
                finish(article.title.ifBlank { name }, SourceKind.WEB, TextCleaner.cleanBlocks(article.blocks, article.title), article.language, link, citation)
            }
            else -> fromBytes(bytes, name, type, link)
        }
    }

    suspend fun file(uri: Uri, onProgress: (String) -> Unit): ImportedDocument = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val type = context.contentResolver.getType(uri).orEmpty()
        if (type.startsWith("image/")) return@withContext images(listOf(uri), onProgress)
        val bytes = context.contentResolver.openInputStream(uri)?.use { Http.readBounded(it, MAX_BYTES) } ?: error("That file could not be opened.")
        fromBytes(bytes, name, type, "", onProgress)
    }

    suspend fun images(uris: List<Uri>, onProgress: (String) -> Unit): ImportedDocument = withContext(Dispatchers.IO) {
        val pages = ocr.images(uris) { onProgress("Reading page ${it + 1} of ${uris.size}") }
        require(pages.any { it.isNotEmpty() }) { "No text was found. Try again with the page flat, in focus and well lit." }
        val cleaned = TextCleaner.cleanPages(pages)
        val heading = cleaned.blocks.firstOrNull { it.kind == BlockKind.HEADING }?.text?.take(80)
        finish(heading ?: "Scanned ${if (uris.size == 1) "page" else "pages"}", SourceKind.SCAN, cleaned)
    }

    /** Fetches open full text when it exists and falls back to the abstract, always keeping the citation. */
    suspend fun research(result: ResearchResult): ImportedDocument = withContext(Dispatchers.IO) {
        var notice: String? = null
        // Papers held by PubMed Central are readable as clean XML even when the publisher blocks the PDF.
        val archived = Regex("PMC\\d+").find("${result.fullTextUrl} ${result.citation.url}")?.value
        val open = archived?.takeIf { result.fullText != FullText.JATS }?.let { id ->
            runCatching { jats("https://www.ebi.ac.uk/europepmc/webservices/rest/$id/fullTextXML", result.title) }.getOrNull()?.takeIf { it.record.wordCount > 400 }
        }
        val full = open ?: try {
            when (result.fullText) {
                FullText.PDF -> pdf(Http.bytes(result.fullTextUrl), result.title, SourceKind.PAPER, result.fullTextUrl) {}
                FullText.JATS -> jats(result.fullTextUrl, result.title)
                FullText.WEB -> url(result.fullTextUrl)
                else -> null
            }?.takeIf { it.record.wordCount > 150 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            notice = "The publisher did not allow the full text, so the abstract was queued."
            null
        }
        val document = full ?: run {
            require(result.abstract.isNotBlank()) { "No open text is available for this one. Open the source to read it there." }
            finish(result.title, SourceKind.PAPER, TextCleaner.cleanBlocks(listOf(RawBlock(BlockKind.TITLE, result.title), RawBlock(BlockKind.HEADING, "Abstract", 2), RawBlock(BlockKind.PARAGRAPH, result.abstract)), result.title))
        }
        ImportedDocument(document.record.copy(title = result.title, url = result.citation.url, citation = result.citation), document.content, notice)
    }

    private suspend fun jats(address: String, title: String): ImportedDocument {
        val article = JatsReader.read(String(Http.bytes(address)))
        return finish(title, SourceKind.PAPER, TextCleaner.cleanBlocks(article.blocks, title), article.language)
    }

    private suspend fun fromBytes(bytes: ByteArray, name: String, type: String, link: String, onProgress: (String) -> Unit = {}): ImportedDocument {
        val extension = name.substringAfterLast('.', "").lowercase()
        val stem = name.substringBeforeLast('.').replace(Regex("[_+]+"), " ").trim().ifBlank { "Untitled" }
        val head = bytes.decodeToString(0, minOf(bytes.size, 5))
        return when {
            head == "%PDF-" || extension == "pdf" -> pdf(bytes, stem, SourceKind.PDF, link, onProgress)
            extension == "epub" || type.contains("epub") -> structured(EpubReader.read(bytes), stem, SourceKind.EPUB, link)
            extension == "docx" || type.contains("wordprocessingml") -> structured(DocxReader.read(bytes), stem, SourceKind.DOCX, link)
            extension in setOf("html", "htm", "xhtml") || type.contains("html") -> {
                val (title, blocks) = HtmlReader.readDocument(decode(bytes, type))
                structured(StructuredText(title, emptyList(), "", blocks), stem, SourceKind.HTML, link)
            }
            extension in setOf("md", "markdown", "mdown") || type.contains("markdown") -> structured(MarkdownReader.read(decode(bytes, type)), stem, SourceKind.MARKDOWN, link)
            extension in setOf("txt", "text", "log", "rst", "") && !head.startsWith("PK") || type.startsWith("text/") -> {
                val text = decode(bytes, type)
                require(text.take(4_000).count { it == '\u0000' } < 4) { "That file is not text." }
                finish(stem, SourceKind.TEXT, TextCleaner.cleanPlain(text, stem), link = link, markup = true)
            }
            extension == "doc" -> error("Old .doc files are not supported. Save it as .docx or PDF and import that.")
            else -> error("That file type is not supported. Use PDF, EPUB, DOCX, TXT, Markdown, HTML or an image.")
        }
    }

    private suspend fun pdf(bytes: ByteArray, name: String, kind: SourceKind, link: String, onProgress: (String) -> Unit): ImportedDocument {
        val extracted = PdfReader.read(bytes)
        val scanned = extracted.characters < extracted.pages.size * 40
        val pages = if (scanned) ocr.pdf(bytes) { page, total -> onProgress("Reading page $page of $total") } else extracted.pages
        val usable = extracted.title.takeIf { it.length in 6..200 && ' ' in it && !it.contains(Regex("\\.(?:docx?|pdf|tex|indd|dvi)$|^Microsoft|untitled", RegexOption.IGNORE_CASE)) }
        val cleaned = TextCleaner.cleanPages(pages, usable.orEmpty())
        val title = usable ?: cleaned.blocks.take(4).firstOrNull { it.kind == BlockKind.HEADING && it.level == 1 }?.text ?: name
        require(cleaned.blocks.isNotEmpty()) { "No text was found in this PDF." }
        val citation = extracted.authors.takeIf { it.isNotEmpty() }?.let { Citation(authors = it, url = link, connector = kind.label) }
        return finish(title, kind, cleaned, link = link, citation = citation)
    }

    private suspend fun structured(source: StructuredText, stem: String, kind: SourceKind, link: String): ImportedDocument {
        val title = source.title.ifBlank { stem }
        val citation = source.authors.takeIf { it.isNotEmpty() }?.let { Citation(authors = it, url = link, connector = kind.label) }
        return finish(title, kind, TextCleaner.cleanBlocks(source.blocks, title), source.language, link, citation, markup = kind == SourceKind.HTML || kind == SourceKind.MARKDOWN)
    }

    private suspend fun finish(
        title: String, kind: SourceKind, cleaned: CleanResult, language: String = "", link: String = "", citation: Citation? = null, markup: Boolean = false,
    ): ImportedDocument {
        var notice: String? = null
        val model = settings().cleanupModel
        val refined = if (!model.enabled || model.url.isBlank()) cleaned else try {
            CleanupModelClient(model).refine(cleaned)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            notice = "Your cleanup model did not respond, so the built-in cleaning was used."
            cleaned
        }
        val content = DocumentAssembler.assemble(refined.blocks, markup)
        require(content.blocks.isNotEmpty()) { "No readable text was found." }
        val body = content.blocks.firstOrNull { it.kind == BlockKind.PARAGRAPH } ?: content.blocks.first()
        return ImportedDocument(
            DocumentRecord(
                title = title.ifBlank { "Untitled" }.take(200),
                source = kind,
                url = link,
                citation = citation,
                language = VoiceLanguages.ENGLISH,
                excerpt = content.text.substring(body.start, minOf(body.end, body.start + 260)),
                wordCount = DocumentAssembler.countWords(content.text),
                chapterCount = content.chapters.size,
                addedAt = System.currentTimeMillis(),
                report = refined.report.copy(removed = refined.report.removed.take(400)),
            ),
            content,
            notice,
        )
    }

    private fun decode(bytes: ByteArray, contentType: String): String {
        val declared = Regex("charset=[\"']?([\\w-]+)").find(contentType)?.groupValues?.get(1)
            ?: Regex("<meta[^>]+charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val marked = when {
            bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes.size > 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> declared?.let { runCatching { Charset.forName(it) }.getOrNull() }
        }
        val text = String(bytes, marked ?: Charsets.UTF_8)
        return if (marked == null && text.count { it == '\uFFFD' } > text.length / 200 + 2) String(bytes, Charset.forName("windows-1252")) else text
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment.orEmpty()
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Document"
    }

    private companion object {
        const val MAX_BYTES = 100 * 1024 * 1024
    }
}
