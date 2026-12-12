package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import watch.katsodi.app.domain.Records.text

/** A queued link (snapshot `queue`: id, url, added_by, created_at). */
data class QueueItem(val id: String, val url: String, val addedBy: String?)

/** "Now playing" details of a source (oEmbed / provider widget): title, author, cover, length. */
data class MediaDetails(val title: String, val author: String, val provider: String, val durationSeconds: Double, val cover: String) {
    companion object {
        /** Port of desktop RoomController::mediaFrom; null without a title. */
        fun parse(json: JsonObject?): MediaDetails? {
            json ?: return null
            val title = json.text("title", 2000)?.replace(Regex("\\s+"), " ")?.trim()?.take(200)?.takeIf { it.isNotEmpty() } ?: return null
            val cover = json.text("thumbnail", 2048)?.takeIf { url ->
                Text.parse(url)?.let { it.scheme == "https" && it.rawUserInfo == null } == true
            } ?: ""
            val duration = (json["duration"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: 0.0
            return MediaDetails(
                title = title,
                author = json.text("author", 1000)?.replace(Regex("\\s+"), " ")?.trim()?.take(120) ?: "",
                provider = json.text("provider", 200)?.take(60) ?: "",
                durationSeconds = if (duration.isFinite()) duration.coerceIn(0.0, Playback.MAX_SECONDS) else 0.0,
                cover = cover,
            )
        }
    }
}

/** How the room's source plays in the player page. */
data class PlayPlan(val kind: String, val source: String, val synced: Boolean)

object Embeds {
    private val spotify = Regex("^/embed/(track|album|playlist|episode|show|artist)/[A-Za-z0-9]{22}/?$")
    private val kick = Regex("^/(?:video/[0-9a-fA-F-]{36}|[A-Za-z0-9_-]{2,40})/?$")
    private val drive = Regex("^/file/d/[A-Za-z0-9_-]{20,80}/preview$")
    private val rutube = Regex("^/play/embed/[0-9a-f]{32}/?$")
    private val ok = Regex("^/videoembed/\\d{3,20}/?$")
    private val tiktok = Regex("^/player/v1/\\d{15,21}/?$")

    /** Port of desktop RoomController::allowedEmbed: the server's player, only for known embed hosts. */
    fun allowed(player: JsonObject?): String? {
        val (src, url) = https(player) ?: return null
        val host = url.host?.lowercase() ?: return null
        val path = url.path ?: ""
        val ok = when {
            host == "open.spotify.com" -> spotify.matches(path)
            host in setOf("vk.com", "vk.ru", "vkvideo.ru") -> path == "/video_ext.php"
            host == "w.soundcloud.com" -> path == "/player/"
            host == "www.youtube.com" -> path == "/embed/videoseries"
            host == "player.twitch.tv" -> path == "/"
            host == "clips.twitch.tv" -> path == "/embed"
            host == "player.kick.com" -> kick.matches(path)
            host == "drive.google.com" -> drive.matches(path)
            host == "rutube.ru" -> rutube.matches(path)
            host == "ok.ru" -> this.ok.matches(path)
            host == "www.tiktok.com" -> tiktok.matches(path)
            else -> false
        }
        return src.takeIf { ok }
    }

    /**
     * Port of the found-player branch of desktop allowedEmbed: a player the
     * server found on a public page (the site's own page or a provider player
     * it declares). It plays per person in a sandboxed frame ("page"), named
     * by its host, never as an official integration.
     */
    fun found(player: JsonObject?): String? {
        val presentation = player?.text("presentation", 20)
        if (presentation != "discovered" && presentation != "source-page") return null
        return https(player)?.first
    }

    /**
     * Port of desktop RoomController::allowedStream: only the link the room
     * already holds, read by the server as clear HLS.
     */
    fun stream(stream: JsonObject?, roomUrl: String): String? {
        val src = stream?.text("src", 2048) ?: return null
        if (stream.text("format", 10) != "hls" || src != roomUrl.trim()) return null
        val url = Text.parse(src) ?: return null
        if (url.scheme != "https" || url.rawUserInfo != null || url.host.isNullOrEmpty()) return null
        return src.takeIf { Text.syncSource(it) == "stream" }
    }

    /**
     * A link the registry resolved (POST rooms/{id}/resolve → `media`), for a
     * queue item played for oneself in an "own" music room: the embed to play
     * and its kind, chosen as for the room's source. A stream plays its own
     * link once the server read it as clear.
     */
    fun fromMedia(media: JsonObject?, url: String): Pair<String?, String> {
        media ?: return null to "embed"
        val kind = Text.syncSource(url)
        if (kind == "stream") {
            return (if (media.text("status", 20) == "stream") url.trim() else null) to "embed"
        }
        val embed = media["embed"] as? JsonObject
        allowed(embed)?.let { return it to "embed" }
        if (kind == null) https(embed)?.let { return it.first to "page" }
        return null to "embed"
    }

    private fun https(player: JsonObject?): Pair<String, java.net.URI>? {
        if (player?.text("kind", 20) != "iframe") return null
        val src = player.text("src", 2048) ?: return null
        val url = Text.parse(src) ?: return null
        if (url.scheme != "https" || url.rawUserInfo != null || url.host.isNullOrEmpty()) return null
        return src to url
    }

    /**
     * Port of desktop PlayerController::roomChanged: VK, Twitch, players
     * without an API and direct HLS streams play what the server resolved;
     * other synced sources play their link; the rest may embed ("page" for a
     * player found on a public page). Subscription services do not play in
     * an Android WebView (spec §3).
     */
    fun plan(roomUrl: String, embedUrl: String?, embedKind: String = "embed"): PlayPlan? {
        val kind = Text.syncSource(roomUrl)
        if (kind == "service") return null
        val embedded = kind == "vk" || kind == "twitch" || kind == "frame" || kind == "stream" || kind == "tiktok"
        val source = when {
            embedded -> embedUrl
            kind != null -> roomUrl
            else -> embedUrl
        } ?: return null
        return PlayPlan(kind ?: embedKind, source, synced = kind != null)
    }
}
