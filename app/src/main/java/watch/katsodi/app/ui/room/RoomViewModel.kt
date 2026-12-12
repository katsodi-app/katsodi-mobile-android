package watch.katsodi.app.ui.room

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.data.auth.Session
import watch.katsodi.app.data.media.ImagePrep
import watch.katsodi.app.data.media.PrivateImages
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.data.prefs.ResourceMode
import watch.katsodi.app.domain.ApiError
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.ChatLog
import watch.katsodi.app.domain.ImageRules
import watch.katsodi.app.domain.LinkCheck
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.Message
import watch.katsodi.app.domain.RoomPoll
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.Routes
import javax.inject.Inject

/** A link sent to screen sharing ("screen") or the shared browser ("browser"), filled in there. */
data class StageJump(val tab: String, val url: String, val at: Long)

/** The room's Search tab: videos from the server's lookup (memory only). */
sealed interface RoomVideoSearch {
    data object Idle : RoomVideoSearch
    data object Loading : RoomVideoSearch
    data class Done(val videos: List<watch.katsodi.app.domain.VideoHit>) : RoomVideoSearch
    data class Failed(val key: String) : RoomVideoSearch
}

/** A freshly created invitation: the token is shown once. */
data class NewInvite(val id: String, val token: String, val link: String?)

data class RoomUi(
    val snapshot: RoomSnapshot? = null,
    val loading: Boolean = true,
    /** roomNotFound, errorNetwork…: the room could not be shown. */
    val errorKey: String? = null,
    val messages: List<Message> = emptyList(),
    val pending: List<ChatLog.Pending> = emptyList(),
    val busy: Boolean = false,
    /** A one-time message for a snackbar. */
    val notice: String? = null,
    /** Text returned to the composer after a failed send. */
    val restoredText: String? = null,
    val newInvite: NewInvite? = null,
    val uploading: Boolean = false,
    /** The room was left or closed: the screen goes back. */
    val left: Boolean = false,
    /** A notice with values (key, placeholders), e.g. musicRoomImported. */
    val noticeText: Pair<String, List<Pair<String, String>>>? = null,
)

/**
 * One open room (spec §7.10, §8.1): the snapshot, polling every 3 s (6 s in
 * Low resource mode) while visible, occupancy pings every 30 s for members,
 * chat with pending lines, join, moderation and invitations. Late answers
 * are dropped by a generation number; leaving the screen cancels everything.
 */
@HiltViewModel
class RoomViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: ApiClient,
    private val session: Session,
    private val preferences: Preferences,
    val images: PrivateImages,
    val playerHost: watch.katsodi.app.media.PlayerHost,
    private val sessions: RoomSessions,
    val voice: watch.katsodi.app.media.VoiceManager,
    val demoViewer: watch.katsodi.app.media.DemoViewer,
    val presenter: watch.katsodi.app.media.DemoPresenter,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val roomId: String = savedState.toRoute<Routes.Room>().id.lowercase()

    /** The room session (it outlives this screen while you stay in the room). */
    private val roomSession = sessions.open(roomId)

    /** Whether the server offers voice (/meta features.voice). */
    val voiceAvailable: Boolean get() = session.voiceAvailable.value

    /** The room's player and shared timeline. */
    val playback: RoomPlayback get() = roomSession.playback

    private val _ui = MutableStateFlow(RoomUi())
    val ui: StateFlow<RoomUi> = _ui.asStateFlow()

    private val chat = ChatLog()
    private var generation = 0L
    private var pollJob: Job? = null
    // Polls in a row that brought nothing new (RoomPoll slows down while quiet).
    private var quietPolls = 0
    private var lastKey: RoomSnapshot? = null
    private var visible = false
    private var lastUser: String? = null

    init {
        if (!Text.isUuid(roomId)) {
            _ui.value = RoomUi(loading = false, errorKey = "roomNotFound")
        } else {
            viewModelScope.launch {
                session.auth.collect { state ->
                    val user = (state as? AuthState.SignedIn)?.account?.userId
                    if (state is AuthState.Starting || state is AuthState.Authenticating) return@collect
                    if (user != lastUser || _ui.value.snapshot == null) {
                        // Another account sees another room: start over.
                        lastUser = user
                        generation++
                        chat.clear()
                        _ui.value = RoomUi()
                        refresh()
                    }
                }
            }
        }
    }

    /** The screen is shown or hidden: polling runs only while it is visible. */
    fun setVisible(shown: Boolean) {
        visible = shown
        if (shown) startPolling() else stopPolling()
        roomSession.setScreenVisible(shown)
    }

    private fun startPolling() {
        if (pollJob?.isActive == true || !Text.isUuid(roomId)) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                val low = preferences.settings.value.resourceMode == ResourceMode.Low
                val playing = _ui.value.snapshot?.playback?.playing == true
                delay(RoomPoll.delayMillis(quietPolls, playing, low))
                refresh()
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun refresh() {
        val asked = generation
        viewModelScope.launch {
            val after = chat.lastId
            val path = if (after != null && _ui.value.snapshot?.joined == true) {
                ApiPath.of("rooms", roomId, query = listOf("after" to after))
            } else {
                ApiPath.of("rooms", roomId)
            }
            val result = api.get(path)
            if (asked != generation) return@launch
            when (result) {
                is ApiResult.Ok -> apply(result.value)
                is ApiResult.Failed -> _ui.update {
                    val gone = result.error.code == "not_found" || result.error.code == "access_denied"
                    when {
                        // Missing and forbidden look the same; the room is no longer shown.
                        gone -> RoomUi(loading = false, errorKey = "roomNotFound")
                        // A first load shows the error; a room already shown stays and retries.
                        it.snapshot == null -> it.copy(loading = false, errorKey = result.error.messageKey)
                        else -> it.copy(loading = false)
                    }
                }
            }
        }
    }

    private var visitRecorded = false

    private fun apply(json: JsonObject) {
        val snapshot = RoomSnapshot.parse(json)
        if (snapshot == null) {
            _ui.update { it.copy(loading = false, errorKey = "errorServer") }
            return
        }
        val key = RoomPoll.quietKey(snapshot)
        quietPolls = if (key == lastKey) quietPolls + 1 else 0
        lastKey = key
        if (snapshot.room.closed) {
            _ui.update { it.copy(loading = false, snapshot = snapshot, errorKey = "roomClosed") }
            return
        }
        if (snapshot.joined) {
            chat.apply(snapshot.messages, snapshot.messageIds, snapshot.userId, System.currentTimeMillis())
        } else {
            chat.clear()
        }
        if (!visitRecorded) {
            // "For you" learns from opened rooms (only while personalization is on).
            visitRecorded = true
            val room = snapshot.room
            preferences.recordVisit(room.id, room.fandomId, room.url, room.format.name.lowercase())
        }
        _ui.update { it.copy(snapshot = snapshot, loading = false, errorKey = null, messages = chat.messages, pending = chat.pending) }
        roomSession.onSnapshot(snapshot)
    }

    /** The "add to room" link check for the add form (POST rooms/<id>/resolve). */
    private val _linkCheck = MutableStateFlow<LinkCheck>(LinkCheck.Idle)
    val linkCheck: StateFlow<LinkCheck> = _linkCheck.asStateFlow()
    private var linkJob: Job? = null

    /** Checks a link being typed (debounced); blank clears, invalid never leaves the app. */
    fun checkLink(url: String) {
        linkJob?.cancel()
        val link = url.trim()
        when {
            link.isEmpty() -> _linkCheck.value = LinkCheck.Idle
            !Text.isAcceptableSource(link) -> _linkCheck.value = LinkCheck.invalid
            else -> {
                _linkCheck.value = LinkCheck.Checking
                val asked = generation
                linkJob = viewModelScope.launch {
                    delay(400)
                    val result = api.post(ApiPath.of("rooms", roomId, "resolve"), buildJsonObject { put("url", link) })
                    if (asked != generation || !isActive) return@launch
                    _linkCheck.value = when (result) {
                        is ApiResult.Ok -> LinkCheck.parse(result.value["media"] as? JsonObject)
                        is ApiResult.Failed -> LinkCheck.Network
                    }
                }
            }
        }
    }

    /** Adds a link to the queue (the website's link check first). */
    fun addToQueue(url: String): Boolean {
        val link = url.trim()
        if (!Text.isAcceptableSource(link)) {
            notice("createUrlInvalid")
            return false
        }
        action {
            when (val result = api.post(ApiPath.of("rooms", roomId, "queue"), buildJsonObject { put("url", link) })) {
                is ApiResult.Ok -> {
                    notice("queueAdded")
                    refresh()
                }
                is ApiResult.Failed -> notice(result.error.messageKey)
            }
        }
        return true
    }

    /** What the server knows about a queued link, under its row (one at a time). */
    private val _queueInfo = MutableStateFlow<Pair<String, LinkCheck>?>(null)
    val queueInfo: StateFlow<Pair<String, LinkCheck>?> = _queueInfo.asStateFlow()
    private var queueInfoJob: Job? = null

    /** Shows the details of a queued link; null (or the open one again) closes them. */
    fun inspectQueued(itemId: String?, url: String) {
        queueInfoJob?.cancel()
        if (itemId == null || _queueInfo.value?.first == itemId || !Text.isAcceptableSource(url)) {
            _queueInfo.value = null
            return
        }
        _queueInfo.value = itemId to LinkCheck.Checking
        val asked = generation
        queueInfoJob = viewModelScope.launch {
            val result = api.post(ApiPath.of("rooms", roomId, "resolve"), buildJsonObject { put("url", url.trim()) })
            if (asked != generation || !isActive) return@launch
            _queueInfo.value = itemId to when (result) {
                is ApiResult.Ok -> LinkCheck.parse(result.value["media"] as? JsonObject)
                is ApiResult.Failed -> LinkCheck.Network
            }
        }
    }

    /** A link the room's player cannot show: to screen sharing or the shared browser, filled in. */
    private val _stageJump = MutableStateFlow<StageJump?>(null)
    val stageJump: StateFlow<StageJump?> = _stageJump.asStateFlow()
    fun showElsewhere(tab: String, url: String) {
        _stageJump.value = StageJump(tab, url, System.nanoTime())
    }

    /** "Open on each device" (the room website): hosts set or close it; the server checks the role. */
    fun setSite(url: String) = action {
        val link = url.trim()
        if (link.isNotEmpty() && !(link.startsWith("https://") && Links.isOpenable(link))) {
            notice("createUrlInvalid")
            return@action
        }
        when (val result = api.post(ApiPath.of("rooms", roomId, "site"), buildJsonObject { put("url", link) })) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(if (result.error.status == 403) "errorAccess" else result.error.messageKey)
        }
    }

    /** The Search tab: debounced by the screen; a newer query cancels the older one. */
    private val _videoSearch = MutableStateFlow<RoomVideoSearch>(RoomVideoSearch.Idle)
    val videoSearch: StateFlow<RoomVideoSearch> = _videoSearch.asStateFlow()
    private var searchJob: Job? = null
    private val people by lazy { watch.katsodi.app.data.people.PeopleRepository(api) }
    fun searchVideos(query: String) {
        searchJob?.cancel()
        val q = query.trim().take(120)
        if (q.length < 2) {
            _videoSearch.value = RoomVideoSearch.Idle
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _videoSearch.value = RoomVideoSearch.Loading
            val result = people.searchVideos(q)
            if (!isActive) return@launch
            _videoSearch.value = when (result) {
                is ApiResult.Ok -> RoomVideoSearch.Done(result.value)
                is ApiResult.Failed -> RoomVideoSearch.Failed(if (result.error.status == 401) "searchTabSignIn" else "searchTabFailed")
            }
        }
    }

    /** Device settings (hidden bot messages). */
    val settings get() = preferences.settings

    /** Bot messages hidden in this chat (a device setting). */
    fun setHideBots(on: Boolean) = preferences.setHideBotMessages(on)

    fun removeFromQueue(itemId: String) = action {
        when (val result = api.delete(ApiPath.of("rooms", roomId, "queue", itemId))) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    /** Music rooms: details for the queue, 40 at a time (GET tracks). */
    private val _tracks = MutableStateFlow<Map<String, watch.katsodi.app.domain.MediaDetails?>>(emptyMap())
    val tracks: StateFlow<Map<String, watch.katsodi.app.domain.MediaDetails?>> = _tracks.asStateFlow()
    private var tracksBusy = false

    fun loadTracks() {
        val queue = _ui.value.snapshot?.queue ?: return
        if (tracksBusy) return
        val first = queue.indexOfFirst { it.id !in _tracks.value }
        if (first < 0 || first > 299) return
        tracksBusy = true
        val asked = generation
        viewModelScope.launch {
            val result = api.get(
                ApiPath.of("rooms", roomId, "tracks", query = listOf("offset" to first.toString(), "limit" to "40")),
                ApiClient.Auth.Required,
            )
            tracksBusy = false
            if (asked != generation || result !is ApiResult.Ok) return@launch
            val found = HashMap(_tracks.value)
            (result.value["items"] as? kotlinx.serialization.json.JsonArray).orEmpty().forEach { e ->
                val o = e as? JsonObject ?: return@forEach
                val id = (o["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.lowercase() ?: return@forEach
                found[id] = watch.katsodi.app.domain.MediaDetails.parse(o["details"] as? JsonObject)
            }
            // Items the answer skipped are not asked for again.
            queue.drop(first).take(40).forEach { if (it.id !in found) found[it.id] = null }
            _tracks.value = found
        }
    }

    /** Hosts: Play all starts the playlist from its first track. */
    fun playAll() {
        val snapshot = _ui.value.snapshot ?: return
        val first = snapshot.queue.firstOrNull() ?: return
        // "Everyone their own": from the first track, on this device only.
        if (snapshot.room.ownMusic) playback.playOwn(first) else playNow(first.id)
    }

    /** Owner and moderators of a music room: one shared player ("synced") or everyone their own ("own"). */
    fun setMusicMode(mode: watch.katsodi.app.domain.MusicMode) = action {
        val value = if (mode == watch.katsodi.app.domain.MusicMode.Own) "own" else "synced"
        when (val result = api.post(ApiPath.of("rooms", roomId, "music-mode"), buildJsonObject { put("mode", value) })) {
            is ApiResult.Ok -> refresh()
            // Before migration 3400 the server answers "unavailable".
            is ApiResult.Failed -> notice(if (result.error.code == "unavailable") "musicModeUnavailable" else result.error.messageKey)
        }
    }

    /** Owner and moderators of a music room: whether members add and play tracks (migration 3500). */
    fun setMembersQueue(open: Boolean) = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "members-queue"), buildJsonObject { put("open", open) })) {
            is ApiResult.Ok -> refresh()
            // Before migration 3500 the server answers "unavailable".
            is ApiResult.Failed -> notice(if (result.error.code == "unavailable") "membersQueueUnavailable" else result.error.messageKey)
        }
    }

    /** Hosts: Mix everyone's tracks in turns. */
    fun mix() = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "queue", "mix"))) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(if (result.error.code == "invalid_request") "mixNeedsTwo" else result.error.messageKey)
        }
    }

    /** Add music: a track or a playlist link (expanded by the server). */
    fun addMusic(url: String): Boolean {
        val link = url.trim()
        if (!Text.isAcceptableSource(link)) {
            notice("createUrlInvalid")
            return false
        }
        action {
            when (val result = api.post(ApiPath.of("rooms", roomId, "queue"), buildJsonObject { put("url", link) })) {
                is ApiResult.Ok -> {
                    val imported = result.value["imported"] as? JsonObject
                    val added = (imported?.get("added") as? kotlinx.serialization.json.JsonPrimitive)?.content
                    val found = (imported?.get("found") as? kotlinx.serialization.json.JsonPrimitive)?.content
                    _ui.update {
                        it.copy(noticeText = if (added != null && found != null) Pair("musicRoomImported", listOf("added" to added, "found" to found)) else null)
                    }
                    if (added == null) notice("queueAdded")
                    refresh()
                }
                is ApiResult.Failed -> notice(result.error.messageKey)
            }
        }
        return true
    }

    /** Remove duplicates: later copies of a link go (the author or hosts may remove). */
    fun dedupe() = action {
        val queue = _ui.value.snapshot?.queue ?: return@action
        for (item in watch.katsodi.app.domain.MusicRoomRules.duplicates(queue)) {
            if (api.delete(ApiPath.of("rooms", roomId, "queue", item.id)) is ApiResult.Failed) break
        }
        refresh()
    }

    /** Lyrics of what plays (GET lyrics; only title, artist and length are sent). */
    suspend fun lyrics(details: watch.katsodi.app.domain.MediaDetails): watch.katsodi.app.domain.Lyrics? {
        val query = buildList {
            add("title" to details.title.take(200))
            if (details.author.isNotBlank()) add("artist" to details.author.take(120))
            if (details.durationSeconds > 0) add("duration" to details.durationSeconds.toInt().toString())
        }
        val result = api.get(ApiPath.of("lyrics", query = query), ApiClient.Auth.Required)
        return (result as? ApiResult.Ok)?.value?.let(watch.katsodi.app.domain.Lyrics::parse)
    }

    fun noticeTextShown() = _ui.update { it.copy(noticeText = null) }

    // --- Screen sharing (link demo), spec §8.6 ----------------------------------------

    /** Hosts: allow or decline a waiting request. */
    fun decideDemo(accept: Boolean) = demoAction(ApiPath.of("rooms", roomId, "demo", "decision"), buildJsonObject { put("accept", accept) })

    /** Hosts: pause or resume a running demo. */
    fun pauseDemo(paused: Boolean) = demoAction(ApiPath.of("rooms", roomId, "demo", "pause"), buildJsonObject { put("paused", paused) })

    /**
     * Asks to show something (spec §8.6): a link ([url], also posted to the
     * chat) or this phone's screen (null). A host's request starts at once,
     * a member's waits for a host; once live, sharing starts by itself.
     */
    fun requestDemo(url: String?, onRequested: () -> Unit) = action {
        val body = buildJsonObject { if (url == null) put("url", kotlinx.serialization.json.JsonNull) else put("url", url) }
        // Marked before sending: a room poll may show the live demo before this answer arrives.
        presenter.markAsked(roomId, true)
        when (val result = api.post(ApiPath.of("rooms", roomId, "demo"), body)) {
            is ApiResult.Ok -> {
                onRequested()
                refresh()
            }
            is ApiResult.Failed -> {
                presenter.markAsked(roomId, false)
                notice(result.error.messageKey)
            }
        }
    }

    /** Stops sharing this phone's screen and ends the demo. */
    fun stopSharing() {
        if (presenter.state.value.phase != watch.katsodi.app.media.SharePhase.Idle) {
            presenter.stop(endDemo = true)
            action { refresh() }
        } else {
            endDemo()
        }
    }

    /** Hosts: let everyone draw over the share, or only hosts and the presenter. */
    fun openDrawing(open: Boolean) = demoAction(ApiPath.of("rooms", roomId, "demo", "annotations"), buildJsonObject { put("open", open) })

    /** The presenter or a host ends it; the author withdraws a request. */
    fun endDemo() = action {
        when (val result = api.delete(ApiPath.of("rooms", roomId, "demo"))) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    private fun demoAction(path: ApiPath, body: JsonObject) = action {
        when (val result = api.post(path, body)) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    /** Hosts: play a queued link now. */
    fun playNow(itemId: String) = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "queue", itemId, "play"))) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    fun join() = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "join"))) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    /** Sends a text; it shows at once as a pending line (at most four in flight). */
    fun send(text: String, replyTo: String? = null): Boolean {
        val body = text.trim()
        if (!Text.isValidMessage(body)) return false
        val line = chat.addPending(body, System.currentTimeMillis()) ?: return false
        _ui.update { it.copy(pending = chat.pending) }
        val asked = generation
        viewModelScope.launch {
            val result = api.post(
                ApiPath.of("rooms", roomId, "messages"),
                buildJsonObject {
                    put("body", body)
                    // Only offered once the server sends `reply_to` (the replies migration).
                    replyTo?.takeIf(Text::isUuid)?.let { put("replyTo", it) }
                },
            )
            if (asked != generation) return@launch
            when (result) {
                is ApiResult.Ok -> refresh()
                is ApiResult.Failed -> {
                    // Never resent automatically: the text goes back to the composer.
                    val restored = chat.fail(line.localId)
                    _ui.update {
                        it.copy(pending = chat.pending, restoredText = restored, notice = if (result.error.code == "rate_limited") "errorRateLimit" else "roomSendFailed")
                    }
                }
            }
        }
        return true
    }

    fun restoredConsumed() = _ui.update { it.copy(restoredText = null) }

    fun sendSticker(id: String) = action {
        if (id !in RoomSnapshot.STICKERS) return@action
        when (val result = api.post(ApiPath.of("rooms", roomId, "messages"), buildJsonObject { put("sticker", id) })) {
            is ApiResult.Ok -> refresh()
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    fun sendImage(uri: Uri) {
        if (_ui.value.uploading) return
        if (_ui.value.snapshot?.mediaEnabled != true) {
            notice("chatImageUnavailable")
            return
        }
        val asked = generation
        _ui.update { it.copy(uploading = true) }
        viewModelScope.launch {
            val prepared = ImagePrep.forUpload(context, uri, ImageRules.CHAT_MAX_BYTES)
            if (prepared == null) {
                _ui.update { it.copy(uploading = false, notice = "chatImageInvalid") }
                return@launch
            }
            val result = api.postBytes(ApiPath.of("rooms", roomId, "images"), prepared.bytes, prepared.contentType)
            if (asked != generation) return@launch
            _ui.update { it.copy(uploading = false, notice = if (result is ApiResult.Failed) "chatImageFailed" else null) }
            if (result is ApiResult.Ok) refresh()
        }
    }

    /** kick, promote, demote, leave (yourself) or close (the owner). The database decides. */
    fun moderate(userId: String, operation: String) = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "members", userId), buildJsonObject { put("operation", operation) })) {
            is ApiResult.Ok -> if (operation == "leave" || operation == "close") {
                sessions.close(roomId)
                _ui.update { it.copy(left = true) }
            } else {
                refresh()
            }
            is ApiResult.Failed -> notice(if (result.error.status == 403) "errorAccess" else result.error.messageKey)
        }
    }

    fun createInvite() = action {
        when (val result = api.post(ApiPath.of("rooms", roomId, "invites"))) {
            is ApiResult.Ok -> {
                val invite = result.value["invite"] as? JsonObject
                val id = (invite?.get("id") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val token = (invite?.get("token") as? kotlinx.serialization.json.JsonPrimitive)?.content
                val link = (invite?.get("link") as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
                if (id != null && token != null && watch.katsodi.app.domain.InviteToken.parse(token) != null) {
                    _ui.update { it.copy(newInvite = NewInvite(id, token, link?.takeIf { l -> l.startsWith("https://") })) }
                }
                refresh()
            }
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    fun revokeInvite(id: String) = action {
        when (val result = api.delete(ApiPath.of("rooms", roomId, "invites", id))) {
            is ApiResult.Ok -> {
                _ui.update { if (it.newInvite?.id == id) it.copy(newInvite = null) else it }
                refresh()
            }
            is ApiResult.Failed -> notice(result.error.messageKey)
        }
    }

    fun noticeShown() = _ui.update { it.copy(notice = null) }

    private fun notice(key: String) = _ui.update { it.copy(notice = key) }

    /** One user action at a time; the result belongs to this room only. */
    private fun action(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        val asked = generation
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                if (asked == generation) _ui.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        generation++
        stopPolling()
        // Back from a joined room keeps you in it (room bar, mini player); anything else ends here.
        if (_ui.value.snapshot?.joined == true && !_ui.value.left) roomSession.setScreenVisible(false) else sessions.close(roomId)
    }
}
