package ai.sourcereader.app.ecosystem

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PendingIssue(
    val event: IssueEvent,
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0,
    val lastError: String = "",
)

@Serializable
private data class OutboxFile(
    val version: Int = 1,
    val pending: List<PendingIssue> = emptyList(),
    val notifiedFingerprints: List<String> = emptyList(),
)

/** Pure, persisted retry queue. Network and Android code stays outside this class. */
class IssueOutbox(initial: String? = null) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var pending: MutableList<PendingIssue> = mutableListOf()
    private var notified: MutableList<String> = mutableListOf()

    init {
        if (!initial.isNullOrBlank()) {
            runCatching { json.decodeFromString<OutboxFile>(initial) }.getOrNull()?.let { file ->
                pending = file.pending.filter { EcosystemProtocol.isValid(it.event) }.toMutableList()
                notified = file.notifiedFingerprints.takeLast(MAX_NOTIFIED).toMutableList()
            }
        }
    }

    val size: Int get() = pending.size

    fun events(): List<IssueEvent> = pending.map { it.event }

    /** Returns false when the same fingerprinted event is already waiting. */
    fun add(event: IssueEvent, now: Long = System.currentTimeMillis()): Boolean {
        require(EcosystemProtocol.isValid(event)) { "IssueEvent does not match the shared schema." }
        if (pending.any { it.event.fingerprint == event.fingerprint && it.event.dedupeKey == event.dedupeKey }) return false
        pending += PendingIssue(event = event, nextAttemptAt = now)
        return true
    }

    fun due(now: Long = System.currentTimeMillis()): List<PendingIssue> = pending.filter { it.nextAttemptAt <= now }

    fun markReported(id: String) {
        pending.removeAll { it.event.id == id }
    }

    /** Backoff is 1 minute, 5 minutes, 15 minutes, then 1 hour for every later attempt. */
    fun markFailed(id: String, now: Long, error: String) {
        val index = pending.indexOfFirst { it.event.id == id }
        if (index < 0) return
        val current = pending[index]
        val attempts = current.attempts + 1
        val delay = BACKOFF_MS[(attempts - 1).coerceAtMost(BACKOFF_MS.lastIndex)]
        pending[index] = current.copy(attempts = attempts, nextAttemptAt = now + delay, lastError = EcosystemProtocol.redact(error, 200))
    }

    fun shouldNotifyFailure(fingerprint: String): Boolean = fingerprint !in notified

    fun markFailureNotified(fingerprint: String) {
        if (fingerprint !in notified) notified += fingerprint
        while (notified.size > MAX_NOTIFIED) notified.removeAt(0)
    }

    fun encode(): String = json.encodeToString(OutboxFile(version = 1, pending = pending.toList(), notifiedFingerprints = notified.toList()))

    companion object {
        val BACKOFF_MS = longArrayOf(60_000L, 300_000L, 900_000L, 3_600_000L)
        private const val MAX_NOTIFIED = 200
    }
}
