package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.SpokenTiming
import ai.sourcereader.app.model.VoiceProfile

data class SpeechRequest(val text: String, val voice: VoiceProfile, val rate: Float = 1f)

/** [timings] is empty when the engine cannot report them; the aligner then measures the audio. */
class SpeechResult(val pcm: Pcm, val timings: List<SpokenTiming> = emptyList())

/**
 * A hot-swappable voice module. Implementations only turn text into audio; pauses, emphasis,
 * colour, loudness, alignment and caching are shared, so a new module is one class.
 */
interface VoiceProvider {
    val id: String
    val label: String

    /** False when using this module needs a network the reader may not have. */
    val offline: Boolean

    suspend fun catalog(): List<VoiceProfile>
    suspend fun synthesize(request: SpeechRequest): SpeechResult
    fun release() = Unit
}

class VoiceUnavailable(message: String, cause: Throwable? = null) : Exception(message, cause)
