package ai.sourcereader.app.playback

import ai.sourcereader.app.SourceReaderApplication
import ai.sourcereader.app.audio.Wav
import ai.sourcereader.app.data.Http
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.speech.DialogueAttributor
import ai.sourcereader.app.speech.NarrationPlan
import ai.sourcereader.app.voice.AutoCast
import ai.sourcereader.app.voice.SignatureVoices
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/**
 * Renders the welcome story with the bundled neural voices. Needs the desktop build of the speech
 * runtime, so it runs only when REAL_VOICE_LIB points at that folder; REAL_VOICE_OUT keeps the audio
 * and timings for tools/check_alignment.py.
 */
@RunWith(RobolectricTestRunner::class)
class RealVoiceTest {
    @Test
    fun theStoryIsSpokenByItsWholeCastWithTimings() = run(null)

    @Test
    fun muiAndKayReadTheStoryAsADuet() = run(SignatureVoices.MUI)

    @Test
    fun kayNarratesTheStory() = run(SignatureVoices.KAY)

    private fun run(duet: String?) {
        val library = System.getenv("REAL_VOICE_LIB")
        assumeTrue(library != null)
        System.load("$library/libonnxruntime.so")
        // The app shares the main looper, so rendering happens elsewhere while this thread keeps it turning.
        val work = CoroutineScope(Dispatchers.Default).async { render(duet) }
        while (!work.isCompleted) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        runBlocking { work.await() }
    }

    private suspend fun render(duet: String?) {
        val graph = ApplicationProvider.getApplicationContext<SourceReaderApplication>().graph
        val out = File((System.getenv("REAL_VOICE_OUT") ?: "build/real-voice") + if (duet == SignatureVoices.KAY) "-kay" else if (duet != null) "-duet" else "").apply { mkdirs() }
        val record = graph.library.records.first { it.isNotEmpty() }.single()
        graph.router.catalog.first { it.isNotEmpty() }
        val content = graph.library.content(record.id)
        val attribution = DialogueAttributor.attribute(content)
        val settings = ReaderSettings()
        val cast = if (duet != null) AutoCast.duet(attribution.characters, duet) else AutoCast.assign(attribution.characters, emptyList(), settings.narratorId, graph.router.catalog.value)
        val plan = NarrationPlan(content, record.copy(narratorId = duet ?: record.narratorId, characters = cast, readFootnotes = true), settings, attribution)
        val renderer = NarrationRenderer(graph.router, graph.cache)
        val started = System.nanoTime()
        var audioMs = 0L
        val lines = plan.units.indices.map { index ->
            val clip = renderer.render(plan.utterance(index), content.text, settings.prosody)
            assertNull(clip.timings.fallbackReason)
            assertTrue(clip.timings.words.isNotEmpty())
            assertTrue(clip.timings.words.zipWithNext().all { (a, b) -> b.startMs >= a.startMs && b.start >= a.end })
            audioMs += clip.timings.durationMs
            clip.file.copyTo(File(out, "%03d.wav".format(index)), overwrite = true)
            val words = clip.timings.words.joinToString(",") { "[${Http.json.encodeToString(kotlinx.serialization.serializer<String>(), content.text.substring(it.start, it.end))},${it.startMs},${it.endMs}]" }
            "{\"speaker\":\"${plan.speakerOf(plan.units[index].sentence)}\",\"voices\":\"${plan.utterance(index).spans.joinToString(" + ") { graph.router.find(it.voiceId)!!.name }}\",\"words\":[$words]}"
        }
        if (duet != null) assertTrue(plan.units.indices.all { i -> plan.utterance(i).spans.all { it.voiceId in SignatureVoices.ids } })
        File(out, "timings.jsonl").writeText(lines.joinToString("\n"))
        println("Rendered ${audioMs / 1000}s of speech in ${(System.nanoTime() - started) / 1_000_000_000}s")
        ApplicationProvider.getApplicationContext<SourceReaderApplication>().filesDir.resolve("audio").copyRecursively(File(out, "cache"), overwrite = true)
        assertTrue(Wav.read(File(out, "000.wav").readBytes()).durationMs > 500)
    }
}
