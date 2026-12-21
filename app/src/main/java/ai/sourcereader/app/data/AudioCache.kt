package ai.sourcereader.app.data

import android.content.Context
import ai.sourcereader.app.voice.SpeechAudio
import ai.sourcereader.app.voice.AlignedCharacter
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

class AudioCache(context: Context) {
    private val directory = File(context.filesDir, "reader-audio").apply {
        if (!exists()) check(mkdirs()) { "Could not create the offline audio cache." }
    }

    fun find(key: String): File? = audioFile(key).takeIf(File::isFile)

    fun alignment(key: String): List<AlignedCharacter> {
        val metadata = File(directory, "${sha256(key)}.json")
        if (!metadata.isFile) return emptyList()
        return runCatching {
            val array = JSONObject(metadata.readText()).optJSONArray("alignment") ?: JSONArray()
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                AlignedCharacter(item.optString("character"), item.optLong("startMs"), item.optLong("endMs"))
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun getOrWrite(key: String, audio: SpeechAudio): File {
        val file = audioFile(key)
        if (!file.exists()) {
            file.writeBytes(audio.bytes)
            val json = JSONArray()
            audio.alignment.forEach { point ->
                json.put(JSONObject().put("character", point.character).put("startMs", point.startMs).put("endMs", point.endMs))
            }
            File(directory, "${sha256(key)}.json").writeText(JSONObject().put("alignment", json).toString())
            trim(MAX_CACHE_BYTES, keep = file)
        }
        return file
    }

    @Synchronized
    fun trim(maxBytes: Long = MAX_CACHE_BYTES, keep: File? = null) {
        val files = directory.listFiles()?.filter { it.isFile }.orEmpty()
        var size = files.sumOf(File::length)
        for (file in files.filter { it.extension == "mp3" }.sortedBy(File::lastModified)) {
            if (size <= maxBytes) break
            if (file == keep) continue
            val length = file.length()
            check(file.delete()) { "Could not remove old offline audio." }
            val metadata = File(directory, "${file.nameWithoutExtension}.json")
            val metadataLength = metadata.length()
            if (metadata.exists()) check(metadata.delete()) { "Could not remove old audio timings." }
            size -= length + metadataLength
        }
    }

    private fun audioFile(key: String) = File(directory, "${sha256(key)}.mp3")

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_CACHE_BYTES = 500L * 1024 * 1024
    }
}
