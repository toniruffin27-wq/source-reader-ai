package ai.sourcereader.app.model

import java.util.UUID

enum class BlockKind { TITLE, HEADING, PARAGRAPH, FOOTNOTE, DIALOGUE, QUOTE }

data class DocumentBlock(
    val id: String = UUID.randomUUID().toString(),
    val kind: BlockKind,
    val text: String,
    val startOffset: Int,
    val endOffset: Int,
    val headingLevel: Int = 0,
)

data class VoiceProfile(
    val id: String,
    val name: String,
    val language: String,
    val accent: String = "",
    val timbre: String = "",
    val pace: String = "",
    val emotionalRange: Set<String> = emptySet(),
    val providerId: String,
    val providerVoiceId: String,
    val offline: Boolean,
)

data class CharacterMapping(
    val characterName: String,
    val voiceProfileId: String,
)

enum class PronunciationScope { GLOBAL, DOCUMENT }

data class PronunciationRule(
    val id: String = UUID.randomUUID().toString(),
    val pattern: String,
    val replacement: String,
    val isRegex: Boolean = false,
    val scope: PronunciationScope = PronunciationScope.GLOBAL,
)

data class PlaybackState(
    val documentId: String,
    val blockId: String = "",
    val offset: Int = 0,
    val speed: Float = 1f,
    val isPlaying: Boolean = false,
    val sleepMinutes: Int? = null,
)
