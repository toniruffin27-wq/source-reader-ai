package ai.sourcereader.app.playback

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.WordSpan
import ai.sourcereader.app.data.AudioCache
import ai.sourcereader.app.model.MarkKind
import ai.sourcereader.app.model.ProsodyMark
import ai.sourcereader.app.model.ProsodySettings
import ai.sourcereader.app.model.Sentence
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.speech.MappedText
import ai.sourcereader.app.speech.SpokenSpan
import ai.sourcereader.app.speech.Utterance
import ai.sourcereader.app.voice.SpeechRequest
import ai.sourcereader.app.voice.SpeechResult
import ai.sourcereader.app.voice.VoiceProvider
import ai.sourcereader.app.voice.VoiceRouter
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaybackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val rate = NarrationRenderer.RATE

    private fun tone(ms: Int) = Pcm(FloatArray(rate * ms / 1000) { (sin(2 * PI * 180 * it / rate) * 0.4).toFloat() }, rate)

    @Test
    fun scrubbingAtThreeAndFourTimesNeverGoesBackwardsOrSkipsASentence() {
        val timeline = DocumentTimeline(LongArray(400) { 1_200L + it % 7 * 450 })
        for (speed in listOf(3f, 4f)) {
            var clock = 0f
            var previous = 0
            val seen = mutableSetOf<Int>()
            while (clock < timeline.totalMs) {
                val (index, within) = timeline.locate(clock.toLong())
                assertTrue("speed $speed: $previous -> $index", index == previous || index == previous + 1)
                assertTrue(within in 0..timeline.durationOf(index))
                seen += index
                previous = index
                clock += 24 * speed
            }
            assertEquals(400, seen.size)
        }
    }

    @Test
    fun wordsAdvanceInOrderAtFourTimesSpeed() {
        val words = List(12) { WordSpan(it * 5, it * 5 + 4, it * 260L, it * 260L + 200) }
        val shown = generateSequence(0f) { it + 24 * 4f }.takeWhile { it < 3_120 }.map { DocumentTimeline.wordAt(words, it.toLong()) }.toList()
        assertEquals((0..11).toList(), shown.distinct())
        assertTrue(shown.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun wildScrubbingStaysInsideTheDocument() {
        val timeline = DocumentTimeline(longArrayOf(1_000, 2_000, 3_000))
        assertEquals(0 to 0L, timeline.locate(-50_000))
        assertEquals(2, timeline.locate(Long.MAX_VALUE).first)
        assertEquals(1 to 500L, timeline.locate(1_500))
        assertEquals(0 to 0L, DocumentTimeline(LongArray(0)).locate(10))
    }

    @Test
    fun measuredSentencesCorrectTheEstimatesForTheRest() {
        val timeline = DocumentTimeline(LongArray(10) { 1_000 })
        repeat(5) { timeline.record(it, 1_500) }
        assertEquals(15_000, timeline.totalMs)
        assertEquals(7_500, timeline.startOf(5))
    }

    @Test
    fun marksReshapeOnlyTheWordsTheyCover() {
        val words = listOf(WordSpan(0, 4, 0, 500), WordSpan(5, 9, 500, 1_000), WordSpan(10, 14, 1_000, 1_500))
        val marks = listOf(ProsodyMark(kind = MarkKind.PAUSE, start = 5, end = 5, value = 600f), ProsodyMark(kind = MarkKind.RATE, start = 10, end = 14, value = 0.5f))
        val (pcm, timed) = NarrationRenderer.applyMarks(tone(1_500), words, marks, 0.5f)
        assertEquals(500f, (timed[0].endMs - timed[0].startMs).toFloat(), 5f)
        assertEquals(1_100f, timed[1].startMs.toFloat(), 10f)
        assertEquals(1_000f, (timed[2].endMs - timed[2].startMs).toFloat(), 70f)
        assertEquals(2_600f, pcm.durationMs.toFloat(), 80f)
    }

    @Test
    fun longSentencesSplitAtClausesWithoutLosingWords() {
        val source = "When the last of the lamps had been lit, and the harbour lay quiet under them, the keeper walked back along the wall, counting his steps as he always did, because the number was never quite the same, and because he liked to be surprised; then he put out his own lamp and slept."
        val parts = NarrationRenderer.split(MappedText.of(source, 0, source.length))
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.text.length <= 240 })
        assertEquals(source.filterNot { it.isWhitespace() }, parts.joinToString("") { it.text }.filterNot { it.isWhitespace() })
        parts.forEach { part -> part.text.indices.forEach { assertEquals(part.text[it], source[part.origin[it]]) } }
    }

    private class FakeVoices(private val audio: (String) -> Pcm) : VoiceProvider {
        val requests = mutableListOf<SpeechRequest>()
        override val id = "fake"
        override val label = "Fake"
        override val offline = true
        override suspend fun catalog() = listOf("a", "b").map { VoiceProfile("fake:$it", id, it, "en") }
        override suspend fun synthesize(request: SpeechRequest): SpeechResult {
            requests += request
            return SpeechResult(audio(request.text))
        }
    }

    @Test
    fun renderingMixesVoicesAlignsWordsAndCaches() = runBlocking {
        val provider = FakeVoices { tone(it.length * 60) }
        val router = VoiceRouter(listOf(provider)).apply { refresh() }
        val renderer = NarrationRenderer(router, AudioCache(folder.newFolder()) { 10_000_000 })
        val source = "Intro. \"Hello there,\" said Mira."
        val quote = 8..19
        val sentence = Sentence("s", 7, source.length)
        val utterance = Utterance(
            sentence,
            listOf(SpokenSpan(MappedText.of(source, quote.first, quote.last + 1), "fake:a", "Mira"), SpokenSpan(MappedText.of(source, 22, source.length), "fake:b", "Narrator")), emptyList(), 0, 400,
        )
        val clip = renderer.render(utterance, source, ProsodySettings())
        assertEquals(listOf("fake:a", "fake:b"), provider.requests.map { it.voice.id })
        assertEquals(listOf("Hello", "there", "said", "Mira"), clip.timings.words.map { source.substring(it.start, it.end) })
        assertTrue(clip.timings.durationMs >= clip.timings.words.last().endMs + 350)
        renderer.render(utterance, source, ProsodySettings())
        assertEquals(2, provider.requests.size)

        // The same sentence later in another document reuses the audio with shifted offsets.
        val moved = "Something else. $source"
        val by = moved.length - source.length
        fun MappedText.shift() = MappedText(text, origin.map { it + by }.toIntArray())
        val again = renderer.render(utterance.copy(sentence = Sentence("t", 7 + by, moved.length), spans = utterance.spans.map { it.copy(text = it.text.shift()) }), moved, ProsodySettings())
        assertEquals(2, provider.requests.size)
        assertEquals("Mira", moved.substring(again.timings.words.last().start, again.timings.words.last().end))
    }

    @Test
    fun cacheForgetsTheLeastRecentlyPlayed() {
        val cache = AudioCache(folder.newFolder()) { 150_000 }
        val timings = ai.sourcereader.app.data.ClipTimings(1_000, emptyList())
        cache.store("one", tone(1_000), timings)
        Thread.sleep(20)
        cache.store("two", tone(1_000), timings)
        Thread.sleep(20)
        cache.find("one")
        Thread.sleep(20)
        cache.store("three", tone(1_000), timings)
        cache.store("four", tone(1_000), timings)
        assertTrue(!cache.contains("two"))
        assertTrue(cache.contains("four"))
    }
}
