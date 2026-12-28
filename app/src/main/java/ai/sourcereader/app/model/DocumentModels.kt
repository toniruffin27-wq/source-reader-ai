package ai.sourcereader.app.model

import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
enum class SourceKind(val label: String) {
    TEXT("Composed text"),
    WEB("Web article"),
    SCAN("Camera scan"),
    PDF("PDF"),
    EPUB("EPUB"),
    DOCX("Word document"),
    MARKDOWN("Markdown"),
    HTML("HTML"),
    PAPER("Research"),
}

@Serializable
enum class BlockKind { TITLE, HEADING, PARAGRAPH, LIST_ITEM, QUOTE, CODE, FOOTNOTE }

/** A sentence unit. Offsets are UTF-16 character offsets into [DocumentContent.text], end-exclusive. */
@Serializable
data class Sentence(val id: String, val start: Int, val end: Int)

/** A cleaned structural unit with stable ids plus character and UTF-8 byte offsets. */
@Serializable
data class Block(
    val id: String,
    val kind: BlockKind,
    val start: Int,
    val end: Int,
    val byteStart: Int,
    val byteEnd: Int,
    val level: Int = 0,
    val chapter: Int = 0,
    val sentences: List<Sentence> = emptyList(),
)

@Serializable
data class Chapter(val id: String, val title: String, val start: Int, val end: Int, val firstBlock: Int, val lastBlock: Int)

/** Immutable, cleaned text of a document. Large, so it is loaded only when the document is opened. */
@Serializable
data class DocumentContent(
    val text: String,
    val blocks: List<Block>,
    val chapters: List<Chapter>,
    val marks: List<ProsodyMark> = emptyList(),
)

@Serializable
enum class RemovalReason(val label: String) {
    RUNNING_HEADER("Running headers and footers"),
    PAGE_NUMBER("Page numbers"),
    ADVERTISEMENT("Ads and promotions"),
    NAVIGATION("Navigation and site chrome"),
    DUPLICATE_TITLE("Duplicate titles"),
    FIGURE_TEXT("Loose figure and table text"),
    MODEL_FLAGGED("Flagged by your cleanup model"),
}

@Serializable
data class RemovedText(val reason: RemovalReason, val text: String)

@Serializable
data class CleaningReport(
    val removed: List<RemovedText> = emptyList(),
    val joinedLines: Int = 0,
    val repairedHyphens: Int = 0,
    val footnotes: Int = 0,
)

@Serializable
enum class AnnotationKind { BOOKMARK, HIGHLIGHT, NOTE, CLIP }

@Serializable
enum class HighlightTint { GOLD, ROSE, EMBER, VIOLET }

@Serializable
data class Annotation(
    val id: String = UUID.randomUUID().toString(),
    val kind: AnnotationKind,
    val start: Int,
    val end: Int,
    val note: String = "",
    val tint: HighlightTint = HighlightTint.GOLD,
    val createdAt: Long = 0,
)

/** Bibliographic data kept with anything queued from research search. */
@Serializable
data class Citation(
    val authors: List<String> = emptyList(),
    val year: String = "",
    val venue: String = "",
    val doi: String = "",
    val url: String = "",
    val connector: String = "",
)

@Serializable
data class PlaybackState(
    val documentId: String,
    val sentenceId: String = "",
    val offset: Int = 0,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    val progress: Float = 0f,
    val updatedAt: Long = 0,
)

/** The mutable half of a document: everything the reader changes, plus what the library grid shows. */
@Serializable
data class DocumentRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val source: SourceKind,
    val url: String = "",
    val citation: Citation? = null,
    val language: String = "en",
    val excerpt: String = "",
    val wordCount: Int = 0,
    val chapterCount: Int = 0,
    val addedAt: Long = 0,
    val report: CleaningReport = CleaningReport(),
    val narratorId: String? = null,
    val readFootnotes: Boolean? = null,
    val multiVoice: Boolean = true,
    val characters: List<CharacterMapping> = emptyList(),
    val speakerOverrides: Map<String, String> = emptyMap(),
    val rules: List<PronunciationRule> = emptyList(),
    val marks: List<ProsodyMark> = emptyList(),
    val annotations: List<Annotation> = emptyList(),
    val playback: PlaybackState? = null,
)

@Serializable
data class ReadingQueue(val documentIds: List<String> = emptyList(), val autoAdvance: Boolean = true)
