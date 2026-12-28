package ai.sourcereader.app.model

import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
enum class Register { FEMININE, MASCULINE, NEUTRAL }

/** Signal-level character applied on top of a base voice. Zero values leave the voice untouched. */
@Serializable
data class VoiceTone(
    val rate: Float = 1f,
    val pitchSemitones: Float = 0f,
    val warmth: Float = 0f,
    val brightness: Float = 0f,
    val room: Float = 0f,
    val intimacy: Float = 0f,
    val pauseScale: Float = 1f,
) {
    val isNeutral: Boolean get() = this == VoiceTone()
}

/** A searchable narrator. [id] is globally unique and has the form `provider:voice`. */
@Serializable
data class VoiceProfile(
    val id: String,
    val providerId: String,
    val name: String,
    val language: String,
    val accent: String = "",
    val register: Register = Register.NEUTRAL,
    val timbre: String = "",
    val pace: String = "",
    val emotionalRange: String = "",
    val description: String = "",
    val offline: Boolean = true,
    val installed: Boolean = true,
    val packId: String = "",
    val wordsPerMinute: Int = 165,
    val baseVoiceId: String? = null,
    val tone: VoiceTone = VoiceTone(),
    val prompt: String = "",
) {
    val isDesigned: Boolean get() = baseVoiceId != null
    val searchText: String
        get() = listOf(name, language, accent, register.name, timbre, pace, emotionalRange, description, prompt)
            .joinToString(" ").lowercase()
}

/** Reserved cast names for roles that are not characters. */
object Role {
    const val NARRATOR = "Narrator"
    const val FOOTNOTE = "Footnotes"
    const val HEADING = "Headings"
    val reserved = setOf(NARRATOR, FOOTNOTE, HEADING)
}

@Serializable
data class CharacterMapping(
    val name: String,
    val voiceId: String? = null,
    val register: Register = Register.NEUTRAL,
    val lines: Int = 0,
    val automatic: Boolean = true,
)

@Serializable
enum class RuleKind(val label: String, val hint: String) {
    WORD("Whole word", "Matches the exact word, ignoring case."),
    PROPER_NOUN("Name", "Matches only this capitalisation."),
    ACRONYM("Acronym", "Spelled out letter by letter unless you give a reading."),
    REGEX("Pattern", "A regular expression. Use \$1 for captured groups."),
}

@Serializable
enum class RuleScope { GLOBAL, DOCUMENT }

@Serializable
data class PronunciationRule(
    val id: String = UUID.randomUUID().toString(),
    val pattern: String,
    val replacement: String,
    val kind: RuleKind = RuleKind.WORD,
    val scope: RuleScope = RuleScope.GLOBAL,
    val enabled: Boolean = true,
)

@Serializable
enum class MarkKind { PAUSE, EMPHASIS, RATE, PITCH, VOLUME, SPELL, SUBSTITUTE }

/**
 * Prosody attached to a text range. SSML and shorthand markup are converted to marks on import, so
 * the page never shows tags. PAUSE uses [value] in milliseconds and applies at [start].
 */
@Serializable
data class ProsodyMark(
    val id: String = UUID.randomUUID().toString(),
    val kind: MarkKind,
    val start: Int,
    val end: Int,
    val value: Float = 0f,
    val text: String = "",
)
