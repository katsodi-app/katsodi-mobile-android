package watch.katsodi.app.ui.room

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.Embeds
import watch.katsodi.app.domain.MediaDetails
import watch.katsodi.app.domain.OwnMusic
import watch.katsodi.app.domain.OwnTrack
import watch.katsodi.app.domain.QueueItem
import watch.katsodi.app.domain.PlayPlan
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.SyncAction
import watch.katsodi.app.domain.SyncLog
import watch.katsodi.app.domain.TimelineSync
import watch.katsodi.app.media.PlayerHost
import watch.katsodi.app.media.PlayerStatus
import kotlin.math.round

/** What the stage shows. */
data class PlayerUi(
    val plan: PlayPlan? = null,
    val status: PlayerStatus = PlayerStatus.Off,
    val playing: Boolean = false,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val details: MediaDetails? = null,
    val canControl: Boolean = false,
    /** No shared timeline yet: everyone watches on their own until a host presses play. */
    val independent: Boolean = true,
    /** The source does not play in the app (a subscription service): open it outside. */
    val outside: Boolean = false,
    val publishing: Boolean = false,
    /** Ready but not starting although the room plays (a track the provider will not embed). */
    val stuck: Boolean = false,
    /** An "own" music room: this device plays for itself, nothing is followed or published. */
    val personal: Boolean = false,
    /** Personal: the queue item playing here (null: none, or a link no longer queued). */
    val ownItem: String? = null,
    /** Personal: a track was chosen on this device. */
    val ownChosen: Boolean = false,
    /** Personal: the link playing here. */
    val ownUrl: String? = null,
)

/**
 * The room's player (spec §8.3–8.4): loads the source in the shared
 * PlayerHost while the stage is shown, applies the room's timeline and
 * publishes a host's actions. Owned by one RoomViewModel.
 */
@Suppress("TooManyFunctions") // One owner for the player's lifecycle, timeline and actions.
class RoomPlayback(
    private val roomId: String,
    private val api: ApiClient,
    private val host: PlayerHost,
    private val scope: CoroutineScope,
    /** The track this device last played for itself in this room ("own" music rooms). */
    private val loadOwn: suspend () -> OwnTrack? = { null },
    private val saveOwn: (OwnTrack?) -> Unit = {},
) {
    private val sync = TimelineSync()
    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private var snapshot: RoomSnapshot? = null
    private var embedFor: String? = null
    private var embedUrl: String? = null
    private var embedKind = "embed"
    private var shown = false
    private var stateJob: Job? = null
    private var statusJob: Job? = null
    private var stuckSince = 0L
    private var publishing = false
    private var pending: SyncAction.Publish? = null

    /** An "own" music room (migration 3400): the room's timeline is neither followed nor published. */
    private var personal = false
    private var ownTrack: OwnTrack? = null
    /** A track was chosen here (or the saved one was read): the saved one no longer replaces it. */
    private var ownSettled = false
    /** A track picked for oneself starts by itself once its player is ready. */
    private var autoStart = false

    init {
        scope.launch {
            val saved = runCatching { loadOwn() }.getOrNull()
            if (ownSettled) return@launch
            ownSettled = true
            ownTrack = saved
            if (snapshot != null) updateSource()
        }
    }

    fun onSnapshot(next: RoomSnapshot) {
        snapshot = next
        val wasPersonal = personal
        personal = next.room.ownMusic
        // Personal: this device is its own host, without a room timeline.
        sync.canControl = personal || next.canModerate
        if (personal != wasPersonal) sync.reset()
        val timeline = if (personal) null else next.playback
        updateSource()
        _ui.update { it.copy(canControl = personal || next.canModerate, independent = timeline == null) }
        SyncLog.room(timeline)
        if (shown) execute(sync.onSnapshot(timeline), "room") else sync.onSnapshot(timeline)
    }

    /** What plays here: the room's source, or in an "own" music room this device's own track. */
    private fun sourceOf(s: RoomSnapshot): String = when {
        !s.joined || s.room.closed -> ""
        personal -> ownTrack?.url.orEmpty()
        else -> s.room.url
    }

    private fun updateSource() {
        val s = snapshot ?: return
        val url = sourceOf(s)
        if (url != embedFor) {
            embedFor = url
            embedUrl = null
            embedKind = "embed"
            _ui.update { it.copy(details = null) }
            if (url.isNotBlank()) resolve(url)
        }
        _ui.update {
            it.copy(
                outside = Text.syncSource(url) == "service",
                personal = personal,
                ownItem = if (personal) ownTrack?.item?.takeIf { id -> s.queue.any { q -> q.id == id } } else null,
                ownChosen = personal && ownTrack != null,
                ownUrl = if (personal) ownTrack?.url else null,
            )
        }
        refreshLoad()
    }

    private fun resolve(url: String) {
        scope.launch {
            if (personal) {
                // A queue item for oneself: the registry's answer for that link (the player route knows only the room's source).
                val result = api.post(ApiPath.of("rooms", roomId, "resolve"), buildJsonObject { put("url", url) })
                if (url != embedFor || result !is ApiResult.Ok) return@launch
                val media = result.value["media"] as? JsonObject
                val (embed, kind) = Embeds.fromMedia(media, url)
                embedUrl = embed
                embedKind = kind
                _ui.update { it.copy(details = MediaDetails.parse(media?.get("details") as? JsonObject)) }
                refreshLoad()
                return@launch
            }
            val result = api.get(ApiPath.of("rooms", roomId, "player"), ApiClient.Auth.Required)
            if (url != embedFor || result !is ApiResult.Ok) return@launch
            val player = result.value["player"] as? JsonObject
            val kind = Text.syncSource(url)
            val known = if (kind == "stream") null else Embeds.allowed(player)
            // A found player only where no synchronized player exists.
            val found = if (known == null && kind == null) Embeds.found(player) else null
            embedUrl = if (kind == "stream") Embeds.stream(result.value["stream"] as? JsonObject, url) else known ?: found
            embedKind = if (found != null) "page" else "embed"
            _ui.update { it.copy(details = MediaDetails.parse(result.value["details"] as? JsonObject)) }
            refreshLoad()
        }
    }

    /** "Own" music rooms: play a queue item on this device only. */
    fun playOwn(item: QueueItem) = chooseOwn(OwnTrack(item.id, item.url))

    /** "Own" music rooms: the queue's next track; after the last one the first. */
    fun nextOwn() {
        val queue = snapshot?.queue ?: return
        if (queue.isNotEmpty()) chooseOwn(OwnMusic.next(queue, ownTrack, wrap = true))
    }

    private fun chooseOwn(track: OwnTrack?) {
        val again = track != null && track.url == ownTrack?.url
        ownSettled = true
        ownTrack = track
        saveOwn(track)
        autoStart = track != null
        if (again && shown) {
            // The same link again starts it over.
            autoStart = false
            host.seek(0.0)
            host.play()
        }
        updateSource()
    }

    /** The stage (or mini player) is visible: the player runs only then. */
    @Suppress("CyclomaticComplexMethod") // Each branch is one state of the shared player.
    fun setShown(visible: Boolean) {
        if (visible == shown) return
        shown = visible
        if (visible) {
            stateJob = scope.launch {
                host.state.collect { state ->
                    if (state == null || state.generation != host.currentGeneration) return@collect
                    val shouldPlay = !personal && snapshot?.playback?.playing == true && state.ready && !state.playing && state.position < 0.5
                    if (!shouldPlay) stuckSince = 0L else if (stuckSince == 0L) stuckSince = System.currentTimeMillis()
                    val stuck = stuckSince > 0 && System.currentTimeMillis() - stuckSince > STUCK_MILLIS
                    if (stuck != _ui.value.stuck) _ui.update { it.copy(stuck = stuck) }
                    SyncLog.player(state, sync.roomNow, sync.speed)
                    execute(sync.onPlayer(state), "player")
                    if (personal && autoStart && state.ready) {
                        autoStart = false
                        host.play()
                    }
                    _ui.update { it.copy(playing = sync.playing, position = sync.position, duration = sync.duration) }
                    // A playing video room may continue as Picture-in-Picture.
                    watch.katsodi.app.media.PipState.wanted.value = sync.playing &&
                        snapshot?.room?.format == watch.katsodi.app.domain.RoomFormat.Video
                }
            }
            statusJob = scope.launch { host.status.collect { status -> _ui.update { it.copy(status = status) } } }
            // Coming back: the room's state is applied again once the player reports.
            sync.reset()
            refreshLoad()
        } else {
            stateJob?.cancel()
            statusJob?.cancel()
            stateJob = null
            statusJob = null
            // Hidden (not PiP: the stage stays started there): the local player pauses, nothing is published.
            watch.katsodi.app.media.PipState.wanted.value = false
            host.pause()
        }
    }

    private fun refreshLoad() {
        val s = snapshot ?: return
        val url = sourceOf(s)
        val plan = if (url.isBlank()) null else Embeds.plan(url, embedUrl, embedKind)
        _ui.update { it.copy(plan = plan) }
        if (!shown) return
        if (plan == null) {
            host.unload()
            sync.reset()
            return
        }
        val before = host.currentGeneration
        host.load(plan.kind, plan.source, controls = personal || s.canModerate)
        if (host.currentGeneration != before) sync.reset()
    }

    fun toggle() = execute(sync.toggle(), "button")

    fun seek(seconds: Double) = execute(sync.seek(seconds), "slider")

    fun retry() = host.retry()

    /** [why]: what led to the actions (the room's snapshot, the player's report, the person), for the sync log. */
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth") // One case per sync action.
    private fun execute(actions: List<SyncAction>, why: String) {
        if (actions.isNotEmpty()) {
            SyncLog.add(
                "do ${actions.joinToString(", ") { SyncLog.describe(it) }} after $why" +
                    " (player ${SyncLog.seconds(sync.position)}, room ${SyncLog.seconds(sync.roomNow)}, host ${sync.canControl})",
            )
        }
        for (action in actions) when (action) {
            SyncAction.Play -> host.play()
            SyncAction.Pause -> host.pause()
            is SyncAction.Seek -> host.seek(action.seconds)
            is SyncAction.Rate -> host.rate(action.value)
            // Personal: the room's timeline is never published.
            is SyncAction.Publish -> if (personal) {
                Unit
            } else if (!action.playing && host.movedRecently() && snapshot?.playback?.playing == true) {
                // Paused by moving the player (stage, mini player), not by the host: resume, publish nothing.
                host.play()
            } else {
                publish(action)
            }
            // Personal: the track ended, the next one from the queue (music stops after the last).
            SyncAction.Next -> if (personal) {
                snapshot?.queue?.takeIf { it.isNotEmpty() }?.let { chooseOwn(OwnMusic.next(it, ownTrack, wrap = false)) }
            } else snapshot?.queue?.firstOrNull()?.let { item ->
                scope.launch { api.post(ApiPath.of("rooms", roomId, "queue", item.id, "play")) }
            }
        }
    }

    /** POST playback; one at a time, the latest wish wins (desktop "steering"). */
    private fun publish(action: SyncAction.Publish) {
        val s = snapshot ?: return
        if (personal || !s.canModerate || Text.syncSource(s.room.url) == null) return
        if (publishing) {
            pending = action
            return
        }
        publishing = true
        _ui.update { it.copy(publishing = true) }
        scope.launch {
            api.post(
                ApiPath.of("rooms", roomId, "playback"),
                buildJsonObject {
                    put("source", s.room.url)
                    put("state", if (action.playing) "playing" else "paused")
                    put("position", round(action.position.coerceIn(0.0, 172_800.0) * 1000) / 1000)
                },
            )
            publishing = false
            _ui.update { it.copy(publishing = false) }
            pending?.let {
                pending = null
                publish(it)
            }
        }
    }

    /** Leaving the room: the player stops. */
    fun dispose() {
        watch.katsodi.app.media.PipState.wanted.value = false
        stateJob?.cancel()
        statusJob?.cancel()
        host.unload()
    }

    private companion object {
        const val STUCK_MILLIS = 10_000L
    }

    private object Text {
        fun syncSource(url: String) = watch.katsodi.app.domain.Text.syncSource(url)
    }
}
