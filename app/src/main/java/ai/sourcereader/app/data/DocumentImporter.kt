package ai.sourcereader.app.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import ai.sourcereader.app.model.ReaderDocument
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.suspendCancellableCoroutine
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DocumentImporter(private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun fromUri(uri: Uri, removeCitationMarkers: Boolean = false): ReaderDocument {
        val name = displayName(uri).ifBlank { "Imported document" }
        val extension = name.substringAfterLast('.', "").lowercase()
        val bytes = resolver.openInputStream(uri)?.use { it.readBounded(MAX_FILE_BYTES) }
            ?: error("Android could not open this file.")
        val text = when (extension) {
            "pdf" -> extractPdf(bytes)
            "epub" -> extractEpub(bytes)
            "docx" -> extractDocx(bytes)
            "html", "htm" -> DocumentCleaner.cleanHtml(bytes.decodeToString())
            "txt", "md", "markdown", "" -> DocumentCleaner.cleanText(bytes.decodeToString())
            else -> error("Supported imports: PDF, EPUB, DOCX, TXT, Markdown, and HTML.")
        }
        val cleaned = DocumentCleaner.cleanText(text, removeCitationMarkers)
        require(cleaned.isNotBlank()) { "No readable text was found in $name." }
        return ReaderDocument(
            title = name.substringBeforeLast('.', name),
            text = cleaned,
            source = extension.uppercase().ifBlank { "TEXT" },
        )
    }

    suspend fun fromUrl(value: String, removeCitationMarkers: Boolean = false): ReaderDocument {
        val start = URL(value.trim())
        require(start.protocol.equals("https", ignoreCase = true)) { "Article URLs must use HTTPS." }
        var current = start
        var body: ByteArray? = null
        for (redirect in 0..MAX_REDIRECTS) {
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = 12_000
            connection.readTimeout = 18_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "SourceReaderAI/0.1 (reader mode)")
            try {
                connection.connect()
                val code = connection.responseCode
                if (code in 300..399) {
                    require(redirect < MAX_REDIRECTS) { "The article redirected too many times." }
                    val target = connection.getHeaderField("Location") ?: error("The article redirect has no target.")
                    current = URL(current, target)
                    require(current.protocol.equals("https", ignoreCase = true)) { "Refusing an insecure HTTP redirect." }
                } else {
                    require(code in 200..299) { "Article fetch failed (HTTP $code)." }
                    val type = connection.contentType.orEmpty()
                    require(type.contains("text/html", true) || type.startsWith("text/plain", true)) {
                        "This URL does not return an HTML or text article."
                    }
                    body = connection.inputStream.use { it.readBounded(MAX_FILE_BYTES) }
                    break
                }
            } finally {
                connection.disconnect()
            }
        }
        val html = body?.decodeToString() ?: error("The article response was empty.")
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.let(DocumentCleaner::cleanHtml)
            ?.takeIf(String::isNotBlank)
            ?: current.host
        val text = DocumentCleaner.cleanText(DocumentCleaner.cleanHtml(html), removeCitationMarkers)
        require(text.isNotBlank()) { "No readable article text was found at this URL." }
        return ReaderDocument(title = title, text = text, source = "Web article", url = current.toString())
    }

    suspend fun recognizePage(bitmap: Bitmap): String = suspendCancellableCoroutine { continuation ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val task = recognizer.process(InputImage.fromBitmap(bitmap, 0))
        task.addOnSuccessListener { result ->
            recognizer.close()
            if (continuation.isActive) continuation.resume(DocumentCleaner.cleanText(result.text))
        }.addOnFailureListener { error ->
            recognizer.close()
            if (continuation.isActive) continuation.resumeWithException(error)
        }
        continuation.invokeOnCancellation { recognizer.close() }
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment.orEmpty()
        return resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    }

    private fun extractPdf(bytes: ByteArray): String =
        PDDocument.load(ByteArrayInputStream(bytes)).use { pdf -> PDFTextStripper().getText(pdf) }
            .let(DocumentCleaner::cleanText)

    private fun extractDocx(bytes: ByteArray): String {
        val document = unzip(bytes)["word/document.xml"] ?: error("This DOCX has no main document body.")
        return xmlText(document).let(DocumentCleaner::cleanText)
    }

    private fun extractEpub(bytes: ByteArray): String {
        val entries = unzip(bytes)
        val container = entries["META-INF/container.xml"].orEmpty()
        val packagePath = Regex("""full-path=["']([^"']+)["']""").find(container)?.groupValues?.get(1)
        val packageXml = packagePath?.let(entries::get).orEmpty()
        val itemById = Regex("""<item\b([^>]*?)/?>""", RegexOption.IGNORE_CASE).findAll(packageXml)
            .mapNotNull { match ->
                val tag = match.groupValues[1]
                val id = Regex("""\bid=["']([^"']+)["']""").find(tag)?.groupValues?.get(1)
                val href = Regex("""\bhref=["']([^"']+)["']""").find(tag)?.groupValues?.get(1)
                if (id == null || href == null || !href.substringBefore('?').substringAfterLast('.').lowercase().let { it in setOf("xhtml", "html", "htm") }) null
                else id to href
            }.toMap()
        val root = packagePath?.substringBeforeLast('/', "").let { if (it.isNullOrEmpty()) "" else "$it/" }
        val ordered = Regex("""<itemref\b[^>]*\bidref=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE)
            .findAll(packageXml)
            .mapNotNull { match -> itemById[match.groupValues[1]]?.let { href -> entries[root + href] } }
        val chapters = ordered.toList().ifEmpty {
            entries.filterKeys { it.substringAfterLast('.').lowercase() in setOf("xhtml", "html", "htm") }
                .toSortedMap().values.toList()
        }
        require(chapters.isNotEmpty()) { "This EPUB has no readable chapters." }
        return chapters.joinToString("\n\n") { DocumentCleaner.cleanHtml(it) }.let(DocumentCleaner::cleanText)
    }

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var totalBytes = 0
        var entryCount = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    require(++entryCount <= MAX_ARCHIVE_TEXT_FILES) { "This archive contains too many files." }
                    val content = zip.readBounded(MAX_FILE_BYTES - totalBytes)
                    totalBytes += content.size
                    if (entry.name.endsWith(".xml", true) || entry.name.endsWith(".opf", true) ||
                        entry.name.endsWith(".xhtml", true) || entry.name.endsWith(".html", true) ||
                        entry.name == "word/document.xml") {
                        result[entry.name] = content.decodeToString()
                    }
                }
                zip.closeEntry()
            }
        }
        return result
    }

    private fun xmlText(xml: String): String {
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xml.encodeToByteArray()), "UTF-8")
        val text = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.TEXT -> text.append(parser.text).append(' ')
                XmlPullParser.END_TAG -> if (parser.name in PARAGRAPH_TAGS) text.append('\n')
            }
            event = parser.next()
        }
        return text.toString()
    }

    private fun InputStream.readBounded(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "This document exceeds the ${limit / (1024 * 1024)} MB import limit." }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private companion object {
        const val MAX_FILE_BYTES = 20 * 1024 * 1024
        const val MAX_ARCHIVE_TEXT_FILES = 2_000
        const val MAX_REDIRECTS = 4
        val PARAGRAPH_TAGS = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "tr", "li")
    }
}
