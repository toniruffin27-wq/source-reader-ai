package ai.sourcereader.app.voice

import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone

data class VoiceDesign(val tone: VoiceTone, val base: VoiceProfile?, val understood: List<String>)

/**
 * Turns a description such as "a warm, unhurried older man in a small wooden room" into a base
 * voice plus tone settings. Runs locally, and every number it picks stays adjustable afterwards.
 */
object VoiceDesigner {
    private class Trait(
        val words: List<String>,
        val label: String,
        val rate: Float = 0f,
        val pitch: Float = 0f,
        val warmth: Float = 0f,
        val brightness: Float = 0f,
        val room: Float = 0f,
        val intimacy: Float = 0f,
        val pauses: Float = 0f,
        val register: Register? = null,
        val match: List<String> = emptyList(),
    )

    private val traits = listOf(
        Trait(listOf("warm", "warmth", "cosy", "cozy", "honeyed", "velvet", "velvety", "tender"), "Warmth", warmth = 0.6f, brightness = -0.15f, match = listOf("warm", "velvet", "rich", "mellow", "soft")),
        Trait(listOf("rich", "full", "resonant", "sonorous", "booming"), "Resonance", warmth = 0.45f, pitch = -0.7f, intimacy = 0.2f, match = listOf("rich", "deep", "baritone")),
        Trait(listOf("cool", "cold", "clinical", "detached", "neutral"), "Coolness", warmth = -0.4f, match = listOf("even", "level", "crisp")),
        Trait(listOf("bright", "crisp", "clear", "sparkling", "articulate", "precise"), "Clarity", brightness = 0.5f, match = listOf("bright", "crisp", "clear", "precise")),
        Trait(listOf("dark", "smoky", "husky", "gravelly", "gruff"), "Darkness", brightness = -0.5f, pitch = -1.1f, warmth = 0.25f, match = listOf("dark", "deep", "mellow")),
        Trait(listOf("deep", "low", "bass", "baritone"), "Low register", pitch = -1.8f, match = listOf("deep", "bass", "baritone", "dark")),
        Trait(listOf("high", "light", "airy", "soprano", "youthful", "young"), "Light register", pitch = 1.3f, brightness = 0.2f, match = listOf("high", "light", "airy", "soprano", "youthful", "lively")),
        Trait(listOf("old", "older", "elderly", "aged", "seasoned", "grandfather", "grandmother", "grandfatherly", "grandmotherly"), "Maturity", pitch = -0.9f, rate = -0.07f, warmth = 0.2f, pauses = 0.15f, match = listOf("seasoned", "deep", "unhurried")),
        Trait(listOf("slow", "slowly", "unhurried", "leisurely", "patient", "languid"), "Slow cadence", rate = -0.14f, pauses = 0.3f, match = listOf("unhurried", "measured")),
        Trait(listOf("measured", "deliberate", "stately", "solemn", "grave"), "Measured cadence", rate = -0.08f, pauses = 0.25f, match = listOf("measured", "unhurried", "grave", "even")),
        Trait(listOf("fast", "brisk", "quick", "energetic", "lively", "punchy", "upbeat"), "Brisk cadence", rate = 0.14f, pauses = -0.25f, brightness = 0.12f, match = listOf("brisk", "conversational", "lively", "expressive")),
        Trait(listOf("calm", "soothing", "gentle", "relaxed", "serene", "bedtime", "sleepy", "soft"), "Calm", rate = -0.09f, pauses = 0.25f, warmth = 0.3f, brightness = -0.2f, match = listOf("soft", "gentle", "calm", "even")),
        Trait(listOf("dramatic", "theatrical", "expressive", "animated", "emotional", "passionate"), "Expressiveness", pauses = 0.15f, match = listOf("expressive", "storyteller", "animated")),
        Trait(listOf("authoritative", "confident", "formal", "professional", "newsreader", "documentary", "academic", "scholarly"), "Formal register", brightness = 0.15f, pitch = -0.4f, rate = -0.02f, match = listOf("clear", "broadcast", "newsreader", "composed", "polished", "measured")),
        Trait(listOf("conversational", "casual", "friendly", "natural", "informal"), "Conversational register", rate = 0.03f, intimacy = 0.2f, match = listOf("conversational", "friendly", "natural")),
        Trait(listOf("intimate", "close", "close-mic", "whispering", "whispery", "hushed", "private"), "Close presence", intimacy = 0.7f, room = -0.2f, rate = -0.04f, match = listOf("hushed", "soft", "velvet")),
        Trait(listOf("room", "wooden", "library", "study", "living"), "Small room", room = 0.3f),
        Trait(listOf("hall", "theatre", "theater", "stage", "auditorium", "chamber"), "Hall presence", room = 0.6f),
        Trait(listOf("cathedral", "church", "cave", "echoing", "reverberant", "vast"), "Vast space", room = 0.95f),
        Trait(listOf("dry", "studio", "booth"), "Studio booth", room = -0.4f, intimacy = 0.25f),
        Trait(listOf("woman", "female", "feminine", "lady", "girl", "grandmother", "grandmotherly", "mother", "she", "her"), "Feminine voice", register = Register.FEMININE),
        Trait(listOf("man", "male", "masculine", "gentleman", "boy", "grandfather", "grandfatherly", "father", "he", "his"), "Masculine voice", register = Register.MASCULINE),
        Trait(listOf("british", "english", "london"), "British accent", match = listOf("british")),
        Trait(listOf("american"), "American accent", match = listOf("american")),
        Trait(listOf("scottish", "scots"), "Scottish accent", match = listOf("scottish")),
        Trait(listOf("irish"), "Irish accent", match = listOf("irish")),
        Trait(listOf("northern"), "Northern accent", match = listOf("northern")),
        Trait(listOf("german"), "German", match = listOf("german")),
        Trait(listOf("french"), "French", match = listOf("french")),
        Trait(listOf("spanish"), "Spanish", match = listOf("spanish")),
        Trait(listOf("italian"), "Italian", match = listOf("italian")),
        Trait(listOf("portuguese", "brazilian"), "Portuguese", match = listOf("portuguese")),
        Trait(listOf("hindi", "indian"), "Hindi", match = listOf("hindi")),
    )
    private val accents = setOf("british", "american", "scottish", "irish", "northern", "german", "french", "spanish", "italian", "portuguese", "hindi")
    private val stronger = setOf("very", "extremely", "really", "deeply", "super", "quite", "rather")
    private val weaker = setOf("slightly", "somewhat", "bit", "little", "touch", "hint", "subtly", "mildly", "faintly")
    private val negations = setOf("not", "no", "without", "never", "less", "isn't", "avoid")

    fun design(prompt: String, catalog: List<VoiceProfile>): VoiceDesign {
        val clauses = prompt.lowercase().split(Regex("[,.;:!?\\n]|\\b(?:and|but|with)\\b")).map { clause -> Regex("[\\p{L}'-]+").findAll(clause).map { it.value }.toList() }
        var rate = 1f
        var pitch = 0f
        var warmth = 0f
        var brightness = 0f
        var room = 0f
        var intimacy = 0f
        var pauses = 1f
        var register: Register? = null
        val wanted = mutableMapOf<String, Float>()
        val understood = linkedSetOf<String>()

        // Qualifiers reach only as far as their own clause: "very warm, slow" is not very slow.
        for (words in clauses) words.forEachIndexed { index, word ->
            val context = words.subList(maxOf(0, index - 2), index)
            val strength = when {
                context.any { it in negations } -> -0.7f
                context.any { it in stronger } -> 1.5f
                context.any { it in weaker } -> 0.5f
                else -> 1f
            }
            for (trait in traits.filter { word in it.words }) {
                if (!understood.add(trait.label)) continue
                rate += trait.rate * strength
                pitch += trait.pitch * strength
                warmth += trait.warmth * strength
                brightness += trait.brightness * strength
                room += trait.room * strength
                intimacy += trait.intimacy * strength
                pauses += trait.pauses * strength
                if (trait.register != null && strength > 0) register = trait.register
                trait.match.forEach { wanted.merge(it, strength, Float::plus) }
            }
        }

        val base = catalog.filter { it.installed && !it.isDesigned && VoiceLanguages.isEnglish(it.language) }.maxByOrNull { voice ->
            val text = "${voice.timbre} ${voice.pace} ${voice.emotionalRange} ${voice.accent}".lowercase()
            var score = wanted.entries.sumOf { (word, weight) -> if (word in text) (if (word in accents) 6.0 else 1.0) * weight else 0.0 }
            if (register != null && voice.register == register) score += 5.0
            if (voice.providerId == NeuralVoiceProvider.ID) score += 2.5
            score += 0.5
            score
        }
        return VoiceDesign(
            VoiceTone(
                rate = rate.coerceIn(0.7f, 1.35f),
                pitchSemitones = pitch.coerceIn(-4f, 4f),
                warmth = warmth.coerceIn(-1f, 1f),
                brightness = brightness.coerceIn(-1f, 1f),
                room = room.coerceIn(0f, 1f),
                intimacy = intimacy.coerceIn(0f, 1f),
                pauseScale = pauses.coerceIn(0.5f, 2f),
            ),
            base,
            understood.toList(),
        )
    }
}
