package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.domain.Records.text

/**
 * The track this person plays for themselves in an "own" music room
 * (migration 3400): [item] is the queue item it came from (null once that
 * link is no longer known), [url] the link that plays.
 */
data class OwnTrack(val item: String?, val url: String)

/**
 * Port of the website's useOwnTrack (music-mode.tsx): the queue is shared,
 * the player is this device's own, and the track is remembered per room on
 * the device only.
 */
object OwnMusic {
    /** Rooms remembered on the device; the oldest are forgotten first. */
    const val MAX_ROOMS = 50
    private const val URL_MAX = 2048
    private const val UUID_LENGTH = 36

    /**
     * The queue's next track after [current]: after the last one the first
     * ([wrap], "Next") or nothing (the track ended, music stops). An empty
     * queue leaves [current] as it is.
     */
    fun next(queue: List<QueueItem>, current: OwnTrack?, wrap: Boolean): OwnTrack? {
        if (queue.isEmpty()) return current
        val at = current?.item?.let { id -> queue.indexOfFirst { it.id == id } } ?: -1
        if (at == queue.size - 1 && !wrap) return null
        val item = queue[(at + 1) % queue.size]
        return OwnTrack(item.id, item.url)
    }

    /** The device's saved tracks, room id → track; anything malformed is skipped. */
    fun decode(text: String?): LinkedHashMap<String, OwnTrack> {
        val result = LinkedHashMap<String, OwnTrack>()
        val obj = runCatching { Json.parseToJsonElement(text ?: return result) as? JsonObject }.getOrNull() ?: return result
        for ((room, value) in obj) {
            val track = (value as? JsonObject)?.takeIf { Text.isUuid(room) }
            val url = track?.text("url", URL_MAX)?.takeIf(Text::isAcceptableSource) ?: continue
            result[room.lowercase()] = OwnTrack(track.text("item", UUID_LENGTH)?.takeIf(Text::isUuid)?.lowercase(), url)
        }
        return result
    }

    /** [saved] with [room]'s track set (null: forgotten), newest last, at most [MAX_ROOMS]. */
    fun encode(saved: Map<String, OwnTrack>, room: String, track: OwnTrack?): String {
        val next = LinkedHashMap(saved)
        next.remove(room)
        if (track != null) next[room] = track
        val kept = next.entries.toList().takeLast(MAX_ROOMS)
        return buildJsonObject {
            for ((id, t) in kept) put(id, buildJsonObject {
                t.item?.let { put("item", it) }
                put("url", t.url)
            })
        }.toString()
    }
}
