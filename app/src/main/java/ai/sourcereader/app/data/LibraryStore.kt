package ai.sourcereader.app.data

import ai.sourcereader.app.clean.DocumentAssembler
import ai.sourcereader.app.clean.TextCleaner
import ai.sourcereader.app.model.Annotation
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.Citation
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.PlaybackState
import ai.sourcereader.app.model.ReadingQueue
import ai.sourcereader.app.model.SourceKind
import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.json.JSONArray
import org.json.JSONObject

@Serializable
data class BackupDocument(val record: DocumentRecord, val content: DocumentContent)

@Serializable
data class LibraryBackup(val version: Int = 1, val exportedAt: Long, val documents: List<BackupDocument>)

/**
 * The library. Each document has its own folder holding a small `record.json` that changes often
 * and a large `content.json` that never does, so saving a bookmark never rewrites a book.
 */
class LibraryStore(private val context: Context, private val scope: CoroutineScope) {
    private val root = File(context.filesDir, "library").apply { mkdirs() }
    private val queueFile = File(context.filesDir, "queue.json")
    private val writer = Dispatchers.IO.limitedParallelism(1)

    private val mutableRecords = MutableStateFlow<List<DocumentRecord>>(emptyList())
    val records: StateFlow<List<DocumentRecord>> = mutableRecords.asStateFlow()
    private val mutableQueue = MutableStateFlow(ReadingQueue())
    val queue: StateFlow<ReadingQueue> = mutableQueue.asStateFlow()

    suspend fun load() = withContext(writer) {
        migrateLegacyLibrary()
        mutableRecords.value = root.listFiles().orEmpty()
            .mapNotNull { folder -> runCatching { Http.json.decodeFromString<DocumentRecord>(File(folder, RECORD).readText()) }.getOrNull() }
            .sortedByDescending { it.addedAt }
        val ids = mutableRecords.value.map { it.id }.toSet()
        mutableQueue.value = runCatching { Http.json.decodeFromString<ReadingQueue>(queueFile.readText()) }.getOrDefault(ReadingQueue())
            .let { queue -> queue.copy(documentIds = queue.documentIds.filter { it in ids }) }
    }

    fun find(id: String): DocumentRecord? = records.value.firstOrNull { it.id == id }

    suspend fun content(id: String): DocumentContent = withContext(Dispatchers.IO) {
        Http.json.decodeFromString<DocumentContent>(File(File(root, id), CONTENT).readText())
    }

    /** One JSON file with every record, note and document, offered before uninstall. */
    suspend fun exportBackup(): String = withContext(Dispatchers.IO) {
        val documents = records.value.mapNotNull { record ->
            runCatching { BackupDocument(record, Http.json.decodeFromString<DocumentContent>(File(File(root, record.id), CONTENT).readText())) }.getOrNull()
        }
        Http.json.encodeToString(LibraryBackup(exportedAt = System.currentTimeMillis(), documents = documents))
    }

    suspend fun add(record: DocumentRecord, content: DocumentContent) = withContext(writer) {
        writeAtomically(File(folder(record.id), CONTENT), Http.json.encodeToString(DocumentContent.serializer(), content))
        writeAtomically(File(folder(record.id), RECORD), Http.json.encodeToString(DocumentRecord.serializer(), record))
        mutableRecords.update { list -> (list.filterNot { it.id == record.id } + record).sortedByDescending { it.addedAt } }
    }

    /** Applies immediately in memory and persists in order behind it. */
    fun update(id: String, change: (DocumentRecord) -> DocumentRecord) {
        mutableRecords.update { list -> list.map { if (it.id == id) change(it) else it } }
        scope.launch(writer) {
            find(id)?.let { writeAtomically(File(folder(id), RECORD), Http.json.encodeToString(DocumentRecord.serializer(), it)) }
        }
    }

    /** Hides a document now; [purge] makes it permanent once the undo window has passed. */
    fun remove(id: String): Pair<DocumentRecord, ReadingQueue>? {
        val record = find(id) ?: return null
        val before = queue.value
        mutableRecords.update { list -> list.filterNot { it.id == id } }
        setQueue(before.copy(documentIds = before.documentIds - id))
        return record to before
    }

    fun restore(record: DocumentRecord, previousQueue: ReadingQueue) {
        mutableRecords.update { list -> (list.filterNot { it.id == record.id } + record).sortedByDescending { it.addedAt } }
        setQueue(previousQueue)
    }

    fun purge(id: String) {
        if (find(id) == null) scope.launch(writer) { if (find(id) == null) File(root, id).deleteRecursively() }
    }

    fun setQueue(value: ReadingQueue) {
        mutableQueue.value = value
        scope.launch(writer) { writeAtomically(queueFile, Http.json.encodeToString(ReadingQueue.serializer(), queue.value)) }
    }

    fun enqueue(id: String) = setQueue(queue.value.let { if (id in it.documentIds) it else it.copy(documentIds = it.documentIds + id) })

    fun dequeue(id: String) = setQueue(queue.value.let { it.copy(documentIds = it.documentIds - id) })

    private fun folder(id: String) = File(root, id).apply { mkdirs() }

    /** Version 0.1 kept every document inside one preference value. */
    private fun migrateLegacyLibrary() {
        val preferences = context.getSharedPreferences("reader-library", Context.MODE_PRIVATE)
        val stored = preferences.getString("documents", null) ?: return
        val documents = runCatching { JSONArray(stored) }.getOrDefault(JSONArray())
        var migrated = 0
        for (i in 0 until documents.length()) {
            runCatching {
                val item = documents.getJSONObject(i)
                val legacyText = item.getString("text")
                val title = item.getString("title")
                val cleaned = TextCleaner.cleanPlain(legacyText, title)
                val content = DocumentAssembler.assemble(cleaned.blocks)
                val record = DocumentRecord(
                    id = item.getString("id"),
                    title = title,
                    source = legacySource(item.optString("source")),
                    url = item.optString("url"),
                    citation = item.optString("doi").let { doi ->
                        if (doi.isBlank() && item.optString("authors").isBlank()) null
                        else Citation(item.optString("authors").split(", ").filter(String::isNotBlank), item.optString("published"), doi = doi, url = item.optString("url"), connector = item.optString("source"))
                    },
                    excerpt = content.text.take(240),
                    wordCount = DocumentAssembler.countWords(content.text),
                    chapterCount = content.chapters.size,
                    addedAt = System.currentTimeMillis() - i,
                    report = cleaned.report,
                    annotations = legacyAnnotations(item, legacyText, content.text),
                    playback = PlaybackState(item.getString("id"), offset = item.optInt("bookmark").coerceIn(0, content.text.length)),
                )
                writeAtomically(File(folder(record.id), CONTENT), Http.json.encodeToString(DocumentContent.serializer(), content))
                writeAtomically(File(folder(record.id), RECORD), Http.json.encodeToString(DocumentRecord.serializer(), record))
                migrated++
            }
        }
        // Keep the original if anything failed, so nothing is ever lost silently.
        if (migrated == documents.length()) preferences.edit().remove("documents").apply()
        else preferences.edit().remove("documents").putString("documents_v1_backup", stored).apply()
    }

    /** Cleaning may shift offsets, so old annotations are found again by their text. */
    private fun legacyAnnotations(item: JSONObject, before: String, after: String): List<Annotation> {
        val list = item.optJSONArray("annotations") ?: return emptyList()
        return (0 until list.length()).mapNotNull { index ->
            val entry = list.optJSONObject(index) ?: return@mapNotNull null
            val start = entry.optInt("start")
            val end = entry.optInt("end").coerceAtMost(before.length)
            if (start !in 0 until end) return@mapNotNull null
            val quote = before.substring(start, end).trim()
            val found = after.indexOf(quote, (start - 2_000).coerceAtLeast(0)).takeIf { it >= 0 } ?: after.indexOf(quote).takeIf { it >= 0 } ?: return@mapNotNull null
            Annotation(
                kind = runCatching { AnnotationKind.valueOf(entry.optString("kind")) }.getOrDefault(AnnotationKind.HIGHLIGHT),
                start = found, end = found + quote.length, note = entry.optString("note"), createdAt = System.currentTimeMillis(),
            )
        }
    }

    private fun legacySource(value: String) = when {
        value.contains("web", true) -> SourceKind.WEB
        value.contains("ocr", true) -> SourceKind.SCAN
        value.equals("pdf", true) -> SourceKind.PDF
        value.equals("epub", true) -> SourceKind.EPUB
        value.equals("docx", true) -> SourceKind.DOCX
        value.equals("md", true) || value.equals("markdown", true) -> SourceKind.MARKDOWN
        value.equals("html", true) || value.equals("htm", true) -> SourceKind.HTML
        value in setOf("Crossref", "OpenAlex", "Semantic Scholar", "arXiv") -> SourceKind.PAPER
        else -> SourceKind.TEXT
    }

    private companion object {
        const val RECORD = "record.json"
        const val CONTENT = "content.json"
    }
}

internal fun writeAtomically(file: File, text: String) {
    val temporary = File(file.parentFile, "${file.name}.tmp")
    temporary.writeText(text)
    check(temporary.renameTo(file)) { "Could not save to device storage." }
}
