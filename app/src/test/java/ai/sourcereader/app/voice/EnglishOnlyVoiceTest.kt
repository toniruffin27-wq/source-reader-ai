package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.model.VoiceProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishOnlyVoiceTest {
    @Test
    fun catalogContainsOnlyEnglishPacksAndAccentsRemain() {
        assertTrue(VoicePacks.all.isNotEmpty())
        assertTrue(VoicePacks.all.all { pack -> pack.voices.all { VoiceLanguages.isEnglish(it.language) } })
        val accents = VoicePacks.all.flatMap { it.voices }.map { it.accent }.toSet()
        assertTrue(accents.contains("American"))
        assertTrue(accents.contains("British"))
        assertTrue(accents.contains("Scottish"))
        assertTrue(accents.contains("Northern English"))
        assertFalse(VoicePacks.all.any { it.id in setOf("thorsten", "siwis", "tom-fr", "dave-es", "claudia", "paola", "faber", "priya") })
    }

    @Test
    fun routerDropsNonEnglishServerVoicesBeforeTheyReachTheUi() = runBlocking {
        val provider = object : VoiceProvider {
            override val id = "server"
            override val label = "Server"
            override val offline = true
            override suspend fun catalog() = listOf(
                VoiceProfile("server:de", id, "Deutsch", "de-DE", register = ai.sourcereader.app.model.Register.MASCULINE),
                VoiceProfile("server:uk", id, "British", "en-GB", register = ai.sourcereader.app.model.Register.MASCULINE),
                VoiceProfile("server:us", id, "American", "en-US", register = ai.sourcereader.app.model.Register.FEMININE),
            )
            override suspend fun synthesize(request: SpeechRequest) = SpeechResult(Pcm(FloatArray(100), 24_000))
        }
        val router = VoiceRouter(listOf(provider))
        router.refresh()
        assertEquals(setOf("server:uk", "server:us"), router.catalog.value.map { it.id }.toSet())
        assertEquals("server:uk", router.synthesize("Hello", "server:missing").voice.id)
    }
}
