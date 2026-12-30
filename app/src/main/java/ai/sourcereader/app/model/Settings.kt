package ai.sourcereader.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class ReadingFont(val label: String) {
    LITERATA("Literata"),
    GROTESK("Hanken Grotesk"),
    HYPERLEGIBLE("Atkinson Hyperlegible"),
    DYSLEXIC("OpenDyslexic"),
}

@Serializable
enum class EndpointProtocol(val label: String, val description: String) {
    SPEECH_API("Speech API", "Any server with POST /v1/audio/speech"),
    READER_BRIDGE("Reader bridge", "The optional server in this project"),
}

@Serializable
data class SpeechEndpoint(
    val id: String,
    val name: String,
    val url: String,
    val protocol: EndpointProtocol = EndpointProtocol.SPEECH_API,
    val token: String = "",
    val model: String = "",
    val requestsPerMinute: Int = 60,
    val charactersPerDay: Int = 0,
)

/** Optional user-run language model that may only vote on which blocks are page furniture. */
@Serializable
data class CleanupModel(
    val enabled: Boolean = false,
    val url: String = "",
    val model: String = "",
    val token: String = "",
)

@Serializable
data class ProsodySettings(
    val sentencePauseMs: Int = 260,
    val paragraphPauseMs: Int = 560,
    val headingPauseMs: Int = 850,
    val emphasis: Float = 0.5f,
    val normalizeCadence: Boolean = true,
    val softenBreaths: Boolean = true,
    val levelLoudness: Boolean = true,
)

@Serializable
data class ReaderSettings(
    val narratorId: String = DEFAULT_NARRATOR,
    val speed: Float = 1f,
    val prosody: ProsodySettings = ProsodySettings(),
    val readFootnotes: Boolean = false,
    val skipCitations: Boolean = true,
    val shortenLinks: Boolean = true,
    val rules: List<PronunciationRule> = emptyList(),
    val designedVoices: List<VoiceProfile> = emptyList(),
    val favoriteVoices: Set<String> = emptySet(),
    val endpoints: List<SpeechEndpoint> = emptyList(),
    val cleanupModel: CleanupModel = CleanupModel(),
    val font: ReadingFont = ReadingFont.LITERATA,
    val fontSize: Float = 21f,
    val lineHeight: Float = 1.6f,
    val autoScroll: Boolean = true,
    val highlightWords: Boolean = true,
    val highlightSentences: Boolean = true,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false,
    val keepScreenOn: Boolean = true,
    val cacheLimitMb: Int = 1024,
    val openAlexKey: String = "",
    val semanticScholarKey: String = "",
    val seededWelcome: Boolean = false,
    val uninstallNoticeSeen: Boolean = false,
) {
    companion object {
        const val DEFAULT_NARRATOR = "neural:kitten-nano/4"
    }
}
