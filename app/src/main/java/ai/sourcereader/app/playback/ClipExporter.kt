package ai.sourcereader.app.playback

import ai.sourcereader.app.audio.M4aWriter
import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.Wav
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class ExportFormat(val label: String, val extension: String, val mime: String) {
    M4A("M4A", "m4a", "audio/mp4"),
    WAV("WAV", "wav", "audio/wav"),
}

/** Writes any stretch of a document to an audio file, trimmed to the exact words chosen. */
class ClipExporter(private val player: PlayerController, private val directory: File) {
    suspend fun export(document: OpenDocument, start: Int, end: Int, name: String, format: ExportFormat, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val units = document.plan.units
        val indices = units.indices.filter { units[it].sentence.start < end && units[it].sentence.end > start }
        require(indices.isNotEmpty()) { "There is no spoken text in that selection." }
        directory.mkdirs()
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]+"), "").trim().take(60).ifBlank { "Clip" }
        val file = File(directory, "$safe.${format.extension}")

        suspend fun piece(position: Int): Pcm {
            val index = indices[position]
            val clip = player.clip(index)
            val pcm = Wav.read(clip.file.readBytes())
            val sentence = units[index].sentence
            val words = clip.timings.words
            val from = if (start > sentence.start) words.firstOrNull { it.end > start }?.startMs?.minus(40)?.coerceAtLeast(0) ?: 0 else 0
            val to = if (end < sentence.end) words.lastOrNull { it.start < end }?.endMs?.plus(120) ?: pcm.durationMs else pcm.durationMs
            return pcm.slice(pcm.msToIndex(from), pcm.msToIndex(to))
        }

        when (format) {
            ExportFormat.M4A -> M4aWriter(file, NarrationRenderer.RATE).use { writer ->
                for (i in indices.indices) {
                    ensureActive()
                    writer.write(piece(i))
                    onProgress((i + 1f) / indices.size)
                }
            }
            ExportFormat.WAV -> {
                var samples = 0L
                file.outputStream().use { out ->
                    out.write(Wav.header(0, NarrationRenderer.RATE))
                    for (i in indices.indices) {
                        ensureActive()
                        val pcm = piece(i)
                        out.write(Wav.toPcm16(pcm.samples))
                        samples += pcm.samples.size
                        onProgress((i + 1f) / indices.size)
                    }
                }
                java.io.RandomAccessFile(file, "rw").use { it.write(Wav.header(samples, NarrationRenderer.RATE)) }
            }
        }
        file
    }
}
