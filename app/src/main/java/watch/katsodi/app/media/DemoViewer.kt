package watch.katsodi.app.media

import android.content.Context
import io.livekit.android.LiveKit
import io.livekit.android.events.DisconnectReason
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.DataPublishReliability
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import livekit.org.webrtc.RendererCommon
import livekit.org.webrtc.VideoFrame
import livekit.org.webrtc.VideoSink
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.domain.Annotations
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.Cobrowse
import watch.katsodi.app.domain.Mark
import watch.katsodi.app.domain.Signal

data class DemoView(
    val connecting: Boolean = false,
    /** The shared screen's video is subscribed (frames may follow). */
    val video: Boolean = false,
    val sound: Boolean = true,
    /** screenShareFailed, screenUnavailable… */
    val errorKey: String? = null,
    /** The picture's size in pixels (0 until the first frame). */
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    /** The presenter runs a shared browser (it announced who controls it). */
    val sharedBrowser: Boolean = false,
    /** …and lets this viewer control it. */
    val youControl: Boolean = false,
)

/** Who is who in the demo, from the room snapshot. Identities are user ids, lower case. */
data class DemoPeople(val me: String, val presenter: String, val hosts: Set<String>, val open: Boolean) {
    fun trusted(identity: String) = identity == presenter || identity in hosts
}

/**
 * Watching a room's screen share (spec §8.6, viewing): the demo SFU room
 * `katsodi-<room>-screen` with a fresh 60 s token from POST demo/token for
 * every attempt; the SCREEN_SHARE video in a renderer, its SCREEN_SHARE_AUDIO sound with
 * a switch. The same connection carries drawing over the share (topic "demo")
 * and the shared browser's control (topic "katsodi-cobrowse", §8.7). A
 * dropped connection is retried while still wanted.
 */
class DemoViewer(private val context: Context, private val api: ApiClient, private val scope: CoroutineScope) {
    private val _view = MutableStateFlow(DemoView())
    val view: StateFlow<DemoView> = _view.asStateFlow()

    private val _marks = MutableStateFlow<List<Mark>>(emptyList())
    val marks: StateFlow<List<Mark>> = _marks.asStateFlow()

    /** Live pointers by author, shown for 2.5 s after the last move. */
    private val _pointers = MutableStateFlow<Map<String, Pair<Double, Double>>>(emptyMap())
    val pointers: StateFlow<Map<String, Pair<Double, Double>>> = _pointers.asStateFlow()

    private var room: Room? = null
    private var roomId: String? = null
    private var people: DemoPeople? = null
    private var generation = 0L
    private var events: Job? = null
    private var video: VideoTrack? = null
    private var audio: RemoteAudioTrack? = null
    private var renderer: TextureViewRenderer? = null
    /** The connection the renderer was set up for (a renderer is set up once per connection). */
    private var rendererRoom: Room? = null
    private val pointerTimers = mutableMapOf<String, Job>()
    private var leaving: Job? = null
    private val rate = Cobrowse.RateLimit()
    private val json = Json { ignoreUnknownKeys = true }

    /** Follows the picture's size for touch and drawing coordinates. */
    private val sizes = VideoSink { frame: VideoFrame ->
        val w = frame.rotatedWidth
        val h = frame.rotatedHeight
        val now = _view.value
        if (now.frameWidth != w || now.frameHeight != h) scope.launch { _view.update { it.copy(frameWidth = w, frameHeight = h) } }
    }

    /**
     * Start (or keep) watching the demo of [roomId]. Drawing rights are in the
     * token, so a change of "everyone may draw" reconnects with a fresh one.
     */
    fun watch(roomId: String, people: DemoPeople) {
        leaving?.cancel()
        leaving = null
        val rightsChanged = this.people?.open != people.open
        if (this.roomId == roomId && room != null && !rightsChanged) {
            this.people = people
            return
        }
        stop()
        this.roomId = roomId
        this.people = people
        connect(++generation)
    }

    private fun connect(asked: Long) {
        val id = roomId ?: return
        _view.update { it.copy(connecting = true, errorKey = null) }
        scope.launch {
            val result = api.post(ApiPath.of("rooms", id, "demo", "token"))
            if (asked != generation) return@launch
            val url = (result as? ApiResult.Ok)?.value?.get("url")?.let { (it as? JsonPrimitive)?.content }
            val token = (result as? ApiResult.Ok)?.value?.get("token")?.let { (it as? JsonPrimitive)?.content }
            if (url == null || token == null || !url.startsWith("wss://") || token.length > 8192) {
                val key = if (result is ApiResult.Failed && result.error.code == "not_configured") "screenUnavailable" else "screenShareFailed"
                _view.update { it.copy(connecting = false, errorKey = key) }
                return@launch
            }
            val next = LiveKit.create(context.applicationContext)
            room = next
            events = scope.launch { next.events.collect { event -> onEvent(asked, next, event) } }
            try {
                next.connect(url, token)
                if (asked != generation) return@launch
                bindRenderer()
                _view.update { it.copy(connecting = false) }
                // Tracks published before we joined.
                next.remoteParticipants.values.forEach { participant ->
                    participant.videoTrackPublications.forEach { (publication, track) ->
                        if (publication.source == Track.Source.SCREEN_SHARE) (track as? VideoTrack)?.let(::useVideo)
                    }
                    participant.audioTrackPublications.forEach { (publication, track) ->
                        if (publication.source == Track.Source.SCREEN_SHARE_AUDIO) (track as? RemoteAudioTrack)?.let(::useAudio)
                    }
                }
            } catch (_: Exception) {
                if (asked == generation) retry(asked)
            }
        }
    }

    private fun onEvent(asked: Long, room: Room, event: RoomEvent) {
        if (asked != generation) return
        when (event) {
            is RoomEvent.TrackSubscribed -> when {
                event.publication.source == Track.Source.SCREEN_SHARE && event.track is VideoTrack -> useVideo(event.track as VideoTrack)
                event.publication.source == Track.Source.SCREEN_SHARE_AUDIO && event.track is RemoteAudioTrack -> useAudio(event.track as RemoteAudioTrack)
            }
            is RoomEvent.TrackUnsubscribed -> {
                if (event.track === video) {
                    renderer?.let { video?.removeRenderer(it) }
                    video?.removeRenderer(sizes)
                    video = null
                    _view.update { it.copy(video = false) }
                }
                if (event.track === audio) audio = null
            }
            is RoomEvent.DataReceived -> {
                val sender = event.participant?.identity?.value?.lowercase() ?: return
                onData(sender, event.topic, event.data)
            }
            is RoomEvent.Disconnected -> {
                video = null
                audio = null
                _view.update { it.copy(video = false, sharedBrowser = false, youControl = false) }
                // A refusal (removed, room ended) is not retried; a network drop is.
                if (event.reason !in setOf(DisconnectReason.CLIENT_INITIATED, DisconnectReason.PARTICIPANT_REMOVED, DisconnectReason.ROOM_DELETED)) {
                    retry(asked)
                }
            }
            else -> Unit
        }
    }

    private fun onData(sender: String, topic: String?, data: ByteArray) {
        val who = people ?: return
        if (data.size > 64 * 1024) return
        val parsed = try {
            json.parseToJsonElement(data.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            return
        }
        if (topic == Cobrowse.TOPIC) {
            Cobrowse.grantsControl(parsed, sender, who.presenter, who.me)?.let { granted ->
                _view.update { it.copy(sharedBrowser = true, youControl = granted) }
            }
            return
        }
        val signal = Annotations.parse(parsed) ?: return
        receive(signal, sender)
    }

    /** Applies one drawing message from [author]; others count only while drawing is open to everyone. */
    private fun receive(signal: Signal, author: String) {
        val who = people ?: return
        val trusted = who.trusted(author)
        if (!trusted && !who.open && author != who.me) return
        if (signal is Signal.Pointer) {
            _pointers.update { it + (author to (signal.x to signal.y)) }
            pointerTimers.remove(author)?.cancel()
            pointerTimers[author] = scope.launch {
                delay(2_500)
                _pointers.update { it - author }
            }
            return
        }
        _marks.update { Annotations.apply(it, signal, author, trusted) }
        // A click hint is a moment, not a lasting mark.
        if (signal is Signal.Hint) {
            scope.launch {
                delay(8_000)
                _marks.update { list -> list.filterNot { it.id == signal.id } }
            }
        }
    }

    /** Draws: applied here at once and sent to everyone (the pointer may drop frames, marks must arrive). */
    fun draw(signal: Signal) {
        val who = people ?: return
        receive(signal, who.me)
        val current = room ?: return
        val bytes = Annotations.encode(signal).toByteArray(Charsets.UTF_8)
        scope.launch {
            try {
                current.localParticipant.publishData(
                    bytes,
                    if (signal is Signal.Pointer) DataPublishReliability.LOSSY else DataPublishReliability.RELIABLE,
                    Annotations.TOPIC,
                )
            } catch (_: Exception) {
                // No right to send (drawing closed): the server's token decides.
            }
        }
    }

    /** Shared-browser input, only to the presenter and only while they let us control it. */
    fun control(inputs: List<Cobrowse.Input>) {
        val who = people ?: return
        val current = room ?: return
        if (!_view.value.youControl) return
        val now = System.currentTimeMillis()
        for (input in inputs) {
            if (!rate.allow(now)) {
                if (input.lossy) continue else break
            }
            val bytes = Cobrowse.encode(input) ?: continue
            scope.launch {
                try {
                    current.localParticipant.publishData(
                        bytes,
                        if (input.lossy) DataPublishReliability.LOSSY else DataPublishReliability.RELIABLE,
                        Cobrowse.TOPIC,
                        listOf(Participant.Identity(who.presenter)),
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun retry(asked: Long) {
        scope.launch {
            delay(3_000)
            if (asked != generation) return@launch
            release()
            connect(++generation)
        }
    }

    private fun useVideo(track: VideoTrack) {
        video = track
        renderer?.let { track.addRenderer(it) }
        track.addRenderer(sizes)
        _view.update { it.copy(video = true) }
    }

    private fun useAudio(track: RemoteAudioTrack) {
        audio = track
        track.setVolume(if (_view.value.sound) 1.0 else 0.0)
    }

    /** The demo's sound on or off (deafened voice and a host's pause also silence it). */
    fun setSound(on: Boolean) {
        _view.update { it.copy(sound = on) }
        audio?.setVolume(if (on) 1.0 else 0.0)
    }

    /** Silences the demo without changing the sound switch (deafened voice, a host's pause). */
    fun applyMute(muted: Boolean) {
        audio?.setVolume(if (_view.value.sound && !muted) 1.0 else 0.0)
    }

    /**
     * Sets the renderer up for the current connection, once. Setting one up
     * twice throws; that used to land in the connection's retry, which
     * failed the same way, so a share opened while connecting stayed black
     * until the screen was opened again.
     */
    private fun bindRenderer() {
        val view = renderer ?: return
        val current = room ?: return
        if (rendererRoom === current) return
        try {
            if (rendererRoom != null) view.release()
            current.initVideoRenderer(view)
            rendererRoom = current
        } catch (_: Exception) {
            rendererRoom = null
        }
    }

    fun attach(view: TextureViewRenderer) {
        if (renderer !== view) rendererRoom = null
        renderer = view
        bindRenderer()
        // The picture is shown whole ("contained"), as touch and drawing coordinates assume.
        view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        video?.addRenderer(view)
    }

    fun detach(view: TextureViewRenderer) {
        video?.removeRenderer(view)
        if (renderer === view) {
            renderer = null
            rendererRoom = null
        }
        view.release()
    }

    private fun release() {
        events?.cancel()
        events = null
        video?.removeRenderer(sizes)
        room?.let {
            it.disconnect()
            it.release()
        }
        room = null
        video = null
        audio = null
    }

    /**
     * The stage stopped showing the demo: stop unless something watches again
     * within a moment (full screen on or off re-creates the stage; reconnecting
     * for that would blank the picture for a second or two).
     */
    fun leave() {
        leaving?.cancel()
        leaving = scope.launch {
            delay(1_500)
            leaving = null
            stop()
        }
    }

    fun stop() {
        leaving?.cancel()
        leaving = null
        generation++
        release()
        roomId = null
        pointerTimers.values.forEach { it.cancel() }
        pointerTimers.clear()
        _marks.value = emptyList()
        _pointers.value = emptyMap()
        _view.value = DemoView(sound = _view.value.sound)
    }
}
