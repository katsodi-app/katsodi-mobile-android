package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import watch.katsodi.app.domain.Records.bool
import watch.katsodi.app.domain.Records.int
import watch.katsodi.app.domain.Records.text
import java.time.Instant

enum class Role { Owner, Moderator, Member }

data class Member(val userId: String, val role: Role)

data class Profile(
    val id: String,
    val displayName: String,
    val username: String,
    val bot: Boolean,
    val hasAvatar: Boolean,
)

enum class MessageKind { Text, Sticker, Image }

data class Message(
    val id: String,
    val senderId: String,
    val body: String,
    val kind: MessageKind,
    val stickerId: String?,
    val imageWidth: Int,
    val imageHeight: Int,
    val createdAt: Instant,
    /** The message this one answers (null: none). */
    val replyTo: String? = null,
    /** The server sent `reply_to` (the replies migration is applied): replying is offered. */
    val replyKnown: Boolean = false,
)

data class RoomBot(val id: String, val username: String, val displayName: String, val guest: Boolean)

data class Invite(val id: String, val expiresAt: Instant, val maxUses: Int, val uses: Int)

enum class DemoStatus { Pending, Live, Paused }

/** A link or window demo (snapshot `demo`); the server already dropped ones that are no longer current. */
data class Demo(
    val userId: String,
    /** The link shown; null for a window demo. */
    val url: String?,
    val status: DemoStatus,
    val pausedBy: String?,
    val annotationsOpen: Boolean,
)

/**
 * GET rooms/{id} (spec §4.4). Outside the room (guest or not a member) the
 * lists are empty. [messageIds] is present only for a delta (`?after=`): the
 * ids of the whole current window, so deleted messages can be removed.
 */
data class RoomSnapshot(
    val serverTime: Instant?,
    val room: RoomRecord,
    val userId: String?,
    val joined: Boolean,
    val mediaEnabled: Boolean,
    val members: List<Member>,
    val messages: List<Message>,
    val messageIds: List<String>?,
    val profiles: List<Profile>,
    val bots: List<RoomBot>,
    val invites: List<Invite>,
    val queue: List<QueueItem> = emptyList(),
    /** The shared timeline, null when there is none (or it belongs to an earlier source). */
    val playback: Playback? = null,
    val demo: Demo? = null,
    /** "Open on each device": the link shown on every device, null when none. */
    val site: String? = null,
    /** The server knows the room website (its migration is applied). */
    val siteAvailable: Boolean = false,
) {
    fun roleOf(userId: String?): Role? = members.firstOrNull { it.userId == userId }?.role

    /** Owner or moderator: the server still decides every action. */
    val canModerate: Boolean get() = roleOf(userId) == Role.Owner || roleOf(userId) == Role.Moderator

    /** Adds to the queue: hosts always; members unless a music room keeps it to the hosts (migration 3500). */
    val canAddQueue: Boolean get() = canModerate || room.format != RoomFormat.Music || room.membersQueue

    companion object {
        val STICKERS = listOf("cozy", "cry", "gg", "hey", "hype", "laugh", "love", "wow")

        fun parse(json: JsonObject): RoomSnapshot? {
            val room = Records.parseRoom(json["room"] ?: return null) ?: return null
            val userId = json.text("userId", 36)?.takeIf(Text::isUuid)?.lowercase()
            return RoomSnapshot(
                serverTime = json.text("serverTime", 40)?.let(Records::parseTimestamp),
                room = room,
                userId = userId,
                joined = json.bool("joined") == true && userId != null,
                mediaEnabled = json.bool("mediaEnabled") == true,
                members = json.list("members", 500, ::parseMember),
                messages = json.list("messages", 200, ::parseMessage),
                messageIds = (json["messageIds"] as? JsonArray)?.mapNotNull { id ->
                    (id as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(Text::isUuid)?.lowercase()
                },
                profiles = json.list("profiles", 600, ::parseProfile),
                bots = json.list("bots", 20, ::parseBot),
                invites = json.list("invites", 20, ::parseInvite),
                queue = json.list("queue", 300, ::parseQueueItem),
                demo = (json["demo"] as? JsonObject)?.let(::parseDemo),
                site = (json["site"] as? JsonObject)?.text("url", 2048)
                    ?.takeIf { it.startsWith("https://") && Links.isOpenable(it) },
                siteAvailable = json.containsKey("site"),
                playback = Playback.parse(json["playback"] as? JsonObject, room.url),
            )
        }

        private fun <T> JsonObject.list(key: String, max: Int, parse: (JsonElement) -> T?): List<T> =
            (this[key] as? JsonArray).orEmpty().take(max).mapNotNull(parse)

        fun parseMember(element: JsonElement): Member? {
            val obj = element as? JsonObject ?: return null
            val user = obj.text("user_id", 36)?.takeIf(Text::isUuid) ?: return null
            val role = when (obj.text("role", 12)) {
                "owner" -> Role.Owner
                "moderator" -> Role.Moderator
                "member" -> Role.Member
                else -> return null
            }
            return Member(user.lowercase(), role)
        }

        fun parseMessage(element: JsonElement): Message? {
            val obj = element as? JsonObject ?: return null
            val id = obj.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            val sender = obj.text("sender_id", 36)?.takeIf(Text::isUuid) ?: return null
            val body = obj.text("body", 4000) ?: return null
            val created = obj.text("created_at", 40)?.let(Records::parseTimestamp) ?: return null
            val kind = when (obj["kind"]?.let { (it as? JsonPrimitive)?.content } ?: "text") {
                "text" -> MessageKind.Text
                "sticker" -> MessageKind.Sticker
                "image" -> MessageKind.Image
                else -> return null
            }
            val width = obj.int("image_width") ?: 0
            val height = obj.int("image_height") ?: 0
            val sized = kind == MessageKind.Image && width in 1..8192 && height in 1..8192
            return Message(
                id = id.lowercase(),
                senderId = sender.lowercase(),
                body = body,
                kind = kind,
                stickerId = obj.text("sticker_id", 40)?.takeIf { it in STICKERS },
                imageWidth = if (sized) width else 0,
                imageHeight = if (sized) height else 0,
                createdAt = created,
                replyTo = obj.text("reply_to", 36)?.takeIf(Text::isUuid)?.lowercase(),
                replyKnown = obj.containsKey("reply_to"),
            )
        }

        fun parseProfile(element: JsonElement): Profile? {
            val obj = element as? JsonObject ?: return null
            val id = obj.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            val display = obj.text("display_name", 120) ?: return null
            val username = obj.text("username", 60) ?: return null
            val avatar = obj["avatar_path"]
            return Profile(
                id = id.lowercase(),
                displayName = display,
                username = username,
                bot = obj.bool("is_bot") == true,
                hasAvatar = avatar != null && avatar !is JsonNull && (avatar as? JsonPrimitive)?.isString == true,
            )
        }

        private fun parseBot(element: JsonElement): RoomBot? {
            val obj = element as? JsonObject ?: return null
            val id = obj.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            return RoomBot(
                id = id.lowercase(),
                username = obj.text("username", 60) ?: return null,
                displayName = obj.text("display_name", 120) ?: return null,
                guest = obj.text("role", 10) == "guest",
            )
        }

        fun parseDemo(obj: JsonObject): Demo? {
            val user = obj.text("user_id", 36)?.takeIf(Text::isUuid) ?: return null
            val status = when (obj.text("status", 10)) {
                "pending" -> DemoStatus.Pending
                "live" -> DemoStatus.Live
                "paused" -> DemoStatus.Paused
                else -> return null
            }
            val url = obj.text("url", 2048)?.takeIf { Links.isOpenable(it) && it.startsWith("https://") }
            return Demo(
                userId = user.lowercase(),
                url = url,
                status = status,
                pausedBy = obj.text("paused_by", 36)?.takeIf(Text::isUuid)?.lowercase(),
                annotationsOpen = obj.bool("annotations_open") == true,
            )
        }

        fun parseQueueItem(element: JsonElement): QueueItem? {
            val obj = element as? JsonObject ?: return null
            val id = obj.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            val url = obj.text("url", 2048)?.takeIf(Text::isAcceptableSource) ?: return null
            return QueueItem(id.lowercase(), url, obj.text("added_by", 36)?.takeIf(Text::isUuid)?.lowercase())
        }

        private fun parseInvite(element: JsonElement): Invite? {
            val obj = element as? JsonObject ?: return null
            val id = obj.text("id", 36)?.takeIf(Text::isUuid) ?: return null
            return Invite(
                id = id.lowercase(),
                expiresAt = obj.text("expires_at", 40)?.let(Records::parseTimestamp) ?: return null,
                maxUses = obj.int("max_uses") ?: return null,
                uses = obj.int("uses") ?: 0,
            )
        }
    }
}
