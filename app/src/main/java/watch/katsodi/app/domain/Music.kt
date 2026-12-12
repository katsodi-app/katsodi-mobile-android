package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import watch.katsodi.app.domain.Records.text
import kotlin.random.Random

/** One track of a collection or chart. [url] is empty when no player can play it (Apple Music, TikTok). */
data class Track(
    val id: String,
    val rank: Int,
    val title: String,
    val artists: List<String>,
    val url: String,
    val cover: String,
    val plays: Long,
    val durationSeconds: Int,
) {
    val artist: String get() = artists.joinToString(", ")
    /** youtube, soundcloud or spotify; null: not playable in the app. */
    val kind: String? get() = Text.syncSource(url)?.takeIf { it == "youtube" || it == "soundcloud" || it == "spotify" }
}

/** A shelf of the music page: the all-time chart, a provider's weekly chart, popular, trending. */
data class Collection(val key: String, val titleKey: String, val provider: String?, val checked: String, val stale: Boolean, val tracks: List<Track>)

object MusicLibrary {
    /**
     * GET music → the shelves, in the website's order: the providers' charts
     * and the collections, Spotify's top 150 last (its tracks play as
     * previews). Spotify's week is left out; the top 150 stands for it.
     */
    fun parse(json: JsonObject): List<Collection> {
        val shelves = mutableListOf<Collection>()
        (json["charts"] as? JsonArray).orEmpty().take(6).forEach { element ->
            val chart = element as? JsonObject ?: return@forEach
            val provider = chart.text("provider", 20) ?: return@forEach
            if (provider !in setOf("youtube", "soundcloud")) return@forEach
            shelves += Collection(
                "chart-$provider",
                if (provider == "youtube") "musicShelfYoutube" else "musicShelfChart",
                provider,
                chart.text("checked", 40) ?: "",
                chart.text("status", 20) == "stale",
                tracks(chart),
            )
        }
        val collections = json["collections"] as? JsonObject
        for ((key, title) in listOf("popular" to "musicShelfPopular", "trending" to "musicShelfTrending")) {
            val c = collections?.get(key) as? JsonObject ?: continue
            shelves += Collection(key, title, null, c.text("checked", 40) ?: "", false, tracks(c))
        }
        (json["chart"] as? JsonObject)?.let { chart ->
            shelves += Collection("alltime", "musicShelfAllTime", "spotify", chart.text("checked", 40) ?: "", false, tracks(chart))
        }
        return shelves.filter { it.tracks.isNotEmpty() }
    }

    private fun tracks(container: JsonObject): List<Track> =
        (container["tracks"] as? JsonArray).orEmpty().take(200).mapIndexedNotNull { i, element ->
            val o = element as? JsonObject ?: return@mapIndexedNotNull null
            val title = o.text("title", 400)?.trim()?.take(200)?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val spotifyId = o.text("spotifyId", 30)?.takeIf { it.matches(Regex("^[A-Za-z0-9]{22}$")) }
            val url = o.text("url", 2048)?.takeIf(Text::isAcceptableSource)
                ?: spotifyId?.let { "https://open.spotify.com/track/$it" }
                ?: ""
            Track(
                id = o.text("id", 80) ?: o.text("slug", 160) ?: "t$i",
                rank = (o["rank"] as? JsonPrimitive)?.longOrNull?.toInt() ?: (i + 1),
                title = title,
                artists = (o["artists"] as? JsonArray).orEmpty().take(8).mapNotNull { (it as? JsonPrimitive)?.content?.take(80) },
                url = url,
                cover = (o.text("cover", 2048) ?: o.text("thumb", 2048))?.takeIf { it.startsWith("https://") } ?: "",
                plays = (o["plays"] as? JsonPrimitive)?.longOrNull ?: (o["streams"] as? JsonPrimitive)?.longOrNull ?: 0,
                durationSeconds = ((o["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0).toInt().coerceIn(0, 172_800),
            )
        }
}

enum class Repeat { Off, All, One }

/**
 * The personal player's queue (port of desktop MusicPlayerController):
 * shuffle reorders what is left with the current track first; repeat cycles
 * off → all → one; Next and Previous treat "one" as "all".
 */
class TuneQueue {
    var tracks: List<Track> = emptyList()
        private set
    var index = -1
        private set
    var shuffle = false
        private set
    var repeat = Repeat.Off
        private set

    val current: Track? get() = tracks.getOrNull(index)

    /** Plays [list] from [start] (only playable tracks); shuffled starts at a random one. */
    fun playList(list: List<Track>, start: Int, shuffled: Boolean, random: Random = Random.Default): Track? {
        val playable = list.filter { it.kind != null }
        if (playable.isEmpty()) return null
        val wanted = list.getOrNull(start)
        tracks = playable
        index = if (shuffled) random.nextInt(playable.size) else playable.indexOf(wanted).coerceAtLeast(0)
        shuffle = false
        if (shuffled) setShuffle(true, random)
        return current
    }

    fun setShuffle(value: Boolean, random: Random = Random.Default) {
        if (value == shuffle) return
        shuffle = value
        if (value && index >= 0 && tracks.size > 1) {
            val order = shuffledOrder(tracks.size, index, random)
            tracks = order.map { tracks[it] }
            index = 0
        }
    }

    fun cycleRepeat() {
        repeat = when (repeat) {
            Repeat.Off -> Repeat.All
            Repeat.All -> Repeat.One
            Repeat.One -> Repeat.Off
        }
    }

    /** "Play next": after the current track. */
    fun playNext(track: Track) {
        if (track.kind == null) return
        if (index < 0) {
            tracks = listOf(track)
            index = 0
        } else {
            tracks = tracks.toMutableList().apply { add(index + 1, track) }
        }
    }

    fun add(track: Track) {
        if (track.kind == null) return
        tracks = tracks + track
        if (index < 0) index = 0
    }

    fun next(): Track? = move(following(index, tracks.size, if (repeat == Repeat.One) Repeat.All else repeat, true))

    /** Past the first 4 s "previous" restarts the track (returns null: seek to 0). */
    fun previous(position: Double): Track? {
        if (position > 4) return null
        return move(following(index, tracks.size, if (repeat == Repeat.One) Repeat.All else repeat, false).coerceAtLeast(0))
    }

    /** The track ended: the next per repeat, or null when the queue is over. */
    fun finished(): Track? = move(following(index, tracks.size, repeat, true))

    fun playAt(i: Int): Track? = move(i)

    private fun move(to: Int): Track? {
        if (to !in tracks.indices) return null
        index = to
        return current
    }

    fun clear() {
        tracks = emptyList()
        index = -1
    }

    companion object {
        fun shuffledOrder(count: Int, first: Int, random: Random): List<Int> {
            val order = (0 until count).filter { it != first }.toMutableList()
            for (i in order.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val t = order[i]; order[i] = order[j]; order[j] = t
            }
            if (first in 0 until count) order.add(0, first)
            return order
        }

        fun following(index: Int, count: Int, repeat: Repeat, forward: Boolean): Int {
            if (count <= 0) return -1
            if (repeat == Repeat.One) return index.coerceIn(0, count - 1)
            val step = if (forward) index + 1 else index - 1
            if (step in 0 until count) return step
            if (repeat == Repeat.All) return if (forward) 0 else count - 1
            return if (forward) -1 else 0
        }
    }
}
