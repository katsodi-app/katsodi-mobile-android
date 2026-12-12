package watch.katsodi.app.domain

/** What the create form sends, and the website's rules for it (src/lib/rooms.ts). */
data class RoomInput(
    val name: String,
    val description: String,
    val format: RoomFormat,
    val visibility: Visibility,
    val url: String,
    val art: String,
    /** Empty: "Other". */
    val fandomId: String,
    /** Music rooms: how songs play, chosen by the owner with nothing preselected (migration 3400). */
    val musicMode: MusicMode? = null,
)

object CreateRules {
    val ARTS = listOf("orbit", "wave", "moon", "sun")

    /**
     * The first problem as an interface key, or null when the room may be
     * created. A [shared] music room needs its music mode (a draft keeps none).
     */
    fun problem(input: RoomInput, shared: Boolean = true): String? {
        val name = input.name.trim()
        return when {
            name.length !in 3..80 -> "createNameInvalid"
            input.description.trim().length > 500 -> "createDescriptionInvalid"
            input.art !in ARTS -> "createNameInvalid"
            !linkAccepted(input.format, input.url) -> "createUrlInvalid"
            shared && input.format == RoomFormat.Music && input.musicMode == null -> "musicModeRequired"
            else -> null
        }
    }

    /** An empty link is allowed (the room starts without a source). */
    fun linkAccepted(format: RoomFormat, url: String): Boolean {
        val link = url.trim()
        if (link.isEmpty()) return true
        return when (format) {
            RoomFormat.Video -> Text.syncSource(link) != null
            RoomFormat.Music -> isPlaylistLink(link) || Text.syncSource(link) in setOf("youtube", "soundcloud", "spotify")
        }
    }

    private val spotifyList = Regex("^(?:/intl-[a-z-]+)?/(playlist|album)/[A-Za-z0-9]{22}/?$")
    private val soundcloudSet = Regex("^/[^/]+/sets/[^/]+/?$")

    /** Port of desktop RoomController::isPlaylistLink. */
    fun isPlaylistLink(input: String): Boolean {
        val url = Text.parse(input.trim()) ?: return false
        if (url.scheme != "https" || url.rawUserInfo != null) return false
        val host = url.host?.lowercase() ?: return false
        val path = url.path ?: ""
        return when (host) {
            "open.spotify.com" -> spotifyList.matches(path)
            "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com" ->
                path == "/playlist" && Text.queryValue(url, "list") != null
            "soundcloud.com", "www.soundcloud.com", "m.soundcloud.com" -> soundcloudSet.matches(path)
            else -> false
        }
    }

    /**
     * The POST rooms body (only the server's keys, all strings). A music
     * playlist link goes as `import` (its tracks are queued) and not as the source.
     */
    fun body(input: RoomInput): Map<String, String> = buildMap {
        val link = input.url.trim()
        val playlist = input.format == RoomFormat.Music && isPlaylistLink(link)
        put("name", input.name.trim())
        put("description", input.description.trim())
        put("format", input.format.name.lowercase())
        put("visibility", input.visibility.name.lowercase())
        put("url", if (playlist) "" else link)
        put("art", input.art)
        if (input.fandomId.isNotEmpty()) put("fandomId", input.fandomId)
        if (playlist) put("import", link)
        // Only "own" is sent: "synced" is the server's default, and a server from before
        // migration 3400 refuses the field altogether.
        if (input.format == RoomFormat.Music && input.musicMode == MusicMode.Own) put("musicMode", "own")
    }
}

/** A friend's or requester's row of GET friends. */
/** [seconds]: time spent in the same room (friends only; 0 when none or not counted yet). */
data class Person(val id: String, val username: String, val displayName: String, val since: String?, val seconds: Int = 0)

data class FriendRequest(val id: String, val userId: String, val username: String, val displayName: String)

data class FriendsOverview(
    val friends: List<Person>,
    val incoming: List<FriendRequest>,
    val outgoing: List<FriendRequest>,
    val blocked: List<Person>,
)

/** GET profiles/{username}. */
data class PublicProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val bio: String,
    val since: java.time.Instant?,
    val fandoms: List<String>,
    val level: Int?,
    val xp: Int?,
    val intoLevel: Int,
    val nextLevel: Int,
    val achievementsUnlocked: Int,
    val achievementsTotal: Int,
    val hasAvatar: Boolean,
    val hasBanner: Boolean,
    val self: Boolean,
    /** Time in rooms (migration 2900); null without it. */
    val stats: ProfileStats? = null,
    /** Seconds the caller spent with this person (someone else's profile, friends only). */
    val together: Int? = null,
)

/** Minutes in rooms and what they went to, most first. */
data class ProfileStats(
    val minutes: Int,
    val watchMinutes: Int,
    val fandoms: List<Pair<String, Int>>,
    val sites: List<Pair<String, Int>>,
)

/** A video from GET search. */
data class VideoHit(
    val source: String,
    val url: String,
    val title: String,
    val author: String,
    val cover: String,
    val durationSeconds: Int,
    val live: Boolean,
)

object PeopleRules {
    private val username = Regex("^[a-z][a-z0-9_]{2,23}$")

    /** "@Name" → "name" when valid (3–24 Latin letters, digits or _, starting with a letter). */
    fun username(input: String): String? = input.trim().removePrefix("@").lowercase().takeIf { username.matches(it) }

    fun displayNameOk(name: String) = name.trim().length in 2..40
}
