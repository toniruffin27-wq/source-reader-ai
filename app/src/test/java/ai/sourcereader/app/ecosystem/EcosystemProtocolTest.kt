package ai.sourcereader.app.ecosystem

import ai.sourcereader.app.repoFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EcosystemProtocolTest {
    private fun event(
        code: String = "IMPORT_FAILED",
        message: String = "Could not open the page: timeout 1234",
        now: Long = 1_800_000_000_000L,
    ) = EcosystemProtocol.create(
        appVersion = "1.4.0", severity = "error", category = "network", code = code, message = message,
        screen = "Home", operation = "import", now = now,
    )

    @Test
    fun schemaDocumentContainsEverySharedMessage() {
        val root = Json.parseToJsonElement(repoFile("docs/ecosystem/schemas.json").readText()).jsonObject
        val defs = root.getValue("\$defs").jsonObject
        listOf("IdeaBrief", "BotPlan", "BuildPacket", "GitHubRun", "BuildReport", "IssueEvent").forEach { assertNotNull(it, defs[it]) }
        val issue = defs.getValue("IssueEvent").jsonObject.getValue("properties").jsonObject
        listOf("app", "app_version", "severity", "category", "code", "message", "context", "fingerprint", "dedupe_key", "duration_ms", "reported_to_hub").forEach {
            assertNotNull("IssueEvent.$it", issue[it])
        }
    }

    @Test
    fun createdEventsValidateAndFingerprintIgnoresUuidsAndNumbers() {
        val first = event(message = "Timeout 1234 at 2026-12-30T12:00:00Z")
        val second = event(message = "timeout 9999 at 2027-01-01T00:00:00Z", now = 1_800_000_000_500L)
        assertTrue(EcosystemProtocol.validate(first).isEmpty())
        assertEquals(Ecosystem.APP_ID, first.app)
        assertEquals(first.fingerprint, second.fingerprint)
        assertEquals("source_ai_reader:${first.fingerprint}", first.dedupeKey)
        assertEquals(64, first.fingerprint.length)
    }

    @Test
    fun redactionRemovesTokensAndEmailsBeforeStorage() {
        val dirty = "Bearer abc.def token=ghp_secret1234567890 password: hunter2 user@example.com failed"
        val cleaned = EcosystemProtocol.redact(dirty)
        assertFalse(cleaned.contains("abc.def"))
        assertFalse(cleaned.contains("ghp_secret1234567890"))
        assertFalse(cleaned.contains("hunter2"))
        assertFalse(cleaned.contains("user@example.com"))
        val created = event(message = dirty)
        assertFalse(created.message.contains("user@example.com"))
        assertTrue(EcosystemProtocol.isValid(created))
    }

    @Test
    fun validatorRejectsBadFields() {
        val base = event()
        assertFalse(EcosystemProtocol.isValid(base.copy(severity = "fatal")))
        assertFalse(EcosystemProtocol.isValid(base.copy(category = "ui")))
        assertFalse(EcosystemProtocol.isValid(base.copy(code = "bad code!")))
        assertFalse(EcosystemProtocol.isValid(base.copy(fingerprint = "abc")))
        assertFalse(EcosystemProtocol.isValid(base.copy(createdAt = "yesterday")))
        assertFalse(EcosystemProtocol.isValid(base.copy(durationMs = -1)))
    }

    @Test
    fun outboxDeduplicatesBacksOffAndPersists() {
        val first = event()
        val second = event(message = "Another failure 77")
        val outbox = IssueOutbox()
        assertTrue(outbox.add(first, now = 1_000))
        assertFalse(outbox.add(first.copy(id = java.util.UUID.randomUUID().toString()), now = 1_000))
        assertTrue(outbox.add(second, now = 1_000))
        assertEquals(2, outbox.size)
        assertEquals(2, outbox.due(1_000).size)

        outbox.markFailed(first.id, now = 1_000, error = "offline")
        assertTrue(outbox.due(60_999).none { it.event.id == first.id })
        assertEquals(1, outbox.due(61_000).count { it.event.id == first.id })
        outbox.markFailed(first.id, now = 1_000, error = "offline")
        assertTrue(outbox.due(300_999).none { it.event.id == first.id })
        outbox.markFailed(first.id, now = 1_000, error = "offline")
        assertTrue(outbox.due(900_999).none { it.event.id == first.id })
        outbox.markFailed(first.id, now = 1_000, error = "offline")
        assertTrue(outbox.due(3_600_999).none { it.event.id == first.id })

        assertTrue(outbox.shouldNotifyFailure(first.fingerprint))
        outbox.markFailureNotified(first.fingerprint)
        assertFalse(outbox.shouldNotifyFailure(first.fingerprint))

        val restored = IssueOutbox(outbox.encode())
        assertEquals(2, restored.size)
        assertFalse(restored.shouldNotifyFailure(first.fingerprint))
        restored.markReported(first.id)
        assertEquals(1, restored.size)
    }

    @Test
    fun notificationChannelsMatchTheSharedContract() {
        assertEquals("source_status", EcoChannel.STATUS.id)
        assertEquals("ecosystem_issues", EcoChannel.ISSUES.id)
        assertEquals("playback", EcoChannel.PLAYBACK.id)
        assertEquals(EcoChannel.STATUS, EcoChannelPolicy.channelFor(EcoNoticeKind.STATUS_START))
        assertEquals(EcoChannel.STATUS, EcoChannelPolicy.channelFor(EcoNoticeKind.STATUS_DONE))
        assertEquals(EcoChannel.ISSUES, EcoChannelPolicy.channelFor(EcoNoticeKind.ISSUE_WARNING))
        assertEquals(EcoChannel.ISSUES, EcoChannelPolicy.channelFor(EcoNoticeKind.ISSUE_ERROR))
        assertEquals(EcoChannel.ISSUES, EcoChannelPolicy.channelFor(EcoNoticeKind.LOCKOUT))
        assertEquals(EcoChannel.PLAYBACK, EcoChannelPolicy.channelFor(EcoNoticeKind.PLAYBACK))
        assertEquals(EcoImportance.HIGH, EcoChannel.ISSUES.importance)
        assertFalse(EcoChannelPolicy.sanitize("Bearer hidden-token").contains("hidden-token"))
    }
}
