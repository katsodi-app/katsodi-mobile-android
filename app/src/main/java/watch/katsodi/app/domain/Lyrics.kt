package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import watch.katsodi.app.domain.Records.text

/** GET lyrics → `{ lyrics: { synced: [{ time, text }], plain, instrumental } | null }` (LRCLIB). */
data class Lyrics(val synced: List<Pair<Double, String>>, val plain: String?, val instrumental: Boolean) {
    /** The line sung at [seconds] (−1 before the first). */
    fun lineAt(seconds: Double): Int {
        var found = -1
        for ((i, line) in synced.withIndex()) {
            if (line.first <= seconds) found = i else break
        }
        return found
    }

    companion object {
        fun parse(json: JsonObject): Lyrics? {
            val l = json["lyrics"] as? JsonObject ?: return null
            val synced = (l["synced"] as? JsonArray).orEmpty().take(2000).mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val time = (o["time"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return@mapNotNull null
                val text = o.text("text", 500) ?: return@mapNotNull null
                if (!time.isFinite() || time < 0) null else time to text
            }.sortedBy { it.first }
            return Lyrics(
                synced = synced,
                plain = l.text("plain", 20_000)?.takeIf { it.isNotBlank() },
                instrumental = (l["instrumental"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        }
    }
}

/** A music room's track list: the queue with the details the server found. */
data class MusicRow(val item: QueueItem, val details: MediaDetails?)

object MusicRoomRules {
    /** Queue items whose link appeared earlier (Remove duplicates keeps the first). */
    fun duplicates(queue: List<QueueItem>): List<QueueItem> {
        val seen = HashSet<String>()
        return queue.filter { !seen.add(it.url.trim().lowercase().trimEnd('/')) }
    }

    /** "1 hr 5 min" / "42 min" from seconds (musicRoomHours / musicRoomMinutes). */
    fun length(seconds: Double): Pair<Int, Int> {
        val minutes = (seconds / 60).toInt()
        return minutes / 60 to minutes % 60
    }
}
