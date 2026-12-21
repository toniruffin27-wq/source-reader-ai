package ai.sourcereader.app.data

import android.content.Context
import ai.sourcereader.app.model.AnnotationKind
import ai.sourcereader.app.model.ReaderAnnotation
import ai.sourcereader.app.model.ReaderDocument
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

class ReaderStore(context: Context) {
    private val preferences = context.getSharedPreferences("reader-library", Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<ReaderDocument> {
        val source = preferences.getString(KEY_DOCUMENTS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(source)
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.toDocument() }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(document: ReaderDocument) {
        val documents = all().filterNot { it.id == document.id } + document
        val array = JSONArray()
        documents.forEach { array.put(it.toJson()) }
        check(preferences.edit().putString(KEY_DOCUMENTS, array.toString()).commit()) {
            "Could not save the document to local storage."
        }
    }

    @Synchronized
    fun delete(documentId: String) {
        val array = JSONArray()
        all().filterNot { it.id == documentId }.forEach { array.put(it.toJson()) }
        check(preferences.edit().putString(KEY_DOCUMENTS, array.toString()).commit()) {
            "Could not update the local library."
        }
    }

    fun backendUrl(): String = preferences.getString(KEY_BACKEND_URL, "") ?: ""

    fun setBackendUrl(url: String) {
        require(url.isBlank() || isAllowedBackendUrl(url.trim())) {
            "Use an HTTPS API URL (or the Android emulator's 10.0.2.2 development address)."
        }
        check(preferences.edit().putString(KEY_BACKEND_URL, url.trim().trimEnd('/')).commit()) {
            "Could not save the API URL."
        }
    }

    fun apiToken(): String = preferences.getString(KEY_API_TOKEN, "") ?: ""

    fun setApiToken(token: String) {
        require(token.length <= 512) { "Reader API tokens must be 512 characters or fewer." }
        check(preferences.edit().putString(KEY_API_TOKEN, token.trim()).commit()) {
            "Could not save the Reader API token."
        }
    }

    fun pronunciationRules(): Map<String, String> {
        val json = preferences.getString(KEY_PRONUNCIATIONS, "{}") ?: "{}"
        return runCatching {
            val objectValue = JSONObject(json)
            objectValue.keys().asSequence().associateWith { key -> objectValue.getString(key) }
        }.getOrDefault(emptyMap())
    }

    fun setPronunciationRules(rules: Map<String, String>) {
        val value = JSONObject()
        rules.forEach { (word, pronunciation) -> value.put(word, pronunciation) }
        check(preferences.edit().putString(KEY_PRONUNCIATIONS, value.toString()).commit()) {
            "Could not save pronunciation rules."
        }
    }

    fun highContrast(): Boolean = preferences.getBoolean(KEY_HIGH_CONTRAST, false)

    fun setHighContrast(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_HIGH_CONTRAST, enabled).apply()
    }

    fun dyslexiaFriendly(): Boolean = preferences.getBoolean(KEY_DYSLEXIA, false)

    fun setDyslexiaFriendly(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_DYSLEXIA, enabled).apply()
    }

    fun removeCitationMarkers(): Boolean = preferences.getBoolean(KEY_REMOVE_CITATIONS, false)

    fun setRemoveCitationMarkers(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_REMOVE_CITATIONS, enabled).apply()
    }

    fun voiceDesignDescription(): String =
        preferences.getString(KEY_VOICE_DESIGN, "") ?: ""

    fun setVoiceDesignDescription(description: String) {
        require(description.length <= 500) { "Voice design descriptions must be 500 characters or fewer." }
        check(preferences.edit().putString(KEY_VOICE_DESIGN, description.trim()).commit()) {
            "Could not save the voice design profile."
        }
    }

    private fun isAllowedBackendUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.userInfo == null && uri.host != null && uri.query == null && uri.fragment == null &&
            (uri.scheme.equals("https", true) || uri.scheme.equals("http", true) && uri.host == "10.0.2.2")
    }.getOrDefault(false)

    private fun ReaderDocument.toJson() = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("text", text)
        .put("source", source)
        .put("url", url)
        .put("authors", authors)
        .put("published", published)
        .put("doi", doi)
        .put("narratorId", narratorId)
        .put("bookmark", bookmark)
        .put("annotations", JSONArray().also { array -> annotations.forEach { array.put(it.toJson()) } })
        .put("speakerVoices", JSONObject(speakerVoices))

    private fun ReaderAnnotation.toJson() = JSONObject()
        .put("id", id)
        .put("start", start)
        .put("end", end)
        .put("note", note)
        .put("kind", kind.name)

    private fun JSONObject.toDocument(): ReaderDocument? {
        val id = optString("id")
        val title = optString("title")
        val text = optString("text")
        if (id.isBlank() || title.isBlank() || text.isBlank()) return null
        val annotationArray = optJSONArray("annotations") ?: JSONArray()
        val speakerObject = optJSONObject("speakerVoices") ?: JSONObject()
        val speakers = speakerObject.keys().asSequence().associateWith { key -> speakerObject.optString(key) }
        val annotations = (0 until annotationArray.length()).mapNotNull { index ->
            val item = annotationArray.optJSONObject(index) ?: return@mapNotNull null
            val start = item.optInt("start", -1)
            val end = item.optInt("end", -1)
            if (start < 0 || end <= start || end > text.length) return@mapNotNull null
            ReaderAnnotation(
                id = item.optString("id").ifBlank { ReaderAnnotation(start = start, end = end).id },
                start = start,
                end = end,
                note = item.optString("note"),
                kind = runCatching { AnnotationKind.valueOf(item.optString("kind")) }
                    .getOrDefault(AnnotationKind.HIGHLIGHT),
            )
        }

        return ReaderDocument(
            id = id,
            title = title,
            text = text,
            source = optString("source", "Imported"),
            url = optString("url"),
            authors = optString("authors"),
            published = optString("published"),
            doi = optString("doi"),
            narratorId = optString("narratorId", "android:default"),
            bookmark = optInt("bookmark").coerceIn(0, text.length),
            annotations = annotations,
            speakerVoices = speakers,
        )
    }

    private companion object {
        const val KEY_DOCUMENTS = "documents"
        const val KEY_BACKEND_URL = "backend_url"
        const val KEY_API_TOKEN = "api_token"
        const val KEY_PRONUNCIATIONS = "pronunciations"
        const val KEY_HIGH_CONTRAST = "high_contrast"
        const val KEY_DYSLEXIA = "dyslexia_friendly"
        const val KEY_REMOVE_CITATIONS = "remove_citation_markers"
        const val KEY_VOICE_DESIGN = "voice_design_description"
    }
}
