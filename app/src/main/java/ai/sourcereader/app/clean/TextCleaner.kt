package ai.sourcereader.app.clean

import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.CleaningReport
import ai.sourcereader.app.model.RemovalReason
import ai.sourcereader.app.model.RemovedText

/** Structural text produced by a format reader, before offsets are assigned. */
data class RawBlock(val kind: BlockKind, val text: String, val level: Int = 0)

/**
 * One visual line from a paged source. [top] is 0 at the top edge and 1 at the bottom; negative
 * when the source has no geometry (pasted text). [gapAbove] is measured in line heights.
 */
data class PageLine(
    val text: String,
    val top: Float = -1f,
    val fontSize: Float = 0f,
    val gapAbove: Float = 1f,
    val indent: Float = 0f,
)

data class CleanResult(val blocks: List<RawBlock>, val report: CleaningReport)

/** Deterministic pre-synthesis pass: the same input always produces the same blocks and report. */
object TextCleaner {
    private val ligatures = mapOf(
        '\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl",
        '\u00A0' to " ", '\u2007' to " ", '\u202F' to " ", '\u2009' to " ", '\u200A' to " ",
    )
    private val invisible = Regex("[\\u0000-\\u0008\\u000E-\\u001F\\u00AD\\u200B-\\u200F\\u2028\\u2029\\u2060\\uFEFF]")
    private val spaces = Regex("[ \\t\\u000B]+")
    private val pageNumber = Regex(
        "^[\\W_]*(?:(?:page|p\\.|pg\\.?)\\s*)?(?:\\d{1,4}|[ivxlc]{1,7})(?:\\s*(?:of|/|\\|)\\s*\\d{1,4})?[\\W_]*$",
        RegexOption.IGNORE_CASE,
    )
    private val explicitPageNumber =
        Regex("^[\\W_]*(?:page|pg\\.?)\\s*\\d{1,4}(?:\\s*(?:of|/)\\s*\\d{1,4})?[\\W_]*$|^\\W*[-–—]\\s*\\d{1,4}\\s*[-–—]\\W*$", RegexOption.IGNORE_CASE)
    private val advertisement = Regex(
        "^(?:advertisement|sponsored(?: content| post)?|promoted|ad|paid content|continue reading below|story continues below(?: advertisement)?" +
            "|(?:sign up|subscribe)\\b.{0,60}\\b(?:newsletter|inbox|updates|today|now|unlimited|free)\\b.{0,20}|buy now|shop now|limited time offer.*" +
            "|get \\d+% off.*|download (?:our|the) app.*)[.!…:]?$",
        RegexOption.IGNORE_CASE,
    )
    private val navigation = Regex(
        "^(?:skip to (?:main )?content|(?:main )?menu|home|share(?: this)?(?: (?:article|story|on|via)\\b.*)?|tweet|email this|print(?: this)?(?: page)?" +
            "|related (?:articles|stories|posts|content).*|read (?:more|next|also)\\b.{0,80}|you (?:may|might) also like.*|most (?:read|popular)|trending(?: now)?" +
            "|log ?in|sign ?in|sign ?up|register|back to top|previous|next|previous (?:article|chapter|post)|next (?:article|chapter|post)|table of contents|search" +
            "|(?:accept|manage)(?: all)? cookies.*|we use cookies.*|cookie (?:policy|settings|preferences)|privacy policy|terms (?:of (?:use|service)|and conditions)" +
            "|all rights reserved\\.?|leave a (?:comment|reply)|\\d+ comments?|follow us(?: on .*)?|click here.{0,60}|\\d+ min(?:ute)?s? read|this article is more than .{1,20} old\\.?" +
            "|downloaded from \\S+.*|this content downloaded from.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val namedHeading = Regex(
        "^(?:(?:chapter|part|book|section|appendix|act|scene|volume)\\s+(?:\\d+|[ivxlcdm]+|[a-z]|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\b.{0,80}" +
            "|(?:abstract|introduction|background|related work|methods?|methodology|results|discussion|conclusions?|references|bibliography|acknowledg(?:e)?ments?|prologue|epilogue|foreword|preface|afterword|notes))[:.]?$",
        RegexOption.IGNORE_CASE,
    )
    private val numberedHeading = Regex("^\\d{1,2}(?:\\.\\d{1,2}){0,3}\\.?\\s+\\p{Lu}[^.!?;]{2,80}$")
    private val bullet = Regex("^(?:[•◦▪‣·●○■–*-]|\\(?\\d{1,2}[.)]|\\(?[a-z][.)])\\s+(?=\\S)")
    private val footnoteStart = Regex("^(?:\\[\\d{1,3}]|\\(\\d{1,3}\\)|\\d{1,3}(?:[.)]|(?=\\s|\\p{Lu}|http))|[*†‡§¶]{1,3}|[¹²³⁴⁵⁶⁷⁸⁹⁰]{1,3})\\s*(?=\\S)")
    private val bracketFootnote = Regex("^\\[\\^?\\d{1,3}]:?\\s+\\S")
    private val gluedChapter = Regex("^chapter(?=[IVXLC]+\\b|\\d)", RegexOption.IGNORE_CASE)
    private val wordPattern = Regex("\\p{L}+(?:-\\p{L}*)*")
    private val terminal = Regex("[.!?…:;][\"'”’)\\]]*$")

    fun normalize(value: String): String {
        val out = StringBuilder(value.length)
        for (c in value.replace("\r\n", "\n").replace('\r', '\n')) out.append(ligatures[c] ?: c)
        return invisible.replace(out, "")
    }

    fun tidy(value: String): String = spaces.replace(normalize(value).replace('\n', ' '), " ").trim()

    /** Cleans plain text. Form feeds are treated as page breaks when present. */
    fun cleanPlain(raw: String, title: String = ""): CleanResult {
        val pages = normalize(raw).split('\u000C').map { page ->
            var blank = 0
            page.split('\n').mapNotNull { line ->
                val text = spaces.replace(line, " ").trim()
                if (text.isEmpty()) {
                    blank++
                    null
                } else {
                    PageLine(text, gapAbove = 1f + blank, indent = line.takeWhile { it == ' ' || it == '\t' }.length.toFloat())
                        .also { blank = 0 }
                }
            }
        }.filter { it.isNotEmpty() }
        return cleanPages(pages, title)
    }

    fun cleanPages(source: List<List<PageLine>>, title: String = ""): CleanResult {
        val removed = mutableListOf<RemovedText>()
        val pages = source.map { page -> page.map { it.copy(text = tidy(it.text)) }.filter { it.text.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        val furniture = findFurniture(pages)
        val sequential = findSequentialNumbers(pages)
        val bodySize = weightedMedian(pages.flatten().filter { it.fontSize > 0 }.map { it.fontSize to it.text.length })

        val lines = mutableListOf<PageLine>()
        pages.forEachIndexed { pageIndex, page ->
            page.forEachIndexed { index, line ->
                val edge = isEdge(page, index)
                val reason = when {
                    explicitPageNumber.matches(line.text) || edge && pages.size > 1 && pageNumber.matches(line.text) ||
                        (pageIndex to index) in sequential -> RemovalReason.PAGE_NUMBER
                    line.top > 0.9f && pageNumber.matches(line.text) -> RemovalReason.PAGE_NUMBER
                    furnitureKey(line.text) in furniture -> RemovalReason.RUNNING_HEADER
                    // On a single photographed page nothing repeats, but small type at the very top is still a header.
                    line.top in 0f..0.07f && page.size > 3 && bodySize > 0 && line.fontSize < bodySize * 0.85f && line.text.length < 80 -> RemovalReason.RUNNING_HEADER
                    line.text.length > 3 && advertisement.matches(line.text) -> RemovalReason.ADVERTISEMENT
                    navigation.matches(line.text) && !namedHeading.matches(line.text) -> RemovalReason.NAVIGATION
                    else -> null
                }
                if (reason != null) {
                    removed += RemovedText(reason, line.text)
                } else {
                    // The gap across a page break says nothing about paragraphs, so it is neutralised.
                    val firstOnPage = pageIndex > 0 && page.take(index).all { furnitureKey(it.text) in furniture || pageNumber.matches(it.text) }
                    lines += if (firstOnPage) line.copy(gapAbove = PAGE_BREAK) else line
                }
            }
        }

        val joined = joinLines(lines, bodySize)
        val geometric = lines.any { it.top >= 0f }
        val solid = if (geometric) dropFigureText(joined.blocks, removed) else joined.blocks
        val (blocks, duplicates) = dropDuplicateTitles(solid, title)
        removed += duplicates
        return CleanResult(
            blocks,
            CleaningReport(removed, joined.joined, joined.hyphens, blocks.count { it.kind == BlockKind.FOOTNOTE }),
        )
    }

    /** Cleans sources that already know their structure (HTML, EPUB, DOCX, Markdown). */
    fun cleanBlocks(source: List<RawBlock>, title: String = ""): CleanResult {
        val removed = mutableListOf<RemovedText>()
        val kept = source.mapNotNull { block ->
            val text = if (block.kind == BlockKind.CODE) normalize(block.text).trim('\n') else tidy(block.text)
            when {
                text.none { it.isLetterOrDigit() } -> null
                block.kind == BlockKind.HEADING -> block.copy(text = gluedChapter.replace(text) { "${it.value} " })
                block.kind == BlockKind.CODE -> block.copy(text = text)
                advertisement.matches(text) -> null.also { removed += RemovedText(RemovalReason.ADVERTISEMENT, text) }
                navigation.matches(text) -> null.also { removed += RemovedText(RemovalReason.NAVIGATION, text) }
                explicitPageNumber.matches(text) -> null.also { removed += RemovedText(RemovalReason.PAGE_NUMBER, text) }
                else -> block.copy(text = text)
            }
        }
        val (blocks, duplicates) = dropDuplicateTitles(kept, title)
        return CleanResult(blocks, CleaningReport(removed + duplicates, footnotes = blocks.count { it.kind == BlockKind.FOOTNOTE }))
    }

    private fun isEdge(page: List<PageLine>, index: Int): Boolean {
        val line = page[index]
        return if (line.top >= 0f) line.top < 0.12f || line.top > 0.88f || index < 2 || index >= page.size - 2
        else index < 3 || index >= page.size - 3
    }

    private fun furnitureKey(text: String): String =
        text.lowercase().replace(Regex("\\d+"), "#").replace(Regex("[^\\p{L}#]+"), " ").trim()

    private fun findFurniture(pages: List<List<PageLine>>): Set<String> {
        val result = mutableSetOf<String>()
        if (pages.size >= 2) {
            val seen = mutableMapOf<String, Int>()
            val geometric = mutableMapOf<String, Int>()
            pages.forEach { page ->
                page.indices.filter { isEdge(page, it) }.map { page[it] }.distinctBy { furnitureKey(it.text) }.forEach { line ->
                    val key = furnitureKey(line.text)
                    if (key.length >= 3 && line.text.length <= 140) {
                        seen.merge(key, 1, Int::plus)
                        if (line.top in 0f..0.1f || line.top > 0.9f) geometric.merge(key, 1, Int::plus)
                    }
                }
            }
            val threshold = maxOf(3, (pages.size * 0.3f).toInt())
            result += seen.filterValues { it >= threshold }.keys
            result += geometric.filterValues { it >= 2 && it * 4 >= pages.size }.keys
        }
        // Pasted PDFs lose their page breaks; a short standalone line seen three times is still furniture.
        if (pages.size == 1 && pages[0].none { it.top >= 0f }) {
            result += pages[0].filter { it.text.length in 6..120 && !it.text.contains(Regex("[.!?][\"”']?$")) && !it.text.contains(": ") }
                .groupingBy { furnitureKey(it.text) }.eachCount()
                .filter { (key, count) -> count >= 3 && key.length >= 6 && !namedHeading.matches(key.replace("#", "1")) }.keys
        }
        return result
    }

    /** Bare numbers are page numbers only if they count upwards through the text. */
    private fun findSequentialNumbers(pages: List<List<PageLine>>): Set<Pair<Int, Int>> {
        val found = pages.flatMapIndexed { p, page ->
            page.mapIndexedNotNull { i, line -> line.text.toIntOrNull()?.takeIf { it in 1..9999 }?.let { Triple(p, i, it) } }
        }
        if (found.size < 2) return emptySet()
        val rising = found.zipWithNext().count { (a, b) -> b.third - a.third in 1..3 }
        return if (rising * 2 >= found.size - 1) found.map { it.first to it.second }.toSet() else emptySet()
    }

    private class Joined(val blocks: List<RawBlock>, val joined: Int, val hyphens: Int)

    private fun joinLines(lines: List<PageLine>, bodySize: Float): Joined {
        val blocks = mutableListOf<RawBlock>()
        val pendingNotes = mutableListOf<RawBlock>()
        val width = lines.map { it.text.length }.filter { it > 20 }.sorted().let { if (it.isEmpty()) 60 else it[it.size * 3 / 4] }
        val gaps = lines.map { it.gapAbove }.filter { it > 0 && it != PAGE_BREAK }.sorted()
        // Plain text measures gaps in blank lines, where one is always a deliberate break.
        val normalGap = if (gaps.isEmpty() || lines.all { it.top < 0f }) 1f else gaps[gaps.size / 3].coerceAtLeast(0.5f)
        var kind: BlockKind? = null
        var level = 0
        val buffer = StringBuilder()
        var previous: PageLine? = null
        var joinedCount = 0
        var hyphens = 0
        val vocabulary = lines.flatMapTo(mutableSetOf()) { line -> wordPattern.findAll(line.text.lowercase()).map { it.value }.filterNot { it.endsWith("-") } }

        fun flush() {
            val current = kind ?: return
            if (buffer.isNotBlank()) {
                val block = RawBlock(current, buffer.toString().trim(), level)
                if (current == BlockKind.FOOTNOTE) pendingNotes += block else blocks += block
            }
            buffer.clear()
            kind = null
        }

        fun releaseNotes() {
            blocks += pendingNotes
            pendingNotes.clear()
        }

        // Set while reading a note that cut a paragraph in two, so its later lines join the note.
        var insideNote = false
        for (line in lines) {
            val (nextKind, nextLevel) = classify(line, bodySize, normalGap)
            if (insideNote && nextKind == BlockKind.PARAGRAPH && line.gapAbove != PAGE_BREAK && bodySize > 0 && isSmall(line, bodySize)) {
                val note = pendingNotes.last()
                val hyphenated = note.text.endsWith('-') && line.text.first().isLowerCase()
                pendingNotes[pendingNotes.lastIndex] = note.copy(text = if (hyphenated) note.text.dropLast(1) + line.text else "${note.text} ${line.text}")
                continue
            }
            insideNote = false
            val last = previous
            val openParagraph = kind == BlockKind.PARAGRAPH || kind == BlockKind.LIST_ITEM || kind == BlockKind.FOOTNOTE
            val pageBreak = line.gapAbove == PAGE_BREAK
            val sameFlow = last != null && openParagraph && when {
                nextKind == BlockKind.FOOTNOTE -> false
                nextKind != BlockKind.PARAGRAPH -> false
                kind == BlockKind.FOOTNOTE -> !pageBreak && line.gapAbove <= normalGap * 1.45f && isSmall(line, bodySize)
                pageBreak -> !terminal.containsMatchIn(last.text) || line.text.first().isLowerCase()
                line.gapAbove > normalGap * 1.45f -> false
                else -> !(terminal.containsMatchIn(last.text) && last.text.length < width * 0.72f) &&
                    !(line.indent - last.indent > 1f && terminal.containsMatchIn(last.text))
            }
            val continuesHeading = last != null && kind == BlockKind.HEADING && nextKind == BlockKind.HEADING && bodySize > 0 &&
                nextLevel == level && line.gapAbove <= normalGap * 1.6f && !namedHeading.matches(line.text) && line.fontSize == last.fontSize

            if (sameFlow || continuesHeading) {
                val text = line.text
                if (buffer.length > 1 && buffer.last() == '-' && buffer[buffer.length - 2].isLetter() && text.first().isLowerCase()) {
                    if (isLineBreakHyphen(buffer, text, vocabulary)) {
                        buffer.setLength(buffer.length - 1)
                        hyphens++
                    }
                } else {
                    buffer.append(' ')
                }
                buffer.append(text)
                joinedCount++
            } else {
                // A paragraph that runs over a page break must not be split by that page's footnotes.
                val interrupted = nextKind == BlockKind.FOOTNOTE && kind == BlockKind.PARAGRAPH && !terminal.containsMatchIn(buffer)
                if (interrupted) {
                    pendingNotes += RawBlock(BlockKind.FOOTNOTE, line.text)
                    insideNote = true
                    continue
                }
                flush()
                if (nextKind != BlockKind.FOOTNOTE) releaseNotes()
                kind = nextKind
                level = nextLevel
                buffer.append(if (nextKind == BlockKind.LIST_ITEM) line.text else line.text.removePrefix("#".repeat(nextLevel)).trim())
            }
            previous = line
        }
        flush()
        releaseNotes()
        return Joined(blocks, joinedCount, hyphens)
    }

    /** Axis labels, diagram boxes and table cells arrive as long runs of scraps that mean nothing aloud. */
    private fun dropFigureText(blocks: List<RawBlock>, removed: MutableList<RemovedText>): List<RawBlock> {
        fun scrap(block: RawBlock) = block.kind != BlockKind.HEADING && block.kind != BlockKind.TITLE && block.text.length < 60 && !terminal.containsMatchIn(block.text) && !bullet.containsMatchIn(block.text)
        val kept = mutableListOf<RawBlock>()
        var i = 0
        while (i < blocks.size) {
            var j = i
            while (j < blocks.size && scrap(blocks[j])) j++
            if (j - i >= FIGURE_RUN) removed += blocks.subList(i, j).map { RemovedText(RemovalReason.FIGURE_TEXT, it.text) }
            else kept += blocks.subList(i, j)
            if (j < blocks.size) {
                val block = blocks[j]
                val last = kept.lastOrNull()
                // A notice set in slightly larger type is still prose when the next line carries on mid-sentence.
                if (last?.kind == BlockKind.HEADING && block.kind == BlockKind.PARAGRAPH && block.text.first().isLowerCase() && last.text.count { it == ' ' } >= 6) {
                    kept[kept.lastIndex] = RawBlock(BlockKind.PARAGRAPH, "${last.text} ${block.text}")
                } else {
                    kept += block
                }
            }
            i = j + 1
        }
        return kept
    }

    /** Tells "inter-/national" from "high-/level" using the words the document itself contains. */
    private fun isLineBreakHyphen(before: CharSequence, after: String, vocabulary: Set<String>): Boolean {
        val left = before.dropLast(1).takeLastWhile { it.isLetter() }.toString().lowercase()
        val right = after.takeWhile { it.isLetter() }.lowercase()
        return when {
            left + right in vocabulary -> true
            "$left-$right" in vocabulary || after.getOrNull(right.length) == '-' -> false
            else -> !(left.length > 2 && right.length > 2 && left in vocabulary && right in vocabulary)
        }
    }

    private fun isSmall(line: PageLine, bodySize: Float) = bodySize <= 0 || line.fontSize <= 0 || line.fontSize < bodySize * 0.93f

    private fun classify(line: PageLine, bodySize: Float, normalGap: Float): Pair<BlockKind, Int> {
        val text = line.text
        val hashes = text.takeWhile { it == '#' }.length
        if (line.top < 0f && hashes in 1..6 && text.getOrNull(hashes) == ' ') return BlockKind.HEADING to hashes
        val ratio = if (bodySize > 0 && line.fontSize > 0) line.fontSize / bodySize else 1f
        if (ratio < 0.93f && line.top > 0.5f && footnoteStart.containsMatchIn(text)) return BlockKind.FOOTNOTE to 0
        if (bracketFootnote.containsMatchIn(text) && line.top < 0f) return BlockKind.FOOTNOTE to 0
        val letters = text.count(Char::isLetter)
        val words = text.split(' ')
        // Figure labels and table cells can be set large too; real headings read like phrases.
        val phrase = letters * 10 >= text.count { !it.isWhitespace() } * 6 && letters >= 4 && words.size <= 14 && words.distinct().size * 2 > words.size && (text.first().isUpperCase() || text.first().isDigit()) && words.any { it.count(Char::isLetter) > 2 }
        val short = phrase && text.length <= 120 && !text.endsWith(",") && !Regex("[a-z]\\.$").containsMatchIn(text)
        if (short && ratio >= 1.5f) return BlockKind.HEADING to 1
        if (short && ratio >= 1.14f) return BlockKind.HEADING to 2
        val standsAlone = line.gapAbove > normalGap * 1.2f || line.gapAbove == PAGE_BREAK || line.gapAbove == 1f && normalGap == 1f
        if (namedHeading.matches(text) && standsAlone) return BlockKind.HEADING to if (text.startsWith("part", true) || text.startsWith("book", true)) 1 else 2
        if (numberedHeading.matches(text) && line.gapAbove > normalGap * 1.2f) return BlockKind.HEADING to 2 + text.substringBefore(' ').trimEnd('.').count { it == '.' }
        if (short && letters in 4..70 && text == text.uppercase() && text != text.lowercase() && line.gapAbove > normalGap * 1.2f && !text.contains(": ")) return BlockKind.HEADING to 2
        if (bullet.containsMatchIn(text)) return BlockKind.LIST_ITEM to 0
        return BlockKind.PARAGRAPH to 0
    }

    private fun dropDuplicateTitles(blocks: List<RawBlock>, title: String): Pair<List<RawBlock>, List<RemovedText>> {
        val removed = mutableListOf<RemovedText>()
        fun key(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")
        val titleKey = key(title)
        var titleSeen = false
        var lastHeading = ""
        var lastText = ""
        val labels = blocks.filter { it.kind == BlockKind.HEADING }.groupingBy { key(it.text) }.eachCount().filterValues { it >= 3 }.keys
        val kept = blocks.filterIndexed { index, block ->
            val textKey = key(block.text)
            val heading = block.kind == BlockKind.TITLE || block.kind == BlockKind.HEADING
            val repeatsTitle = titleKey.length > 3 && textKey == titleKey && (heading || index < 6)
            val duplicate = when {
                repeatsTitle && titleSeen -> true
                heading && (textKey == lastHeading || textKey in labels) -> true
                textKey.length > 30 && textKey == lastText -> true
                else -> false
            }
            if (repeatsTitle) titleSeen = true
            lastText = textKey
            lastHeading = if (heading) textKey else ""
            if (duplicate) removed += RemovedText(RemovalReason.DUPLICATE_TITLE, block.text)
            !duplicate
        }
        return kept to removed
    }

    private fun weightedMedian(values: List<Pair<Float, Int>>): Float {
        if (values.isEmpty()) return 0f
        val half = values.sumOf { it.second } / 2
        var total = 0
        for ((value, weight) in values.sortedBy { it.first }) {
            total += weight
            if (total >= half) return value
        }
        return values.last().first
    }

    private const val PAGE_BREAK = -1f
    private const val FIGURE_RUN = 5
}
