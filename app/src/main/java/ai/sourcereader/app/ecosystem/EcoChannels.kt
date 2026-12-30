package ai.sourcereader.app.ecosystem

enum class EcoImportance { LOW, DEFAULT, HIGH }

enum class EcoChannel(val id: String, val importance: EcoImportance) {
    STATUS("source_status", EcoImportance.DEFAULT),
    ISSUES("ecosystem_issues", EcoImportance.HIGH),
    PLAYBACK("playback", EcoImportance.LOW),
}

enum class EcoNoticeKind { STATUS_START, STATUS_DONE, ISSUE_WARNING, ISSUE_ERROR, PLAYBACK, LOCKOUT }

/** One policy for every app so channel names and importance never drift. */
object EcoChannelPolicy {
    fun channelFor(kind: EcoNoticeKind): EcoChannel = when (kind) {
        EcoNoticeKind.STATUS_START, EcoNoticeKind.STATUS_DONE -> EcoChannel.STATUS
        EcoNoticeKind.ISSUE_WARNING, EcoNoticeKind.ISSUE_ERROR, EcoNoticeKind.LOCKOUT -> EcoChannel.ISSUES
        EcoNoticeKind.PLAYBACK -> EcoChannel.PLAYBACK
    }

    fun titleFor(kind: EcoNoticeKind): String = when (kind) {
        EcoNoticeKind.STATUS_START -> "Working"
        EcoNoticeKind.STATUS_DONE -> "Finished"
        EcoNoticeKind.ISSUE_WARNING -> "Issue saved for later"
        EcoNoticeKind.ISSUE_ERROR -> "Something went wrong"
        EcoNoticeKind.PLAYBACK -> "Now playing"
        EcoNoticeKind.LOCKOUT -> "App locked"
    }

    fun sanitize(text: String): String = EcosystemProtocol.redact(text, 180).ifBlank { "Source AI Reader" }
}
