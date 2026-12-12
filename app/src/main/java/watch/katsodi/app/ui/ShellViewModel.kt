package watch.katsodi.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.data.auth.Session
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.library.DraftEntity
import watch.katsodi.app.data.library.Library
import watch.katsodi.app.data.library.LibraryWrite
import watch.katsodi.app.data.library.SavedRoomEntity
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.media.PrivateImages
import watch.katsodi.app.data.people.PeopleRepository
import watch.katsodi.app.data.prefs.Preferences
import watch.katsodi.app.data.rooms.RoomsRepository
import watch.katsodi.app.domain.DeepLink
import watch.katsodi.app.domain.RoomRecord
import javax.inject.Inject

/**
 * The app-wide state the shell and the milestone 1 screens share: session,
 * server status, settings, the local library and the rooms catalogue.
 */
@HiltViewModel
class ShellViewModel @Inject constructor(
    val bundled: BundledData,
    val session: Session,
    val preferences: Preferences,
    val library: Library,
    private val rooms: RoomsRepository,
    val people: PeopleRepository,
    val images: PrivateImages,
    val api: ApiClient,
    val tune: watch.katsodi.app.media.TunePlayer,
    val playerHost: watch.katsodi.app.media.PlayerHost,
    val sessions: watch.katsodi.app.ui.room.RoomSessions,
) : ViewModel() {
    /** The music page's shelves (GET music), kept in memory for the app run. */
    data class MusicState(val shelves: List<watch.katsodi.app.domain.Collection> = emptyList(), val errorKey: String? = null)

    /** A collection Home asked Music to open (taken once by Music). */
    var pendingMusicShelf: String? = null

    fun takeMusicShelf(): String? = pendingMusicShelf.also { pendingMusicShelf = null }

    private val _music = MutableStateFlow(MusicState())
    val music: StateFlow<MusicState> = _music.asStateFlow()

    /** A music room's first track (its card shows what plays when the room has no current link). */
    suspend fun roomHead(roomId: String): watch.katsodi.app.ui.screens.Peek? {
        val path = watch.katsodi.app.data.api.ApiPath.of("rooms", roomId, "tracks", query = listOf("offset" to "0", "limit" to "1"))
        val result = api.get(path, ApiClient.Auth.Required) as? watch.katsodi.app.domain.ApiResult.Ok ?: return null
        val item = (result.value["items"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        val details = watch.katsodi.app.domain.MediaDetails.parse(item["details"] as? kotlinx.serialization.json.JsonObject) ?: return null
        val title = listOf(details.title, details.author).filter(String::isNotBlank).joinToString(" — ")
        return watch.katsodi.app.ui.screens.Peek(details.cover.takeIf { it.startsWith("https://") }, title)
    }

    @Suppress("MagicNumber") // The server's limits on the query.
    /** Lyrics of a track for the full player (GET lyrics; only title, artist and length are sent). */
    suspend fun lyrics(title: String, artist: String, seconds: Int): watch.katsodi.app.domain.Lyrics? {
        val query = buildList {
            add("title" to title.take(200))
            if (artist.isNotBlank()) add("artist" to artist.take(120))
            if (seconds > 0) add("duration" to seconds.toString())
        }
        val result = api.get(watch.katsodi.app.data.api.ApiPath.of("lyrics", query = query), ApiClient.Auth.Required)
        return (result as? watch.katsodi.app.domain.ApiResult.Ok)?.value?.let(watch.katsodi.app.domain.Lyrics::parse)
    }

    fun loadMusic(force: Boolean = false) {
        if (_music.value.shelves.isNotEmpty() && !force) return
        viewModelScope.launch {
            when (val result = api.get(watch.katsodi.app.data.api.ApiPath.of("music"))) {
                is watch.katsodi.app.domain.ApiResult.Ok ->
                    _music.value = MusicState(watch.katsodi.app.domain.MusicLibrary.parse(result.value))
                is watch.katsodi.app.domain.ApiResult.Failed -> _music.value = _music.value.copy(errorKey = result.error.messageKey)
            }
        }
    }

    /** "Listen in a room": plays in the open music room or creates a private one; the room id. */
    suspend fun listenInRoom(track: watch.katsodi.app.domain.Track): String? {
        val result = api.post(
            watch.katsodi.app.data.api.ApiPath.of("music", "listen"),
            kotlinx.serialization.json.buildJsonObject {
                put("url", kotlinx.serialization.json.JsonPrimitive(track.url))
                put("title", kotlinx.serialization.json.JsonPrimitive(track.title.take(200)))
            },
        )
        return when (result) {
            is watch.katsodi.app.domain.ApiResult.Ok ->
                (result.value["roomId"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf(watch.katsodi.app.domain.Text::isUuid)?.lowercase()
            is watch.katsodi.app.domain.ApiResult.Failed -> {
                _notice.value = result.error.messageKey
                null
            }
        }
    }

    val auth = session.auth
    val server = session.server
    val settings = preferences.settings
    val roomsState = rooms.state

    val drafts = library.drafts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val savedRooms = library.savedRooms.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val followed: StateFlow<Set<String>> = library.followed
        .map { list -> list.map { it.fandomId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** A link opened while signed out waits for sign-in (desktop pendingLink). */
    private val _pendingLink = MutableStateFlow<DeepLink?>(null)
    val pendingLink: StateFlow<DeepLink?> = _pendingLink.asStateFlow()

    /** A one-time notice key ("draftsFull", "libraryUnavailable"…). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var previousUser: String? = null

    init {
        session.start()
        refreshRooms()
        viewModelScope.launch {
            auth.collect { state ->
                val user = (state as? AuthState.SignedIn)?.account?.userId
                if (state is AuthState.SignedIn || state is AuthState.SignedOut) {
                    if (user != previousUser) {
                        // Another account (or none) sees another catalogue.
                        previousUser = user
                        rooms.clear()
                        refreshRooms()
                    }
                }
            }
        }
    }

    fun refreshRooms() {
        viewModelScope.launch { rooms.refresh() }
    }

    val forYou = rooms.forYou

    /** "For you" in [locale] ("ru", "en"), with this device's record when allowed. */
    fun refreshForYou(locale: String) {
        viewModelScope.launch { rooms.refreshForYou(locale, preferences.taste()) }
    }

    fun setPersonalize(on: Boolean) = preferences.setPersonalize(on)

    fun recordFandomVisit(id: String) = preferences.recordVisit(fandomId = id)

    fun retryServer() {
        session.start()
        refreshRooms()
    }

    fun handleLink(link: DeepLink?) {
        _pendingLink.value = link
    }

    fun consumeLink() {
        _pendingLink.value = null
    }

    /** A link shared into Katsodi (ACTION_SEND): opens room creation with it. */
    private val _sharedLink = MutableStateFlow<String?>(null)
    val sharedLink: StateFlow<String?> = _sharedLink.asStateFlow()

    fun handleShare(text: String?) {
        val url = text?.let { Regex("""https://\S+""").find(it)?.value?.take(2048) }
        if (url != null && watch.katsodi.app.domain.Text.isAcceptableSource(url)) _sharedLink.value = url
    }

    fun consumeShare() {
        _sharedLink.value = null
    }

    /** Redeems an invitation token; the room id, or null with a notice. */
    suspend fun redeemInvite(token: String): String? {
        val result = api.post(
            watch.katsodi.app.data.api.ApiPath.of("invites", "redeem"),
            kotlinx.serialization.json.buildJsonObject { put("token", kotlinx.serialization.json.JsonPrimitive(token)) },
        )
        return when (result) {
            is watch.katsodi.app.domain.ApiResult.Ok ->
                (result.value["roomId"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?.takeIf(watch.katsodi.app.domain.Text::isUuid)?.lowercase()
                    .also { refreshRooms() }
            is watch.katsodi.app.domain.ApiResult.Failed -> {
                _notice.value = if (result.error.status in 400..499) "inviteBad" else result.error.messageKey
                null
            }
        }
    }

    fun showNotice(key: String) {
        _notice.value = key
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun toggleFollow(fandomId: String) {
        viewModelScope.launch {
            if (fandomId in followed.value) {
                library.unfollow(fandomId)
            } else {
                when (library.follow(fandomId)) {
                    LibraryWrite.Full -> _notice.value = "androidFollowedFull"
                    LibraryWrite.Unavailable -> _notice.value = "libraryUnavailable"
                    LibraryWrite.Done -> Unit
                }
            }
        }
    }

    fun toggleSaved(room: RoomRecord) {
        viewModelScope.launch {
            if (savedRooms.value.any { it.roomId == room.id }) {
                library.unsaveRoom(room.id)
            } else {
                val result = library.saveRoom(
                    SavedRoomEntity(
                        roomId = room.id,
                        name = room.name,
                        format = room.format.name.lowercase(),
                        visibility = room.visibility.name.lowercase(),
                        fandomId = room.fandomId,
                        savedAt = System.currentTimeMillis(),
                    ),
                )
                when (result) {
                    LibraryWrite.Full -> _notice.value = "androidSavedFull"
                    LibraryWrite.Unavailable -> _notice.value = "libraryUnavailable"
                    LibraryWrite.Done -> Unit
                }
            }
        }
    }

    fun unsaveRoom(roomId: String) {
        viewModelScope.launch { library.unsaveRoom(roomId) }
    }

    fun deleteDraft(draft: DraftEntity) {
        viewModelScope.launch { library.deleteDraft(draft.id) }
    }

    fun setChatScale(percent: Int) = preferences.setChatScale(percent)

    fun signOut() {
        session.signOut()
        images.clear()
        sessions.close()
        tune.stop()
        playerHost.destroy()
    }
}
