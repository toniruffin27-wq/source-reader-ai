package ai.sourcereader.app.voice

import ai.sourcereader.app.data.Http
import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

sealed interface PackState {
    data object Available : PackState
    data class Working(val progress: Float, val unpacking: Boolean) : PackState
    data object Installed : PackState
    data class Failed(val message: String) : PackState
}

/** Installs voice packs from the APK or the network. A pack directory only appears once complete. */
class VoicePackManager(
    private val context: Context,
    private val download: (VoicePack) -> InputStream = { Http.open(it.url).stream },
) {
    private val root = File(context.filesDir, "voicepacks").apply { mkdirs() }
    private val lock = Mutex()
    private val mutableStates = MutableStateFlow(VoicePacks.english.associate { it.id to if (directory(it).isDirectory) PackState.Installed else PackState.Available })
    val states: StateFlow<Map<String, PackState>> = mutableStates.asStateFlow()

    init {
        root.listFiles { file -> file.name.endsWith(PARTIAL) }?.forEach { it.deleteRecursively() }
    }

    fun directory(pack: VoicePack) = File(root, "${pack.id}-${pack.sha256.take(8)}")

    fun isInstalled(pack: VoicePack) = directory(pack).isDirectory

    fun asset(path: String): ByteArray = context.assets.open(path).use { it.readBytes() }

    /**
     * The speech runtime ends the whole process when a model file is short or missing, so every pack
     * is checked against the sizes recorded at install before it is loaded.
     */
    fun verify(pack: VoicePack): Boolean {
        val folder = directory(pack)
        val listed = runCatching { File(folder, MANIFEST).readLines() }.getOrNull()?.filter(String::isNotBlank).orEmpty()
        val intact = listed.isNotEmpty() && listed.all { line -> File(folder, line.substringAfter(' ')).length() == line.substringBefore(' ').toLongOrNull() }
        if (!intact) {
            folder.deleteRecursively()
            set(pack, PackState.Available)
        }
        return intact
    }

    suspend fun install(pack: VoicePack, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (isInstalled(pack)) return@withLock
            set(pack, PackState.Working(0f, unpacking = pack.bundled))
            val partial = File(root, pack.id + PARTIAL)
            partial.deleteRecursively()
            try {
                val total = pack.sizeMb * 1024L * 1024L
                val source = if (pack.bundled) context.assets.open("voicepacks/${pack.id}.tar.bz2") else download(pack)
                source.use { unpack(it, partial, pack, total, onProgress) }
                check(partial.walk().any { it.extension == "onnx" }) { "The voice pack is incomplete." }
                File(partial, MANIFEST).writeText(partial.walk().filter(File::isFile).joinToString("\n") { "${it.length()} ${it.relativeTo(partial).path}" })
                check(partial.renameTo(directory(pack))) { "Could not save the voice pack." }
                set(pack, PackState.Installed)
            } catch (failure: Exception) {
                partial.deleteRecursively()
                if (failure is kotlinx.coroutines.CancellationException) {
                    set(pack, PackState.Available)
                } else {
                    set(pack, PackState.Failed(failure.message ?: "Download failed."))
                }
                throw failure
            }
        }
    }

    fun remove(pack: VoicePack) {
        if (pack.bundled) return
        directory(pack).deleteRecursively()
        set(pack, PackState.Available)
    }

    private fun CoroutineScope.unpack(source: InputStream, target: File, pack: VoicePack, total: Long, onProgress: (Float) -> Unit) {
        target.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        val counted = Counting(source, digest) { read ->
            val progress = (read.toFloat() / total).coerceIn(0f, 0.99f)
            set(pack, PackState.Working(progress, pack.bundled))
            onProgress(progress)
        }
        val buffered = BufferedInputStream(counted, 1 shl 16)
        TarArchiveInputStream(BZip2CompressorInputStream(buffered)).use { tar ->
            while (true) {
                ensureActive()
                val entry = tar.nextEntry ?: break
                val relative = entry.name.removePrefix("./").substringAfter('/', "")
                if (relative.isEmpty() || entry.isDirectory || !entry.isFile) continue
                val file = File(target, relative)
                require(file.canonicalPath.startsWith(target.canonicalPath + File.separator)) { "The voice pack contains an unsafe path." }
                file.parentFile?.mkdirs()
                file.outputStream().use { tar.copyTo(it, 1 shl 16) }
            }
            while (buffered.read(ByteArray(1 shl 14)) >= 0) Unit
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        check(actual == pack.sha256) { "The download was damaged. Please try again." }
    }

    private fun set(pack: VoicePack, state: PackState) {
        mutableStates.value += pack.id to state
    }

    private class Counting(input: InputStream, private val digest: MessageDigest, private val onProgress: (Long) -> Unit) : FilterInputStream(input) {
        private var total = 0L
        private var reported = 0L

        override fun read(): Int = super.read().also { if (it >= 0) count(byteArrayOf(it.toByte()), 0, 1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(b, off, it) }

        private fun count(bytes: ByteArray, offset: Int, length: Int) {
            digest.update(bytes, offset, length)
            total += length
            if (total - reported > 256 * 1024) {
                reported = total
                onProgress(total)
            }
        }
    }

    private companion object {
        const val PARTIAL = ".partial"
        const val MANIFEST = "manifest.txt"
    }
}
