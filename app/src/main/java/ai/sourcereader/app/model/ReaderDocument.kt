package ai.sourcereader.app.model

import java.util.UUID

data class ReaderDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val text: String,
    val source: String = "Pasted text",
    val url: String = "",
    val authors: String = "",
    val published: String = "",
    val doi: String = "",
    val narratorId: String = "android:default",
    val bookmark: Int = 0,
    val annotations: List<ReaderAnnotation> = emptyList(),
    val speakerVoices: Map<String, String> = emptyMap(),
)

data class ReaderAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val start: Int,
    val end: Int,
    val note: String = "",
    val kind: AnnotationKind = AnnotationKind.HIGHLIGHT,
)

enum class AnnotationKind {
    HIGHLIGHT,
    NOTE,
    CLIP,
}

data class SpeechSegment(
    val text: String,
    val start: Int,
    val speaker: String? = null,
)

data class SearchResult(
    val title: String,
    val authors: String = "",
    val published: String = "",
    val abstractText: String = "",
    val url: String = "",
    val doi: String = "",
    val source: String = "",
)
