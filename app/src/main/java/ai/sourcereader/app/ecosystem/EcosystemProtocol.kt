package ai.sourcereader.app.ecosystem

import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Shared values from docs/ecosystem/schemas.json. Keep these in step with the other four apps. */
object Ecosystem {
    const val APP_ID = "source_ai_reader"
    const val SOURCE_HUB_REPO = "toniruffin27-wq/Source-Hub"
    val APPS = setOf("source_hub", "great_source_ai", "source_bots", "source_ai_reader", "source_music")
    val SEVERITIES = setOf("error", "warning", "info")
    val CATEGORIES = setOf("runtime", "build", "sync", "network", "logic")
}

@Serializable
data class IssueContext(
    val screen: String = "",
    val operation: String = "",
)

/** One validated event for the GitHub Issues queue. It never contains document text or secrets. */
@Serializable
data class IssueEvent(
    val id: String,
    @SerialName("created_at") val createdAt: String,
    val app: String,
    @SerialName("app_version") val appVersion: String,
    val severity: String,
    val category: String,
    val code: String,
    val message: String,
    val context: IssueContext = IssueContext(),
    val stack: String = "",
    val fingerprint: String,
    @SerialName("dedupe_key") val dedupeKey: String,
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("reported_to_hub") val reportedToHub: Boolean = false,
) {
    fun markReported(): IssueEvent = copy(reportedToHub = true)
}

object EcosystemProtocol {
    private val TOKEN = Regex("(?i)\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b")
    private val BEARER = Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val SECRET_FIELD = Regex("(?i)\\b(token|password|passwd|secret|authorization)(\\s*[=:]\\s*)([^\\s,;]+)")
    private val EMAIL = Regex("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b")
    private val UUID_TEXT = Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b")
    private val LONG_HEX = Regex("(?i)\\b[0-9a-f]{24,}\\b")
    private val DIGITS = Regex("\\d+")
    private val SPACES = Regex("\\s+")
    private val CODE = Regex("^[A-Za-z0-9_.-]{1,64}$")
    private val HEX64 = Regex("^[a-f0-9]{64}$")

    fun timestamp(epochMs: Long): String = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs))

    /** Removes credentials and personal data before text reaches the outbox, a notification or GitHub. */
    fun redact(value: String, limit: Int = 500): String = value
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace(TOKEN, "[redacted-token]")
        .replace(BEARER, "$1[redacted]")
        .replace(SECRET_FIELD, "$1$2[redacted]")
        .replace(EMAIL, "[redacted-email]")
        .take(limit)
        .trim()

    fun normalizeMessage(message: String): String = message
        .lowercase()
        .replace(UUID_TEXT, "#")
        .replace(LONG_HEX, "#")
        .replace(EMAIL, "#")
        .replace(DIGITS, "#")
        .replace(SPACES, " ")
        .trim()

    fun fingerprint(app: String, code: String, message: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$app:$code:${normalizeMessage(message)}".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun dedupeKey(app: String, fingerprint: String): String = "$app:$fingerprint"

    fun create(
        appVersion: String,
        severity: String,
        category: String,
        code: String,
        message: String,
        screen: String = "",
        operation: String = "",
        stack: String = "",
        durationMs: Long = 0,
        now: Long = System.currentTimeMillis(),
        app: String = Ecosystem.APP_ID,
    ): IssueEvent {
        require(severity in Ecosystem.SEVERITIES) { "Unknown issue severity." }
        require(category in Ecosystem.CATEGORIES) { "Unknown issue category." }
        require(CODE.matches(code)) { "Issue code must use 1-64 letters, digits, dots, dashes or underscores." }
        val cleanMessage = redact(message, 1_000).ifBlank { "Unspecified failure." }
        val cleanStack = redact(stack, 4_000)
        val fingerprint = fingerprint(app, code, cleanMessage)
        return IssueEvent(
            id = UUID.randomUUID().toString(),
            createdAt = timestamp(now),
            app = app,
            appVersion = appVersion.ifBlank { "unknown" }.take(40),
            severity = severity,
            category = category,
            code = code,
            message = cleanMessage,
            context = IssueContext(screen.take(80), operation.take(80)),
            stack = cleanStack,
            fingerprint = fingerprint,
            dedupeKey = dedupeKey(app, fingerprint),
            durationMs = durationMs.coerceAtLeast(0),
            reportedToHub = false,
        )
    }

    /** Returns every contract problem; an empty list means the event is safe to put on the queue. */
    fun validate(event: IssueEvent): List<String> = buildList {
        runCatching { UUID.fromString(event.id) }.onFailure { add("id must be a UUID") }
        runCatching { Instant.parse(event.createdAt) }.onFailure { add("created_at must be ISO-8601 UTC") }
        if (event.app !in Ecosystem.APPS) add("app is not an ecosystem app")
        if (event.appVersion.isBlank()) add("app_version is required")
        if (event.severity !in Ecosystem.SEVERITIES) add("severity is not allowed")
        if (event.category !in Ecosystem.CATEGORIES) add("category is not allowed")
        if (!CODE.matches(event.code)) add("code is not valid")
        if (event.message.isBlank() || event.message.length > 1_000) add("message is outside 1-1000 characters")
        if (event.context.screen.length > 80 || event.context.operation.length > 80) add("context is too long")
        if (event.stack.length > 8_000) add("stack is too long")
        if (!HEX64.matches(event.fingerprint)) add("fingerprint must be 64 lowercase hex characters")
        if (event.dedupeKey.isBlank() || event.dedupeKey.length > 200) add("dedupe_key is not valid")
        if (event.durationMs < 0) add("duration_ms must not be negative")
    }

    fun isValid(event: IssueEvent): Boolean = validate(event).isEmpty()

    fun issueTitle(event: IssueEvent): String = "${event.app} ${event.code}: ${redact(event.message, 64).ifBlank { "issue" }}"
}
