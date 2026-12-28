package ai.sourcereader.app.data

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.Wav
import ai.sourcereader.app.audio.WordSpan
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.Serializable

@Serializable
data class ClipTimings(val durationMs: Long, val words: List<WordSpan>, val voiceId: String = "", val fallbackReason: String? = null)

class CachedClip(val file: File, val timings: ClipTimings)

/** Rendered sentences on disk, least recently played removed first. This is what plays offline. */
class AudioCache(private val directory: File, private val limitBytes: () -> Long) {
    init {
        directory.mkdirs()
    }

    fun find(key: String): CachedClip? {
        val audio = audio(key)
        if (!audio.isFile) return null
        val timings = runCatching { Http.json.decodeFromString<ClipTimings>(sidecar(key).readText()) }.getOrNull() ?: return null
        audio.setLastModified(System.currentTimeMillis())
        return CachedClip(audio, timings)
    }

    fun contains(key: String) = audio(key).isFile

    @Synchronized
    fun store(key: String, pcm: Pcm, timings: ClipTimings): CachedClip {
        val target = audio(key)
        val temporary = File(directory, "${target.name}.tmp")
        Wav.write(temporary, pcm)
        sidecar(key).writeText(Http.json.encodeToString(ClipTimings.serializer(), timings))
        check(temporary.renameTo(target)) { "Could not save audio to device storage." }
        trim(target)
        return CachedClip(target, timings)
    }

    fun sizeBytes(): Long = directory.listFiles().orEmpty().sumOf { it.length() }

    @Synchronized
    fun clear() {
        directory.listFiles().orEmpty().forEach { it.delete() }
    }

    private fun trim(keep: File) {
        val files = directory.listFiles { file -> file.extension == "wav" }.orEmpty()
        var total = files.sumOf { it.length() }
        val limit = limitBytes()
        if (total <= limit) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= limit * 9 / 10) return
            if (file == keep) continue
            total -= file.length()
            file.delete()
            File(directory, "${file.nameWithoutExtension}.json").delete()
        }
    }

    private fun audio(key: String) = File(directory, "$key.wav")
    private fun sidecar(key: String) = File(directory, "$key.json")

    companion object {
        fun key(vararg parts: Any?): String = MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("\u0001").toByteArray(Charsets.UTF_8)).take(16).joinToString("") { "%02x".format(it) }
    }
}
