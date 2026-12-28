package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.AudioDecoder
import ai.sourcereader.app.audio.SpokenTiming
import ai.sourcereader.app.data.Http
import ai.sourcereader.app.model.EndpointProtocol
import ai.sourcereader.app.model.SpeechEndpoint
import ai.sourcereader.app.model.VoiceProfile
import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A voice server the reader runs or trusts. Nothing is sent anywhere unless one is added. */
class EndpointVoiceProvider(
    private val endpoint: SpeechEndpoint,
    private val workDirectory: File,
    private val quota: QuotaGuard,
) : VoiceProvider {
    override val id = "$PREFIX${endpoint.id}"
    override val label = endpoint.name
    override val offline = false

    private val root = endpoint.url.trim().trimEnd('/').removeSuffix("/v1")

    override suspend fun catalog(): List<VoiceProfile> = withContext(Dispatchers.IO) {
        val path = if (endpoint.protocol == EndpointProtocol.SPEECH_API) "/v1/audio/voices" else "/api/voices"
        val response = Http.json("$root$path", token = endpoint.token)
        val list = (response as? JsonObject)?.let { it["voices"] ?: it["data"] } as? JsonArray ?: response as? JsonArray ?: JsonArray(emptyList())
        val presets = ((response as? JsonObject)?.get("presets") as? JsonArray).orEmpty().mapNotNull(::profile).map { it.copy(id = it.id.replaceFirst("$id/", "$id/$PRESET"), timbre = it.timbre.ifBlank { "Preset" }) }
        (presets + list.mapNotNull(::profile)).ifEmpty { throw VoiceUnavailable("${endpoint.name} lists no voices.") }
    }

    private fun profile(item: JsonElement): VoiceProfile? {
        val fields = item as? JsonObject
        fun field(vararg names: String): String {
            val labels = fields?.get("labels") as? JsonObject
            return names.firstNotNullOfOrNull { name -> ((fields?.get(name) ?: labels?.get(name)) as? JsonPrimitive)?.contentOrNull }.orEmpty()
        }
        val voice = if (item is JsonPrimitive) item.content else field("id", "voice_id", "voiceId", "name")
        if (voice.isBlank()) return null
        return VoiceProfile(
            id = "$id/$voice",
            providerId = id,
            name = field("name").ifBlank { voice.replace('_', ' ').replaceFirstChar(Char::uppercase) },
            language = field("language", "lang").ifBlank { "en" },
            accent = field("accent"),
            timbre = field("timbre"),
            pace = field("pace"),
            emotionalRange = field("emotional_range"),
            description = endpoint.name,
            offline = false,
        )
    }

    override suspend fun synthesize(request: SpeechRequest): SpeechResult = withContext(Dispatchers.IO) {
        quota.acquire(request.text.length)
        val voice = request.voice.id.removePrefix("$id/")
        if (endpoint.protocol == EndpointProtocol.SPEECH_API) {
            val body = buildJsonObject {
                put("model", endpoint.model.ifBlank { "tts" })
                put("input", request.text)
                put("voice", voice)
                put("response_format", "wav")
                put("speed", request.rate)
            }
            SpeechResult(AudioDecoder.decode(Http.bytes("$root/v1/audio/speech", body.toString(), endpoint.token), workDirectory))
        } else {
            val body = buildJsonObject {
                put("text", request.text)
                if (voice.startsWith(PRESET)) put("presetId", voice.removePrefix(PRESET)) else put("voiceId", voice)
                put("speed", request.rate)
            }
            val response = Http.json("$root/api/tts", body.toString(), endpoint.token) as? JsonObject ?: throw VoiceUnavailable("${endpoint.name} sent an unreadable reply.")
            val audio = (response["audio_base64"] as? JsonPrimitive)?.contentOrNull ?: throw VoiceUnavailable("${endpoint.name} returned no audio.")
            SpeechResult(AudioDecoder.decode(Base64.getDecoder().decode(audio), workDirectory), characterTimings(response["alignment"] as? JsonObject))
        }
    }

    private fun characterTimings(alignment: JsonObject?): List<SpokenTiming> {
        val starts = (alignment?.get("character_start_times_seconds") as? JsonArray)?.jsonArray ?: return emptyList()
        val ends = (alignment["character_end_times_seconds"] as? JsonArray)?.jsonArray ?: return emptyList()
        return starts.indices.mapNotNull { i ->
            val start = starts[i].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            val end = ends.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: start
            SpokenTiming(i, i + 1, (start * 1000).toLong(), (end * 1000).toLong())
        }
    }

    companion object {
        const val PREFIX = "endpoint-"
        private const val PRESET = "preset:"
    }
}
