package ai.sourcereader.app.voice

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VoicePackDownloadTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun archive(): ByteArray {
        val compressed = ByteArrayOutputStream()
        BZip2CompressorOutputStream(compressed).use { bz ->
            TarArchiveOutputStream(bz).use { tar ->
                val bytes = "fake model".toByteArray()
                tar.putArchiveEntry(TarArchiveEntry("pack/model.onnx").apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return compressed.toByteArray()
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun pack(id: String, sha256: String) = VoicePack(
        id = id, title = "Test pack", summary = "Test download", family = ModelFamily.PIPER, archive = "test", sha256 = sha256,
        sizeMb = 1, voices = emptyList(), license = "Test only",
    )

    @Test
    fun verifiedDownloadInstallsAndDamagedDownloadFails() = runBlocking {
        val bytes = archive()
        val manager = VoicePackManager(context) { ByteArrayInputStream(bytes) }

        val good = pack("download-good", digest(bytes))
        manager.install(good) { progress -> assertTrue(progress in 0f..1f) }
        assertEquals(PackState.Installed, manager.states.value[good.id])
        assertTrue(manager.verify(good))

        val bad = pack("download-bad", "0".repeat(64))
        val failure = assertThrows(Exception::class.java) { runBlocking { manager.install(bad) } }
        assertTrue(failure.message.orEmpty().contains("damaged"))
        assertFalse(manager.isInstalled(bad))
        assertTrue(manager.states.value[bad.id] is PackState.Failed)
    }
}
