package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import watch.katsodi.app.domain.Records.bool
import watch.katsodi.app.domain.Records.int
import watch.katsodi.app.domain.Records.text

/** One client's line in the link check: its name and what it does with the link. */
data class LinkClient(val labelKey: String, val supportKey: String, val here: Boolean)

/** One fact from the server's scan: a `native` string key with an optional value, or plain text. */
data class LinkFact(val key: String? = null, val value: String = "", val text: String = "")

/**
 * The "add to room" link check: the server's answer from POST
 * /rooms/<id>/resolve (the shared registry in src/lib/media-support.ts),
 * read into string keys of the `native` strings. Port of desktop
 * RoomController::linkCheckFrom.
 */
sealed interface LinkCheck {
    data object Idle : LinkCheck
    data object Checking : LinkCheck
    data object Network : LinkCheck
    data class Done(
        val status: String,
        val statusKey: String,
        val providerName: String,
        val typeKey: String?,
        val title: String,
        val author: String,
        val cover: String,
        val url: String,
        val clients: List<LinkClient>,
        val limits: List<String>,
        val canAdd: Boolean,
        val openSite: Boolean,
        /** What the server read from an unreviewed page or a stream (may be empty). */
        val facts: List<LinkFact> = emptyList(),
        val factsKey: String = "mediaScanPage",
    ) : LinkCheck

    companion object {
        private val statuses = setOf("ready", "lookup", "companion", "blocked", "unsupported", "unverified", "invalid", "unavailable", "stream", "protected")
        private val types = setOf("video", "live", "clip", "playlist", "track", "album", "episode", "file", "title")
        /** The server's limitation codes (left) and their string keys (right). */
        internal val limitKeys = mapOf(
            "livePauseOnly" to "mediaLimitLive",
            "perPersonOnWebsite" to "mediaLimitWebsite",
            "perPersonEverywhere" to "mediaLimitEverywhere",
            "noSyncFile" to "mediaLimitFile",
            "vkExportCode" to "mediaLimitVk",
            "streamNoPlayer" to "mediaLimitStream",
            "encrypted" to "mediaLimitEncrypted",
            "drm" to "mediaLimitDrm",
            "botProtection" to "mediaLimitBot",
            "accessDenied" to "mediaLimitDenied",
            "embedBlocked" to "mediaLimitFrame",
            "originalPage" to "mediaLimitOriginal",
            "discoveredPlayer" to "mediaLimitDiscovered",
            "noPlayerFound" to "mediaLimitNoPlayer",
        )
        private val clientLabels = listOf("web" to "mediaClientWeb", "desktop" to "mediaClientDesktop", "android" to "mediaClientAndroid")

        private fun String.capitalized() = replaceFirstChar { it.uppercaseChar() }

        fun supportKey(support: JsonObject?): String = when {
            support?.bool("companion") == true -> "mediaSupportCompanion"
            support?.bool("sync") == true && support.bool("seek") == true -> "mediaSupportSync"
            support?.bool("sync") == true -> "mediaSupportPause"
            support?.bool("embed") == true -> "mediaSupportOwn"
            else -> "mediaSupportNone"
        }

        private fun JsonObject.strings(key: String) = (this[key] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

        private fun clock(seconds: Int): String {
            val h = seconds / 3600
            val m = seconds % 3600 / 60
            val sec = seconds % 60
            return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(java.util.Locale.ROOT, "%d:%02d", m, sec)
        }

        /** Port of scanFacts (src/components/media-preview.tsx, desktop RoomController). */
        fun scanFacts(scan: JsonObject): List<LinkFact> {
            val facts = mutableListOf<LinkFact>()
            fun text(value: String) = value.replace(Regex("\\s+"), " ").trim().take(80).takeIf { it.isNotEmpty() }?.let { facts += LinkFact(text = it) }
            fun key(name: String, value: String = "") { facts += LinkFact(key = name, value = value) }
            val stream = scan["stream"] as? JsonObject
            if (stream != null) {
                text(if (stream.text("format", 8) == "hls") "HLS" else "DASH")
                when (stream.text("timing", 10)) {
                    "live" -> key("mediaScanLive")
                    "event" -> key("mediaScanEvent")
                    "vod" -> key("mediaScanVod")
                }
                stream.int("durationSeconds")?.takeIf { it > 0 }?.let { text(clock(it)) }
                stream.int("renditions")?.takeIf { it > 1 }?.let { key("mediaScanRenditions", it.toString()) }
                stream.int("maxHeight")?.takeIf { it > 0 }?.let { text("${it}p") }
                if (stream.bool("audioOnly") == true) key("mediaScanAudioOnly")
                val features = stream.strings("features")
                if ("hdr" in features) text("HDR")
                if ("subtitles" in features) key("mediaScanCaptions")
                if ("alternateAudio" in features) key("mediaScanTracks")
                if ("adMarkers" in features) key("mediaScanAdMarkers")
                when (stream.text("protection", 12)) {
                    "none" -> key("mediaScanClear")
                    "aes-128" -> text("AES-128")
                    "sample-aes" -> text("SAMPLE-AES")
                    else -> {
                        val systems = stream.strings("drmSystems").map { it.take(20) }.take(4)
                        text(if (systems.isEmpty()) "DRM" else "DRM (${systems.joinToString(", ")})")
                    }
                }
                return facts
            }
            scan.strings("players").take(8).forEach(::text)
            scan.int("video")?.takeIf { it > 0 }?.let { key("mediaScanVideo", minOf(it, 99).toString()) }
            scan.int("audio")?.takeIf { it > 0 }?.let { key("mediaScanAudio", minOf(it, 99).toString()) }
            scan.strings("formats").forEach { text(it.take(8).uppercase()) }
            if (scan.bool("captions") == true) key("mediaScanCaptions")
            val embeds = scan.strings("embeds").take(6).map { it.trim().take(80) }
            if (embeds.isNotEmpty()) key("mediaScanEmbeds", embeds.joinToString(", "))
            if (scan.bool("ads") == true) key("mediaScanAds")
            return facts
        }

        /** Invalid links are never sent: the app's own link rules answer first. */
        val invalid: LinkCheck = parse(JsonObject(mapOf("status" to JsonPrimitive("invalid"))))

        fun parse(media: JsonObject?): LinkCheck {
            media ?: return Network
            val status = media.text("status", 20)?.takeIf { it in statuses } ?: return Network
            val details = media["details"] as? JsonObject
            val cover = details?.text("thumbnail", 2048)?.takeIf { url ->
                Text.parse(url)?.let { it.scheme == "https" && it.rawUserInfo == null } == true
            } ?: ""
            val url = media.text("url", 4096)?.takeIf { link ->
                Text.parse(link)?.scheme == "https"
            } ?: ""
            val support = media["support"] as? JsonObject
            val clients = if (status == "invalid") emptyList() else clientLabels.map { (client, label) ->
                LinkClient(label, supportKey(support?.get(client) as? JsonObject), here = client == "android")
            }
            val raw = media.strings("limitations")
            val limits = raw.mapNotNull(limitKeys::get).distinct()
            // A player found on the page is never called "official".
            val statusKey = when {
                status == "ready" && "originalPage" in raw -> "mediaStatusSourcePage"
                status == "ready" && "discoveredPlayer" in raw -> "mediaStatusDiscovered"
                else -> "mediaStatus" + status.capitalized()
            }
            val scan = media["scan"] as? JsonObject
            return Done(
                status = status,
                statusKey = statusKey,
                providerName = media.text("providerName", 200)?.replace(Regex("\\s+"), " ")?.trim()?.take(80) ?: "",
                typeKey = media.text("mediaType", 20)?.takeIf { it in types }?.let { "mediaType" + it.capitalized() },
                title = details?.text("title", 2000)?.replace(Regex("\\s+"), " ")?.trim()?.take(200) ?: "",
                author = details?.text("author", 1000)?.replace(Regex("\\s+"), " ")?.trim()?.take(120) ?: "",
                cover = cover,
                url = url,
                clients = clients,
                limits = limits,
                canAdd = status in setOf("ready", "lookup", "companion", "unverified", "stream"),
                openSite = url.isNotEmpty() && status in setOf("blocked", "unsupported", "unavailable"),
                facts = scan?.let(::scanFacts).orEmpty(),
                factsKey = if (scan?.get("stream") is JsonObject) "mediaScanStream" else "mediaScanPage",
            )
        }
    }
}
