package ai.sourcereader.app.data

import ai.sourcereader.app.model.SearchResult
import ai.sourcereader.app.voice.AlignedCharacter
import ai.sourcereader.app.voice.SpeechAudio
import ai.sourcereader.app.voice.VoiceOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

class ReaderApi(private val baseUrl: () -> String, private val token: () -> String) {
    suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val response = request("GET", "/api/search?q=$encoded")
        val results = response.optJSONArray("results") ?: JSONArray()
        (0 until results.length()).mapNotNull { index ->
            val item = results.optJSONObject(index) ?: return@mapNotNull null
            SearchResult(
                title = item.optString("title").trim(),
                authors = item.optString("authors"),
                published = item.optString("published"),
                abstractText = item.optString("abstract"),
                url = item.optString("url"),
                doi = item.optString("doi"),
                source = item.optString("source"),
            ).takeIf { it.title.isNotBlank() }
        }
    }

    suspend fun voices(): List<VoiceOption> = withContext(Dispatchers.IO) {
        val response = request("GET", "/api/voices")
        val array = response.optJSONArray("voices") ?: JSONArray()
        val voices = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("voice_id")
            if (id.isBlank()) return@mapNotNull null
            VoiceOption(
                id = id,
                providerId = "open-endpoint",
                name = item.optString("name", "Voice"),
                language = item.optJSONObject("labels")?.optString("language").orEmpty(),
                description = item.optJSONObject("labels")?.optString("description").orEmpty(),
                offline = false,
                voiceId = id,
                accent = item.optJSONObject("labels")?.optString("accent").orEmpty(),
                timbre = item.optJSONObject("labels")?.optString("timbre").orEmpty(),
                pace = item.optJSONObject("labels")?.optString("pace").orEmpty(),
                emotionalRange = item.optJSONObject("labels")?.optString("emotional_range")
                    ?.split(',', ';')?.map(String::trim)?.filter(String::isNotBlank)?.toSet().orEmpty(),
            )
        }
        val presets = response.optJSONArray("presets") ?: JSONArray()
        voices + (0 until presets.length()).mapNotNull { index ->
            val item = presets.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val voiceId = item.optString("voiceId")
            if (id.isBlank() || voiceId.isBlank()) return@mapNotNull null
            VoiceOption(
                id = "preset:$id",
                providerId = "open-endpoint",
                name = item.optString("name", "Voice preset"),
                language = item.optString("language"),
                description = "Preset · ${item.optString("modelId")}",
                offline = false,
                voiceId = voiceId,
                presetId = id,
            )
        }
    }

    suspend fun synthesize(
        text: String,
        voiceId: String,
        presetId: String? = null,
        voiceProfilePrompt: String? = null,
    ): SpeechAudio = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("text", text)
            .put("voiceId", voiceId)
        if (!presetId.isNullOrBlank()) body.put("presetId", presetId)
        if (!voiceProfilePrompt.isNullOrBlank()) body.put("voiceProfilePrompt", voiceProfilePrompt.take(500))
        val response = request("POST", "/api/tts", body)
        val bytes = Base64.getDecoder().decode(response.getString("audio_base64"))
        val alignment = response.optJSONObject("alignment")
        val characters = alignment?.optJSONArray("characters") ?: JSONArray()
        val starts = alignment?.optJSONArray("character_start_times_seconds") ?: JSONArray()
        val ends = alignment?.optJSONArray("character_end_times_seconds") ?: JSONArray()
        val timings = (0 until minOf(characters.length(), starts.length(), ends.length())).mapNotNull { index ->
            val character = characters.optString(index)
            if (character.isEmpty()) null else AlignedCharacter(
                character = character,
                startMs = (starts.optDouble(index) * 1000).toLong(),
                endMs = (ends.optDouble(index) * 1000).toLong(),
            )
        }
        SpeechAudio(bytes, response.optString("content_type", "audio/mpeg"), timings)
    }

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val base = baseUrl().trim().trimEnd('/')
        require(base.isNotBlank()) { "Set an API server URL in Settings to use cloud voices and search." }
        val uri = URL(base).toURI()
        require(uri.userInfo == null && uri.host != null && uri.query == null && uri.fragment == null &&
            (uri.scheme.equals("https", true) || uri.scheme.equals("http", true) && uri.host == "10.0.2.2")) {
            "The API server must use HTTPS. HTTP is allowed only for the Android emulator."
        }
        val connection = URL(base + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 12_000
        connection.readTimeout = 45_000
        connection.setRequestProperty("Accept", "application/json")
        token().takeIf(String::isNotBlank)?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val payload = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(payload).optString("error") }.getOrNull()
                error(message?.takeIf(String::isNotBlank) ?: "API request failed (HTTP $code).")
            }
            return JSONObject(payload)
        } finally {
            connection.disconnect()
        }
    }
}
