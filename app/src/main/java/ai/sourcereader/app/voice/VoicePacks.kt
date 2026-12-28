package ai.sourcereader.app.voice

import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone

enum class ModelFamily { KITTEN, KOKORO, PIPER, POCKET }

class PackVoice(
    val speaker: Int,
    val name: String,
    val register: Register,
    val timbre: String,
    val wordsPerMinute: Int,
    val range: String,
    val accent: String,
    val language: String,
) {
    val pace: String
        get() = when {
            wordsPerMinute < 130 -> "Unhurried"
            wordsPerMinute < 158 -> "Measured"
            wordsPerMinute < 185 -> "Conversational"
            else -> "Brisk"
        }
}

/** A downloadable set of open-weight voices. Everything here is free to use on the device. */
class VoicePack(
    val id: String,
    val title: String,
    val summary: String,
    val family: ModelFamily,
    val archive: String,
    val sha256: String,
    val sizeMb: Int,
    val voices: List<PackVoice>,
    /** Terms of the voice itself, shown before download. Only openly licensed voices belong in this catalog. */
    val license: String,
    val bundled: Boolean = false,
) {
    val url: String get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive.tar.bz2"

    fun profiles(installed: Boolean): List<VoiceProfile> = voices.map {
        VoiceProfile(
            id = "${NeuralVoiceProvider.ID}:$id/${it.speaker}",
            providerId = NeuralVoiceProvider.ID,
            name = it.name,
            language = it.language,
            accent = it.accent,
            register = it.register,
            timbre = it.timbre,
            pace = it.pace,
            emotionalRange = it.range,
            description = title,
            offline = true,
            installed = installed,
            packId = id,
            wordsPerMinute = it.wordsPerMinute,
            tone = if (family == ModelFamily.POCKET) SignatureVoices.tone(it.speaker) else VoiceTone(),
        )
    }
}

/**
 * Pace, timbre and range come from measuring each voice reading the same passage: words per
 * minute, median pitch with spectral centroid, and pitch spread in semitones.
 */
object VoicePacks {
    private val F = Register.FEMININE
    private val M = Register.MASCULINE

    private fun us(speaker: Int, name: String, register: Register, timbre: String, wpm: Int, range: String) =
        PackVoice(speaker, name, register, timbre, wpm, range, "American", "en-US")

    private fun gb(speaker: Int, name: String, register: Register, timbre: String, wpm: Int, range: String, accent: String = "British") =
        PackVoice(speaker, name, register, timbre, wpm, range, accent, "en-GB")

    private fun single(
        archive: String, id: String, name: String, language: String, accent: String, register: Register, timbre: String, sha256: String, sizeMb: Int, license: String, wpm: Int = 185, range: String = "Balanced",
    ) = VoicePack(id, name, "One narrator · $accent", ModelFamily.PIPER, archive, sha256, sizeMb, listOf(PackVoice(0, name, register, timbre, wpm, range, accent, language)), license)

    private val kittenVoices = listOf(
        us(4, "Hugo", M, "Clear tenor", 165, "Expressive"),
        us(1, "Bella", F, "Velvet alto", 107, "Balanced"),
        us(2, "Bruno", M, "Deep baritone", 149, "Balanced"),
        us(3, "Luna", F, "Soft and rounded", 144, "Balanced"),
        us(0, "Jasper", M, "Bright tenor", 152, "Expressive"),
        us(5, "Rosie", F, "Gentle and level", 147, "Even"),
        us(6, "Leo", M, "Light and airy", 119, "Balanced"),
        us(7, "Kiki", F, "High and lively", 164, "Expressive"),
    )

    val bundled = VoicePack(
        "kitten-nano", "Studio Eight", "Eight expressive narrators, built in", ModelFamily.KITTEN, "kitten-nano-en-v0_8-int8",
        "6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd", 30, kittenVoices, "Apache 2.0", bundled = true,
    )

    val signature = VoicePack(
        SignatureVoices.PACK, "MUI and ZAY", "Two cloned signature narrators, built in", ModelFamily.POCKET, "sherpa-onnx-pocket-tts-int8-2026-01-26",
        "f4da7c7bd465f7b91e89191487fe90504396a51d6f0bcf94d0787633e2657293", 94, SignatureVoices.voices, "CC BY 4.0", bundled = true,
    )

    val all: List<VoicePack> = listOf(
        signature,
        bundled,
        VoicePack(
            "kitten-mini", "Studio Eight HD", "The same eight narrators from a larger, richer model", ModelFamily.KITTEN, "kitten-mini-en-v0_8",
            "518f9b130320f690d5b5476df77bde4215fca67773cda16710318e5081234b9d", 65, kittenVoices, "Apache 2.0",
        ),
        VoicePack(
            "kokoro-en", "Grand Narrators", "Eleven audiobook-grade voices. Best on recent tablets", ModelFamily.KOKORO, "kokoro-int8-en-v0_19",
            "c9f0dd393615805b0bab050c340834d5e684e732aec91c0e860cd30e982c08bd", 99,
            listOf(
                us(1, "Isolde", F, "Crisp and present", 189, "Balanced"),
                us(0, "Marigold", F, "Clear and smooth", 186, "Expressive"),
                us(2, "Nocturne", F, "Hushed, near-whisper", 146, "Even"),
                us(3, "Saffron", F, "Bright and open", 185, "Expressive"),
                us(4, "Juniper", F, "Warm and youthful", 196, "Expressive"),
                us(5, "Alder", M, "Dark baritone", 199, "Even"),
                us(6, "Mercer", M, "Rich baritone", 173, "Balanced"),
                gb(7, "Emmeline", F, "Polished and bright", 189, "Even"),
                gb(8, "Imogen", F, "Silvery soprano", 186, "Even"),
                gb(9, "Gideon", M, "Storyteller tenor", 173, "Expressive"),
                gb(10, "Lewis", M, "Deep bass", 182, "Expressive"),
            ), "Apache 2.0",
        ),
        VoicePack(
            "ensemble", "The Ensemble", "Twelve distinct readers for large casts", ModelFamily.PIPER, "vits-piper-en_US-libritts_r-medium-int8",
            "7e4552e239988f4896872822b56e99e0e9e00958164e3f6bdf5ee14391fbe829", 23,
            listOf(
                us(3, "Ansel", M, "Woody baritone", 195, "Balanced"), us(12, "Beatrix", F, "Bright alto", 189, "Balanced"),
                us(8, "Caspian", M, "Animated baritone", 218, "Expressive"), us(20, "Delphine", F, "Clear soprano", 179, "Even"),
                us(6, "Emeric", M, "Dark and mellow", 200, "Balanced"), us(18, "Fable", F, "High and warm", 208, "Balanced"),
                us(16, "Gareth", M, "Mellow storyteller", 203, "Expressive"), us(2, "Harlow", F, "Low alto", 220, "Expressive"),
                us(22, "Ignatius", M, "Deep bass", 197, "Expressive"), us(23, "Josephine", F, "Calm soprano", 166, "Balanced"),
                us(5, "Kestrel", M, "Firm baritone", 194, "Expressive"), us(1, "Linnea", F, "Crisp alto", 191, "Even"),
            ), "CC BY 4.0",
        ),
        single("vits-piper-en_US-hfc_female-medium-int8", "hazel", "Hazel", "en-US", "American", F, "Clean and natural", "7c467d19054ddf84056a4887a8be75f5f3b2a5d426637b526953a5e488fec5ce", 21, "CC BY-NC-SA 4.0, personal use"),
        single("vits-piper-en_US-hfc_male-medium-int8", "everett", "Everett", "en-US", "American", M, "Natural baritone", "a12daed3ba978ffb403dec4afa245d6f114668b370157a022fcc47fa6ca073d8", 21, "CC BY-NC-SA 4.0, personal use"),
        single("vits-piper-en_US-ryan-high-int8", "ryan", "Ryan", "en-US", "American", M, "Broadcast clarity", "df13fc140db80fd586e98834cad703a8988c1004748daa068dd07a59e502013e", 33, "CC BY-NC-SA 4.0, personal use"),
        single("vits-piper-en_US-norman-medium-int8", "norman", "Norman", "en-US", "American", M, "Seasoned and grave", "cb481a514bc213ccf3899391c0f27fdcc4e4b814ec30496f28089a027b5aa01b", 21, "Public domain"),
        single("vits-piper-en_GB-cori-high-int8", "cori", "Cori", "en-GB", "British", F, "Refined and warm", "115adb9000159c3a90076fff8ba75ae4d26ccbbc749a444a24dc277b0dad872b", 34, "Public domain"),
        single("vits-piper-en_GB-alba-medium-int8", "alba", "Alba", "en-GB", "Scottish", F, "Soft Scottish lilt", "f7581d123ae977f64f3032bb247d4deeac8440e881d918d36fdd36d8f1030fb7", 21, "CC BY 4.0"),
        single("vits-piper-en_GB-northern_english_male-medium-int8", "rowan", "Rowan", "en-GB", "Northern English", M, "Earthy and plain-spoken", "9b2afdc8f35426f6b2739f255e67841679a52b56d19ece874a1eae208cb88ad1", 21, "CC BY-SA 4.0"),
        single("vits-piper-en_GB-jenny_dioco-medium-int8", "jenny", "Jenny", "en-GB", "Irish", F, "Friendly and bright", "db7ed4edd3c1e28b1afdecd9a77f5cb44db326f687632ffd364be513ec6a11e6", 21, "Free with credit"),
        single("vits-piper-de_DE-thorsten-high-int8", "thorsten", "Thorsten", "de-DE", "German", M, "Clear newsreader", "cc6f0abde2b9d5811c9e692b0f625c3de2a0687383fd4a571f547e6dd0ca4823", 34, "CC0"),
        single("vits-piper-fr_FR-siwis-medium-int8", "siwis", "Siwis", "fr-FR", "French", F, "Light and articulate", "3909cff9b3cfd4820c66aa13bf554315c82e34899c161f0b446ece372bc4b5ec", 21, "CC BY 4.0"),
        single("vits-piper-fr_FR-tom-medium-int8", "tom-fr", "Tom", "fr-FR", "French", M, "Steady baritone", "b158f884eb4231b8dddd372c3dc506949630c992a8e48ca692a90323e8bb4e09", 21, "AGPL 3.0"),
        single("vits-piper-es_ES-davefx-medium-int8", "dave-es", "Dave", "es-ES", "Castilian Spanish", M, "Clear and direct", "8bb8ac1cefb727caec9bd9c6c3185c673c8b42c53bd29bb25d5a7715dac37125", 21, "CC0"),
        single("vits-piper-es_MX-claude-high-int8", "claudia", "Claudia", "es-MX", "Mexican Spanish", F, "Warm and clear", "0f9fc9c07d2e17bdc0f5f33a657addae92085da85704cb86a861e59d32f3bbfa", 21, "Apache 2.0"),
        single("vits-piper-it_IT-paola-medium-int8", "paola", "Paola", "it-IT", "Italian", F, "Elegant and clear", "2b975ed305391c056944a4dde67ee754dd824099503a860295bb4c1d724662d8", 21, "CC0"),
        single("vits-piper-pt_BR-faber-medium-int8", "faber", "Faber", "pt-BR", "Brazilian Portuguese", M, "Smooth baritone", "dbc8b1d7d729fd417ea78a350ed35696c928770ac93513d3f507bd4e88eee3fd", 21, "CC0"),
        single("vits-piper-hi_IN-priyamvada-medium-int8", "priya", "Priyamvada", "hi-IN", "Hindi", F, "Melodic and clear", "2997c7bbc211e524af83dfdffe7712942f10bd76c079a526af2e09d1f36a92f2", 21, "CC BY-NC-SA 4.0, personal use"),
    )

    fun find(id: String): VoicePack? = all.firstOrNull { it.id == id }
}
