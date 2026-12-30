package ai.sourcereader.app.voice

/** Source AI Reader is English-only: every selectable narrator reads English text. */
object VoiceLanguages {
    const val ENGLISH = "en"

    fun isEnglish(tag: String): Boolean {
        val value = tag.trim().replace('_', '-').lowercase()
        return value == ENGLISH || value.startsWith("$ENGLISH-")
    }

    /** Documents keep a neutral English tag because the reader has no translation or language routing. */
    fun normalize(@Suppress("UNUSED_PARAMETER") tag: String): String = ENGLISH
}
