package ai.sourcereader.app.data

import ai.sourcereader.app.model.EndpointProtocol
import ai.sourcereader.app.model.PronunciationRule
import ai.sourcereader.app.model.ReaderSettings
import ai.sourcereader.app.model.SpeechEndpoint
import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

class SettingsStore(private val context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "settings.json")
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val mutable = MutableStateFlow(read())
    val settings: StateFlow<ReaderSettings> = mutable.asStateFlow()

    fun update(change: (ReaderSettings) -> ReaderSettings) {
        mutable.update(change)
        scope.launch(writer) { writeAtomically(file, Http.json.encodeToString(ReaderSettings.serializer(), mutable.value)) }
    }

    private fun read(): ReaderSettings =
        runCatching { Http.json.decodeFromString<ReaderSettings>(file.readText()) }.getOrNull() ?: migrateLegacySettings()

    private fun migrateLegacySettings(): ReaderSettings {
        val old = context.getSharedPreferences("reader-library", Context.MODE_PRIVATE)
        val rules = runCatching {
            val json = JSONObject(old.getString("pronunciations", "{}") ?: "{}")
            json.keys().asSequence().map { PronunciationRule(pattern = it, replacement = json.getString(it)) }.toList()
        }.getOrDefault(emptyList())
        val server = old.getString("backend_url", "").orEmpty()
        return ReaderSettings(
            rules = rules,
            highContrast = old.getBoolean("high_contrast", false),
            endpoints = if (server.isBlank()) emptyList() else listOf(
                SpeechEndpoint("bridge", "Reader bridge", server, EndpointProtocol.READER_BRIDGE, old.getString("api_token", "").orEmpty()),
            ),
        )
    }
}
