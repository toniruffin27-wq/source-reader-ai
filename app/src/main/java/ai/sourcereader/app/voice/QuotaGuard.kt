package ai.sourcereader.app.voice

/** Client-side limits for a self-hosted endpoint, so a long book cannot swamp a small server. */
class QuotaGuard(
    private val requestsPerMinute: Int,
    private val charactersPerDay: Int,
    private val clock: () -> Long = System::currentTimeMillis,
    private var day: Long = 0,
    private var used: Int = 0,
    private val onUsage: (day: Long, used: Int) -> Unit = { _, _ -> },
) {
    private val recent = ArrayDeque<Long>()

    @Synchronized
    fun acquire(characters: Int) {
        val now = clock()
        while (recent.isNotEmpty() && now - recent.first() >= 60_000) recent.removeFirst()
        if (requestsPerMinute > 0 && recent.size >= requestsPerMinute) {
            throw VoiceUnavailable("Request limit reached. An offline voice will read until it clears.")
        }
        val today = now / 86_400_000
        if (today != day) {
            day = today
            used = 0
        }
        if (charactersPerDay > 0 && used + characters > charactersPerDay) {
            throw VoiceUnavailable("Today's character limit for this endpoint is used up.")
        }
        recent.addLast(now)
        used += characters
        onUsage(day, used)
    }
}
