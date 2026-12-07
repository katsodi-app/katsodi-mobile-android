package watch.katsodi.app.media

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import watch.katsodi.app.MainActivity
import javax.inject.Inject

/**
 * The personal player as a Media3 Player for the media session: lock-screen
 * and notification controls, Bluetooth buttons. It only mirrors TunePlayer;
 * playback itself stays in the shared WebView player.
 */
@OptIn(UnstableApi::class)
class TuneSessionPlayer(private val tune: TunePlayer) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val commands = Player.Commands.Builder().addAll(
        COMMAND_PLAY_PAUSE,
        COMMAND_STOP,
        COMMAND_SEEK_TO_NEXT,
        COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        COMMAND_SEEK_TO_PREVIOUS,
        COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        COMMAND_GET_CURRENT_MEDIA_ITEM,
        COMMAND_GET_METADATA,
        COMMAND_GET_TIMELINE,
    ).build()

    fun refresh() = invalidateState()

    override fun getState(): State {
        val ui = tune.ui.value
        val track = ui.track
        val builder = State.Builder().setAvailableCommands(commands)
        if (track == null) return builder.setPlaybackState(STATE_IDLE).build()
        // The current track and what follows (so "next" is offered).
        val items = (listOf(track) + ui.upNext.take(20)).mapIndexed { i, t ->
            val metadata = MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .apply { if (t.cover.startsWith("https://")) setArtworkUri(Uri.parse(t.cover)) }
                .build()
            MediaItemData.Builder("$i:${t.id}")
                .setMediaItem(MediaItem.Builder().setMediaId("$i:${t.id}").setMediaMetadata(metadata).build())
                .apply {
                    val seconds = if (i == 0 && ui.duration > 0) ui.duration else t.durationSeconds.toDouble()
                    if (seconds > 0) setDurationUs((seconds * 1_000_000).toLong())
                }
                .build()
        }
        return builder
            .setPlaylist(items)
            .setCurrentMediaItemIndex(0)
            .setPlayWhenReady(ui.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (ui.loading) STATE_BUFFERING else STATE_READY)
            .setContentPositionMs((ui.position * 1000).toLong())
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady != tune.ui.value.playing) tune.toggle()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> tune.next()
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> tune.previous()
            else -> if (mediaItemIndex > 0) tune.playAt(tune.ui.value.index + mediaItemIndex) else tune.seek(positionMs / 1000.0)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        tune.stop()
        return Futures.immediateVoidFuture()
    }
}

/** Keeps personal music in a media session (foreground while playing, spec §8.5, §10.2). */
@AndroidEntryPoint
class TuneService : MediaSessionService() {
    @Inject lateinit var tune: TunePlayer

    private var session: MediaSession? = null
    private val scope = MainScope()

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = TuneSessionPlayer(tune)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setId("katsodi.tune").setSessionActivity(open).build().also {
            // Started by the app, not bound by a controller: the session is registered here so
            // the service manages its notification and foreground state.
            addSession(it)
        }
        scope.launch {
            tune.ui.collect { ui ->
                player.refresh()
                if (!ui.active) stopSelf()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away while paused: the session ends; while playing, music continues.
        if (!tune.ui.value.playing) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            context.startService(Intent(context, TuneService::class.java))
        }
    }
}

/** Whether a room video is playing on a visible stage (Picture-in-Picture is offered then). */
object PipState {
    val wanted = kotlinx.coroutines.flow.MutableStateFlow(false)
}
