package ai.sourcereader.app.ui

import ai.sourcereader.app.SourceReaderApplication
import ai.sourcereader.app.ingest.ImportedDocument
import ai.sourcereader.app.lock.LockPolicy
import ai.sourcereader.app.model.Annotation
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.CharacterMapping
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.HighlightTint
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.RuleScope
import ai.sourcereader.app.model.SpeechEndpoint
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.playback.ExportFormat
import ai.sourcereader.app.research.ResearchResult
import ai.sourcereader.app.research.SearchOutcome
import ai.sourcereader.app.voice.AutoCast
import ai.sourcereader.app.voice.VoicePack
import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen(val label: String) { HOME("Home"), LIBRARY("Library"), VOICES("Voices"), DICTIONARY("Dictionary"), SETTINGS("Settings") }

enum class Sheet { SEARCH, QUEUE }

data class Toast(val id: Long, val text: String, val action: String? = null, val onAction: () -> Unit = {})

data class SearchState(val busy: Boolean = false, val outcome: SearchOutcome? = null, val enabled: Set<String> = emptySet(), val queued: Map<String, String> = emptyMap(), val fetching: Set<String> = emptySet())

data class UiState(val screen: Screen = Screen.HOME, val readerOpen: Boolean = false, val sheet: Sheet? = null, val working: String? = null, val scanPages: List<Uri> = emptyList(), val export: Float? = null, val finishedExport: Pair<File, ExportFormat>? = null)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = (application as SourceReaderApplication).graph
    val player = graph.player
    val auditions = graph.auditions
    val packs = graph.packs
    val router = graph.router
    val cache = graph.cache
    val lock = graph.lock
    val records = graph.library.records
    val queue = graph.library.queue
    val settings: StateFlow<ReaderSettings> = graph.settings.settings
    val connectors = graph.research.names

    /** Whether the PIN has been entered since the app was opened. */
    var unlocked by mutableStateOf(false)
    /** Only whether a token exists is kept in UI state; the token itself stays in Keystore-backed storage. */
    var hasGithubPat by mutableStateOf(graph.secrets.githubPat().isNotBlank())
        private set
    private var leftAt = 0L

    fun unlock(legacyPin: Boolean) {
        unlocked = true
        if (legacyPin) say("Your PIN is still 4 digits. Set a 6+ digit PIN in Settings to upgrade it.", "Settings") { show(Screen.SETTINGS) }
    }

    fun saveGithubPat(value: String): Boolean {
        val saved = graph.secrets.saveGithubPat(value)
        if (saved) {
            hasGithubPat = value.trim().isNotBlank()
            graph.scope.launch { runCatching { graph.issues.flush() } }
            say(if (!hasGithubPat) "GitHub access removed." else "GitHub access saved in the Android Keystore.")
        } else {
            say("Could not store GitHub access securely on this tablet.")
        }
        return saved
    }

    fun changePin(current: String, fresh: String, confirm: String): String? {
        if (fresh != confirm) return "The new PINs do not match."
        if (!LockPolicy.validNewPin(fresh)) return "Use 6 to 12 digits."
        if (!lock.verifyCurrent(current)) return "The current PIN is not right."
        return runCatching { lock.setPin(fresh); null }.getOrElse { it.message ?: "Could not save the PIN." }
    }

    fun dismissUninstallNotice() = updateSettings { it.copy(uninstallNoticeSeen = true) }

    fun flushIssues() {
        graph.scope.launch {
            val sent = runCatching { graph.issues.flush() }.getOrDefault(0)
            say(if (sent > 0) "Sent $sent issue ${if (sent == 1) "report" else "reports"}." else "No due issue reports could be sent yet.")
        }
    }

    fun left() { leftAt = android.os.SystemClock.elapsedRealtime() }

    /** Locks again after a minute away, long enough to pick a file or take a photo. */
    fun returned() {
        if (leftAt > 0 && android.os.SystemClock.elapsedRealtime() - leftAt > 60_000) unlocked = false
        leftAt = 0
    }

    private val mutableUi = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = mutableUi.asStateFlow()
    private val mutableSearch = MutableStateFlow(SearchState(enabled = connectors.toSet()))
    val search: StateFlow<SearchState> = mutableSearch.asStateFlow()
    private val mutableToast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = mutableToast.asStateFlow()

    private var importJob: Job? = null
    private var searchJob: Job? = null
    private var exportJob: Job? = null
    private var toastJob: Job? = null
    private val packJobs = mutableMapOf<String, Job>()

    // region Navigation

    fun show(screen: Screen) = mutableUi.update { it.copy(screen = screen, readerOpen = false) }

    fun showReader() = mutableUi.update { it.copy(readerOpen = player.state.value.documentId != null, sheet = null) }

    fun closeReader() = mutableUi.update { it.copy(readerOpen = false) }

    fun sheet(sheet: Sheet?) = mutableUi.update { it.copy(sheet = sheet) }

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        toastJob?.cancel()
        val toast = Toast(System.nanoTime(), text, action, onAction)
        mutableToast.value = toast
        toastJob = viewModelScope.launch {
            delay(if (action == null) 4_500 else 8_000)
            mutableToast.update { if (it?.id == toast.id) null else it }
        }
    }

    fun dismissToast() {
        mutableToast.value = null
    }

    // endregion

    // region Importing

    fun compose(title: String, body: String, play: Boolean) = import("Preparing your text", open = true, play = play) { graph.importer.text(title, body) }

    fun importLink(address: String) = import("Fetching the page", open = true) { graph.importer.url(address) }

    fun importFile(uri: Uri) = import("Opening the document", open = true) { graph.importer.file(uri, ::progress) }

    fun importPhotos(uris: List<Uri>) {
        if (uris.isNotEmpty()) import("Reading the photos", open = true) { graph.importer.images(uris, ::progress) }
    }

    fun addScanPage(uri: Uri) = mutableUi.update { it.copy(scanPages = it.scanPages + uri) }

    fun discardScan() = mutableUi.update { it.copy(scanPages = emptyList()) }

    fun finishScan() {
        val pages = ui.value.scanPages
        discardScan()
        importPhotos(pages)
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    private fun progress(text: String) = mutableUi.update { it.copy(working = text) }

    private fun import(label: String, open: Boolean, play: Boolean = false, source: suspend () -> ImportedDocument) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            mutableUi.update { it.copy(working = label) }
            try {
                val document = source()
                graph.library.add(document.record, document.content)
                if (open) openDocument(document.record.id, play)
                val tidied = document.record.report.removed.size
                say(document.notice ?: if (tidied > 0) "Added. $tidied bits of page clutter were left out." else "Added to your library.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message ?: "That could not be added."
                say(message)
                graph.issues.report(
                    severity = "error", category = if (failure is java.io.IOException) "network" else "runtime", code = "IMPORT_FAILED",
                    message = message, screen = ui.value.screen.label, operation = "import",
                )
            } catch (memory: OutOfMemoryError) {
                say("That document is too large for this tablet's memory.")
                graph.issues.report("error", "runtime", "IMPORT_OUT_OF_MEMORY", "Document import ran out of memory.", screen = ui.value.screen.label, operation = "import")
            } finally {
                mutableUi.update { it.copy(working = null) }
            }
        }
    }

    // endregion

    // region Library

    fun openDocument(id: String, play: Boolean = false) {
        player.open(id, play)
        mutableUi.update { it.copy(readerOpen = true, sheet = null) }
    }

    fun delete(record: DocumentRecord) {
        if (player.state.value.documentId == record.id) {
            player.close()
            closeReader()
        }
        val (saved, previousQueue) = graph.library.remove(record.id) ?: return
        var undone = false
        say("Deleted “${record.title.take(40)}”.", "Undo") {
            undone = true
            graph.library.restore(saved, previousQueue)
        }
        graph.scope.launch {
            delay(9_000)
            if (!undone) graph.library.purge(record.id)
        }
    }

    fun rename(id: String, title: String) = update(id) { it.copy(title = title.trim().ifBlank { it.title }) }

    fun enqueue(id: String) {
        graph.library.enqueue(id)
        say("Added to the queue.", "View") { sheet(Sheet.QUEUE) }
    }

    fun dequeue(id: String) = graph.library.dequeue(id)

    fun moveInQueue(id: String, by: Int) {
        val list = queue.value.documentIds.toMutableList()
        val from = list.indexOf(id)
        val to = from + by
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        graph.library.setQueue(queue.value.copy(documentIds = list))
    }

    fun setAutoAdvance(enabled: Boolean) = graph.library.setQueue(queue.value.copy(autoAdvance = enabled))

    fun playQueue() = queue.value.documentIds.firstOrNull()?.let { openDocument(it, play = true) }

    fun update(id: String, change: (DocumentRecord) -> DocumentRecord) = graph.library.update(id, change)

    // endregion

    // region Annotations and prosody

    fun annotate(id: String, kind: AnnotationKind, start: Int, end: Int, note: String = "", tint: HighlightTint = HighlightTint.GOLD) {
        val annotation = Annotation(kind = kind, start = start, end = end, note = note, tint = tint, createdAt = System.currentTimeMillis())
        update(id) { record ->
            // Highlighting the same passage again recolours it.
            val others = if (kind == AnnotationKind.HIGHLIGHT) record.annotations.filterNot { it.kind == kind && it.start == start && it.end == end } else record.annotations
            record.copy(annotations = others + annotation)
        }
    }

    fun toggleBookmark(id: String, start: Int, end: Int) {
        val existing = graph.library.find(id)?.annotations?.firstOrNull { it.kind == AnnotationKind.BOOKMARK && it.start < end && it.end > start }
        if (existing != null) removeAnnotation(id, existing.id) else annotate(id, AnnotationKind.BOOKMARK, start, end)
        say(if (existing != null) "Bookmark removed." else "Bookmark added.")
    }

    fun editNote(id: String, annotationId: String, note: String) = update(id) { record -> record.copy(annotations = record.annotations.map { if (it.id == annotationId) it.copy(note = note) else it }) }

    fun removeAnnotation(id: String, annotationId: String) = update(id) { record -> record.copy(annotations = record.annotations.filterNot { it.id == annotationId }) }

    fun addMark(id: String, kind: MarkKind, start: Int, end: Int, value: Float, text: String = "") =
        update(id) { record -> record.copy(marks = record.marks.filterNot { it.kind == kind && it.start == start && it.end == end } + ProsodyMark(UUID.randomUUID().toString(), kind, start, end, value, text)) }

    fun clearMarks(id: String, start: Int, end: Int) = update(id) { record -> record.copy(marks = record.marks.filterNot { it.start < end && it.end >= start }) }

    // endregion

    // region Voices

    fun updateSettings(change: (ReaderSettings) -> ReaderSettings) = graph.settings.update(change)

    fun chooseNarrator(voice: VoiceProfile, documentId: String?) {
        if (documentId != null) update(documentId) { it.copy(narratorId = voice.id) } else updateSettings { it.copy(narratorId = voice.id) }
        say(if (documentId != null) "${voice.name} now narrates this document." else "${voice.name} is your narrator.")
    }

    fun assignVoice(documentId: String, character: String, voiceId: String?) = update(documentId) { record ->
        val list = record.characters.ifEmpty { player.open.value?.attribution?.characters.orEmpty() }
        val known = list.any { it.name == character }
        record.copy(characters = (if (known) list else list + CharacterMapping(character)).map { if (it.name == character) it.copy(voiceId = voiceId, automatic = false) else it })
    }

    fun recast(documentId: String) {
        val record = graph.library.find(documentId) ?: return
        val detected = player.open.value?.takeIf { it.id == documentId }?.attribution?.characters ?: return
        update(documentId) { it.copy(characters = AutoCast.assign(detected, emptyList(), record.narratorId ?: settings.value.narratorId, router.catalog.value), multiVoice = true) }
        say("Voices assigned to the whole cast.")
    }

    fun duet(documentId: String, narratorId: String) {
        val detected = player.open.value?.takeIf { it.id == documentId }?.attribution?.characters ?: return
        update(documentId) { it.copy(narratorId = narratorId, characters = AutoCast.duet(detected, narratorId), multiVoice = true) }
        say("MUI and KAY now read this together.")
    }

    fun setSpeaker(documentId: String, sentenceIds: List<String>, character: String?) = update(documentId) { record ->
        record.copy(speakerOverrides = if (character == null) record.speakerOverrides - sentenceIds.toSet() else record.speakerOverrides + sentenceIds.associateWith { character })
    }

    fun toggleFavorite(voice: VoiceProfile) = updateSettings { it.copy(favoriteVoices = if (voice.id in it.favoriteVoices) it.favoriteVoices - voice.id else it.favoriteVoices + voice.id) }

    fun installPack(pack: VoicePack) {
        packJobs[pack.id]?.cancel()
        packJobs[pack.id] = graph.scope.launch {
            try {
                val notificationId = NOTIFY_PACK + pack.id.hashCode()
                graph.notify.status(notificationId, "Downloading ${pack.title}.")
                var lastPercent = -1
                packs.install(pack) { progress ->
                    val percent = (progress * 100).toInt()
                    if (percent >= lastPercent + 10) {
                        lastPercent = percent
                        graph.notify.packProgress(notificationId, "Downloading ${pack.title}", percent)
                    }
                }
                router.refresh(ai.sourcereader.app.voice.NeuralVoiceProvider.ID)
                say("${pack.title} is ready.")
                graph.notify.status(NOTIFY_PACK + pack.id.hashCode(), "${pack.title} is ready to use offline.", done = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message ?: "The download did not finish."
                say(message)
                graph.notify.issueError(NOTIFY_PACK + pack.id.hashCode(), "${pack.title} could not be installed. Open the app to try again.")
                graph.issues.report("error", "network", "VOICE_PACK_INSTALL_FAILED", message, screen = "voices", operation = "installPack")
            }
        }
    }

    fun cancelPack(pack: VoicePack) {
        packJobs[pack.id]?.cancel()
    }

    fun removePack(pack: VoicePack) {
        graph.scope.launch {
            graph.neural.unload(pack)
            packs.remove(pack)
            router.refresh(ai.sourcereader.app.voice.NeuralVoiceProvider.ID)
            say("${pack.title} was removed.")
        }
    }

    fun saveDesign(voice: VoiceProfile) {
        updateSettings { it.copy(designedVoices = it.designedVoices.filterNot { existing -> existing.id == voice.id } + voice) }
        say("${voice.name} was saved to your voices.")
    }

    fun deleteDesign(voice: VoiceProfile) = updateSettings {
        it.copy(designedVoices = it.designedVoices.filterNot { existing -> existing.id == voice.id }, narratorId = if (it.narratorId == voice.id) ReaderSettings.DEFAULT_NARRATOR else it.narratorId)
    }

    suspend fun testEndpoint(endpoint: SpeechEndpoint): Result<Int> = try {
        Result.success(graph.endpointProvider(endpoint).catalog().size)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        graph.issues.report("warning", "network", "ENDPOINT_TEST_FAILED", failure.message ?: "Voice server did not answer.", screen = "voices", operation = "testEndpoint")
        Result.failure(failure)
    }

    fun saveEndpoint(endpoint: SpeechEndpoint) = updateSettings { it.copy(endpoints = it.endpoints.filterNot { existing -> existing.id == endpoint.id } + endpoint) }

    fun removeEndpoint(endpoint: SpeechEndpoint) = updateSettings { it.copy(endpoints = it.endpoints.filterNot { existing -> existing.id == endpoint.id }) }

    // endregion

    // region Pronunciation

    fun saveRule(rule: PronunciationRule, documentId: String?) {
        updateSettings { it.copy(rules = it.rules.filterNot { existing -> existing.id == rule.id } + if (rule.scope == RuleScope.GLOBAL) listOf(rule) else emptyList()) }
        if (documentId != null) update(documentId) { it.copy(rules = it.rules.filterNot { existing -> existing.id == rule.id } + if (rule.scope == RuleScope.DOCUMENT) listOf(rule) else emptyList()) }
    }

    fun deleteRule(rule: PronunciationRule, documentId: String?) {
        updateSettings { it.copy(rules = it.rules.filterNot { existing -> existing.id == rule.id }) }
        if (documentId != null) update(documentId) { it.copy(rules = it.rules.filterNot { existing -> existing.id == rule.id }) }
    }

    // endregion

    // region Research

    /** Compose state, not a flow: text fields lose characters when their value comes back late. */
    var query by mutableStateOf("")

    fun toggleConnector(name: String) = mutableSearch.update { it.copy(enabled = if (name in it.enabled) it.enabled - name else it.enabled + name) }

    fun runSearch() {
        val state = search.value
        val query = query.trim()
        if (query.isEmpty()) return
        if (state.enabled.isEmpty()) return say("Turn on at least one source.")
        // Pasting a link into search should simply open it.
        if (query.matches(Regex("https?://\\S+"))) return importLink(query)
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            mutableSearch.update { it.copy(busy = true, outcome = null) }
            val outcome = graph.research.search(query, state.enabled)
            mutableSearch.update { it.copy(busy = false, outcome = outcome) }
        }
    }

    fun queueResult(result: ResearchResult, listenNow: Boolean) {
        search.value.queued[result.title]?.let { if (listenNow) openDocument(it, play = true) else enqueue(it); return }
        viewModelScope.launch {
            mutableSearch.update { it.copy(fetching = it.fetching + result.title) }
            try {
                val document = graph.importer.research(result)
                graph.library.add(document.record, document.content)
                graph.library.enqueue(document.record.id)
                mutableSearch.update { it.copy(queued = it.queued + (result.title to document.record.id)) }
                if (listenNow) openDocument(document.record.id, play = true)
                say(document.notice ?: "Queued to listen.", if (listenNow) null else "Listen") { openDocument(document.record.id, play = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                say(failure.message ?: "That could not be queued.")
            } finally {
                mutableSearch.update { it.copy(fetching = it.fetching - result.title) }
            }
        }
    }

    // endregion

    // region Export

    fun export(start: Int, end: Int, name: String, format: ExportFormat, keepClip: Boolean) {
        val document = player.open.value ?: return
        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            mutableUi.update { it.copy(export = 0f, finishedExport = null) }
            try {
                val file = graph.exporter.export(document, start, end, name, format) { progress -> mutableUi.update { it.copy(export = progress) } }
                if (keepClip) annotate(document.id, AnnotationKind.CLIP, start, end, name)
                mutableUi.update { it.copy(finishedExport = file to format) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message ?: "The audio could not be exported."
                say(message)
                graph.issues.report("error", "runtime", "EXPORT_FAILED", message, screen = "reader", operation = "export")
            } finally {
                mutableUi.update { it.copy(export = null) }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    fun dismissExport() = mutableUi.update { it.copy(finishedExport = null) }

    fun saveExport(target: Uri?) {
        val (file, _) = ui.value.finishedExport ?: return
        if (target == null) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { getApplication<Application>().contentResolver.openOutputStream(target)!!.use { out -> file.inputStream().use { it.copyTo(out) } } }
                .onSuccess { say("Saved ${file.name}.") }.onFailure { say("Could not save there: ${it.message}") }
            dismissExport()
        }
    }

    /** Writes a JSON backup the reader can keep before uninstalling the app. */
    fun saveBackup(target: Uri?) {
        if (target == null) return
        viewModelScope.launch {
            try {
                val json = graph.library.exportBackup()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(target)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: error("Could not open that file.")
                }
                say("Library backup saved.")
            } catch (failure: Exception) {
                val message = failure.message ?: "The backup could not be saved."
                say(message)
                graph.issues.report("error", "runtime", "BACKUP_FAILED", message, screen = "settings", operation = "saveBackup")
            }
        }
    }

    fun clearAudio() {
        player.pause()
        cache.clear()
        say("Saved audio was cleared.")
    }

    // endregion

    private companion object {
        const val NOTIFY_PACK = 5200
    }
}
