package ai.sourcereader.app.voice

import ai.sourcereader.app.model.PlaybackState

data class VoiceRouteRequest(
    val text: String,
    val preferredProviderId: String,
    val voiceId: String,
    val presetId: String? = null,
)

class VoiceRouter(private val providers: MutableMap<String, CloudSpeechProvider>) {
    @Volatile private var fallbackProviderId: String = "android"

    fun setFallbackProvider(providerId: String) {
        fallbackProviderId = providerId
    }

    fun register(providerId: String, provider: CloudSpeechProvider) {
        providers[providerId] = provider
    }

    fun unregister(providerId: String) {
        providers.remove(providerId)
    }

    suspend fun synthesize(request: VoiceRouteRequest): SpeechAudio {
        val preferred = providers[request.preferredProviderId]
        if (preferred != null) {
            return try {
                preferred.synthesize(request.text, request.voiceId, request.presetId)
            } catch (_: Throwable) {
                providers[fallbackProviderId]?.synthesize(request.text, request.voiceId, request.presetId)
                    ?: throw IllegalStateException("No voice provider is available.")
            }
        }
        return providers[fallbackProviderId]?.synthesize(request.text, request.voiceId, request.presetId)
            ?: throw IllegalStateException("No voice provider is available.")
    }

}
