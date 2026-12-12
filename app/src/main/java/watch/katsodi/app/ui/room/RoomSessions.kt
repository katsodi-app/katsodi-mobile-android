package watch.katsodi.app.ui.room

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.data.prefs.ResourceMode
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomPoll
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.media.PlayerHost

/**
 * The room you are in, outliving the room screen (spec §6.4): its player
 * keeps playing and the room bar and mini player show it on other screens.
 * While the room screen is shown, the screen's polling feeds the session;
 * otherwise the session polls itself (3 s, 6 s in Low resource mode, 10 s
 * with the app in the background) and keeps the occupancy ping.
 */
class RoomSession(
    val roomId: String,
    private val api: ApiClient,
    private val preferences: Preferences,
    host: PlayerHost,
) {
    private val scope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    val playback = RoomPlayback(
        roomId, api, host, scope,
        loadOwn = { preferences.ownTrack(roomId) },
        saveOwn = { preferences.setOwnTrack(roomId, it) },
    )

    private val _snapshot = MutableStateFlow<RoomSnapshot?>(null)
    val snapshot: StateFlow<RoomSnapshot?> = _snapshot.asStateFlow()

    /** The mini player was dismissed (until the next room change). */
    private val _miniDismissed = MutableStateFlow(false)
    val miniDismissed: StateFlow<Boolean> = _miniDismissed.asStateFlow()

    private var screenVisible = false
    /** A screen share runs: the stage shows it, the player rests. */
    private var demoActive = false
    private var miniVisible = false
    private var pollJob: Job? = null
    private val pingJob: Job = scope.launch {
        while (isActive) {
            if (_snapshot.value?.joined == true) api.post(ApiPath.of("rooms", roomId, "occupancy"))
            delay(30_000)
        }
    }

    /** Called with every snapshot, whoever fetched it. */
    fun onSnapshot(next: RoomSnapshot) {
        _snapshot.value = next
        demoActive = next.joined && next.demo?.status.let { it == watch.katsodi.app.domain.DemoStatus.Live || it == watch.katsodi.app.domain.DemoStatus.Paused }
        playback.onSnapshot(next)
        updateStage()
    }

    fun setScreenVisible(visible: Boolean) {
        screenVisible = visible
        updateStage()
        if (visible) stopPolling() else startPolling()
    }

    /** The mini player is shown (video rooms) or the room bar plays a music room. */
    fun setMiniVisible(visible: Boolean) {
        miniVisible = visible
        updateStage()
    }

    fun dismissMini() {
        _miniDismissed.value = true
        setMiniVisible(false)
    }

    private fun updateStage() {
        // Music rooms keep playing from the bar; video needs a visible surface.
        val music = _snapshot.value?.room?.format == RoomFormat.Music
        playback.setShown(!demoActive && (screenVisible || miniVisible || (music && _snapshot.value?.joined == true)))
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            // Polls in a row that brought nothing new: slower while the room is quiet.
            var quiet = 0
            var lastKey: RoomSnapshot? = null
            while (isActive) {
                val foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                val low = preferences.settings.value.resourceMode == ResourceMode.Low
                val playing = _snapshot.value?.playback?.playing == true
                val wait = RoomPoll.delayMillis(quiet, playing, low)
                delay(if (!foreground) maxOf(wait, RoomPoll.BACKGROUND_MILLIS) else wait)
                if (screenVisible) continue
                when (val result = api.get(ApiPath.of("rooms", roomId))) {
                    is ApiResult.Ok -> RoomSnapshot.parse(result.value)?.let { s ->
                        val key = RoomPoll.quietKey(s)
                        quiet = if (key == lastKey) quiet + 1 else 0
                        lastKey = key
                        if (!s.joined || s.room.closed) onGone() else onSnapshot(s)
                    }
                    is ApiResult.Failed -> if (result.error.code == "not_found" || result.error.code == "access_denied") onGone()
                }
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** Removed, closed or no longer visible: the session ends. */
    var onGone: () -> Unit = {}

    /** Leave the room (the database decides); the session ends when it confirms. */
    suspend fun leave(): Boolean {
        val me = _snapshot.value?.userId ?: return false
        val result = api.post(ApiPath.of("rooms", roomId, "members", me), buildJsonObject { put("operation", "leave") })
        return result is ApiResult.Ok
    }

    fun dispose() {
        stopPolling()
        pingJob.cancel()
        playback.dispose()
        scope.cancel()
    }
}

/** The one current room session of the app. */
class RoomSessions(
    private val api: ApiClient,
    private val preferences: Preferences,
    private val host: PlayerHost,
    private val voice: watch.katsodi.app.media.VoiceManager,
) {
    private val _current = MutableStateFlow<RoomSession?>(null)
    val current: StateFlow<RoomSession?> = _current.asStateFlow()

    /** The session of [roomId]; opening another room ends the previous one. */
    fun open(roomId: String): RoomSession {
        _current.value?.let { if (it.roomId == roomId) return it }
        close()
        val session = RoomSession(roomId, api, preferences, host)
        session.onGone = { close(roomId) }
        _current.value = session
        return session
    }

    /** Ends the session (of [roomId] only, when given). */
    fun close(roomId: String? = null) {
        val session = _current.value ?: return
        if (roomId != null && session.roomId != roomId) return
        _current.value = null
        session.dispose()
        // Leaving the room, losing membership or another account: the room's call ends.
        if (voice.ui.value.roomId == session.roomId) voice.call.roomGone()
    }
}
