package watch.katsodi.app.domain

import java.net.URI
import java.net.URLDecoder
import java.text.Normalizer

/**
 * Text rules shared with the desktop client (desktop/src/domain/Text.cpp)
 * and the website: search folding, the sound-alike key, ids and the link check.
 */
object Text {

    /** Lower case, accents removed, ё = е, runs of spaces collapsed to one. */
    fun searchText(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD)
        val out = StringBuilder(decomposed.length)
        var space = false
        for (ch in decomposed) {
            when (Character.getType(ch).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> continue
            }
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch)) {
                space = out.isNotEmpty()
                continue
            }
            if (space) {
                out.append(' ')
                space = false
            }
            var lower = ch.lowercaseChar()
            if (lower == 'ё') lower = 'е' // ё → е
            out.append(lower)
        }
        return out.toString()
    }

    private val cyrillic = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh",
        'з' to "z", 'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f",
        'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sch", 'ъ' to "", 'ы' to "y",
        'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya", 'і' to "i", 'ї' to "i", 'є' to "e", 'ґ' to "g",
    )

    /** A spelling-independent key: "Гарри" and "Harry" give the same key. */
    fun soundKey(value: String): String {
        val words = StringBuilder()
        for (word in searchText(value).split(' ').filter { it.isNotEmpty() }) {
            val latinBuilder = StringBuilder()
            for (ch in word) {
                val mapped = cyrillic[ch]
                if (mapped != null) latinBuilder.append(mapped)
                else if (Character.isLetterOrDigit(ch)) latinBuilder.append(ch)
            }
            var latin = latinBuilder.toString()
                .replace("sch", "s%")
                .replace("tch", "%")
                .replace("sh", "$")
                .replace("ch", "%")
                .replace("zh", "&")
                .replace("kh", "h")
                .replace("ph", "f")
                .replace("th", "t")
                .replace("ck", "k")
                .replace("j", "d&")
                .replace('q', 'k')
                .replace("x", "ks")
                .replace('w', 'v')
                .replace('h', 'g')
            val sounded = StringBuilder()
            for (i in latin.indices) {
                val ch = latin[i]
                if (ch == 'c') {
                    val next = latin.getOrNull(i + 1)
                    sounded.append(if (next == 'e' || next == 'i') 's' else 'k')
                } else {
                    sounded.append(ch)
                }
            }
            latin = sounded.toString()
            val key = StringBuilder()
            for (i in latin.indices) {
                val ch = latin[i]
                if (i > 0 && ch in "aeiouy") continue
                if (key.isNotEmpty() && key.last() == ch) continue
                key.append(ch)
            }
            words.append(key)
        }
        return words.toString()
    }

    /** Every word of the query in the values (any order), or the query's sound key at a word start. */
    fun matchesSearch(query: String, values: List<String>): Boolean {
        val text = searchText(values.joinToString(" "))
        val tokens = searchText(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.all { text.contains(it) }) return true
        val key = soundKey(query)
        if (key.length < 3) return false
        val sound = StringBuilder()
        val starts = mutableListOf<Int>()
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            starts.add(sound.length)
            sound.append(soundKey(word))
        }
        val joined = sound.toString()
        return starts.any { joined.startsWith(key, it) }
    }

    private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun isUuid(value: String): Boolean = uuid.matches(value)

    fun isValidMessage(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 2000
    }

    /** Parses strictly; null for anything java.net.URI refuses. */
    internal fun parse(input: String): URI? = try {
        URI(input)
    } catch (_: Exception) {
        null
    }

    internal fun queryValue(url: URI, name: String): String? {
        val query = url.rawQuery ?: return null
        for (pair in query.split('&')) {
            val index = pair.indexOf('=')
            val key = if (index < 0) pair else pair.substring(0, index)
            if (decode(key) == name) return if (index < 0) "" else decode(pair.substring(index + 1))
        }
        return null
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }

    private val ipv4 = Regex("^[\\d.]+$")
    private val reserved = Regex("\\.(localhost|local|internal|test|invalid|example)$")

    /** The website's first link check: a public https URL, no credentials, default port. */
    fun isAcceptableSource(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || input.length > 2048) return false
        if (trimmed.any { it.code <= 0x20 || it.code == 0x7f }) return false
        val url = parse(trimmed) ?: return false
        if (url.scheme != "https" || url.rawUserInfo != null) return false
        if (url.port != -1 && url.port != 443) return false
        val host = url.host?.lowercase() ?: return false
        return host.contains('.') && !ipv4.matches(host) && !host.contains(':') && !host.startsWith('[') &&
            !reserved.containsMatchIn(host) && !host.endsWith('.')
    }

    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be")
    private val youtubeEmbed = Regex("^/(?:embed|shorts|live)/([^/]+)$")
    private val youtubeId = Regex("^[A-Za-z0-9_-]{11}$")

    fun youtubeVideoId(input: String): String? {
        if (!isAcceptableSource(input)) return null
        val url = parse(input.trim()) ?: return null
        val host = url.host.lowercase()
        if (host !in youtubeHosts) return null
        val path = url.path ?: ""
        val id = when {
            host == "youtu.be" -> path.drop(1)
            path == "/watch" -> queryValue(url, "v") ?: ""
            else -> youtubeEmbed.find(path)?.groupValues?.get(1) ?: ""
        }
        return id.takeIf { youtubeId.matches(it) }
    }

    private val streamingHosts = mapOf(
        "netflix.com" to "netflix", "www.netflix.com" to "netflix",
        "hbomax.com" to "hbomax", "www.hbomax.com" to "hbomax", "play.hbomax.com" to "hbomax",
        "max.com" to "hbomax", "www.max.com" to "hbomax", "play.max.com" to "hbomax",
        "primevideo.com" to "primevideo", "www.primevideo.com" to "primevideo",
        "disneyplus.com" to "disneyplus", "www.disneyplus.com" to "disneyplus",
        "crunchyroll.com" to "crunchyroll", "www.crunchyroll.com" to "crunchyroll",
    )

    fun streamingService(input: String): String? {
        val url = parse(input.trim()) ?: return null
        if (url.scheme != "https" || url.rawUserInfo != null) return null
        return streamingHosts[url.host?.lowercase()]
    }

    private val vkHosts = setOf("vk.com", "www.vk.com", "m.vk.com", "vk.ru", "vkvideo.ru", "www.vkvideo.ru", "m.vkvideo.ru")
    private val vkVideo = Regex("^/(?:video|live|clip)-?\\d{1,12}_\\d{1,12}/?$")
    private val spotifyTrack = Regex("^(?:/intl-[a-z-]+)?/track/[A-Za-z0-9]{22}/?$")
    private val soundcloudId = Regex("^/tracks/\\d{1,15}$")
    private val soundcloudTrack = Regex("^/[^/]+/[^/]+/?$")
    private val twitchReserved = setOf(
        "directory", "downloads", "jobs", "p", "payments", "search", "settings", "subscriptions",
        "turbo", "videos", "wallet", "inventory", "drops",
    )
    private val twitchVideo = Regex("^/videos/\\d{1,12}/?$")
    private val twitchClip = Regex("^/[A-Za-z0-9_]{3,25}/clip/[A-Za-z0-9_-]{4,100}/?$")
    private val twitchChannel = Regex("^/([A-Za-z0-9_]{3,25})/?$")
    private val clipPage = Regex("^/[A-Za-z0-9_-]{4,100}/?$")
    private val kickReserved = setOf(
        "browse", "categories", "category", "following", "search", "settings", "dashboard",
        "terms-of-service", "privacy-policy", "community-guidelines", "video", "clips",
    )
    private val kickVideo = Regex("^/[A-Za-z0-9_-]{2,40}/videos/[0-9a-fA-F-]{36}/?$")
    private val kickChannel = Regex("^/([A-Za-z0-9_-]{2,40})/?$")
    private val driveFile = Regex("^/file/d/[A-Za-z0-9_-]{20,80}(?:/(?:view|preview|edit))?/?$")
    private val rutube = Regex("^/(?:video|play/embed)/[0-9a-fA-F]{32}/?$")
    private val ok = Regex("^/(?:video|videoembed|live)/\\d{3,20}/?$")
    private val tiktokHosts = setOf("tiktok.com", "www.tiktok.com", "m.tiktok.com")
    private val tiktokVideo = Regex("^/(?:@[A-Za-z0-9._]{0,40}/video|embed/v2|embed|player/v1)/\\d{15,21}/?$")
    private val tiktokOld = Regex("^/v/\\d{15,21}\\.html$")
    private val tiktokShort = Regex("^/[A-Za-z0-9]{5,20}/?$")

    /**
     * How a room plays a link: youtube, vimeo, vk, tiktok, service, spotify, soundcloud,
     * twitch or frame; null when it is not a playable source.
     */
    fun syncSource(input: String): String? {
        if (youtubeVideoId(input) != null) return "youtube"
        if (!isAcceptableSource(input)) return null
        val url = parse(input.trim()) ?: return null
        val host = url.host.lowercase()
        val path = url.path ?: ""
        // A direct HLS stream: the player page's <video> plays it on the shared
        // timeline once the server has read it as clear (no encryption, no DRM).
        if (url.scheme == "https" && path.endsWith(".m3u8", ignoreCase = true)) return "stream"
        // TikTok: its embed player's postMessage API (a video page, an embed or
        // a short share link, which the server reads to the video).
        if ((host in tiktokHosts && (tiktokVideo.matches(path) || tiktokOld.matches(path))) ||
            ((host == "vm.tiktok.com" || host == "vt.tiktok.com") && tiktokShort.matches(path))
        ) return "tiktok"
        if (host == "vimeo.com" || host == "www.vimeo.com") return "vimeo"
        if (host in vkHosts && (vkVideo.matches(path) ||
                (path == "/video_ext.php" && queryValue(url, "oid") != null &&
                    queryValue(url, "id") != null && queryValue(url, "hash") != null))
        ) return "vk"
        if (streamingService(input) != null) return "service"
        if (host == "open.spotify.com" && spotifyTrack.matches(path)) return "spotify"
        if (host == "api.soundcloud.com" && soundcloudId.matches(path)) return "soundcloud"
        if ((host == "soundcloud.com" || host == "www.soundcloud.com" || host == "m.soundcloud.com") &&
            soundcloudTrack.matches(path)
        ) return "soundcloud"
        if (host == "twitch.tv" || host == "www.twitch.tv" || host == "m.twitch.tv") {
            val channel = twitchChannel.find(path)
            if (twitchVideo.matches(path) || twitchClip.matches(path) ||
                (channel != null && channel.groupValues[1].lowercase() !in twitchReserved)
            ) return "twitch"
        }
        if (host == "clips.twitch.tv" && clipPage.matches(path)) return "twitch"
        if (host == "kick.com" || host == "www.kick.com") {
            val channel = kickChannel.find(path)
            if (kickVideo.matches(path) || (channel != null && channel.groupValues[1].lowercase() !in kickReserved)) {
                return "frame"
            }
        }
        if (host == "drive.google.com" && (driveFile.matches(path) ||
                ((path == "/open" || path == "/uc") && queryValue(url, "id") != null))
        ) return "frame"
        if ((host == "rutube.ru" || host == "www.rutube.ru") && rutube.matches(path)) return "frame"
        if ((host == "ok.ru" || host == "www.ok.ru" || host == "m.ok.ru") && ok.matches(path)) return "frame"
        return null
    }

    /** Up to two initials for an avatar without a picture; "K" when there are none. */
    fun initials(name: String): String {
        val out = StringBuilder()
        for (word in name.split(' ').filter { it.isNotEmpty() }) {
            val first = word.firstOrNull { Character.isLetterOrDigit(it) }
            if (first != null) out.append(first.uppercaseChar())
            if (out.length == 2) break
        }
        return if (out.isEmpty()) "K" else out.toString()
    }

    /** Replaces {key} in an interface string. Values are inserted as plain text. */
    fun format(text: String, vararg values: Pair<String, String>): String =
        values.fold(text) { acc, (key, value) -> acc.replace("{$key}", value) }
}
