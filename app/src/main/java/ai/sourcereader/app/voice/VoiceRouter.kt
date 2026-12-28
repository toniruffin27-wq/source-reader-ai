package ai.sourcereader.app.voice

import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceProfile
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RoutedSpeech(val result: SpeechResult, val voice: VoiceProfile, val fallbackReason: String? = null)

/** Picks the module for a voice, and steps down through offline voices when a module fails. */
class VoiceRouter(
    initial: List<VoiceProvider>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Health(var failures: Int = 0, var retryAt: Long = 0)

    private val providers = ConcurrentHashMap<String, VoiceProvider>()
    private val catalogs = ConcurrentHashMap<String, List<VoiceProfile>>()
    private val health = ConcurrentHashMap<String, Health>()
    private val refreshLock = Mutex()
    private var designed: List<VoiceProfile> = emptyList()
    private val mutableCatalog = MutableStateFlow<List<VoiceProfile>>(emptyList())
    private val mutableProblems = MutableStateFlow<Map<String, String>>(emptyMap())

    val catalog: StateFlow<List<VoiceProfile>> = mutableCatalog.asStateFlow()

    /** Latest reason each module could not be used, keyed by provider id. */
    val problems: StateFlow<Map<String, String>> = mutableProblems.asStateFlow()

    init {
        initial.forEach { providers[it.id] = it }
    }

    suspend fun register(provider: VoiceProvider) {
        providers.put(provider.id, provider)?.takeIf { it !== provider }?.release()
        health.remove(provider.id)
        refresh(provider.id)
    }

    fun unregister(providerId: String) {
        providers.remove(providerId)?.release()
        catalogs.remove(providerId)
        mutableProblems.value -= providerId
        publish()
    }

    fun setDesignedVoices(voices: List<VoiceProfile>) {
        designed = voices
        publish()
    }

    suspend fun refresh(providerId: String? = null) = refreshLock.withLock {
        for (provider in providers.values.filter { providerId == null || it.id == providerId }) {
            try {
                catalogs[provider.id] = provider.catalog()
                mutableProblems.value -= provider.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                catalogs[provider.id] = emptyList()
                mutableProblems.value += provider.id to (failure.message ?: "Unavailable")
            }
            // A slow system engine must not hold back voices that are already known.
            publish()
        }
    }

    fun find(id: String): VoiceProfile? = catalog.value.firstOrNull { it.id == id }

    /** The voice that will actually speak: the designed voice's base, or the voice itself. */
    fun base(voice: VoiceProfile): VoiceProfile = voice.baseVoiceId?.let(::find) ?: voice

    suspend fun synthesize(text: String, voiceId: String, rate: Float = 1f): RoutedSpeech {
        val requested = find(voiceId)
        var reason: String? = if (requested == null) "That voice is not installed." else null
        for (candidate in listOfNotNull(requested) + fallbacks(requested)) {
            val base = base(candidate)
            val provider = providers[base.providerId]
            if (provider == null || !base.installed || base.isDesigned) {
                reason = reason ?: "${candidate.name} is not installed."
                continue
            }
            val state = health.getOrPut(provider.id) { Health() }
            if (state.retryAt > clock()) {
                reason = reason ?: "${provider.label} is resting after repeated errors."
                continue
            }
            try {
                val result = provider.synthesize(SpeechRequest(text, base, rate))
                if (result.pcm.samples.isEmpty()) throw VoiceUnavailable("${provider.label} returned no audio.")
                state.failures = 0
                return RoutedSpeech(result, candidate, reason.takeIf { candidate !== requested })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.failures++
                // Local modules are cheap to retry; a dead server should not be asked once per sentence.
                if (!provider.offline && state.failures >= 2) state.retryAt = clock() + COOL_DOWN_MS
                reason = reason ?: (failure.message ?: "${provider.label} failed.")
            }
        }
        throw VoiceUnavailable(reason ?: "No voice is available.")
    }

    private fun fallbacks(requested: VoiceProfile?): List<VoiceProfile> {
        val offline = catalog.value.filter { it.offline && it.installed && !it.isDesigned && it.id != requested?.id && it.id != requested?.baseVoiceId && it.packId != SignatureVoices.PACK }
        val language = requested?.language?.substringBefore('-') ?: "en"
        val register = requested?.register ?: Register.NEUTRAL
        return offline.groupBy { it.providerId }.values.mapNotNull { voices ->
            voices.minByOrNull { (if (it.language.startsWith(language)) 0 else 2) + (if (it.register == register) 0 else 1) }
        }.sortedBy { (if (it.language.startsWith(language)) 0 else 2) + if (it.providerId == NeuralVoiceProvider.ID) 0 else 1 }
    }

    private fun publish() {
        val base = catalogs.values.flatten()
        mutableCatalog.value = designed.map { voice ->
            voice.copy(installed = base.any { it.id == voice.baseVoiceId && it.installed })
        } + base
    }

    private companion object {
        const val COOL_DOWN_MS = 45_000L
    }
}
