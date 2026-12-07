package watch.katsodi.app.data.rooms

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.domain.ApiError
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.Records
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.Taste

/** The open rooms catalogue (GET /rooms), kept in memory only. */
class RoomsRepository(private val api: ApiClient) {
    data class State(
        val rooms: List<RoomRecord> = emptyList(),
        /** People in each open public room now; empty when the server sends none. */
        val live: Map<String, Int> = emptyMap(),
        val loaded: Boolean = false,
        val loading: Boolean = false,
        val error: ApiError? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** A "For you" room and why: a string key ("recoFandom") with its values. */
    data class Pick(val room: RoomRecord, val reasonKey: String, val values: Map<String, String>, val people: Int)

    private val _forYou = MutableStateFlow<List<Pick>>(emptyList())
    val forYou: StateFlow<List<Pick>> = _forYou.asStateFlow()

    /**
     * POST /recommendations: the server ranks (src/lib/recommend.ts) from the
     * account's history and, when given, this device's [taste]. A failure
     * keeps the last list; the catalogue below still works.
     */
    suspend fun refreshForYou(locale: String, taste: Taste?) {
        val body = buildJsonObject {
            put("locale", locale)
            put("limit", FOR_YOU_LIMIT)
            if (taste != null) put("taste", taste.toJson())
        }
        val result = api.post(ApiPath.of("recommendations"), body, ApiClient.Auth.Optional)
        if (result is ApiResult.Ok) {
            _forYou.value = (result.value["items"] as? JsonArray).orEmpty().mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val room = Records.parseRoom(obj["room"] ?: return@mapNotNull null) ?: return@mapNotNull null
                val reason = obj["reason"] as? JsonObject
                val key = (reason?.get("key") as? JsonPrimitive)?.content?.takeIf { it.startsWith("reco") && it.length < MAX_KEY }
                    ?: "recoPopular"
                val values = (reason?.get("values") as? JsonObject).orEmpty()
                    .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.take(MAX_VALUE)?.let { k to it } }.toMap()
                Pick(room, key, values, (obj["people"] as? JsonPrimitive)?.intOrNull ?: 0)
            }.filterNot { it.room.closed }
        }
    }

    suspend fun refresh() {
        _state.value = _state.value.copy(loading = true)
        when (val result = api.get(ApiPath.of("rooms"))) {
            is ApiResult.Ok -> {
                val rooms = (result.value["rooms"] as? JsonArray).orEmpty().mapNotNull(Records::parseRoom).filterNot { it.closed }
                _state.value = State(rooms = rooms, live = Records.parseLive(result.value["live"]), loaded = true)
            }
            is ApiResult.Failed -> _state.value = _state.value.copy(loading = false, error = result.error)
        }
    }

    private companion object {
        const val FOR_YOU_LIMIT = 10
        const val MAX_KEY = 32
        const val MAX_VALUE = 120
    }

    /** Sign-out and account switches drop what the previous account could see. */
    fun clear() {
        _state.value = State()
        _forYou.value = emptyList()
    }
}
