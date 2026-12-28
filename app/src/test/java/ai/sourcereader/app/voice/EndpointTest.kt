package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.Wav
import ai.sourcereader.app.clean.CleanResult
import ai.sourcereader.app.clean.CleanupModelClient
import ai.sourcereader.app.clean.RawBlock
import ai.sourcereader.app.model.BlockKind
import ai.sourcereader.app.model.CleaningReport
import ai.sourcereader.app.model.CleanupModel
import ai.sourcereader.app.model.EndpointProtocol
import ai.sourcereader.app.model.RemovalReason
import ai.sourcereader.app.model.SpeechEndpoint
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Talks to a real local HTTP server, the way the app talks to one on the home network. */
class EndpointTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val routes = mutableMapOf<String, MockResponse>()
    private val requests = mutableListOf<Triple<String, String, String?>>()
    private val base get() = "http://127.0.0.1:${server.port}"
    private val audio = ByteArrayOutputStream().also { Wav.write(it, Pcm(FloatArray(2_400) { 0.2f }, 24_000)) }.toByteArray()

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += Triple(request.path.orEmpty(), request.body.readUtf8(), request.getHeader("Authorization"))
                return routes[request.path] ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private fun route(path: String, status: Int = 200, reply: () -> ByteArray) {
        routes[path] = MockResponse().setResponseCode(status).setBody(Buffer().write(reply()))
    }

    private fun provider(protocol: EndpointProtocol, token: String = "") =
        EndpointVoiceProvider(SpeechEndpoint("home", "Study", "$base/v1/", protocol, token), folder.root, QuotaGuard(60, 0))

    @Test
    fun speechServersListVoicesAndSpeak() = runBlocking {
        route("/v1/audio/voices") { """{"voices":["af_sky",{"id":"bm_lewis","name":"Lewis","accent":"British"}]}""".toByteArray() }
        route("/v1/audio/speech") { audio }
        val study = provider(EndpointProtocol.SPEECH_API, "secret")
        val voices = study.catalog()
        assertEquals(listOf("Af sky", "Lewis"), voices.map { it.name })
        assertEquals("British", voices[1].accent)
        val result = study.synthesize(SpeechRequest("Good evening.", voices[1], 1.1f))
        assertEquals(100, result.pcm.durationMs)
        val (_, body, token) = requests.last()
        assertTrue(body.contains("\"voice\":\"bm_lewis\"") && body.contains("\"input\":\"Good evening.\""))
        assertEquals("Bearer secret", token)
    }

    @Test
    fun theBridgeAddsPresetsAndTimings() = runBlocking {
        route("/api/voices") { """{"voices":[{"voice_id":"ada","name":"Ada","labels":{"timbre":"Warm"}}],"presets":[{"id":"calm","name":"Calm"}]}""".toByteArray() }
        route("/api/tts") { """{"audio_base64":"${Base64.getEncoder().encodeToString(audio)}","alignment":{"character_start_times_seconds":[0,0.05],"character_end_times_seconds":[0.05,0.1]}}""".toByteArray() }
        val bridge = provider(EndpointProtocol.READER_BRIDGE)
        val voices = bridge.catalog()
        assertEquals(listOf("Calm", "Ada"), voices.map { it.name })
        assertEquals(50L, bridge.synthesize(SpeechRequest("Hi", voices[0])).timings[1].startMs)
        assertTrue(requests.last().second.contains("\"presetId\":\"calm\""))
    }

    @Test
    fun failuresExplainThemselves() {
        route("/v1/audio/voices", 401) { ByteArray(0) }
        val failure = assertThrows(Exception::class.java) { runBlocking { provider(EndpointProtocol.SPEECH_API).catalog() } }
        assertTrue(failure.message!!.contains("refused access"))
    }

    private val blocks = listOf("The lamp glowed all night.", "HARBOUR DAILY", "Nobody saw it.", "p. 7 of the evening edition").map { RawBlock(BlockKind.PARAGRAPH, it) }

    private fun refine(reply: String): CleanResult {
        route("/v1/chat/completions") { """{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(reply)}}}]}""".toByteArray() }
        return runBlocking { CleanupModelClient(CleanupModel(true, base, "small")).refine(CleanResult(blocks, CleaningReport())) }
    }

    @Test
    fun theCleanupModelCanPointButNotWrite() {
        val refined = refine("Blocks 1 and 3 are furniture: [1, 3]")
        assertEquals(listOf("The lamp glowed all night.", "Nobody saw it."), refined.blocks.map { it.text })
        assertEquals(listOf(RemovalReason.MODEL_FLAGGED), refined.report.removed.map { it.reason }.distinct())
    }

    @Test
    fun aCleanupModelThatCondemnsEverythingIsIgnored() {
        assertEquals(blocks, refine("[0,1,2,3]").blocks)
    }
}
