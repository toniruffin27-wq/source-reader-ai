package ai.sourcereader.app.playback

import ai.sourcereader.app.audio.Dsp
import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.TimestampAligner
import ai.sourcereader.app.audio.WordSpan
import ai.sourcereader.app.data.AudioCache
import ai.sourcereader.app.data.CachedClip
import ai.sourcereader.app.data.ClipTimings
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.ProsodySettings
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone
import ai.sourcereader.app.speech.MappedText
import ai.sourcereader.app.speech.Utterance
import ai.sourcereader.app.voice.VoiceRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Turns one utterance into one finished, cached clip with word timings. */
class NarrationRenderer(private val router: VoiceRouter, private val cache: AudioCache) {
    fun key(utterance: Utterance, prosody: ProsodySettings): String = AudioCache.key(
        VERSION,
        utterance.spans.map { span -> router.find(span.voiceId).let { "${span.voiceId}|${it?.baseVoiceId}|${it?.tone}|${span.text.text}" } },
        utterance.marks.map { "${it.kind}${it.start - utterance.sentence.start}-${it.end - utterance.sentence.start}=${it.value}" },
        utterance.leadPauseMs, utterance.tailPauseMs,
        prosody.emphasis, prosody.normalizeCadence, prosody.softenBreaths, prosody.levelLoudness,
    )

    fun isCached(utterance: Utterance, prosody: ProsodySettings) = cache.contains(key(utterance, prosody))

    suspend fun render(utterance: Utterance, source: String, prosody: ProsodySettings): CachedClip = withContext(Dispatchers.Default) {
        val key = key(utterance, prosody)
        val origin = utterance.sentence.start
        cache.find(key)?.let { return@withContext it.shifted(origin) }

        val parts = mutableListOf(Pcm.silence(utterance.leadPauseMs, RATE))
        val words = mutableListOf<WordSpan>()
        var clock = utterance.leadPauseMs.toLong()
        var fallback: String? = null
        var pauseScale = 1f
        fun append(pcm: Pcm, spans: List<WordSpan> = emptyList()) {
            words += spans.map { it.copy(start = it.start - origin, end = it.end - origin, startMs = it.startMs + clock, endMs = it.endMs + clock) }
            parts += pcm
            clock += pcm.durationMs
        }

        utterance.spans.forEachIndexed { index, span ->
            val requested = router.find(span.voiceId)
            if (index > 0) append(Pcm.silence(VOICE_CHANGE_MS, RATE))
            split(span.text).forEachIndexed { part, text ->
                if (part > 0) append(Pcm.silence(CLAUSE_MS, RATE))
                val routed = router.synthesize(text.text, span.voiceId, rate(requested, prosody))
                if (routed.fallbackReason != null) fallback = routed.fallbackReason
                val tone = routed.voice.tone
                pauseScale = tone.pauseScale
                val dry = condition(routed.result.pcm, prosody, trim = routed.result.timings.isEmpty())
                val aligned = TimestampAligner.align(text, source, dry, routed.result.timings)
                val (shaped, timings) = applyMarks(dry, aligned, utterance.marks, prosody.emphasis, isFirst = index == 0 && part == 0, isLast = index == utterance.spans.lastIndex && text.origin.last() == span.text.origin.last())
                append(Dsp.colour(shaped, tone), timings)
            }
        }
        append(Pcm.silence((utterance.tailPauseMs * pauseScale).toInt(), RATE))
        val pcm = Pcm.concat(parts, RATE)
        // A stand-in voice is stored under its own key so the chosen voice is tried again next time.
        cache.store(if (fallback == null) key else "$key-standin", pcm, ClipTimings(pcm.durationMs, words, utterance.spans.firstOrNull()?.voiceId.orEmpty(), fallback)).shifted(origin)
    }

    /** A short sample for voices that have no packaged audition clip. */
    suspend fun audition(voice: VoiceProfile, text: String, prosody: ProsodySettings, tone: VoiceTone = voice.tone): java.io.File = withContext(Dispatchers.Default) {
        val key = AudioCache.key("audition", VERSION, voice.baseVoiceId ?: voice.id, tone, text)
        cache.find(key)?.let { return@withContext it.file }
        val rate = tone.rate * cadence(router.base(voice), prosody)
        val routed = router.synthesize(text, voice.baseVoiceId ?: voice.id, rate)
        if (routed.fallbackReason != null) throw ai.sourcereader.app.voice.VoiceUnavailable(routed.fallbackReason)
        val pcm = Dsp.colour(condition(routed.result.pcm, prosody, trim = true), tone)
        cache.store(key, pcm, ClipTimings(pcm.durationMs, emptyList(), voice.id)).file
    }

    private fun condition(raw: Pcm, prosody: ProsodySettings, trim: Boolean): Pcm {
        var pcm = Dsp.resample(raw, RATE)
        if (trim) pcm = Dsp.trimSilence(pcm)
        if (prosody.softenBreaths) pcm = Dsp.softenBreaths(pcm)
        return if (prosody.levelLoudness) Dsp.level(pcm) else Dsp.limit(pcm)
    }

    private fun rate(voice: VoiceProfile?, prosody: ProsodySettings): Float =
        if (voice == null) 1f else voice.tone.rate * cadence(router.base(voice), prosody)

    /** Voices are trained at very different speeds; this brings a mixed cast to a common pace. */
    private fun cadence(voice: VoiceProfile, prosody: ProsodySettings): Float =
        if (!prosody.normalizeCadence) 1f else (TARGET_WPM / voice.wordsPerMinute.coerceIn(90, 240)).coerceIn(0.82f, 1.35f)

    private fun CachedClip.shifted(by: Int) = CachedClip(file, timings.copy(words = timings.words.map { it.copy(start = it.start + by, end = it.end + by) }))

    companion object {
        private const val VERSION = 4
        const val RATE = Dsp.STUDIO_RATE
        private const val TARGET_WPM = 165f
        private const val VOICE_CHANGE_MS = 110
        private const val CLAUSE_MS = 130
        private const val MAX_CHARS = 240

        /** Long sentences are rendered clause by clause; small models lose their way past a few lines. */
        internal fun split(text: MappedText): List<MappedText> {
            val result = mutableListOf<MappedText>()
            var rest = text
            while (rest.text.length > MAX_CHARS) {
                val window = rest.text.substring(0, MAX_CHARS)
                val cut = listOf(Regex("[;:.!?]\\s"), Regex(",\\s"), Regex("\\s(?=(?:and|but|or|which|that|because|while|when|where|with|who)\\s)"), Regex("\\s"))
                    .firstNotNullOfOrNull { pattern -> pattern.findAll(window).lastOrNull { it.range.last > MAX_CHARS / 3 }?.range?.last?.plus(1) } ?: MAX_CHARS
                result += rest.slice(0, cut).trim()
                rest = rest.slice(cut, rest.text.length).trim()
            }
            if (!rest.isBlank()) result += rest
            return result
        }

        private data class Shape(val rate: Float, val pitch: Float, val gain: Float)

        /** Applies emphasis, rate, pitch, volume and pauses to the exact words they were attached to. */
        internal fun applyMarks(pcm: Pcm, words: List<WordSpan>, marks: List<ProsodyMark>, emphasis: Float, isFirst: Boolean = true, isLast: Boolean = true): Pair<Pcm, List<WordSpan>> {
            if (marks.isEmpty() || words.isEmpty()) return pcm to words
            fun shape(word: WordSpan): Shape {
                var rate = 1f
                var pitch = 0f
                var gain = 0f
                for (mark in marks) {
                    if (mark.end <= word.start || mark.start >= word.end) continue
                    when (mark.kind) {
                        MarkKind.EMPHASIS -> {
                            val amount = mark.value * (0.5f + emphasis)
                            rate *= 1f - 0.16f * amount
                            pitch += 1.1f * amount
                            gain += 3f * amount
                        }
                        MarkKind.RATE -> rate *= mark.value
                        MarkKind.PITCH -> pitch += mark.value
                        MarkKind.VOLUME -> gain += mark.value
                        else -> Unit
                    }
                }
                return Shape(rate, pitch, gain)
            }
            fun pauseAt(from: Int, to: Int) = marks.filter { it.kind == MarkKind.PAUSE && it.start in from until to }.sumOf { it.value.toDouble() }.toInt()

            val parts = mutableListOf<Pcm>()
            val timed = mutableListOf<WordSpan>()
            var clock = 0L
            var i = 0
            var cut = 0L
            while (i < words.size) {
                val current = shape(words[i])
                val before = pauseAt(if (i == 0) (if (isFirst) 0 else words[0].start) else words[i - 1].start + 1, words[i].start + 1)
                if (before > 0) {
                    parts += Pcm.silence(before, pcm.rate)
                    clock += before
                }
                var j = i + 1
                while (j < words.size && shape(words[j]) == current && pauseAt(words[j - 1].start + 1, words[j].start + 1) == 0) j++
                val end = if (j == words.size) pcm.durationMs else (words[j - 1].endMs + words[j].startMs) / 2
                var piece = pcm.slice(pcm.msToIndex(cut), if (j == words.size) pcm.samples.size else pcm.msToIndex(end))
                val before0 = piece.durationMs.coerceAtLeast(1)
                piece = Dsp.stretch(piece, current.rate, current.pitch)
                if (current.gain != 0f) piece = Dsp.limit(Dsp.gain(piece, current.gain))
                if (j < words.size || i > 0) piece = Dsp.fadeEdges(piece, 4)
                val scale = piece.durationMs.toFloat() / before0
                for (k in i until j) {
                    timed += words[k].copy(startMs = clock + ((words[k].startMs - cut) * scale).toLong().coerceAtLeast(0), endMs = clock + ((words[k].endMs - cut) * scale).toLong().coerceAtLeast(0))
                }
                parts += piece
                clock += piece.durationMs
                cut = end
                i = j
            }
            val trailing = if (isLast) pauseAt(words.last().start + 1, Int.MAX_VALUE) else 0
            if (trailing > 0) parts += Pcm.silence(trailing, pcm.rate)
            return Pcm.concat(parts, pcm.rate) to timed
        }
    }
}
