package ai.sourcereader.app.playback

import ai.sourcereader.app.model.PlaybackState
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.MediaController
import kotlin.math.roundToInt

class PlayerController(private val controller: MediaController) {
    fun setSpeed(speed: Float): Float {
        val safe = speed.coerceIn(0.25f, 4f)
        controller.setPlaybackParameters(PlaybackParameters(safe, 1f))
        return safe
    }

    fun seekFraction(fraction: Float) {
        val duration = controller.duration.takeIf { it > 0 } ?: 0L
        controller.seekTo((duration * fraction.coerceIn(0f, 1f)).roundToInt().toLong())
    }

    fun skip(seconds: Int) {
        val duration = controller.duration.takeIf { it > 0 } ?: 0L
        val target = (controller.currentPosition + seconds * 1000L).coerceIn(0L, duration)
        controller.seekTo(target)
    }

    fun state(documentId: String, blockId: String, offset: Int, speed: Float): PlaybackState =
        PlaybackState(documentId, blockId, offset, setSpeed(speed), controller.isPlaying)
}
