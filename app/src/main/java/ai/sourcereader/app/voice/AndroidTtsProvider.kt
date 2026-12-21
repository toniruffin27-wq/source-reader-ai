package ai.sourcereader.app.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import ai.sourcereader.app.model.SpeechSegment
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred

class AndroidTtsProvider(context: Context) : VoiceProvider, TextToSpeech.OnInitListener {
    override val id = "android"
    override val label = "On-device"
    private val initialized = CompletableDeferred<Int>()
    private val engine = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        if (!initialized.isCompleted) initialized.complete(status)
    }

    override suspend fun voices(): List<VoiceOption> {
        check(initialized.await() == TextToSpeech.SUCCESS) { "Android text-to-speech could not start." }
        return engine.voices.orEmpty()
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.displayName }))
            .map {
                VoiceOption(
                    id = it.name,
                    providerId = id,
                    name = it.name.substringAfterLast('-').replace('-', ' '),
                    language = it.locale.displayName,
                    description = if (it.isNetworkConnectionRequired) "Network voice" else "Available offline",
                    offline = !it.isNetworkConnectionRequired,
                )
            }
    }

    suspend fun speak(
        segments: List<SpeechSegment>,
        defaultVoiceId: String?,
        speakerVoices: Map<String, String>,
        speed: Float,
        onCharacter: (Int) -> Unit,
        onFinished: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        check(initialized.await() == TextToSpeech.SUCCESS) { "Android text-to-speech could not start." }
        engine.stop()
        require(segments.isNotEmpty()) { "There is no readable text to narrate." }
        engine.setSpeechRate(speed.coerceIn(0.25f, 4f))
        var index = 0
        var activeId = ""
        val offsets = mutableMapOf<String, Int>()
        lateinit var startNext: () -> Unit
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId != activeId) return
                index++
                if (index >= segments.size) onFinished() else startNext()
            }
            @Deprecated("Deprecated in Android")
            override fun onError(utteranceId: String?) {
                if (utteranceId == activeId) onFailure("Android TTS failed.")
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == activeId) onFailure("Android TTS failed ($errorCode).")
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val base = offsets[utteranceId] ?: return
                onCharacter(base + start)
            }
        })
        startNext = {
            val segment = segments[index]
            val requestedVoice = (segment.speaker?.let(speakerVoices::get) ?: defaultVoiceId)
                ?.removePrefix("android:")
                ?.takeUnless { it == "default" }
            val selected = engine.voices?.firstOrNull { it.name == requestedVoice }
                ?: engine.voices?.firstOrNull {
                    !it.isNetworkConnectionRequired && it.locale.language == Locale.getDefault().language
                }
            if (selected != null) engine.voice = selected
            activeId = UUID.randomUUID().toString()
            offsets[activeId] = segment.start
            val result = engine.speak(segment.text, TextToSpeech.QUEUE_FLUSH, null, activeId)
            if (result != TextToSpeech.SUCCESS) onFailure("Android TTS could not queue this passage.")
        }
        startNext()
    }

    fun stop() {
        engine.stop()
    }

    fun close() {
        engine.stop()
        engine.shutdown()
    }
}
