package ai.sourcereader.app.ui

import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import ai.sourcereader.app.data.AudioCache
import ai.sourcereader.app.data.DocumentCleaner
import ai.sourcereader.app.data.DocumentImporter
import ai.sourcereader.app.data.ReaderApi
import ai.sourcereader.app.data.ReaderStore
import ai.sourcereader.app.data.SpeechChunker
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.ReaderAnnotation
import ai.sourcereader.app.model.ReaderDocument
import ai.sourcereader.app.model.SearchResult
import ai.sourcereader.app.playback.PlayerController
import ai.sourcereader.app.playback.ReaderPlaybackService
import ai.sourcereader.app.playback.TimestampAligner
import ai.sourcereader.app.voice.AndroidTtsProvider
import ai.sourcereader.app.voice.OpenEndpointProvider
import ai.sourcereader.app.voice.VoiceOption
import ai.sourcereader.app.voice.VoiceRouteRequest
import ai.sourcereader.app.voice.VoiceRouter
import ai.sourcereader.app.widget.ReaderWidgets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class ReaderTab { LIBRARY, DISCOVER, SETTINGS }

private const val MAX_READING_RANGE = 3_000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceReaderApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { ReaderStore(context) }
    val importer = remember { DocumentImporter(context) }
    val api = remember(store) { ReaderApi(store::backendUrl, store::apiToken) }
    val localVoice = remember { AndroidTtsProvider(context) }
    val cloudVoice = remember(api) { OpenEndpointProvider(api) }
    val voiceRouter = remember(cloudVoice) {
        VoiceRouter(mutableMapOf(cloudVoice.id to cloudVoice)).apply {
            setFallbackProvider(cloudVoice.id)
        }
    }
    val audioCache = remember { AudioCache(context) }
    val scope = rememberCoroutineScope()

    var documents by remember { mutableStateOf(store.all()) }
    var selected by remember { mutableStateOf<ReaderDocument?>(null) }
    var tab by rememberSaveable { mutableStateOf(ReaderTab.LIBRARY) }
    var status by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var highContrast by rememberSaveable { mutableStateOf(store.highContrast()) }
    var dyslexiaFriendly by rememberSaveable { mutableStateOf(store.dyslexiaFriendly()) }
    var removeCitations by rememberSaveable { mutableStateOf(store.removeCitationMarkers()) }
    var voiceOptions by remember { mutableStateOf(listOf(VoiceOption("default", "android", "System default", offline = true))) }
    var selectedVoiceId by rememberSaveable { mutableStateOf("android:default") }
    var cursor by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    var mediaController by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var localSpeaking by remember { mutableStateOf(false) }
    var cloudAlignment by remember { mutableStateOf(emptyList<ai.sourcereader.app.voice.AlignedCharacter>()) }
    var cloudWordSpans by remember { mutableStateOf(emptyList<ai.sourcereader.app.playback.WordSpan>()) }
    var cloudStart by remember { mutableIntStateOf(0) }
    var cloudText by remember { mutableStateOf("") }
    var playbackMode by remember { mutableStateOf("") }
    var cloudDocument by remember { mutableStateOf<ReaderDocument?>(null) }
    var cloudAutoContinue by remember { mutableStateOf(true) }
    var cloudEnd by remember { mutableIntStateOf(0) }
    var cloudAdvanceHandled by remember { mutableStateOf(true) }
    var prefetchJob by remember { mutableStateOf<Job?>(null) }
    var playGeneration by remember { mutableIntStateOf(0) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<SearchResult>()) }
    var showPaste by remember { mutableStateOf(false) }
    var showUrl by remember { mutableStateOf(false) }
    var showVoicePicker by remember { mutableStateOf(false) }
    var showNoteEditor by remember { mutableStateOf(false) }
    var noteText by rememberSaveable { mutableStateOf("") }
    var sleepJob by remember { mutableStateOf<Job?>(null) }

    val controllerFuture = remember(context) {
        MediaController.Builder(
            context,
            SessionToken(context, ComponentName(context, ReaderPlaybackService::class.java)),
        ).buildAsync()
    }

    DisposableEffect(controllerFuture) {
        controllerFuture.addListener(
            { mediaController = runCatching { controllerFuture.get() }.getOrNull() },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            sleepJob?.cancel()
            prefetchJob?.cancel()
            localVoice.close()
            MediaController.releaseFuture(controllerFuture)
        }
    }

    LaunchedEffect(Unit) {
        val local = runCatching { localVoice.voices() }.getOrDefault(emptyList())
        voiceOptions = listOf(VoiceOption("default", "android", "System default", offline = true)) + local
        if (store.backendUrl().isNotBlank()) {
            runCatching { cloudVoice.voices() }
                .onSuccess { voiceOptions = voiceOptions + it }
                .onFailure { status = "Cloud voices unavailable: ${it.message}" }
        }
    }

    fun saveDocument(document: ReaderDocument) {
        store.save(document)
        documents = store.all()
        if (selected?.id == document.id) selected = document
    }

    fun importDocument(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            busy = true
            runCatching { importer.fromUri(uri, removeCitations) }
                .onSuccess { document ->
                    store.save(document)
                    documents = store.all()
                    selected = document
                    cursor = 0
                    status = "Imported ${document.title}"
                }
                .onFailure { status = it.message ?: "Could not import this file." }
            busy = false
        }
    }

    fun scanImage(bitmap: Bitmap?) {
        if (bitmap == null) {
            status = "No page image was returned."
            return
        }
        scope.launch {
            busy = true
            runCatching { importer.recognizePage(bitmap) }
                .onSuccess { text ->
                    if (text.isBlank()) status = "No readable text was found in the image."
                    else {
                        val document = ReaderDocument(title = "Scanned page", text = text, source = "Camera OCR")
                        store.save(document)
                        documents = store.all()
                        selected = document
                        status = "Scanned page added to your library."
                    }
                }
                .onFailure { status = "OCR failed: ${it.message}" }
            busy = false
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importDocument(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { scanImage(it) }

    fun haltPlayback() {
        playGeneration++
        prefetchJob?.cancel()
        prefetchJob = null
        localVoice.stop()
        localSpeaking = false
        mediaController?.pause()
        cloudAdvanceHandled = true
        playbackMode = ""
        busy = false
    }

    fun finishDocument(document: ReaderDocument) {
        localSpeaking = false
        playbackMode = ""
        cloudAdvanceHandled = true
        cursor = document.text.length
        selected?.let { doc -> if (doc.id == document.id) saveDocument(doc.copy(bookmark = 0)) }
        status = "Finished ${document.title}."
    }

    fun playLocal(
        document: ReaderDocument,
        offset: Int = cursor,
        endExclusive: Int? = null,
        autoContinue: Boolean = endExclusive == null,
    ) {
        val range = endExclusive?.let { end ->
            val start = offset.coerceIn(0, document.text.length)
            val textEnd = end.coerceIn(start, document.text.length)
            val passage = document.text.substring(start, textEnd)
            val leading = passage.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) passage.length else it }
            IntRangeText(start + leading, passage.trim())
        } ?: readingRange(document.text, offset)
        if (range.text.isBlank()) {
            localSpeaking = false
            playbackMode = ""
            status = "There is no more text in this document."
            return
        }
        val rules = store.pronunciationRules()
        val pieces = SpeechChunker.dialogue(range.text).flatMap { segment ->
            SpeechChunker.split(segment.text).map { chunk ->
                chunk.copy(start = range.start + segment.start + chunk.start, speaker = segment.speaker)
            }
        }.map { it.copy(text = DocumentCleaner.normalizeForSpeech(it.text, rules)) }
        if (pieces.isEmpty()) {
            localSpeaking = false
            playbackMode = ""
            status = "There is no more text in this document."
            return
        }
        prefetchJob?.cancel()
        prefetchJob = null
        val generation = ++playGeneration
        mediaController?.pause()
        playbackMode = "local"
        cloudDocument = null
        cloudAdvanceHandled = true
        cursor = range.start
        localSpeaking = true
        val localEnd = range.start + range.text.length
        val continued = autoContinue && endExclusive == null
        scope.launch {
            runCatching {
                localVoice.speak(
                    pieces,
                    selectedVoiceId.takeIf { it.startsWith("android:") },
                    document.speakerVoices,
                    speed,
                    onCharacter = { position ->
                        scope.launch { if (generation == playGeneration) cursor = position }
                    },
                    onFinished = {
                        scope.launch {
                            if (generation != playGeneration) return@launch
                            if (continued && localEnd < document.text.length) {
                                val next = readingRange(document.text, localEnd)
                                if (next.text.isNotBlank()) playLocal(document, localEnd)
                                else finishDocument(document)
                            } else if (continued) {
                                finishDocument(document)
                            } else {
                                localSpeaking = false
                                status = "Finished this passage."
                            }
                        }
                    },
                    onFailure = { message ->
                        scope.launch {
                            if (generation == playGeneration) {
                                localSpeaking = false
                                playbackMode = ""
                                status = message
                            }
                        }
                    },
                )
            }.onFailure { error ->
                if (generation == playGeneration) {
                    localSpeaking = false
                    playbackMode = ""
                    status = error.message ?: "Could not start the on-device voice."
                }
            }
        }
    }

    fun playCloud(document: ReaderDocument, offset: Int = cursor, autoContinue: Boolean = true) {
        val controller = mediaController
        if (controller == null) {
            status = "Media playback is still starting. Try again in a moment."
            return
        }
        val choice = voiceOptions.firstOrNull { "${it.providerId}:${it.id}" == selectedVoiceId }
        val voiceId = choice?.takeIf { it.providerId == "open-endpoint" }?.voiceId
            ?: choice?.takeIf { it.providerId == "open-endpoint" }?.id?.removePrefix("preset:")
        if (voiceId == null) {
            status = "Choose an open endpoint voice first."
            return
        }
        val presetId = choice?.presetId
        val range = readingRange(document.text, offset)
        if (range.text.isBlank()) {
            localSpeaking = false
            playbackMode = ""
            status = "There is no more text in this document."
            return
        }
        prefetchJob?.cancel()
        prefetchJob = null
        val generation = ++playGeneration
        localVoice.stop()
        localSpeaking = false
        playbackMode = "cloud"
        cloudDocument = document
        cloudAutoContinue = autoContinue
        cloudEnd = range.start + range.text.length
        cloudAdvanceHandled = true
        busy = true
        status = "Preparing cloud narration…"
        scope.launch {
            try {
                val voicePrompt = store.voiceDesignDescription()
                val speechText = DocumentCleaner.normalizeForSpeech(range.text, store.pronunciationRules())
                val cacheKey = "${document.id}|$voiceId|${presetId.orEmpty()}|$voicePrompt|${range.start}|$speechText"
                val file = audioCache.find(cacheKey) ?: audioCache.getOrWrite(
                    cacheKey,
                    voiceRouter.synthesize(
                        VoiceRouteRequest(
                            text = speechText,
                            preferredProviderId = choice?.providerId.orEmpty(),
                            voiceId = voiceId,
                            presetId = presetId,
                            voiceProfilePrompt = voicePrompt,
                        ),
                    ),
                )
                if (generation != playGeneration) return@launch
                cloudAlignment = audioCache.alignment(cacheKey)
                cloudStart = range.start
                cloudText = speechText
                cloudWordSpans = TimestampAligner.alignWords(cloudText, cloudStart, cloudAlignment)
                cursor = range.start
                playFile(controller, file, document.title, speed)
                cloudAdvanceHandled = false
                saveDocument(document.copy(narratorId = selectedVoiceId))
                busy = false
                status = "Narrating ${document.title}."
                if (autoContinue && cloudEnd < document.text.length) {
                    prefetchJob = scope.launch(Dispatchers.IO) {
                        runCatching {
                            val next = readingRange(document.text, cloudEnd)
                            if (next.text.isBlank()) return@runCatching
                            val nextSpeech = DocumentCleaner.normalizeForSpeech(next.text, store.pronunciationRules())
                            val nextKey = "${document.id}|$voiceId|${presetId.orEmpty()}|$voicePrompt|${next.start}|$nextSpeech"
                            if (audioCache.find(nextKey) == null) {
                                val speech = voiceRouter.synthesize(
                                    VoiceRouteRequest(
                                        text = nextSpeech,
                                        preferredProviderId = choice?.providerId.orEmpty(),
                                        voiceId = voiceId,
                                        presetId = presetId,
                                        voiceProfilePrompt = voicePrompt,
                                    ),
                                )
                                if (generation != playGeneration) return@runCatching
                                audioCache.getOrWrite(nextKey, speech)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation != playGeneration) return@launch
                busy = false
                status = "Cloud voice unavailable; switching to your on-device voice."
                playLocal(document, range.start, autoContinue = autoContinue)
            }
        }
    }

    fun startReading(document: ReaderDocument, offset: Int) {
        val voiceKey = document.narratorId.ifBlank { selectedVoiceId }
        selectedVoiceId = voiceKey
        val isCloud = voiceKey.startsWith("open-endpoint:") &&
            voiceOptions.any { "${it.providerId}:${it.id}" == voiceKey }
        if (isCloud) playCloud(document, offset) else playLocal(document, offset)
    }

    fun jumpTo(target: Int, document: ReaderDocument? = selected) {
        val doc = document ?: return
        cursor = target
        val wasLocal = playbackMode == "local" && localSpeaking
        val wasCloud = playbackMode == "cloud" && mediaController?.isPlaying == true
        when {
            wasLocal -> playLocal(doc, target)
            wasCloud -> playCloud(doc, target)
            playbackMode.isNotEmpty() -> haltPlayback()
        }
    }

    fun seekSentence(forward: Boolean) {
        val doc = selected ?: return
        val text = doc.text
        val current = DocumentCleaner.sentenceAt(text, cursor)
        val target = if (forward) {
            (current?.last?.plus(1) ?: cursor).coerceAtMost(text.length)
        } else {
            val previous = (current?.first ?: cursor) - 1
            if (previous < 0) 0 else DocumentCleaner.sentenceAt(text, previous)?.first ?: 0
        }
        jumpTo(target, doc)
    }

    fun seekChapter(forward: Boolean) {
        val doc = selected ?: return
        jumpTo(DocumentCleaner.nextChapter(doc.text, cursor, forward), doc)
    }

    fun previewVoice(option: VoiceOption) {
        selectedVoiceId = option.providerId + ":" + option.id
        if (option.providerId == "open-endpoint") {
            val controller = mediaController ?: return
            scope.launch {
                busy = true
                runCatching {
                    val voiceId = option.voiceId ?: option.id.removePrefix("preset:")
                    val audio = voiceRouter.synthesize(
                        VoiceRouteRequest(
                            text = "Welcome back. Let us begin where you left off.",
                            preferredProviderId = option.providerId,
                            voiceId = voiceId,
                            presetId = option.presetId,
                            voiceProfilePrompt = store.voiceDesignDescription(),
                        ),
                    )
                    val file = audioCache.getOrWrite("preview|$voiceId|${option.presetId.orEmpty()}", audio)
                    cloudAlignment = audio.alignment
                    cloudStart = cursor
                    cloudText = "Welcome back. Let us begin where you left off."
                    cloudWordSpans = TimestampAligner.alignWords(cloudText, cloudStart, cloudAlignment)
                    playFile(controller, file, "Voice preview", speed)
                }.onFailure { status = "Voice preview failed: ${it.message}" }
                busy = false
            }
        } else {
            scope.launch {
                runCatching {
                    localVoice.speak(
                        SpeechChunker.split("Welcome back. Let us begin where you left off."),
                        option.id,
                        emptyMap(),
                        1f,
                        onCharacter = {},
                        onFinished = {},
                        onFailure = { status = it },
                    )
                }.onFailure { status = it.message ?: "Voice preview failed." }
            }
        }
    }

    fun stopPlayback() {
        haltPlayback()
        sleepJob?.cancel()
        isPlaying = false
        selected?.let { doc -> if (cursor in 1 until doc.text.length) saveDocument(doc.copy(bookmark = cursor)) }
        status = "Playback stopped."
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
        if (text.isBlank()) {
            status = "Your clipboard is empty. Copy some text first."
            return
        }
        val cleaned = DocumentCleaner.cleanText(text)
        if (cleaned.isBlank()) {
            status = "Your clipboard has no readable text."
            return
        }
        val title = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(60)
            ?.ifBlank { "Pasted text" } ?: "Pasted text"
        val document = ReaderDocument(title = title, text = cleaned, source = "Pasted text")
        store.save(document)
        documents = store.all()
        selected = document
        tab = ReaderTab.LIBRARY
        cursor = 0
        playLocal(document, 0)
    }

    LaunchedEffect(mediaController) {
        while (true) {
            val controller = mediaController
            isPlaying = controller?.isPlaying == true || localSpeaking
            if (controller?.isPlaying == true && playbackMode == "cloud") {
                val position = controller.currentPosition
                val doc = cloudDocument
                val end = (cloudStart + cloudText.length).coerceAtMost(doc?.text?.length ?: Int.MAX_VALUE)
                val updated = if (cloudAlignment.isNotEmpty()) {
                    cloudWordSpans.lastOrNull { it.startMs <= position }?.startOffset
                } else if (controller.duration > 0L) {
                    cloudStart + ((position.coerceIn(0L, controller.duration) * cloudText.length) / controller.duration).toInt()
                } else null
                if (updated != null) cursor = updated.coerceIn(cloudStart, end)
            }
            if (playbackMode == "cloud" && controller != null &&
                controller.playbackState == Player.STATE_ENDED && !cloudAdvanceHandled
            ) {
                cloudAdvanceHandled = true
                val doc = cloudDocument
                if (doc != null && cloudAutoContinue && cloudEnd < doc.text.length) {
                    val next = readingRange(doc.text, cloudEnd)
                    if (next.text.isNotBlank()) playCloud(doc, cloudEnd) else finishDocument(doc)
                } else if (doc != null) {
                    finishDocument(doc)
                }
            }
            delay(180)
        }
    }

    LaunchedEffect(Unit) {
        var lastNonce = 0L
        ReaderWidgets.actions.collect { event ->
            if (event == null || event.nonce == lastNonce) return@collect
            lastNonce = event.nonce
            when (event.action) {
                ReaderWidgets.ACTION_PASTE -> pasteFromClipboard()
                ReaderWidgets.ACTION_CONTINUE, ReaderWidgets.ACTION_OPEN -> {
                    val doc = event.docId?.let { id -> documents.firstOrNull { it.id == id } } ?: documents.lastOrNull()
                    if (doc == null) {
                        status = "Your library is empty. Paste or import a document first."
                        showPaste = true
                    } else {
                        tab = ReaderTab.LIBRARY
                        selected = doc
                        selectedVoiceId = doc.narratorId.ifBlank { selectedVoiceId }
                        val start = doc.bookmark.takeIf { it in 0 until doc.text.length } ?: 0
                        cursor = start
                        if (event.action == ReaderWidgets.ACTION_CONTINUE) startReading(doc, start)
                    }
                }
                ReaderWidgets.ACTION_TOGGLE -> {
                    if (localSpeaking || mediaController?.isPlaying == true) {
                        stopPlayback()
                    } else {
                        val doc = selected ?: documents.lastOrNull()?.also {
                            selected = it
                            tab = ReaderTab.LIBRARY
                            cursor = it.bookmark.takeIf { bookmark -> bookmark in 0 until it.text.length } ?: 0
                        }
                        if (doc == null) status = "Nothing to play. Paste or open a document."
                        else startReading(doc, cursor.coerceIn(0, doc.text.length))
                    }
                }
                ReaderWidgets.ACTION_NEXT -> seekSentence(true)
                ReaderWidgets.ACTION_PREV -> seekSentence(false)
                ReaderWidgets.ACTION_STOP -> stopPlayback()
            }
        }
    }

    LaunchedEffect(selected?.id, selected?.title, isPlaying, documents, cursor / 2000) {
        val doc = selected
        val progress = if (doc != null && doc.text.isNotEmpty()) {
            ((cursor.coerceIn(0, doc.text.length) * 100) / doc.text.length)
        } else 0
        val detail = when {
            busy -> "Preparing narration…"
            isPlaying -> "Playing · $progress%"
            doc != null -> "$progress% read · Tap to continue"
            else -> "Paste, import, or open a document"
        }
        ReaderWidgets.saveState(
            context = context,
            docId = doc?.id,
            title = doc?.title ?: "No document open",
            detail = detail,
            isPlaying = isPlaying,
        )
    }

    fun search() {
        if (searchText.isBlank()) {
            status = "Enter a topic or paper title to search."
            return
        }
        scope.launch {
            busy = true
            status = "Searching research sources…"
            runCatching { api.search(searchText) }
                .onSuccess {
                    searchResults = it
                    status = "Found ${it.size} items across available sources."
                }
                .onFailure { status = it.message ?: "Search failed." }
            busy = false
        }
    }

    fun queueResult(result: SearchResult) {
        val content = result.abstractText.ifBlank {
            "This result has no abstract. Open the source to read the full text.\n\n${result.url}"
        }
        val document = ReaderDocument(
            title = result.title,
            text = content,
            source = result.source,
            url = result.url,
            authors = result.authors,
            published = result.published,
            doi = result.doi,
        )
        store.save(document)
        documents = store.all()
        selected = document
        cursor = 0
        status = "Added ${result.title} to your library."
    }

    fun openUrl(value: String) {
        scope.launch {
            busy = true
            runCatching { importer.fromUrl(value, removeCitations) }
                .onSuccess { document ->
                    store.save(document)
                    documents = store.all()
                    selected = document
                    cursor = 0
                    status = "Article added in reader mode."
                }
                .onFailure { status = it.message ?: "Could not read this URL." }
            busy = false
            showUrl = false
        }
    }

    fun addHighlight(document: ReaderDocument) {
        val range = DocumentCleaner.sentenceAt(document.text, cursor) ?: return
        val updated = document.copy(
            annotations = document.annotations + ReaderAnnotation(start = range.first, end = range.last + 1),
        )
        saveDocument(updated)
        status = "Highlighted the current sentence."
    }

    fun addClip(document: ReaderDocument) {
        val range = DocumentCleaner.sentenceAt(document.text, cursor) ?: return
        val clipText = document.text.substring(range.first, range.last + 1).trim()
        saveDocument(document.copy(
            annotations = document.annotations + ReaderAnnotation(
                start = range.first,
                end = range.last + 1,
                note = clipText,
                kind = AnnotationKind.CLIP,
            ),
        ))
        status = "Saved this sentence as a clip."
    }

    fun addNote(document: ReaderDocument, note: String) {
        val range = DocumentCleaner.sentenceAt(document.text, cursor)
        if (range == null || note.isBlank()) {
            status = "Select a sentence and enter a note."
            return
        }
        saveDocument(document.copy(
            annotations = document.annotations + ReaderAnnotation(
                start = range.first,
                end = range.last + 1,
                note = note.trim(),
                kind = AnnotationKind.NOTE,
            ),
        ))
        noteText = ""
        showNoteEditor = false
        status = "Note saved."
    }

    val colors = if (highContrast) {
        DeepSunsetColors.copy(
            primary = Color(0xFFFFDEA7),
            background = Color.Black,
            surface = Color(0xFF09070D),
            onSurface = Color.White,
            onBackground = Color.White,
        )
    } else DeepSunsetColors

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("SOURCE READER AI", fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Text(
                                selected?.title ?: "Read deeply. Listen anywhere.",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        if (selected != null) {
                            TextButton(onClick = { selected = null }) { Text("Library") }
                        }
                    },
                )
            },
            bottomBar = {
                if (selected == null) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == ReaderTab.LIBRARY,
                            onClick = { tab = ReaderTab.LIBRARY },
                            icon = { Text("▤") },
                            label = { Text("Library") },
                        )
                        NavigationBarItem(
                            selected = tab == ReaderTab.DISCOVER,
                            onClick = { tab = ReaderTab.DISCOVER },
                            icon = { Text("⌕") },
                            label = { Text("Discover") },
                        )
                        NavigationBarItem(
                            selected = tab == ReaderTab.SETTINGS,
                            onClick = { tab = ReaderTab.SETTINGS },
                            icon = { Text("⚙") },
                            label = { Text("Settings") },
                        )
                    }
                }
            },
        ) { padding ->
            Surface(
                modifier = Modifier.fillMaxSize().padding(padding),
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier.fillMaxWidth().widthIn(max = ModifierWidthMax).padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        if (status.isNotBlank()) {
                            Text(status, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 6.dp))
                        }
                        if (busy) Text("Working…", style = MaterialTheme.typography.labelSmall)
                        when {
                            selected != null -> ReaderScreen(
                            document = selected!!,
                            voiceOptions = voiceOptions,
                            selectedVoiceId = selectedVoiceId,
                            cursor = cursor,
                            speed = speed,
                            isPlaying = isPlaying,
                            busy = busy,
                            dyslexiaFriendly = dyslexiaFriendly,
                            onVoicePicker = { showVoicePicker = true },
                            onVoicePreview = { previewVoice(it) },
                            onLocalPlay = { playLocal(selected!!, cursor) },
                            onCloudPlay = { playCloud(selected!!, cursor) },
                            onStop = { stopPlayback() },
                            onSpeedChange = {
                                speed = it
                                mediaController?.let { controller -> PlayerController(controller).setSpeed(it) }
                            },
                            onSeek = { target -> jumpTo(target, selected) },
                            onSkipSentence = { forward -> seekSentence(forward) },
                            onBookmark = { saveDocument(selected!!.copy(bookmark = cursor)); status = "Bookmark saved." },
                            onHighlight = { addHighlight(selected!!) },
                            onClip = { addClip(selected!!) },
                            onPlayClip = { start, end ->
                                cursor = start
                                playLocal(selected!!, start, end)
                            },
                            onNote = { showNoteEditor = true },
                            onSpeakerVoices = { voices -> saveDocument(selected!!.copy(speakerVoices = voices)) },
                            onNextChapter = { seekChapter(true) },
                            onPreviousChapter = { seekChapter(false) },
                            onSleep = { minutes ->
                                sleepJob?.cancel()
                                sleepJob = scope.launch {
                                    if (minutes == -1) {
                                        val target = DocumentCleaner.nextChapter(selected!!.text, cursor, true)
                                        status = "Sleep timer: end of chapter."
                                        while (cursor < target) delay(400)
                                        stopPlayback()
                                    } else {
                                        status = "Sleep timer: $minutes minutes."
                                        delay(minutes * 60_000L)
                                        stopPlayback()
                                    }
                                }
                            },
                            onDocumentChange = { saveDocument(it) },
                            )
                            tab == ReaderTab.LIBRARY -> LibraryScreen(
                            documents = documents,
                            onOpen = { document ->
                                selected = document
                                cursor = document.bookmark.takeIf { it in 0 until document.text.length } ?: 0
                                selectedVoiceId = document.narratorId.ifBlank { selectedVoiceId }
                                tab = ReaderTab.LIBRARY
                            },
                            onPickFile = { filePicker.launch(arrayOf("*/*")) },
                            onScan = { camera.launch(null) },
                            onPaste = { showPaste = true },
                            onUrl = { showUrl = true },
                            onDelete = { document ->
                                store.delete(document.id)
                                documents = store.all()
                                status = "Removed ${document.title}."
                            },
                            )
                            tab == ReaderTab.DISCOVER -> DiscoverScreen(
                            query = searchText,
                            results = searchResults,
                            busy = busy,
                            onQueryChange = { searchText = it },
                            onSearch = { search() },
                            onQueue = { queueResult(it) },
                            onOpenUrl = { url ->
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }.onFailure { status = "Could not open this source." }
                            },
                            )
                            else -> SettingsScreen(
                            backendUrl = store.backendUrl(),
                                apiToken = store.apiToken(),
                            highContrast = highContrast,
                            dyslexiaFriendly = dyslexiaFriendly,
                            removeCitations = removeCitations,
                            initialVoiceDesign = store.voiceDesignDescription(),
                            initialPronunciations = store.pronunciationRules(),
                            onSaveBackend = { value, token ->
                                runCatching { store.setBackendUrl(value); store.setApiToken(token) }
                                    .onSuccess {
                                        status = "Reader API settings saved."
                                        voiceOptions = voiceOptions.filterNot { it.providerId == "open-endpoint" }
                                        scope.launch {
                                            runCatching { cloudVoice.voices() }
                                                .onSuccess { voiceOptions = voiceOptions + it }
                                                .onFailure { status = "Local reading is ready; cloud voices are not configured." }
                                        }
                                    }
                                    .onFailure { status = it.message ?: "Could not save URL." }
                            },
                            onContrast = { highContrast = it; store.setHighContrast(it) },
                            onDyslexia = { dyslexiaFriendly = it; store.setDyslexiaFriendly(it) },
                            onRemoveCitations = { removeCitations = it; store.setRemoveCitationMarkers(it) },
                            onSavePronunciations = { rules ->
                                runCatching { store.setPronunciationRules(rules) }
                                    .onSuccess { status = "Pronunciation dictionary saved." }
                                    .onFailure { status = it.message ?: "Could not save pronunciation rules." }
                            },
                            onSaveVoiceDesign = { description ->
                                runCatching { store.setVoiceDesignDescription(description) }
                                    .onSuccess { status = "Local voice design profile saved." }
                                    .onFailure { status = it.message ?: "Could not save voice design profile." }
                            },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPaste) PasteDialog(
        onDismiss = { showPaste = false },
        onCreate = { title, text ->
            val cleaned = DocumentCleaner.cleanText(text)
            if (cleaned.isBlank()) {
                status = "There is no readable text."
            } else {
                val document = ReaderDocument(title = title.ifBlank { "Pasted text" }, text = cleaned, source = "Pasted text")
                store.save(document)
                documents = store.all()
                selected = document
                cursor = 0
                showPaste = false
                playLocal(document, 0)
            }
        },
    )
    if (showUrl) UrlDialog(onDismiss = { showUrl = false }, onImport = { openUrl(it) })
    if (showVoicePicker) VoicePickerDialog(
        voices = voiceOptions,
        selectedId = selectedVoiceId,
        onDismiss = { showVoicePicker = false },
        onChoose = { option ->
            selectedVoiceId = "${option.providerId}:${option.id}"
            selected?.let { saveDocument(it.copy(narratorId = selectedVoiceId)) }
            showVoicePicker = false
        },
        onPreview = { previewVoice(it) },
        onRefreshCloud = {
            scope.launch {
                runCatching { cloudVoice.voices() }
                    .onSuccess { cloud -> voiceOptions = voiceOptions.filterNot { it.providerId == "open-endpoint" } + cloud }
                    .onFailure { status = "Could not load cloud voices: ${it.message}" }
            }
        },
    )
    if (showNoteEditor && selected != null) NoteDialog(
        note = noteText,
        onNoteChange = { noteText = it },
        onDismiss = { showNoteEditor = false },
        onSave = { addNote(selected!!, noteText) },
    )
}

private val ModifierWidthMax = 760.dp

private fun readingRange(text: String, cursor: Int): IntRangeText {
    val start = cursor.coerceIn(0, text.length)
    val chapterEnd = DocumentCleaner.chapters(text).firstOrNull { it > start + 1_500 } ?: text.length
    var end = minOf(chapterEnd, start + MAX_READING_RANGE)
    if (end < chapterEnd) {
        val boundary = text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), end - 1)
        if (boundary > start + 1_500) end = boundary + 1
    }
    val passage = text.substring(start, end)
    val leading = passage.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) passage.length else it }
    return IntRangeText(start + leading, passage.trim())
}

private data class IntRangeText(val start: Int, val text: String)

private fun playFile(controller: MediaController, file: File, title: String, speed: Float) {
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist("Source Reader AI")
        .build()
    val item = MediaItem.Builder()
        .setUri(Uri.fromFile(file))
        .setMediaMetadata(metadata)
        .build()
    controller.setMediaItem(item)
    controller.setPlaybackSpeed(speed)
    controller.prepare()
    controller.play()
}
