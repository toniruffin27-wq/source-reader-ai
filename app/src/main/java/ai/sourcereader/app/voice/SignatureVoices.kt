package ai.sourcereader.app.voice

import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.model.VoiceTone

/**
 * Two built-in narrators. They are shaped from the offline neural voices already in the app:
 * no recording of a real person is stored, and nothing is sent away to make them.
 */
object SignatureVoices {
    const val MUI = "signature:mui"
    const val ZAY = "signature:zay"
    val ids = setOf(MUI, ZAY)

    fun profiles(): List<VoiceProfile> = listOf(
        VoiceProfile(
            id = MUI, providerId = "signature", name = "MUI", language = "en-US", accent = "Southern American",
            register = Register.MASCULINE, timbre = "Grounded, slightly rugged", pace = "Unhurried", emotionalRange = "Steady authority",
            description = "Built-in narrator. Medium pitch, unhurried, and steady through Emphasis, Slow and Soft.",
            offline = true, installed = true, wordsPerMinute = 148, baseVoiceId = "neural:kitten-nano/2",
            tone = VoiceTone(rate = 0.92f, pitchSemitones = -0.4f, warmth = 0.28f, brightness = -0.08f, room = 0.06f, intimacy = 0.12f, pauseScale = 1.14f),
            prompt = "MUI, a grounded urban male narrator with a subtle Southern cadence, slightly rugged texture, medium pitch, and unhurried authority.",
        ),
        VoiceProfile(
            id = ZAY, providerId = "signature", name = "ZAY", language = "en-US", accent = "Southern American",
            register = Register.FEMININE, timbre = "Warm, with a slight edge", pace = "Measured", emotionalRange = "Expressive",
            description = "Built-in narrator. Medium pitch, clear for long chapters, and steady through Emphasis, Slow and Soft.",
            offline = true, installed = true, wordsPerMinute = 142, baseVoiceId = "neural:kitten-nano/1",
            tone = VoiceTone(rate = 0.94f, pitchSemitones = -0.2f, warmth = 0.34f, brightness = 0.04f, room = 0.05f, intimacy = 0.16f, pauseScale = 1.1f),
            prompt = "ZAY, an urban female narrator with subtle Southern warmth, a slight rugged edge, medium pitch, and clear long-form pacing.",
        ),
    )
}
