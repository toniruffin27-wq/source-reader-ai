package ai.sourcereader.app.voice

import ai.sourcereader.app.data.ReaderApi

class OpenEndpointProvider(private val api: ReaderApi) : CloudSpeechProvider {
    override val id = "open-endpoint"
    override val label = "Open voice endpoint"

    override suspend fun voices(): List<VoiceOption> = api.voices()
        .map { it.copy(providerId = id) }

    override suspend fun synthesize(
        text: String,
        voiceId: String,
        presetId: String?,
        voiceProfilePrompt: String?,
    ): SpeechAudio = api.synthesize(text, voiceId, presetId, voiceProfilePrompt)
}
