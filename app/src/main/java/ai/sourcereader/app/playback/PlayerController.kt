package ai.sourcereader.app.playback

import ai.sourcereader.app.audio.WordSpan
import ai.sourcereader.app.data.CachedClip
import ai.sourcereader.app.data.LibraryStore
import ai.sourcereader.app.data.SettingsStore
import ai.sourcereader.app.model.DocumentContent
import ai.sourcereader.app.model.DocumentRecord
import ai.sourcereader.app.model.PlaybackState
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.Sentence
import ai.sourcereader.app.speech.Attribution
import ai.sourcereader.app.speech.DialogueAttributor
import ai.sourcereader.app.speech.NarrationPlan
import ai.sourcereader.app.voice.AutoCast
import ai.sourcereader.app.voice.VoiceRouter
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A document that is loaded and ready to be read or narrated. */
class OpenDocument(val id: String, val content: DocumentContent, val attribution: Attribution, val plan: NarrationPlan, val timeline: DocumentTimeline)

sealed interface SleepTimer {
    data class Countdown(val remainingMs: Long) : SleepTimer
    data object EndOfChapter : SleepTimer
}

data class PreparationProgress(val done: Int, val total: Int, val label: String)

data class PlayerState(
    val documentId: String? = null,
    val title: String = "",
    val author: String = "",
    val playing: Boolean = false,
    val waiting: Boolean = false,
    val opening: Boolean = false,
    val sentenceIndex: Int = 0,
    val sentenceCount: Int = 0,
    val chapterIndex: Int = 0,
    val speed: Float = 1f,
    val elapsedMs: Long = 0,
    val totalMs: Long = 0,
    val sleep: SleepTimer? = null,
    val problem: String? = null,
    val standIn: String? = null,
    val finished: Boolean = false,
    val narrator: String = "",
)

/** Owns narration. All methods run on the main thread; rendering happens on the player's loader. */
class PlayerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: LibraryStore,
    private val settings: SettingsStore,
    private val router: VoiceRouter,
    private val renderer: NarrationRenderer,
) {
    private val mutableState = MutableStateFlow(PlayerState(speed = settings.settings.value.speed))
    val state: StateFlow<PlayerState> = mutableState.asStateFlow()
    private val mutableOpen = MutableStateFlow<OpenDocument?>(null)
    val open: StateFlow<OpenDocument?> = mutableOpen.asStateFlow()
    private val mutableSentence = MutableStateFlow<Sentence?>(null)
    val activeSentence: StateFlow<Sentence?> = mutableSentence.asStateFlow()
    private val mutableWord = MutableStateFlow<WordSpan?>(null)
    val activeWord: StateFlow<WordSpan?> = mutableWord.asStateFlow()
    private val mutablePreparation = MutableStateFlow<PreparationProgress?>(null)
    val preparation: StateFlow<PreparationProgress?> = mutablePreparation.asStateFlow()

    private val clips = ConcurrentHashMap<String, CachedClip>()
    private val foreground = AtomicInteger()
    private var generation = 0
    private var planSource: Any? = null
    private var ticker: Job? = null
    private var sleepJob: Job? = null
    private var openJob: Job? = null
    private var prepareJob: Job? = null
    private var session: ListenableFuture<MediaController>? = null

    /** Called whenever anything the lock screen shows may have changed. */
    var onChanged: () -> Unit = {}

    private val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(ProgressiveMediaSource.Factory(NarrationDataSource.Factory(::renderForPlayer), ExtractorsFactory { arrayOf(WavExtractor()) }))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 240_000, 200, 400).setPrioritizeTimeOverSizeThresholds(true).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    init {
        exo.addListener(Events())
        exo.playbackParameters = PlaybackParameters(settings.settings.value.speed)
        scope.launch {
            combine(library.records, settings.settings, router.catalog) { records, options, _ -> records to options }.collect { (records, options) -> refreshPlan(records, options) }
        }
    }

    // region Opening

    fun open(documentId: String, play: Boolean = false, offset: Int? = null) {
        if (mutableOpen.value?.id == documentId) {
            offset?.let { seekToOffset(it, play) } ?: if (play) play() else Unit
            return
        }
        openJob?.cancel()
        prepareJob?.cancel()
        savePosition()
        val record = library.find(documentId) ?: return
        generation++
        exo.stop()
        exo.clearMediaItems()
        mutableOpen.value = null
        mutableSentence.value = null
        mutableWord.value = null
        mutableState.update {
            PlayerState(documentId, record.title, record.citation?.authors?.joinToString(", ").orEmpty(), opening = true, speed = it.speed, sleep = it.sleep)
        }
        openJob = scope.launch {
            try {
                val options = settings.settings.value
                withTimeoutOrNull(4_000) { router.catalog.first { it.isNotEmpty() } }
                val content = library.content(documentId)
                val attribution = withContext(Dispatchers.Default) { DialogueAttributor.attribute(content) }
                if (record.characters.none { !it.automatic || it.voiceId != null }) castAutomatically(documentId, attribution, content.blocks.sumOf { it.sentences.size })
                val current = library.find(documentId) ?: return@launch
                val document = withContext(Dispatchers.Default) { build(documentId, content, attribution, current, options) }
                planSource = planSource(current, options)
                clips.clear()
                mutableOpen.value = document
                val saved = current.playback
                val index = when {
                    offset != null -> document.plan.indexOfOffset(offset)
                    saved == null || saved.progress >= 0.999f -> 0
                    else -> document.plan.indexOfSentence(saved.sentenceId).takeIf { it >= 0 } ?: document.plan.indexOfOffset(saved.offset)
                }
                val position = if (offset == null && saved != null && document.plan.units.getOrNull(index)?.sentence?.id == saved.sentenceId) saved.positionMs else 0
                mutableState.update { it.copy(opening = false, sentenceCount = document.plan.units.size, narrator = router.find(document.plan.voiceFor(Role.NARRATOR))?.name.orEmpty()) }
                jumpTo(index.coerceAtLeast(0), position, play)
                library.update(documentId) { it.copy(playback = (it.playback ?: PlaybackState(documentId)).copy(updatedAt = System.currentTimeMillis())) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(opening = false, problem = "This document could not be opened: ${failure.message}") }
            }
        }
    }

    fun close() {
        savePosition()
        openJob?.cancel()
        prepareJob?.cancel()
        generation++
        exo.stop()
        exo.clearMediaItems()
        mutableOpen.value = null
        mutableSentence.value = null
        mutableWord.value = null
        mutablePreparation.value = null
        mutableState.update { PlayerState(speed = it.speed) }
        onChanged()
    }

    private fun castAutomatically(documentId: String, found: Attribution, sentences: Int) {
        library.update(documentId) { record ->
            // A news story with two quotations reads better in one voice; a novel does not.
            val spoken = found.turns.count { it.speaker !in Role.reserved }
            val conversational = spoken >= 3 && spoken * 25 >= sentences
            record.copy(multiVoice = record.multiVoice && conversational, characters = AutoCast.assign(found.characters, record.characters, record.narratorId ?: settings.settings.value.narratorId, router.catalog.value))
        }
    }

    private fun build(id: String, content: DocumentContent, attribution: Attribution, record: DocumentRecord, options: ReaderSettings): OpenDocument {
        val plan = NarrationPlan(content, record, options, attribution)
        return OpenDocument(id, content, attribution, plan, DocumentTimeline.estimate(plan, options.prosody.sentencePauseMs))
    }

    /** Only the inputs that change what is heard; everything else must not interrupt playback. */
    private fun planSource(record: DocumentRecord, options: ReaderSettings): Any = listOf(
        record.narratorId ?: options.narratorId, record.multiVoice, record.characters, record.speakerOverrides, record.rules, record.marks, record.readFootnotes ?: options.readFootnotes,
        options.rules, options.prosody, options.skipCitations, options.shortenLinks, options.designedVoices,
    )

    private suspend fun refreshPlan(records: List<DocumentRecord>, options: ReaderSettings) {
        val current = mutableOpen.value ?: return
        val record = records.firstOrNull { it.id == current.id } ?: return close()
        val source = planSource(record, options)
        if (source == planSource) return
        planSource = source
        val next = withContext(Dispatchers.Default) { build(current.id, current.content, current.attribution, record, options) }
        if (mutableOpen.value !== current) return
        val sentence = mutableSentence.value
        val position = exo.currentPosition
        val wasPlaying = exo.playWhenReady
        val before = current.plan.units.getOrNull(mutableState.value.sentenceIndex)?.let { renderer.key(current.plan.utterance(mutableState.value.sentenceIndex), options.prosody) }
        clips.clear()
        mutableOpen.value = next
        val index = sentence?.let { target -> next.plan.indexOfSentence(target.id).takeIf { it >= 0 } ?: next.plan.indexOfOffset(target.start) } ?: 0
        val unchanged = next.plan.units.isNotEmpty() && before == renderer.key(next.plan.utterance(index.coerceAtLeast(0)), options.prosody)
        mutableState.update { it.copy(sentenceCount = next.plan.units.size, narrator = router.find(next.plan.voiceFor(Role.NARRATOR))?.name.orEmpty()) }
        jumpTo(index.coerceAtLeast(0), if (unchanged) position else 0, wasPlaying)
    }

    // endregion

    // region Transport

    fun play() {
        val document = mutableOpen.value ?: return
        if (document.plan.units.isEmpty()) return
        if (mutableState.value.finished) {
            jumpTo(0, 0, true)
            return
        }
        connectSession()
        mutableState.update { it.copy(problem = null) }
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.play()
    }

    fun pause() {
        exo.pause()
        savePosition()
    }

    fun toggle() = if (exo.playWhenReady && exo.playbackState != Player.STATE_ENDED) pause() else play()

    fun setSpeed(value: Float) {
        val speed = (Math.round(value.coerceIn(MIN_SPEED, MAX_SPEED) * 20) / 20f)
        exo.playbackParameters = PlaybackParameters(speed)
        settings.update { it.copy(speed = speed) }
        mutableState.update { it.copy(speed = speed) }
        onChanged()
    }

    fun skipSentence(by: Int) {
        val count = mutableOpen.value?.plan?.units?.size ?: return
        // Like a CD player: going back first returns to the start of a sentence that is well under way.
        val current = mutableState.value.sentenceIndex
        val target = if (by < 0 && exo.currentPosition > 1_500) current + by + 1 else current + by
        jumpTo(target.coerceIn(0, count - 1), 0, exo.playWhenReady)
    }

    fun skipChapter(by: Int) {
        val document = mutableOpen.value ?: return
        val index = mutableState.value.sentenceIndex
        val chapter = document.plan.chapterOf(index)
        val atStart = index == document.plan.firstOfChapter(chapter)
        val target = if (by < 0 && !atStart) chapter else chapter + by
        if (target > document.content.chapters.lastIndex) return
        seekToChapter(target.coerceAtLeast(0))
    }

    fun seekToChapter(chapter: Int, play: Boolean = exo.playWhenReady) {
        val index = mutableOpen.value?.plan?.firstOfChapter(chapter) ?: return
        if (index >= 0) jumpTo(index, 0, play)
    }

    fun seekToOffset(offset: Int, play: Boolean = exo.playWhenReady) {
        val document = mutableOpen.value ?: return
        val index = document.plan.indexOfOffset(offset)
        if (index < 0) return
        val sentence = document.plan.units[index].sentence
        val word = clips[sentence.id]?.timings?.words?.lastOrNull { it.start <= offset }
        jumpTo(index, if (offset > sentence.start && word != null) word.startMs else 0, play)
    }

    fun seekToMs(positionMs: Long, play: Boolean = exo.playWhenReady) {
        val document = mutableOpen.value ?: return
        val (index, within) = document.timeline.locate(positionMs)
        jumpTo(index, if (document.timeline.isMeasured(index)) within else 0, play)
    }

    fun setSleep(timer: SleepTimer?) {
        sleepJob?.cancel()
        exo.volume = 1f
        exo.pauseAtEndOfMediaItems = false
        mutableState.update { it.copy(sleep = timer) }
        when (timer) {
            is SleepTimer.Countdown -> sleepJob = scope.launch {
                var remaining = timer.remainingMs
                while (remaining > 0) {
                    delay(1_000)
                    remaining -= 1_000
                    exo.volume = (remaining / FADE_MS.toFloat()).coerceIn(0f, 1f)
                    mutableState.update { it.copy(sleep = SleepTimer.Countdown(remaining)) }
                }
                pause()
                exo.volume = 1f
                mutableState.update { it.copy(sleep = null) }
            }
            SleepTimer.EndOfChapter -> updateChapterStop()
            null -> Unit
        }
    }

    private fun jumpTo(index: Int, positionMs: Long, play: Boolean) {
        val document = mutableOpen.value ?: return
        if (index !in document.plan.units.indices) return
        generation++
        exo.setMediaItems(items(index, minOf(index + WINDOW, document.plan.units.size)), 0, positionMs)
        exo.prepare()
        mutableState.update { it.copy(finished = false, problem = null) }
        showSentence(index)
        if (play) {
            connectSession()
            exo.play()
        }
        savePosition()
    }

    private fun items(from: Int, to: Int): List<MediaItem> = (from until to).map { index ->
        MediaItem.Builder().setMediaId(index.toString()).setUri(Uri.parse("narration://sentence/$generation/$index")).build()
    }

    // endregion

    // region Rendering

    private suspend fun renderForPlayer(address: Uri): CachedClip {
        val (stamp, index) = address.pathSegments.map { it.toInt() }
        val document = mutableOpen.value
        if (document == null || stamp != generation) throw CancellationException("Superseded")
        foreground.incrementAndGet()
        try {
            return render(document, index)
        } finally {
            foreground.decrementAndGet()
        }
    }

    private suspend fun render(document: OpenDocument, index: Int): CachedClip {
        val utterance = document.plan.utterance(index)
        val clip = renderer.render(utterance, document.content.text, settings.settings.value.prosody)
        if (mutableOpen.value === document) {
            clips[utterance.sentence.id] = clip
            withContext(Dispatchers.Main) { document.timeline.record(index, clip.timings.durationMs) }
        }
        return clip
    }

    /** Renders ahead so a chapter or the whole document plays with no engine and no network. */
    fun prepareOffline(chapter: Int?) {
        val document = mutableOpen.value ?: return
        val targets = document.plan.units.indices.filter { chapter == null || document.plan.chapterOf(it) == chapter }
        val label = if (chapter == null) "document" else "chapter"
        prepareJob?.cancel()
        prepareJob = scope.launch {
            try {
                targets.forEachIndexed { done, index ->
                    mutablePreparation.value = PreparationProgress(done, targets.size, label)
                    while (foreground.get() > 0) delay(60)
                    render(document, index)
                }
                mutablePreparation.value = PreparationProgress(targets.size, targets.size, label)
                delay(2_500)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(problem = failure.message) }
            } finally {
                mutablePreparation.value = null
            }
        }
    }

    fun cancelPreparation() {
        prepareJob?.cancel()
    }

    suspend fun clip(index: Int): CachedClip = render(checkNotNull(mutableOpen.value) { "Open a document first." }, index)

    // endregion

    // region Progress

    private fun showSentence(index: Int) {
        val document = mutableOpen.value ?: return
        val unit = document.plan.units[index]
        mutableSentence.value = unit.sentence
        mutableWord.value = null
        val clip = clips[unit.sentence.id]
        mutableState.update {
            it.copy(
                sentenceIndex = index, chapterIndex = unit.block.chapter, elapsedMs = document.timeline.startOf(index), totalMs = document.timeline.totalMs,
                standIn = clip?.timings?.fallbackReason,
            )
        }
        updateChapterStop()
        onChanged()
    }

    private fun updateChapterStop() {
        val document = mutableOpen.value ?: return
        val index = mutableState.value.sentenceIndex
        exo.pauseAtEndOfMediaItems = mutableState.value.sleep == SleepTimer.EndOfChapter && document.plan.chapterOf(index) != document.plan.units.getOrNull(index + 1)?.block?.chapter
    }

    private fun tick() {
        val document = mutableOpen.value ?: return
        val index = mutableState.value.sentenceIndex
        val sentence = document.plan.units.getOrNull(index)?.sentence ?: return
        val position = exo.currentPosition
        val clip = clips[sentence.id]
        if (clip != null) mutableWord.value = clip.timings.words.getOrNull(DocumentTimeline.wordAt(clip.timings.words, position))
        mutableState.update {
            it.copy(elapsedMs = document.timeline.startOf(index) + position, totalMs = document.timeline.totalMs, standIn = clip?.timings?.fallbackReason)
        }
    }

    private fun savePosition() {
        val document = mutableOpen.value ?: return
        val now = mutableState.value
        val sentence = document.plan.units.getOrNull(now.sentenceIndex)?.sentence ?: return
        val progress = if (now.finished) 1f else (now.sentenceIndex.toFloat() / document.plan.units.size.coerceAtLeast(1))
        library.update(document.id) {
            it.copy(playback = PlaybackState(document.id, sentence.id, mutableWord.value?.start ?: sentence.start, exo.currentPosition.coerceAtLeast(0), now.speed, progress, System.currentTimeMillis()))
        }
    }

    private fun connectSession() {
        if (session == null) session = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
    }

    fun releaseSession() {
        session?.let(MediaController::releaseFuture)
        session = null
    }

    private inner class Events : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ticker?.cancel()
            if (isPlaying) ticker = scope.launch {
                while (isActive) {
                    tick()
                    delay(TICK_MS)
                }
            }
            publish()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) finishDocument()
            publish()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                exo.pauseAtEndOfMediaItems = false
                mutableState.update { it.copy(sleep = null) }
                val next = mutableState.value.sentenceIndex + 1
                if (next < mutableState.value.sentenceCount) jumpTo(next, 0, false)
            }
            publish()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val index = mediaItem?.mediaId?.toIntOrNull() ?: return
            showSentence(index)
            savePosition()
            if (exo.currentMediaItemIndex > 30) exo.removeMediaItems(0, exo.currentMediaItemIndex - 2)
            val count = mutableState.value.sentenceCount
            val last = exo.getMediaItemAt(exo.mediaItemCount - 1).mediaId.toInt()
            if (last - index < WINDOW / 2 && last < count - 1) exo.addMediaItems(items(last + 1, minOf(last + 1 + WINDOW, count)))
        }

        override fun onPlayerError(error: PlaybackException) {
            val reason = generateSequence<Throwable>(error) { it.cause }.last().message
            mutableState.update { it.copy(problem = reason ?: "Playback stopped.") }
            publish()
        }

        private fun publish() {
            mutableState.update {
                it.copy(playing = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playerError == null, waiting = exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
            }
            onChanged()
        }
    }

    private fun finishDocument() {
        val finished = mutableOpen.value ?: return
        exo.pause()
        mutableState.update { it.copy(finished = true, elapsedMs = it.totalMs, sleep = it.sleep.takeIf { timer -> timer is SleepTimer.Countdown }) }
        savePosition()
        val queue = library.queue.value
        val next = queue.documentIds.getOrNull(queue.documentIds.indexOf(finished.id) + 1)
        if (queue.autoAdvance && finished.id in queue.documentIds && next != null) open(next, play = true)
    }

    // endregion

    companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
        private const val WINDOW = 60
        private const val TICK_MS = 24L
        private const val FADE_MS = 10_000L
    }
}
