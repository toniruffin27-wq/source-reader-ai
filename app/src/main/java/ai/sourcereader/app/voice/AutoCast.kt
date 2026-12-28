package ai.sourcereader.app.voice

import ai.sourcereader.app.model.CharacterMapping
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.Role
import ai.sourcereader.app.model.VoiceProfile

/** Gives each detected character a different installed voice, leaving manual choices alone. */
object AutoCast {
    fun assign(detected: List<CharacterMapping>, current: List<CharacterMapping>, narratorId: String, catalog: List<VoiceProfile>): List<CharacterMapping> {
        val narrator = catalog.firstOrNull { it.id == narratorId }
        val language = narrator?.language?.substringBefore('-') ?: "en"
        val pool = catalog.filter { it.installed && it.offline && !it.isDesigned && it.language.startsWith(language) && it.id != narratorId && it.id != narrator?.baseVoiceId }
            .sortedBy { if (it.providerId == NeuralVoiceProvider.ID) 0 else 1 }
        val manual = current.filter { !it.automatic }.associateBy { it.name }
        val used = manual.values.mapNotNull { it.voiceId }.toMutableList()

        fun pick(register: Register): String? {
            val matching = pool.filter { register == Register.NEUTRAL || it.register == register }.ifEmpty { pool }
            val chosen = matching.minByOrNull { voice -> used.count { it == voice.id } } ?: return null
            used += chosen.id
            return chosen.id
        }

        val roles = detected.map { character -> manual[character.name]?.copy(lines = character.lines) ?: character.copy(voiceId = pick(character.register), automatic = true) }
        val added = manual.values.filter { entry -> entry.name !in Role.reserved && detected.none { it.name == entry.name } }
        val footnotes = manual[Role.FOOTNOTE] ?: CharacterMapping(Role.FOOTNOTE, pick(if (narrator?.register == Register.FEMININE) Register.MASCULINE else Register.FEMININE))
        val headings = manual[Role.HEADING] ?: CharacterMapping(Role.HEADING, null)
        return roles + added + footnotes + headings
    }

    /** Casts the whole document with MUI and ZAY alone. */
    fun duet(detected: List<CharacterMapping>, narratorId: String): List<CharacterMapping> {
        val other = if (narratorId == SignatureVoices.MUI) SignatureVoices.ZAY else SignatureVoices.MUI
        val roles = detected.filter { it.name !in Role.reserved }.mapIndexed { i, character ->
            val voice = when (character.register) {
                Register.MASCULINE -> SignatureVoices.MUI
                Register.FEMININE -> SignatureVoices.ZAY
                Register.NEUTRAL -> if (i % 2 == 0) other else narratorId
            }
            character.copy(voiceId = voice, automatic = false)
        }
        return roles + CharacterMapping(Role.FOOTNOTE, other, automatic = false) + CharacterMapping(Role.HEADING, null)
    }
}
