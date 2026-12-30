package ai.sourcereader.app.voice

import ai.sourcereader.app.audio.Dsp
import ai.sourcereader.app.audio.Pcm
import ai.sourcereader.app.audio.Wav
import ai.sourcereader.app.model.VoiceProfile
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs open-weight neural voices entirely on the device. */
class NeuralVoiceProvider(private val packs: VoicePackManager) : VoiceProvider {
    override val id = ID
    override val label = "On-device neural"
    override val offline = true

    private val lock = Mutex()

    /** Most recently used last. Two engines cover a narrator and a cast from different packs. */
    private val engines = LinkedHashMap<String, OfflineTts>(4, 0.75f, true)
    private val references = mutableMapOf<Int, Pcm>()

    /** The bundled pack counts as installed from the start; speaking simply waits for it to unpack. */
    override suspend fun catalog(): List<VoiceProfile> = VoicePacks.english.flatMap { it.profiles(it.bundled || packs.isInstalled(it)) }

    override suspend fun synthesize(request: SpeechRequest): SpeechResult = withContext(Dispatchers.Default) {
        lock.withLock {
            val pack = VoicePacks.find(request.voice.packId) ?: throw VoiceUnavailable("Unknown voice pack.")
            if (pack.id !in engines && packs.isInstalled(pack)) packs.verify(pack)
            if (!packs.isInstalled(pack)) {
                if (!pack.bundled) throw VoiceUnavailable("${pack.title} is not installed.")
                packs.install(pack)
            }
            val speaker = request.voice.id.substringAfterLast('/').toInt()
            val engine = engine(pack)
            if (pack.family == ModelFamily.POCKET) return@withLock SpeechResult(clone(engine, speaker, request))
            val audio = engine.generate(request.text, speaker, request.rate.coerceIn(0.5f, 2f))
            SpeechResult(Pcm(audio.samples, audio.sampleRate))
        }
    }

    private fun clone(engine: OfflineTts, speaker: Int, request: SpeechRequest): Pcm {
        val reference = references.getOrPut(speaker) { Wav.read(packs.asset(SignatureVoices.reference(speaker))) }
        val text = SignatureVoices.prepare(request.text)
        if (text.none(Char::isLetterOrDigit)) throw VoiceUnavailable("Nothing to say.")
        val parts = SignatureVoices.pieces(text).mapIndexed { i, piece ->
            val take = take(engine, speaker, reference, piece, request.voice.name)
            if (i == 0) take else Pcm.concat(listOf(Pcm.silence(90, take.rate), take), take.rate)
        }
        return Dsp.stretch(Pcm.concat(parts, parts.first().rate), request.rate.coerceIn(0.7f, 1.4f))
    }

    private fun take(engine: OfflineTts, speaker: Int, reference: Pcm, text: String, name: String): Pcm {
        var best: Pcm? = null
        var bestStrain = Float.MAX_VALUE
        for (attempt in 0 until 3) {
            val config = GenerationConfig(
                silenceScale = 1f, referenceAudio = reference.samples, referenceSampleRate = reference.rate, numSteps = 5,
                extra = mapOf(
                    "temperature" to "0.3", "seed" to (11 + attempt * 7 + speaker).toString(), "max_frames" to SignatureVoices.maxFrames(text).toString(),
                    "max_reference_audio_len" to SignatureVoices.REFERENCE_SECONDS.toString(), "min_char_in_sentence" to "1000", "max_char_in_sentence" to "1000",
                ),
            )
            val audio = engine.generateWithConfig(text, config)
            val pcm = Pcm(audio.samples, audio.sampleRate)
            val strain = SignatureVoices.strain(text, pcm, speaker)
            if (strain < bestStrain) {
                best = pcm
                bestStrain = strain
            }
            if (strain <= 1f) break
        }
        // A take that is still silent or badly off goes to the router's stand-in voice.
        if (best == null || bestStrain > 3f) throw VoiceUnavailable("$name could not speak that.")
        return Dsp.trimSilence(SignatureVoices.tighten(best))
    }

    suspend fun unload(pack: VoicePack) = lock.withLock { engines.remove(pack.id)?.release() }

    private fun engine(pack: VoicePack): OfflineTts {
        engines[pack.id]?.let { return it }
        while (engines.size >= MAX_ENGINES) {
            val oldest = engines.keys.first()
            engines.remove(oldest)?.release()
        }
        val directory = packs.directory(pack)
        val model = directory.listFiles().orEmpty().firstOrNull { it.extension == "onnx" }?.path ?: throw VoiceUnavailable("${pack.title} is not installed.")
        val tokens = "$directory/tokens.txt"
        val phonemes = "$directory/espeak-ng-data"
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val config = when (pack.family) {
            ModelFamily.KITTEN -> OfflineTtsModelConfig(kitten = OfflineTtsKittenModelConfig(model, "$directory/voices.bin", tokens, phonemes, 1f), numThreads = threads)
            ModelFamily.KOKORO -> OfflineTtsModelConfig(kokoro = OfflineTtsKokoroModelConfig(model = model, voices = "$directory/voices.bin", tokens = tokens, dataDir = phonemes), numThreads = threads)
            ModelFamily.POCKET -> OfflineTtsModelConfig(
                pocket = OfflineTtsPocketModelConfig(
                    lmFlow = "$directory/lm_flow.int8.onnx", lmMain = "$directory/lm_main.int8.onnx", encoder = "$directory/encoder.onnx", decoder = "$directory/decoder.int8.onnx",
                    textConditioner = "$directory/text_conditioner.onnx", vocabJson = "$directory/vocab.json", tokenScoresJson = "$directory/token_scores.json", voiceEmbeddingCacheCapacity = 4,
                ),
                numThreads = threads,
            )
            ModelFamily.PIPER -> OfflineTtsModelConfig(vits = OfflineTtsVitsModelConfig(model = model, tokens = tokens, dataDir = phonemes), numThreads = threads)
        }
        return try {
            OfflineTts(null, OfflineTtsConfig(model = config)).also { engines[pack.id] = it }
        } catch (missing: LinkageError) {
            // An Error would kill the player's loader thread; this way the router moves on to the tablet's voice.
            throw VoiceUnavailable("Neural voices are not supported on this processor.", missing)
        }
    }

    override fun release() {
        engines.values.forEach { it.release() }
        engines.clear()
    }

    companion object {
        const val ID = "neural"
        private const val MAX_ENGINES = 2
    }
}
