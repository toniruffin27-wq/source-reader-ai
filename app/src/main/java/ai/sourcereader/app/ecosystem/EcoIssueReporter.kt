package ai.sourcereader.app.ecosystem

import ai.sourcereader.app.data.Http
import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Local issue outbox and GitHub Issues transport. It never accepts document content. */
class EcoIssueReporter(
    context: Context,
    private val scope: CoroutineScope,
    private val tokenProvider: () -> String,
    private val appVersion: String,
    private val apiBaseUrl: String = "https://api.github.com",
    private val appId: String = Ecosystem.APP_ID,
    private val notify: EcoNotify = EcoNotify(context),
) {
    private val file = File(context.applicationContext.filesDir, "ecosystem/issue_outbox.json")
    private val mutation = Any()
    private val flushLock = Mutex()
    private val outbox = IssueOutbox(runCatching { file.takeIf(File::isFile)?.readText() }.getOrNull())

    fun report(
        severity: String,
        category: String,
        code: String,
        message: String,
        screen: String = "",
        operation: String = "",
        stack: String = "",
        durationMs: Long = 0,
        now: Long = System.currentTimeMillis(),
        dispatch: Boolean = true,
    ): IssueEvent {
        val event = EcosystemProtocol.create(
            appVersion = appVersion, severity = severity, category = category, code = code, message = message,
            screen = screen, operation = operation, stack = stack, durationMs = durationMs, now = now, app = appId,
        )
        val added = synchronized(mutation) {
            val result = outbox.add(event, now)
            if (result) persistLocked()
            result
        }
        if (added && dispatch) scope.launch { flush(now) }
        return event
    }

    fun pendingCount(): Int = synchronized(mutation) { outbox.size }

    /** Sends due events. Missing PAT or network errors keep them queued and warn only once per fingerprint. */
    suspend fun flush(now: Long = System.currentTimeMillis()): Int = flushLock.withLock {
        val due = synchronized(mutation) { outbox.due(now) }
        if (due.isEmpty()) return@withLock 0
        val token = tokenProvider().trim()
        if (token.isBlank()) {
            due.forEach { pending ->
                synchronized(mutation) {
                    outbox.markFailed(pending.event.id, now, "GitHub access is not configured.")
                    warnOnceLocked(pending.event)
                    persistLocked()
                }
            }
            return@withLock 0
        }
        var sent = 0
        for (pending in due) {
            val event = pending.event
            val result = runCatching { post(event, token) }
            synchronized(mutation) {
                result.onSuccess {
                    outbox.markReported(event.id)
                    sent++
                }.onFailure { failure ->
                    outbox.markFailed(event.id, now, failure.message ?: "GitHub request failed.")
                    warnOnceLocked(pending.event)
                }
                persistLocked()
            }
        }
        sent
    }

    private suspend fun post(event: IssueEvent, token: String) = withContext(Dispatchers.IO) {
        val payload = Http.json.encodeToString(IssueEvent.serializer(), event)
        val labels = listOf("issue-event", "app:${event.app}", "severity:${event.severity}")
        val title = "[IssueEvent] ${EcosystemProtocol.issueTitle(event)}"
        val body = summary(event) + "\n\n```json\n" + payload.replace("```", "'''") + "\n```"
        val request = buildJsonObject {
            put("title", title.take(120))
            put("body", body)
            putJsonArray("labels") { labels.forEach { add(it) } }
        }
        val response = Http.open(
            "$apiBaseUrl/repos/${Ecosystem.SOURCE_HUB_REPO}/issues",
            body = request.toString(),
            token = token,
            accept = "application/vnd.github+json",
            headers = mapOf("X-GitHub-Api-Version" to "2022-11-28"),
            readTimeoutMs = 30_000,
        )
        response.stream.close()
    }

    private fun summary(event: IssueEvent): String = buildString {
        appendLine("Source AI Reader reported an issue.")
        appendLine()
        appendLine("- App: `${event.app}`")
        appendLine("- Version: `${event.appVersion}`")
        appendLine("- Severity: `${event.severity}`")
        appendLine("- Category: `${event.category}`")
        appendLine("- Code: `${event.code}`")
        if (event.context.screen.isNotBlank()) appendLine("- Screen: `${event.context.screen}`")
        if (event.context.operation.isNotBlank()) appendLine("- Operation: `${event.context.operation}`")
        appendLine()
        append("Summary: ${event.message}")
    }

    private fun warnOnceLocked(event: IssueEvent) {
        if (!outbox.shouldNotifyFailure(event.fingerprint)) return
        outbox.markFailureNotified(event.fingerprint)
        notify.issueWarning(event.code.hashCode(), "An issue report is saved on this tablet and will send when GitHub access is available.")
    }

    private fun persistLocked() {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(outbox.encode())
        check(temporary.renameTo(file)) { "Could not save the issue outbox." }
    }
}
