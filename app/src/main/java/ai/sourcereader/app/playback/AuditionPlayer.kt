package ai.sourcereader.app.playback

import ai.sourcereader.app.model.ProsodySettings
import ai.sourcereader.app.model.VoiceProfile
import ai.sourcereader.app.voice.NeuralVoiceProvider
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuditionState(val voiceId: String? = null, val preparing: Boolean = false, val problem: String? = null)

/** Plays voice samples. Packaged voices ship a recorded clip, so they answer at once, even before download. */
class AuditionPlayer(private val context: Context, private val scope: CoroutineScope, private val renderer: NarrationRenderer, private val pauseNarration: () -> Unit) {
    private val mutable = MutableStateFlow(AuditionState())
    val state: StateFlow<AuditionState> = mutable.asStateFlow()
    private var job: Job? = null
    private val packaged by lazy { context.assets.list("auditions").orEmpty().toSet() }
    private val exo by lazy {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) mutable.value = AuditionState()
                }
            })
        }
    }

    fun toggle(voice: VoiceProfile, prosody: ProsodySettings, text: String = SAMPLE) {
        if (mutable.value.voiceId == voice.id) return stop()
        stop()
        pauseNarration()
        mutable.value = AuditionState(voice.id, preparing = true)
        job = scope.launch {
            try {
                val clip = clipName(voice)
                val source = if (text == SAMPLE && clip in packaged) Uri.parse("asset:///auditions/$clip") else Uri.fromFile(renderer.audition(voice, text, prosody))
                exo.setMediaItem(MediaItem.fromUri(source))
                exo.prepare()
                exo.play()
                mutable.value = AuditionState(voice.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutable.value = AuditionState(problem = failure.message ?: "That voice could not be played.")
            }
        }
    }

    fun stop() {
        job?.cancel()
        if (mutable.value.voiceId != null) exo.stop()
        mutable.value = AuditionState()
    }

    private fun clipName(voice: VoiceProfile) =
        if (voice.providerId == NeuralVoiceProvider.ID && !voice.isDesigned) voice.id.removePrefix("${NeuralVoiceProvider.ID}:").replace('/', '-') + ".ogg" else ""

    companion object {
        const val SAMPLE = "The sun slipped behind the hills, and the whole valley turned to gold."
    }
}
