package ai.sourcereader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {
    @Test
    fun remoteTrafficMustBeHttpsAndCleartextIsLoopbackOnly() {
        assertEquals("127.0.0.1", Http.parse("http://127.0.0.1:8787/api/tts").host)
        assertEquals("localhost", Http.parse("http://localhost:11434/v1/chat/completions").host)
        assertEquals("example.com", Http.parse("https://example.com/article").host)
        assertTrue(Http.isLoopbackHost("127.0.0.1"))
        assertTrue(Http.isLoopbackHost("localhost"))
        assertTrue(Http.isLoopbackHost("[::1]"))
        assertFalse(Http.isLoopbackHost("192.168.1.20"))
    }

    @Test
    fun lanAndPublicCleartextAddressesAreRefused() {
        listOf("http://192.168.1.20:8880", "http://10.0.0.5:11434", "http://example.com", "http://172.16.0.3", "ftp://127.0.0.1").forEach { address ->
            assertThrows(address, IllegalArgumentException::class.java) { Http.parse(address) }
        }
    }
}
