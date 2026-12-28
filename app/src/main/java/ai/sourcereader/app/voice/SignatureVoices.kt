package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.model.Register
import ai.sourcereader.app.model.VoiceTone

/**
 * MUI and ZAY. Each is cloned on the device from its own reference recording in assets/voices.
 * The recordings are synthetic voices designed from a description, not recordings of real people.
 */
object SignatureVoices {
    const val PACK = "signature"
    const val MUI = "${NeuralVoiceProvider.ID}:$PACK/0"
    const val ZAY = "${NeuralVoiceProvider.ID}:$PACK/1"
    val ids = listOf(MUI, ZAY)

    fun reference(speaker: Int) = if (speaker == 0) "voices/mui.wav" else "voices/zay.wav"

    fun tone(speaker: Int) = if (speaker == 0) {
        VoiceTone(warmth = 0.18f, brightness = -0.06f, room = 0.04f, intimacy = 0.1f, pauseScale = 1.12f)
    } else {
        VoiceTone(warmth = 0.16f, brightness = 0.06f, room = 0.04f, intimacy = 0.12f, pauseScale = 1.06f)
    }

    val voices = listOf(
        PackVoice(0, "MUI", Register.MASCULINE, "Grounded, slightly rugged", 165, "Balanced", "Southern American", "en-US"),
        PackVoice(1, "ZAY", Register.FEMININE, "Warm, with a slight edge", 160, "Expressive", "Southern American", "en-US"),
    )

    /** The cloning model rambles on text that stops without punctuation. */
    fun prepare(text: String): String {
        val clean = text.trim().replace('“', '"').replace('”', '"').replace('’', '\'').replace('‘', '\'')
        val end = clean.trimEnd('"', '\'', ')', ' ')
        return if (end.isEmpty() || end.last() in ".!?…") clean else "$clean."
    }

    /** Upper bound on frames at 12.5 per second, so a runaway generation cannot run for half a minute. */
    fun maxFrames(text: String) = (12.5 * (1.5 + text.length / 7.0)).toInt().coerceIn(20, 500)

    fun plausible(text: String, pcm: Pcm): Boolean {
        val letters = text.count(Char::isLetterOrDigit)
        if (pcm.samples.isEmpty()) return false
        val ms = pcm.durationMs
        return ms >= letters * 18L && ms <= 1_200L + letters * 160L
    }
}
