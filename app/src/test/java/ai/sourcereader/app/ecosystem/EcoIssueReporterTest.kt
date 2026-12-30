package ai.sourcereader.app.ecosystem

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EcoIssueReporterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val server = MockWebServer()

    @Before
    fun start() {
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun issuePostsToGitHubWithSharedLabelsAndNoSecrets() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("{\"number\":1}"))
        val now = 1_800_000_000_000L
        val reporter = EcoIssueReporter(context, scope, { "test-pat" }, "1.4.0", apiBaseUrl = "http://127.0.0.1:${server.port}")
        reporter.report(
            severity = "error", category = "network", code = "IMPORT_FAILED",
            message = "Bearer hidden-token and user@example.com failed", screen = "Home", operation = "import", now = now, dispatch = false,
        )
        assertEquals(1, reporter.pendingCount())
        assertEquals(1, reporter.flush(now))
        assertEquals(0, reporter.pendingCount())

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/repos/toniruffin27-wq/Source-Hub/issues", request.path)
        assertEquals("Bearer test-pat", request.getHeader("Authorization"))
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"issue-event\""))
        assertTrue(body.contains("\"app:source_ai_reader\""))
        assertTrue(body.contains("\"severity:error\""))
        assertTrue(body.contains("[IssueEvent] source_ai_reader IMPORT_FAILED"))
        assertTrue(body.contains("```json"))
        assertFalse(body.contains("hidden-token"))
        assertFalse(body.contains("user@example.com"))
    }

    @Test
    fun missingTokenKeepsEventAndRetriesAfterBackoff() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("{\"number\":2}"))
        val now = 1_800_000_000_000L
        var pat = ""
        val reporter = EcoIssueReporter(context, scope, { pat }, "1.4.0", apiBaseUrl = "http://127.0.0.1:${server.port}")
        reporter.report("warning", "sync", "SYNC_SKIPPED", "The page was unavailable.", operation = "import", now = now, dispatch = false)
        reporter.report("warning", "sync", "SYNC_SKIPPED", "The page was unavailable.", operation = "import", now = now, dispatch = false)
        assertEquals("same fingerprint is deduplicated", 1, reporter.pendingCount())
        assertEquals(0, reporter.flush(now))
        assertEquals(1, reporter.pendingCount())
        assertEquals("not due before one minute", 0, reporter.flush(now + 59_999))

        pat = "test-pat"
        assertEquals(1, reporter.flush(now + 60_000))
        assertEquals(0, reporter.pendingCount())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun serverRejectionKeepsTheEventForRetry() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("{\"message\":\"nope\"}"))
        val now = 1_800_000_000_000L
        val reporter = EcoIssueReporter(context, scope, { "test-pat" }, "1.4.0", apiBaseUrl = "http://127.0.0.1:${server.port}")
        reporter.report("error", "runtime", "EXPORT_FAILED", "Could not export audio.", operation = "export", now = now, dispatch = false)
        assertEquals(0, reporter.flush(now))
        assertEquals(1, reporter.pendingCount())
        assertEquals(0, reporter.flush(now + 1_000))
    }
}
