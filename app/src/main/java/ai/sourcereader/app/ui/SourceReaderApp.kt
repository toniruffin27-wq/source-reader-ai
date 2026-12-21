package ai.sourcereader.app.ui

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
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
import ai.sourcereader.app.playback.ReaderPlaybackService
import ai.sourcereader.app.playback.PlayerController
import ai.sourcereader.app.playback.TimestampAligner
import ai.sourcereader.app.voice.AndroidTtsProvider
import ai.sourcereader.app.voice.OpenEndpointProvider
import ai.sourcereader.app.voice.VoiceRouteRequest
import ai.sourcereader.app.voice.VoiceRouter
import ai.sourcereader.app.voice.VoiceOption
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class ReaderTab { LIBRARY, DISCOVER, SETTINGS }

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

    LaunchedEffect(mediaController) {
        while (true) {
            val controller = mediaController
            isPlaying = controller?.isPlaying == true || localSpeaking
            if (controller?.isPlaying == true) {
                val activeWord = cloudWordSpans.lastOrNull { it.startMs <= controller.currentPosition }
                if (activeWord != null) cursor = activeWord.startOffset
            }
            delay(180)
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

    fun playLocal(document: ReaderDocument, offset: Int = cursor, endExclusive: Int? = null) {
        val range = endExclusive?.let { end ->
            val start = offset.coerceIn(0, document.text.length)
            val textEnd = end.coerceIn(start, document.text.length)
            val passage = document.text.substring(start, textEnd)
            val leading = passage.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) passage.length else it }
            IntRangeText(start + leading, passage.trim())
        } ?: readingRange(document.text, offset)
        val rules = store.pronunciationRules()
        val pieces = SpeechChunker.dialogue(range.text).flatMap { segment ->
            SpeechChunker.split(segment.text).map { chunk ->
                chunk.copy(start = range.start + segment.start + chunk.start, speaker = segment.speaker)
            }
        }.map { it.copy(text = DocumentCleaner.normalizeForSpeech(it.text, rules)) }
        localSpeaking = true
        scope.launch {
            runCatching {
                localVoice.speak(
                    pieces,
                    selectedVoiceId.takeIf { it.startsWith("android:") },
                    document.speakerVoices,
                    speed,
                    onCharacter = { cursor = it },
                    onFinished = { localSpeaking = false; status = "Finished this passage." },
                    onFailure = { localSpeaking = false; status = it },
                )
            }.onFailure { localSpeaking = false; status = it.message ?: "Could not start the on-device voice." }
            cursor = range.start
        }
    }

    fun playCloud(document: ReaderDocument, offset: Int = cursor) {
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
            status = "There is no more text in this document."
            return
        }
        scope.launch {
            busy = true
            status = "Preparing cloud narration…"
            runCatching {
                val speechText = DocumentCleaner.normalizeForSpeech(range.text, store.pronunciationRules())
                val voicePrompt = store.voiceDesignDescription()
                val cacheKey = "${document.id}|$voiceId|${presetId.orEmpty()}|$voicePrompt|${range.start}|$speechText"
                val cached = audioCache.find(cacheKey)
                val file = if (cached != null) cached else {
                    val speech = voiceRouter.synthesize(
                        VoiceRouteRequest(
                            text = speechText,
                            preferredProviderId = choice?.providerId.orEmpty(),
                            voiceId = voiceId,
                            presetId = presetId,
                            voiceProfilePrompt = voicePrompt,
                        ),
                    )
                    audioCache.getOrWrite(cacheKey, speech)
                }
                cloudAlignment = audioCache.alignment(cacheKey)
                cloudStart = range.start
                cloudText = speechText
                cloudWordSpans = TimestampAligner.alignWords(cloudText, cloudStart, cloudAlignment)
                cursor = range.start
                playFile(controller, file, document.title, speed)
                saveDocument(document.copy(narratorId = selectedVoiceId))
            }.onSuccess { status = "Cloud narration ready. Audio is cached on this device." }
                .onFailure {
                    status = "Cloud voice unavailable; switching to your on-device voice."
                    playLocal(document, offset)
                }
            busy = false
        }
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
        localVoice.stop()
        localSpeaking = false
        mediaController?.pause()
        sleepJob?.cancel()
        isPlaying = false
        status = "Playback stopped."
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
                            onSeek = { cursor = it; mediaController?.seekTo(0); localVoice.stop() },
                            onSkipSentence = { forward ->
                                val text = selected!!.text
                                val current = DocumentCleaner.sentenceAt(text, cursor)
                                cursor = if (forward) {
                                    (current?.last?.plus(1) ?: cursor).coerceAtMost(text.length)
                                } else {
                                    val previous = (current?.first ?: cursor) - 1
                                    if (previous < 0) 0 else DocumentCleaner.sentenceAt(text, previous)?.first ?: 0
                                }
                                localVoice.stop()
                                localSpeaking = false
                                mediaController?.pause()
                            },
                            onBookmark = { saveDocument(selected!!.copy(bookmark = cursor)); status = "Bookmark saved." },
                            onHighlight = { addHighlight(selected!!) },
                            onClip = { addClip(selected!!) },
                            onPlayClip = { start, end ->
                                cursor = start
                                playLocal(selected!!, start, end)
                            },
                            onNote = { showNoteEditor = true },
                            onSpeakerVoices = { voices -> saveDocument(selected!!.copy(speakerVoices = voices)) },
                            onNextChapter = {
                                cursor = DocumentCleaner.nextChapter(selected!!.text, cursor, true)
                                localVoice.stop()
                                mediaController?.seekTo(0)
                            },
                            onPreviousChapter = {
                                cursor = DocumentCleaner.nextChapter(selected!!.text, cursor, false)
                                localVoice.stop()
                                mediaController?.seekTo(0)
                            },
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
                            onOpen = { document -> selected = document; cursor = document.bookmark; selectedVoiceId = document.narratorId },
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
            val document = ReaderDocument(title = title.ifBlank { "Pasted text" }, text = DocumentCleaner.cleanText(text), source = "Pasted text")
            store.save(document)
            documents = store.all()
            selected = document
            cursor = 0
            showPaste = false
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
    val chapterEnd = DocumentCleaner.chapters(text).firstOrNull { it > start } ?: text.length
    var end = minOf(chapterEnd, start + 4_500)
    if (end < chapterEnd) {
        val boundary = text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), end - 1)
        if (boundary > start + 2_000) end = boundary + 1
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
