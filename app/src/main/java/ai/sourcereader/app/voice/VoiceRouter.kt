package ai.sourcereader.app.voice

import kotlinx.coroutines.CancellationException

data class VoiceRouteRequest(
    val text: String,
    val preferredProviderId: String,
    val voiceId: String,
    val presetId: String? = null,
    val voiceProfilePrompt: String? = null,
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
                preferred.synthesize(request.text, request.voiceId, request.presetId, request.voiceProfilePrompt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (primaryFailure: Exception) {
                if (fallbackProviderId == request.preferredProviderId) throw primaryFailure
                providers[fallbackProviderId]?.synthesize(request.text, request.voiceId, request.presetId, request.voiceProfilePrompt)
                    ?: throw primaryFailure
            }
        }
        return providers[fallbackProviderId]?.synthesize(request.text, request.voiceId, request.presetId, request.voiceProfilePrompt)
            ?: throw IllegalStateException("No voice provider is available.")
    }
}
