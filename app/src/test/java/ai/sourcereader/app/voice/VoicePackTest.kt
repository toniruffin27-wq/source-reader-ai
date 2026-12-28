package ai.sourcereader.app.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class VoicePackTest {
    @Test
    fun theBundledPackInstallsOfflineAndDamageIsNoticed() = runBlocking {
        val packs = VoicePackManager(ApplicationProvider.getApplicationContext<Context>())
        val pack = VoicePacks.bundled
        assertFalse(packs.isInstalled(pack))
        packs.install(pack)
        assertEquals(PackState.Installed, packs.states.value[pack.id])
        assertTrue(packs.verify(pack))

        File(packs.directory(pack), "voices.bin").writeBytes(ByteArray(0))
        assertFalse(packs.verify(pack))
        assertFalse(packs.isInstalled(pack))
        packs.install(pack)
        assertTrue(packs.verify(pack))
    }
}
