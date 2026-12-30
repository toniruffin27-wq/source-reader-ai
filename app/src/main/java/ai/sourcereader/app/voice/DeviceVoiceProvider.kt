package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.SpokenTiming
import ai.sourcereader.app.audio.Wav
import ai.sourcereader.app.model.VoiceProfile
import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Whatever speech engine the tablet already has. Renders to a file so it shares the same player. */
class DeviceVoiceProvider(private val context: Context) : VoiceProvider {
    override val id = ID
    override val label = "Tablet voices"
    override val offline = true

    private val lock = Mutex()
    private var engine: TextToSpeech? = null

    private suspend fun engine(): TextToSpeech = engine ?: withContext(Dispatchers.Main) {
        val ready = CompletableDeferred<Int>()
        val created = TextToSpeech(context.applicationContext) { ready.complete(it) }
        val status = withTimeoutOrNull(8_000) { ready.await() }
        if (status != TextToSpeech.SUCCESS) {
            created.shutdown()
            throw VoiceUnavailable("This tablet has no built-in speech engine.")
        }
        created.also { engine = it }
    }

    override suspend fun catalog(): List<VoiceProfile> = lock.withLock {
        val voices = withContext(Dispatchers.IO) { engine().voices.orEmpty() }
        voices.filterNot { it.isNetworkConnectionRequired || TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
            .filter { it.locale.language.equals("en", ignoreCase = true) }
            .sortedWith(compareBy({ it.locale.displayCountry }, { -it.quality }, { it.name }))
            .groupBy { it.locale }
            .flatMap { (locale, group) -> group.mapIndexed { index, voice -> profile(voice, locale.displayLanguage + " " + (index + 1)) } }
    }

    private fun profile(voice: Voice, name: String) = VoiceProfile(
        id = "$ID:${voice.name}",
        providerId = ID,
        name = name,
        language = voice.locale.toLanguageTag(),
        accent = voice.locale.displayCountry,
        timbre = if (voice.quality >= Voice.QUALITY_HIGH) "High quality" else "Standard",
        pace = "Conversational",
        emotionalRange = "Even",
        description = label,
    )

    override suspend fun synthesize(request: SpeechRequest): SpeechResult = lock.withLock {
        val tts = engine()
        val file = File.createTempFile("device", ".wav", context.cacheDir)
        val utterance = UUID.randomUUID().toString()
        val finished = CompletableDeferred<Unit>()
        val ranges = mutableListOf<Triple<Int, Int, Int>>()
        try {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == utterance) finished.complete(Unit)
                }

                @Deprecated("Required by the framework")
                override fun onError(utteranceId: String?) = onError(utteranceId, TextToSpeech.ERROR)

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == utterance) finished.completeExceptionally(VoiceUnavailable("The tablet voice stopped (error $errorCode)."))
                }

                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    if (utteranceId == utterance) synchronized(ranges) { ranges += Triple(start, end, frame) }
                }
            })
            val name = request.voice.id.removePrefix("$ID:")
            tts.voices?.firstOrNull { it.name == name }?.let { tts.voice = it }
            tts.setSpeechRate(request.rate)
            if (tts.synthesizeToFile(request.text, Bundle(), file, utterance) != TextToSpeech.SUCCESS) throw VoiceUnavailable("The tablet voice could not start.")
            withTimeout(60_000) { finished.await() }
            withContext(Dispatchers.IO) {
                val pcm = Wav.read(file.readBytes())
                val timings = synchronized(ranges) { ranges.toList() }.map { (start, end, frame) ->
                    SpokenTiming(start, end, frame * 1000L / pcm.rate, frame * 1000L / pcm.rate)
                }
                SpeechResult(pcm, timings.takeIf { list -> list.any { it.startMs > 0 } }.orEmpty())
            }
        } finally {
            file.delete()
        }
    }

    override fun release() {
        engine?.shutdown()
        engine = null
    }

    companion object {
        const val ID = "device"
    }
}
