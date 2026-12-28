package ai.sourcereader.app.audio

import ai.sourcereader.app.model.VoiceTone
import ai.sourcereader.app.speech.MappedText
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTest {
    private val rate = Dsp.STUDIO_RATE

    private fun tone(ms: Int, hz: Double = 200.0, level: Float = 0.4f) = Pcm(FloatArray(rate * ms / 1000) { (sin(2 * PI * hz * it / rate) * level).toFloat() }, rate)

    private fun crossings(pcm: Pcm) = pcm.samples.toList().zipWithNext().count { (a, b) -> a <= 0 && b > 0 } * 1000.0 / pcm.durationMs

    @Test
    fun speedsFromQuarterToFourTimesKeepPitch() {
        for (speed in listOf(0.25f, 0.5f, 1.5f, 3f, 4f)) {
            val result = Dsp.stretch(tone(2_000), speed)
            assertEquals("duration at $speed", 2_000 / speed, result.durationMs.toFloat(), 2_000 / speed * 0.06f + 30)
            assertEquals("pitch at $speed", 200.0, crossings(result), 12.0)
        }
    }

    @Test
    fun pitchShiftKeepsDuration() {
        val result = Dsp.stretch(tone(1_500), 1f, 4f)
        assertEquals(1_500f, result.durationMs.toFloat(), 60f)
        assertEquals(200 * Math.pow(2.0, 4 / 12.0), crossings(result), 14.0)
    }

    @Test
    fun wavSurvivesARoundTripAndStreamingHeaders() {
        val original = tone(120)
        val bytes = java.io.ByteArrayOutputStream().also { Wav.write(it, original) }.toByteArray()
        assertArrayEquals(original.samples, Wav.read(bytes).samples, 0.0002f)
        for (i in 40..43) bytes[i] = 0xFF.toByte()
        assertEquals(original.samples.size, Wav.read(bytes).samples.size)
    }

    @Test
    fun loudnessIsMatchedWithoutClipping() {
        val quiet = Dsp.level(tone(600, level = 0.03f))
        val loud = Dsp.level(tone(600, level = 0.9f))
        assertEquals(quiet.samples.peak(), loud.samples.peak(), 0.02f)
        assertTrue(Dsp.limit(tone(50, level = 3f)).samples.peak() <= 1f)
    }

    @Test
    fun designedToneIsAudibleAndStable() {
        val dry = tone(500)
        val wet = Dsp.colour(dry, VoiceTone(room = 0.9f, warmth = 0.8f, brightness = -0.5f, intimacy = 0.6f))
        assertTrue(wet.durationMs > dry.durationMs)
        assertTrue(wet.samples.all { it.isFinite() && abs(it) <= 1f })
        assertTrue(Dsp.colour(dry, VoiceTone()) === dry)
    }

    /** Speech-shaped audio: each word is a burst, with silences only where the reader pauses. */
    private fun voice(vararg parts: Pair<Int, Int>): Pcm = Pcm.concat(parts.flatMap { (speech, silence) -> listOf(tone(speech), Pcm.silence(silence, rate)) }, rate)

    @Test
    fun pausesAnchorWordsWhenTheEngineGivesNoTimings() {
        val text = "Wait here, said the keeper. Do not move."
        val pcm = voice(500 to 300, 900 to 450, 800 to 0)
        val words = TimestampAligner.align(MappedText.of(text, 0, text.length), text, pcm)
        assertEquals(listOf("Wait", "here", "said", "the", "keeper", "Do", "not", "move"), words.map { text.substring(it.start, it.end) })
        assertEquals(800f, words[2].startMs.toFloat(), 30f)
        assertEquals(2_150f, words[5].startMs.toFloat(), 30f)
        assertTrue(words.zipWithNext().all { (a, b) -> b.startMs >= a.endMs - 1 })
    }

    @Test
    fun engineTimingsAreUsedExactly() {
        val text = "Gold reader"
        val words = TimestampAligner.align(MappedText.of(text, 0, text.length), text, tone(1_000), listOf(SpokenTiming(0, 4, 50, 300), SpokenTiming(5, 11, 340, 900)))
        assertEquals(WordSpan(0, 4, 50, 300), words[0])
        assertEquals(WordSpan(5, 11, 340, 900), words[1])
    }

    @Test
    fun aRespelledWordLightsUpTheWordOnThePage() {
        val source = "Read arXiv daily."
        val spoken = MappedText.of(source, 0, source.length).replace(Regex("arXiv")) { "the archive site" }
        val words = TimestampAligner.align(spoken, source, tone(1_600))
        assertEquals(listOf("Read", "arXiv", "daily"), words.map { source.substring(it.start, it.end) })
        assertTrue(words[1].endMs - words[1].startMs > words[0].endMs - words[0].startMs)
    }
}
