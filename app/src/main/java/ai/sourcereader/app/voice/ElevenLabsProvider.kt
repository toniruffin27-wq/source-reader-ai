package ai.sourcereader.app.voice

import ai.sourcereader.app.data.ReaderApi

class ElevenLabsProvider(private val api: ReaderApi) : CloudSpeechProvider {
    override val id = "elevenlabs"
    override val label = "ElevenLabs"

    override suspend fun voices(): List<VoiceOption> = api.voices()

    override suspend fun synthesize(text: String, voiceId: String, presetId: String?): SpeechAudio {
        require(text.length <= MAX_CHARS) { "Split longer documents into chapters before cloud narration." }
        return api.synthesize(text, voiceId, presetId)
    }

    private companion object {
        const val MAX_CHARS = 5_000
    }
}
