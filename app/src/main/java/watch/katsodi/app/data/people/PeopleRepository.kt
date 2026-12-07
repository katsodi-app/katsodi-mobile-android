package watch.katsodi.app.data.people

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.FriendRequest
import watch.katsodi.app.domain.FriendsOverview
import watch.katsodi.app.domain.Person
import watch.katsodi.app.domain.PublicProfile
import watch.katsodi.app.domain.Records
import watch.katsodi.app.domain.Records.bool
import watch.katsodi.app.domain.Records.int
import watch.katsodi.app.domain.Records.text
import watch.katsodi.app.domain.Text
import watch.katsodi.app.domain.VideoHit

/** Friends, profiles and video search: memory only, never stored. */
class PeopleRepository(private val api: ApiClient) {

    suspend fun friends(): ApiResult<FriendsOverview> = map(api.get(ApiPath.of("friends"), ApiClient.Auth.Required)) {
        Parsers.friends(it)
    }

    /** outcome: sent / already / friends / unavailable. */
    suspend fun request(username: String): ApiResult<String> =
        map(api.post(ApiPath.of("friends", "requests"), buildJsonObject { put("username", username) })) {
            it.text("outcome", 20)?.takeIf { o -> o in setOf("sent", "already", "friends", "unavailable") } ?: "unavailable"
        }

    suspend fun respond(requestId: String, accept: Boolean) =
        api.post(ApiPath.of("friends", "requests", requestId), buildJsonObject { put("accept", accept) })

    suspend fun withdraw(requestId: String) = api.delete(ApiPath.of("friends", "requests", requestId))

    /** remove, block or unblock. */
    suspend fun person(userId: String, operation: String) =
        api.post(ApiPath.of("people", userId), buildJsonObject { put("operation", operation) })

    suspend fun profile(username: String): ApiResult<PublicProfile> =
        map(api.get(ApiPath.of("profiles", username.lowercase()), ApiClient.Auth.Required)) { Parsers.profile(it) }

    suspend fun saveProfile(displayName: String, username: String, bio: String, fandoms: List<String>) =
        api.post(
            ApiPath.of("me", "profile"),
            buildJsonObject {
                put("displayName", displayName.trim())
                put("username", username.trim().lowercase())
                put("bio", bio.trim())
                put("fandoms", buildJsonArray { fandoms.forEach { add(JsonPrimitive(it)) } })
            },
        )

    /** Avatar (1:1) or banner (3:1): the original bytes with the crop as fractions of the upright image. */
    suspend fun uploadMedia(kind: String, bytes: ByteArray, contentType: String, x: Double, y: Double, w: Double, h: Double) =
        api.postBytes(
            ApiPath.of(
                "me", "media", kind,
                query = listOf("x" to fraction(x), "y" to fraction(y), "width" to fraction(w), "height" to fraction(h)),
            ),
            bytes,
            contentType,
        )

    suspend fun removeMedia(kind: String) = api.delete(ApiPath.of("me", "media", kind))

    suspend fun searchVideos(query: String): ApiResult<List<VideoHit>> =
        map(api.get(ApiPath.of("search", query = listOf("q" to query.trim())), ApiClient.Auth.Required)) { Parsers.videos(it) }

    private fun fraction(value: Double) = "%.4f".format(java.util.Locale.ROOT, value.coerceIn(0.0, 1.0))

    private inline fun <T> map(result: ApiResult<JsonObject>, parse: (JsonObject) -> T?): ApiResult<T> = when (result) {
        is ApiResult.Ok -> parse(result.value)?.let { ApiResult.Ok(it) }
            ?: ApiResult.Failed(watch.katsodi.app.domain.ApiError("invalid_response", "errorServer", 200, false))
        is ApiResult.Failed -> result
    }
}

/** Strict parsers for the people and search answers. */
object Parsers {
    /** At most this many fandoms and sites per profile (the server sends six). */
    private const val STAT_ROWS = 12

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty().take(500)

    fun friends(json: JsonObject): FriendsOverview? {
        fun person(e: JsonElement): Person? {
            val o = e as? JsonObject ?: return null
            val id = o.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            return Person(
                id.lowercase(),
                o.text("username", 60) ?: return null,
                o.text("display_name", 120) ?: return null,
                o.text("since", 40),
                o.int("seconds")?.coerceAtLeast(0) ?: 0,
            )
        }
        fun request(e: JsonElement): FriendRequest? {
            val o = e as? JsonObject ?: return null
            val id = o.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            val user = o.text("user_id", 36)?.takeIf(Text::isUuid) ?: return null
            return FriendRequest(id.lowercase(), user.lowercase(), o.text("username", 60) ?: return null, o.text("display_name", 120) ?: return null)
        }
        if (json["friends"] !is JsonArray) return null
        return FriendsOverview(
            friends = json.array("friends").mapNotNull(::person),
            incoming = json.array("incoming").mapNotNull(::request),
            outgoing = json.array("outgoing").mapNotNull(::request),
            blocked = json.array("blocked").mapNotNull(::person),
        )
    }

    fun profile(json: JsonObject): PublicProfile? {
        val id = json.text("id", 36)?.takeIf(Text::isUuid) ?: return null
        val progress = json["progress"] as? JsonObject
        val achievements = (progress?.get("achievements") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return PublicProfile(
            id = id.lowercase(),
            username = json.text("username", 60) ?: return null,
            displayName = json.text("display_name", 120) ?: return null,
            bio = json.text("bio", 2000) ?: "",
            since = json.text("created_at", 40)?.let(Records::parseTimestamp),
            fandoms = json.array("fandoms").mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.take(80) },
            level = progress?.int("level"),
            xp = progress?.int("xp"),
            intoLevel = progress?.int("into_level") ?: 0,
            nextLevel = progress?.int("next_level") ?: 1,
            achievementsUnlocked = achievements.count { a -> (a["unlocked_at"] as? JsonPrimitive)?.isString == true },
            achievementsTotal = achievements.size,
            hasAvatar = json.bool("hasAvatar") == true,
            hasBanner = json.bool("hasBanner") == true,
            self = json.bool("self") == true,
            stats = stats(json["stats"] as? JsonObject),
            together = json.int("together")?.coerceAtLeast(0),
        )
    }

    private fun stats(o: JsonObject?): watch.katsodi.app.domain.ProfileStats? {
        o ?: return null
        fun rows(key: String, name: String) = o.array(key).take(STAT_ROWS).mapNotNull { e ->
            val row = e as? JsonObject ?: return@mapNotNull null
            val label = row.text(name, 120) ?: return@mapNotNull null
            label to (row.int("minutes")?.coerceAtLeast(0) ?: return@mapNotNull null)
        }
        return watch.katsodi.app.domain.ProfileStats(
            minutes = o.int("minutes")?.coerceAtLeast(0) ?: return null,
            watchMinutes = o.int("watch_minutes")?.coerceAtLeast(0) ?: 0,
            fandoms = rows("fandoms", "id"),
            sites = rows("sites", "host"),
        )
    }

    fun videos(json: JsonObject): List<VideoHit>? {
        val list = json["videos"] as? JsonArray ?: return null
        return list.take(60).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val source = o.text("source", 10)?.takeIf { it == "youtube" || it == "rutube" } ?: return@mapNotNull null
            val url = o.text("url", 2048)?.takeIf(Text::isAcceptableSource) ?: return@mapNotNull null
            val cover = o.text("cover", 2048)?.takeIf { it.isEmpty() || it.startsWith("https://") } ?: ""
            VideoHit(
                source = source,
                url = url,
                title = (o.text("title", 400) ?: "").take(200),
                author = (o.text("author", 200) ?: "").take(120),
                cover = cover,
                durationSeconds = (o.int("duration") ?: 0).coerceIn(0, 172_800),
                live = o.bool("live") == true,
            )
        }
    }
}
