package ai.sourcereader.app.ingest

import ai.sourcereader.app.clean.PageLine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Writer

class PdfText(val title: String, val authors: List<String>, val pages: List<List<PageLine>>) {
    val characters: Int get() = pages.sumOf { page -> page.sumOf { it.text.length } }
}

/** Extracts lines with their position and type size, which is what makes header and footnote detection reliable. */
object PdfReader {
    fun read(bytes: ByteArray): PdfText {
        val document = try {
            PDDocument.load(bytes)
        } catch (locked: InvalidPasswordException) {
            throw IllegalArgumentException("This PDF is password-protected. Remove the password and import it again.", locked)
        }
        return document.use { pdf ->
            val stripper = LineStripper()
            stripper.writeText(pdf, NullWriter)
            stripper.finish()
            val info = pdf.documentInformation
            PdfText(info?.title.orEmpty().trim(), listOf(info?.author.orEmpty().trim()).filter(String::isNotBlank), stripper.pages)
        }
    }

    private object NullWriter : Writer() {
        override fun write(buffer: CharArray, offset: Int, length: Int) = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    private class LineStripper : PDFTextStripper() {
        val pages = mutableListOf<List<PageLine>>()
        private var current = mutableListOf<PageLine>()
        private val text = StringBuilder()
        private var positions = mutableListOf<TextPosition>()
        private var previousBottom = -1f

        init {
            sortByPosition = false
        }

        override fun writeString(value: String, textPositions: MutableList<TextPosition>) {
            text.append(value)
            positions += textPositions
        }

        override fun writeWordSeparator() {
            text.append(' ')
        }

        override fun writeLineSeparator() = endLine()

        override fun writeParagraphSeparator() = Unit

        override fun writePageStart() {
            current = mutableListOf()
            previousBottom = -1f
        }

        override fun writePageEnd() {
            endLine()
            pages += current
        }

        fun finish() = endLine()

        private fun endLine() {
            if (text.isNotBlank() && positions.isNotEmpty()) {
                val visible = positions.filter { it.unicode.isNotBlank() }.ifEmpty { positions }
                val height = visible.maxOf { it.pageHeight }.coerceAtLeast(1f)
                val y = visible.map { it.yDirAdj }.sorted().let { it[it.size / 2] }
                val size = visible.map { it.fontSizeInPt }.sorted().let { it[it.size / 2] }
                // Moving to a new column jumps upwards; treat that like ordinary line spacing.
                val gap = if (previousBottom < 0 || y < previousBottom) 1.2f else (y - previousBottom) / size.coerceAtLeast(1f)
                current += PageLine(text.toString(), y / height, size, gap, visible.first().xDirAdj / size.coerceAtLeast(1f))
                previousBottom = y
            }
            text.clear()
            positions = mutableListOf()
        }
    }
}
