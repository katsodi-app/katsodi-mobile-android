package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Strict parsing of server records (port of desktop/src/domain/Records.cpp):
 * every field is checked for type and length; a record that does not fit is dropped.
 */
object Records {

    /** ISO timestamps, including PostgreSQL's microseconds (".360928"). */
    fun parseTimestamp(value: String): Instant? {
        if (value.length > 40) return null
        return try {
            OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
        } catch (_: Exception) {
            try {
                // "2026-11-30 12:00:00.123456+00" as PostgreSQL may print it.
                val normalized = value.replace(' ', 'T').let { if (Regex("[+-]\\d{2}$").containsMatchIn(it)) "$it:00" else it }
                OffsetDateTime.parse(normalized, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
            } catch (_: Exception) {
                null
            }
        }
    }

    internal fun JsonObject.text(key: String, max: Int, allowEmpty: Boolean = true): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        if (!value.isString) return null
        val string = value.content
        if (string.length > max || (!allowEmpty && string.isEmpty())) return null
        return string
    }

    internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    /**
     * People in each open room now ({ roomId: count } from GET /rooms). A
     * missing or malformed map means no counts, never an error: an older
     * server sends none.
     */
    fun parseLive(json: JsonElement?): Map<String, Int> {
        val obj = json as? JsonObject ?: return emptyMap()
        return obj.entries.asSequence()
            .filter { (id, _) -> Text.isUuid(id) }
            .mapNotNull { (id, v) -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it > 0 }?.let { id to it } }
            .take(MAX_LIVE)
            .toMap()
    }

    private const val MAX_LIVE = 200

    fun parseRoom(json: JsonElement): RoomRecord? {
        val obj = json as? JsonObject ?: return null
        val id = obj.text("id", 36) ?: return null
        val owner = obj.text("owner_id", 36) ?: return null
        val name = obj.text("name", 200, allowEmpty = false) ?: return null
        val description = obj.text("description", 2000) ?: return null
        val format = obj.text("format", 10) ?: return null
        val visibility = obj.text("visibility", 10) ?: return null
        val url = obj.text("url", 4096) ?: return null
        val art = obj.text("art", 10) ?: return null
        val created = obj.text("created_at", 40) ?: return null
        if (!Text.isUuid(id) || !Text.isUuid(owner)) return null
        if (format !in setOf("video", "music") || visibility !in setOf("public", "private")) return null
        if (art !in setOf("orbit", "wave", "moon", "sun")) return null
        val createdAt = parseTimestamp(created) ?: return null
        val fandomValue = obj["fandom_id"]
        val fandomId = when {
            fandomValue == null || fandomValue is JsonNull -> ""
            fandomValue is JsonPrimitive && fandomValue.isString && fandomValue.content.length <= 80 -> fandomValue.content
            else -> return null
        }
        val closed = (obj["closed_at"] as? JsonPrimitive)?.isString == true
        return RoomRecord(
            id = id.lowercase(),
            ownerId = owner.lowercase(),
            name = name,
            description = description,
            format = if (format == "music") RoomFormat.Music else RoomFormat.Video,
            visibility = if (visibility == "private") Visibility.Private else Visibility.Public,
            url = url,
            art = art,
            fandomId = fandomId,
            createdAt = createdAt,
            closed = closed,
            // Migration 3400; absent (an older server) means one shared player.
            musicMode = if (obj.text("music_mode", 10) == "own") MusicMode.Own else MusicMode.Synced,
            // Migration 3500; absent means members add and play tracks.
            membersQueue = obj.bool("members_queue") ?: true,
        )
    }
}

enum class RoomFormat { Video, Music }

enum class Visibility { Public, Private }

/** How a music room plays: one shared player, or everyone their own (the queue stays shared). */
enum class MusicMode { Synced, Own }

data class RoomRecord(
    val id: String,
    val ownerId: String,
    val name: String,
    val description: String,
    val format: RoomFormat,
    val visibility: Visibility,
    val url: String,
    val art: String,
    /** Empty means "Other". */
    val fandomId: String,
    val createdAt: Instant,
    val closed: Boolean,
    val musicMode: MusicMode = MusicMode.Synced,
    /** A music room's members add and play tracks (false: only the hosts, migration 3500). */
    val membersQueue: Boolean = true,
) {
    /** A music room where everyone plays tracks for themselves: shared playback is neither followed nor published. */
    val ownMusic: Boolean get() = format == RoomFormat.Music && musicMode == MusicMode.Own
}

/** The bootstrap answer of GET /meta. */
data class ServerMeta(
    val apiVersion: Int,
    val minimumClientVersion: String?,
    val serverTime: Instant?,
    val supabaseUrl: String?,
    val publishableKey: String?,
    val voice: Boolean,
)

/** The signed-in account (GET /me). */
data class Account(
    val userId: String,
    val email: String,
    val displayName: String,
    val username: String,
    val hasAvatar: Boolean,
)
