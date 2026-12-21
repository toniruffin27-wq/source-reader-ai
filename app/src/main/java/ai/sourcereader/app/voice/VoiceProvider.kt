package ai.sourcereader.app.voice

data class VoiceOption(
    val id: String,
    val providerId: String,
    val name: String,
    val language: String = "",
    val description: String = "",
    val offline: Boolean,
    val voiceId: String? = null,
    val presetId: String? = null,
    val accent: String = "",
    val timbre: String = "",
    val pace: String = "",
    val emotionalRange: Set<String> = emptySet(),
)

data class AlignedCharacter(val character: String, val startMs: Long, val endMs: Long)

data class SpeechAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val alignment: List<AlignedCharacter>,
)

interface VoiceProvider {
    val id: String
    val label: String
    suspend fun voices(): List<VoiceOption>
}

interface CloudSpeechProvider : VoiceProvider {
    suspend fun synthesize(
        text: String,
        voiceId: String,
        presetId: String? = null,
        voiceProfilePrompt: String? = null,
    ): SpeechAudio
}

interface VoiceDesignProvider {
    val supportsVoiceDesign: Boolean
    suspend fun design(description: String): VoiceOption
}

class VoiceRegistry(providers: List<VoiceProvider>) {
    private val byId = providers.associateBy(VoiceProvider::id)

    fun provider(id: String): VoiceProvider? = byId[id]

    suspend fun voices(): List<VoiceOption> = byId.values.flatMap { it.voices() }
}
