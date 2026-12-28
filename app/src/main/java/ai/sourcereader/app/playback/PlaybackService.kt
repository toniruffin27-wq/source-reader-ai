package ai.sourcereader.app.playback

import ai.sourcereader.app.MainActivity
import ai.sourcereader.app.R
import ai.sourcereader.app.SourceReaderApplication
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream

/**
 * What the lock screen, headset buttons and car displays control. It presents a whole document as
 * one track, so their scrubber covers the book instead of a single three-second sentence.
 */
class SessionPlayer(private val controller: PlayerController, private val artwork: ByteArray, private val openLast: () -> Unit) : SimpleBasePlayer(Looper.getMainLooper()) {
    init {
        controller.onChanged = { invalidateState() }
    }

    override fun getState(): State {
        val now = controller.state.value
        val commands = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP, COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_FORWARD, COMMAND_SEEK_BACK, COMMAND_SET_SPEED_AND_PITCH, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA,
            COMMAND_SET_MEDIA_ITEM, COMMAND_GET_AUDIO_ATTRIBUTES, COMMAND_RELEASE,
        ).build()
        val builder = State.Builder().setAvailableCommands(commands)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build())
            .setPlaybackParameters(PlaybackParameters(now.speed))
        if (now.documentId == null) return builder.setPlaybackState(STATE_IDLE).build()
        val chapter = controller.open.value?.content?.chapters?.getOrNull(now.chapterIndex)?.title
        val metadata = MediaMetadata.Builder().setTitle(now.title).setArtist(listOf(now.author.ifBlank { chapter.orEmpty() }, now.narrator.takeIf(String::isNotBlank)?.let { "Read by $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")).setAlbumTitle(chapter)
            .setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK).build()
        val item = MediaItemData.Builder(now.documentId).setMediaItem(MediaItem.Builder().setMediaId(now.documentId).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata).setDurationUs(now.totalMs.coerceAtLeast(1) * 1000).setIsSeekable(true).build()
        return builder.setPlaylist(ImmutableList.of(item)).setCurrentMediaItemIndex(0)
            .setContentPositionMs { controller.state.value.elapsedMs.coerceAtMost(controller.state.value.totalMs) }
            .setPlaybackState(if (now.finished) STATE_ENDED else if (now.waiting || now.opening) STATE_BUFFERING else STATE_READY)
            .setPlayWhenReady(now.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = done { if (playWhenReady) controller.play() else controller.pause() }

    override fun handlePrepare(): ListenableFuture<*> = done { }

    override fun handleStop(): ListenableFuture<*> = done { controller.pause() }

    override fun handleRelease(): ListenableFuture<*> = done { controller.onChanged = {} }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> = done { controller.setSpeed(playbackParameters.speed) }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> = done { openLast() }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = done {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> controller.skipSentence(1)
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> controller.skipSentence(-1)
            else -> controller.seekToMs(positionMs)
        }
    }

    private fun done(action: () -> Unit): ListenableFuture<*> {
        action()
        return Futures.immediateVoidFuture()
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val graph = (application as SourceReaderApplication).graph
        val player = SessionPlayer(graph.player, artwork()) {
            graph.library.records.value.maxByOrNull { it.playback?.updatedAt ?: 0 }?.let { graph.player.open(it.id, play = true) }
        }
        val launch = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_READER, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(launch).setCallback(Callback(graph.player)).setCustomLayout(
            listOf(
                CommandButton.Builder(CommandButton.ICON_UNDEFINED).setDisplayName("Previous chapter").setCustomIconResId(R.drawable.ic_chapter_prev).setSessionCommand(PREVIOUS_CHAPTER).build(),
                CommandButton.Builder(CommandButton.ICON_UNDEFINED).setDisplayName("Next chapter").setCustomIconResId(R.drawable.ic_chapter_next).setSessionCommand(NEXT_CHAPTER).build(),
            ),
        ).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session?.player?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        (application as SourceReaderApplication).graph.player.releaseSession()
        super.onDestroy()
    }

    private fun artwork(): ByteArray {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        ContextCompat.getDrawable(this, R.drawable.app_emblem)?.run {
            setBounds(0, 0, 512, 512)
            draw(Canvas(bitmap))
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private class Callback(private val controller: PlayerController) : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(PREVIOUS_CHAPTER).add(NEXT_CHAPTER).build()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PREVIOUS_CHAPTER.customAction -> this.controller.skipChapter(-1)
                NEXT_CHAPTER.customAction -> this.controller.skipChapter(1)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId("resume").build()), 0, 0))
    }

    private companion object {
        val PREVIOUS_CHAPTER = SessionCommand("ai.sourcereader.PREVIOUS_CHAPTER", Bundle.EMPTY)
        val NEXT_CHAPTER = SessionCommand("ai.sourcereader.NEXT_CHAPTER", Bundle.EMPTY)
    }
}
