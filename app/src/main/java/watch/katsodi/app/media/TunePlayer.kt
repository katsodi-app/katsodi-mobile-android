package watch.katsodi.app.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import watch.katsodi.app.domain.Repeat
import watch.katsodi.app.domain.Track
import watch.katsodi.app.domain.TuneQueue

/** The personal player's state for the bar and the full view. */
data class TuneUi(
    val active: Boolean = false,
    val track: Track? = null,
    /** The current track's place in the queue. */
    val index: Int = -1,
    val upNext: List<Track> = emptyList(),
    val playing: Boolean = false,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val loading: Boolean = false,
    /** tuneError after a track that did not start in 25 s. */
    val errorKey: String? = null,
)

/**
 * The personal music player ("Tune", port of desktop MusicPlayerController):
 * plays collections through the shared PlayerHost. A room's player wins:
 * when the room loads its source, this player stops being active.
 */
class TunePlayer(private val host: PlayerHost, private val scope: CoroutineScope) {
    private val queue = TuneQueue()
    private val _ui = MutableStateFlow(TuneUi())
    val ui: StateFlow<TuneUi> = _ui.asStateFlow()

    private var generation = -1L
    private var wasReady = false
    private var readyTimer: Job? = null
    private var idleTimer: Job? = null
    private var stateJob: Job? = null
    /** When the position last moved (for the end-stall rule). */
    private var endSince = 0L
    private var lastPosition = -1.0

    private fun mine() = generation >= 0 && generation == host.currentGeneration

    fun playList(list: List<Track>, start: Int, shuffled: Boolean = false) {
        queue.playList(list, start, shuffled)?.let(::load)
    }

    fun playNext(track: Track) {
        val idle = queue.current == null
        queue.playNext(track)
        if (idle) queue.current?.let(::load) else publish()
    }

    fun add(track: Track) {
        val idle = queue.current == null
        queue.add(track)
        if (idle) queue.current?.let(::load) else publish()
    }

    fun next() {
        queue.next()?.let(::load)
    }

    fun previous() {
        val track = queue.previous(_ui.value.position)
        if (track == null) seek(0.0) else load(track)
    }

    fun playAt(index: Int) {
        queue.playAt(index)?.let(::load)
    }

    fun toggle() {
        if (!mine()) {
            // Another player (a room) took the WebView: start this track again.
            queue.current?.let(::load)
            return
        }
        if (_ui.value.playing) host.pause() else host.play()
    }

    fun pause() {
        if (mine()) host.pause()
    }

    fun seek(seconds: Double) {
        if (mine() && seconds.isFinite()) host.seek(seconds.coerceIn(0.0, _ui.value.duration.coerceAtLeast(0.0)))
    }

    /** Spotify's preview has no volume: the device volume applies (tuneSpotifyVolume). */
    fun volume(percent: Int) {
        if (mine() && queue.current?.kind != "spotify") host.volume(percent)
    }

    fun setShuffle(value: Boolean) {
        queue.setShuffle(value)
        publish()
    }

    fun cycleRepeat() {
        queue.cycleRepeat()
        publish()
    }

    /** Stop and clear (tuneStop), or after a minute of pause. */
    fun stop() {
        if (mine()) host.unload()
        generation = -1
        queue.clear()
        readyTimer?.cancel()
        idleTimer?.cancel()
        stateJob?.cancel()
        _ui.value = TuneUi()
    }

    private fun load(track: Track) {
        val kind = track.kind ?: return
        host.load(kind, track.url, controls = false)
        generation = host.currentGeneration
        wasReady = false
        endSince = 0L
        lastPosition = -1.0
        _ui.update { it.copy(active = true, loading = true, errorKey = null, position = 0.0, duration = track.durationSeconds.toDouble()) }
        publish()
        watch()
        readyTimer?.cancel()
        val asked = generation
        readyTimer = scope.launch {
            delay(READY_TIMEOUT_MILLIS)
            if (asked == generation && !wasReady) {
                // Not ready in 25 s: marked failed and skipped.
                _ui.update { it.copy(errorKey = "tuneError") }
                val next = queue.next()
                if (next != null) load(next) else _ui.update { it.copy(loading = false) }
            }
        }
    }

    private fun watch() {
        if (stateJob?.isActive == true) return
        stateJob = scope.launch {
            host.state.collect { state ->
                if (generation < 0) return@collect
                if (!mine()) {
                    // A room took the player: this one is paused, its queue kept.
                    _ui.update { it.copy(playing = false, loading = false) }
                    return@collect
                }
                if (state == null) return@collect
                if (state.ready && !wasReady) {
                    wasReady = true
                    host.play()
                }
                // Some embeds (Spotify previews in a WebView) stop near the end but keep
                // reporting "playing": no progress for 3 s within 2 s of the end counts as ended.
                val now = System.currentTimeMillis()
                if (kotlin.math.abs(state.position - lastPosition) > 0.05) {
                    lastPosition = state.position
                    endSince = now
                }
                // Only while "playing": a person who paused near the end stays there.
                val nearEnd = state.ready && state.playing && state.duration > 0 && state.position >= state.duration - 2.0
                val stuck = nearEnd && endSince > 0 && now - endSince > END_STALL_MILLIS
                if ("ended" in state.events || stuck) {
                    endSince = 0L
                    val next = queue.finished()
                    if (next != null) load(next) else _ui.update { it.copy(playing = false) }
                    return@collect
                }
                val failed = state.error.isNotEmpty()
                if (failed) {
                    _ui.update { it.copy(errorKey = "tuneError") }
                    queue.next()?.let(::load)
                    return@collect
                }
                _ui.update {
                    it.copy(
                        playing = state.playing,
                        position = state.position,
                        duration = if (state.duration > 0) state.duration else it.duration,
                        loading = !state.ready,
                    )
                }
                idle(state.playing)
            }
        }
    }

    /** The player stops after one minute of pause. */
    private fun idle(playing: Boolean) {
        if (playing) {
            idleTimer?.cancel()
            idleTimer = null
        } else if (idleTimer == null && wasReady) {
            idleTimer = scope.launch {
                delay(IDLE_STOP_MILLIS)
                if (!_ui.value.playing) stop()
            }
        }
    }

    private fun publish() {
        _ui.update {
            it.copy(
                track = queue.current,
                index = queue.index,
                upNext = queue.tracks.drop(queue.index + 1).take(50),
                shuffle = queue.shuffle,
                repeat = queue.repeat,
                active = queue.current != null,
            )
        }
    }

    companion object {
        const val READY_TIMEOUT_MILLIS = 25_000L
        const val IDLE_STOP_MILLIS = 60_000L
        const val END_STALL_MILLIS = 3_000L
    }
}
