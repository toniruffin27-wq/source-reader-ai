package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.model.CharacterMapping
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {
    private class Module(override val id: String, override val offline: Boolean, private val voices: List<VoiceProfile>) : VoiceProvider {
        override val label = id
        var failing = false
        var calls = 0
        override suspend fun catalog() = voices
        override suspend fun synthesize(request: SpeechRequest): SpeechResult {
            calls++
            if (failing) throw VoiceUnavailable("$id is down")
            return SpeechResult(Pcm(FloatArray(2_400) { 0.1f }, 24_000))
        }
    }

    private fun voice(provider: String, name: String, register: Register = Register.FEMININE, offline: Boolean = true) = VoiceProfile("$provider:$name", provider, name, "en-US", register = register, offline = offline)

    @Test
    fun aFailingServerFallsBackToAMatchingOfflineVoiceThenRecovers() = runBlocking {
        var now = 0L
        val server = Module("endpoint-x", false, listOf(voice("endpoint-x", "cloud", Register.MASCULINE, offline = false)))
        val neural = Module(NeuralVoiceProvider.ID, true, listOf(voice("neural", "anna"), voice("neural", "bruno", Register.MASCULINE)))
        val router = VoiceRouter(listOf(server, neural)) { now }.apply { refresh() }
        assertNull(router.synthesize("Hi", "endpoint-x:cloud").fallbackReason)

        server.failing = true
        repeat(4) {
            val routed = router.synthesize("Hi", "endpoint-x:cloud")
            assertEquals("neural:bruno", routed.voice.id)
            assertNotNull(routed.fallbackReason)
        }
        assertEquals("a dead server is left alone after two failures", 3, server.calls)

        server.failing = false
        now += 60_000
        assertNull(router.synthesize("Hi", "endpoint-x:cloud").fallbackReason)
    }

    @Test
    fun modulesCanBeSwappedWhileRunning() = runBlocking {
        val router = VoiceRouter(listOf(Module("one", true, listOf(voice("one", "a"))))).apply { refresh() }
        router.register(Module("two", true, listOf(voice("two", "b"))))
        assertEquals(setOf("one:a", "two:b"), router.catalog.value.map { it.id }.toSet())
        router.unregister("one")
        assertEquals(listOf("two:b"), router.catalog.value.map { it.id })
        assertEquals("two:b", router.synthesize("Hi", "one:a").voice.id)
        router.unregister("two")
        assertThrows(VoiceUnavailable::class.java) { runBlocking { router.synthesize("Hi", "two:b") } }
        Unit
    }

    @Test
    fun designedVoicesSpeakThroughTheirBaseAndKeepTheirTone() = runBlocking {
        val router = VoiceRouter(listOf(Module("neural", true, listOf(voice("neural", "anna"))))).apply { refresh() }
        router.setDesignedVoices(listOf(voice("designed", "mine").copy(baseVoiceId = "neural:anna", tone = VoiceTone(warmth = 0.5f))))
        val routed = router.synthesize("Hi", "designed:mine")
        assertEquals("designed:mine", routed.voice.id)
        assertEquals(0.5f, routed.voice.tone.warmth)
        assertNull(routed.fallbackReason)
    }

    @Test
    fun quotasStopRunawayUseAndReset() {
        var now = 0L
        val guard = QuotaGuard(2, 100, { now })
        guard.acquire(40)
        guard.acquire(40)
        assertThrows(VoiceUnavailable::class.java) { guard.acquire(1) }
        now += 61_000
        assertThrows(VoiceUnavailable::class.java) { guard.acquire(40) }
        guard.acquire(20)
        now += 86_400_000
        guard.acquire(90)
    }

    private val catalog = VoicePacks.all.flatMap { it.profiles(installed = true) }

    @Test
    fun descriptionsBecomeVoicesYouCanHear() {
        val design = VoiceDesigner.design("A very warm, unhurried older man with a deep voice in a small wooden room", catalog)
        assertEquals(Register.MASCULINE, design.base?.register)
        assertTrue(design.tone.warmth > 0.6f)
        assertTrue(design.tone.rate < 0.9f)
        assertTrue(design.tone.pitchSemitones < -1.5f)
        assertTrue(design.tone.room > 0.2f)
        assertTrue(design.understood.containsAll(listOf("Warmth", "Slow cadence", "Maturity", "Small room")))
    }

    @Test
    fun negationIntensityAndAccentMatter() {
        assertTrue(VoiceDesigner.design("not warm", catalog).tone.warmth < 0)
        assertTrue(VoiceDesigner.design("slightly bright", catalog).tone.brightness < VoiceDesigner.design("very bright", catalog).tone.brightness)
        assertEquals(VoiceDesigner.design("unhurried", catalog).tone.rate, VoiceDesigner.design("very warm, unhurried", catalog).tone.rate)
        assertEquals("British", VoiceDesigner.design("a formal British woman", catalog).base?.accent)
        assertEquals("Scottish", VoiceDesigner.design("gentle Scottish storyteller", catalog).base?.accent)
        assertTrue(VoiceDesigner.design("xyzzy", catalog).understood.isEmpty())
    }

    @Test
    fun autoCastGivesEveryoneTheirOwnVoiceAndRespectsManualChoices() {
        val narrator = "neural:kitten-nano/4"
        val detected = listOf(CharacterMapping("Mira", register = Register.FEMININE, lines = 9), CharacterMapping("Jonah", register = Register.MASCULINE, lines = 7), CharacterMapping("Ada", register = Register.FEMININE, lines = 2))
        val cast = AutoCast.assign(detected, listOf(CharacterMapping("Ada", "neural:kitten-nano/7", automatic = false)), narrator, VoicePacks.bundled.profiles(true)).associateBy { it.name }
        assertEquals("neural:kitten-nano/7", cast.getValue("Ada").voiceId)
        val voices = listOf("Mira", "Jonah", "Ada").map { cast.getValue(it).voiceId } + narrator
        assertEquals(4, voices.distinct().size)
        assertEquals(Register.FEMININE, VoicePacks.bundled.profiles(true).first { it.id == cast.getValue("Mira").voiceId }.register)
        assertTrue(cast.containsKey(Role.FOOTNOTE))
    }

    @Test
    fun muiAndKayAreSeparateEnglishVoicesAvailableOnDemand() {
        val mui = catalog.single { it.id == SignatureVoices.MUI }
        val kay = catalog.single { it.id == SignatureVoices.KAY }
        assertEquals("MUI" to Register.MASCULINE, mui.name to mui.register)
        assertEquals("KAY" to Register.FEMININE, kay.name to kay.register)
        assertFalse(VoicePacks.signature.bundled)
        assertEquals("Chapter One.", SignatureVoices.prepare("Chapter One"))
        assertEquals("Go.", SignatureVoices.prepare("“Go.”"))
        assertEquals("Come on.", SignatureVoices.prepare("“Come on,”"))
        assertEquals("Chapter One, The Lamp.", SignatureVoices.prepare("Chapter One: The Lamp"))
        assertEquals("In nineteen ninety-eight it cost fifteen dollars.", SignatureVoices.prepare("In 1998 it cost $15."))
        assertEquals("At 3:30.", SignatureVoices.prepare("At 3:30."))
        val long = "Lamplighters in some harbour towns kept their rounds well into the last century, long after most cities had changed to electric light."
        assertEquals(listOf("Lamplighters in some harbour towns kept their rounds well into the last century,", "long after most cities had changed to electric light."), SignatureVoices.pieces(long))
        assertTrue(SignatureVoices.plausible("Hello there.", Pcm(FloatArray(14_400) { 0.2f }, 24_000)))
        assertTrue(!SignatureVoices.plausible("Hello there.", Pcm(FloatArray(14_400), 24_000)))
        assertTrue(!SignatureVoices.plausible("No.", Pcm(FloatArray(24_000 * 10) { 0.2f }, 24_000)))
        val duet = AutoCast.duet(listOf(CharacterMapping("Mira", register = Register.FEMININE), CharacterMapping("Jonah", register = Register.MASCULINE)), SignatureVoices.MUI).associateBy { it.name }
        assertEquals(SignatureVoices.KAY, duet.getValue("Mira").voiceId)
        assertEquals(SignatureVoices.MUI, duet.getValue("Jonah").voiceId)
    }

    @Test
    fun catalogueIsCompleteAndSearchable() {
        assertEquals(catalog.size, catalog.map { it.id }.distinct().size)
        assertTrue(catalog.all { it.accent.isNotBlank() && it.timbre.isNotBlank() && it.pace.isNotBlank() && it.language.isNotBlank() && it.emotionalRange.isNotBlank() })
        assertTrue(catalog.any { "british" in it.searchText && "expressive" in it.searchText })
        assertTrue(VoicePacks.all.all { it.sha256.length == 64 && it.url.startsWith("https://") })
        assertTrue(VoicePacks.all.flatMap { it.voices }.all { VoiceLanguages.isEnglish(it.language) })
        assertTrue(catalog.any { it.id == ai.sourcereader.app.model.ReaderSettings.DEFAULT_NARRATOR })
    }
}
