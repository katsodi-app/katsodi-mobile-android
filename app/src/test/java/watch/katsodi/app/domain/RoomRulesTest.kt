package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import watch.katsodi.app.data.people.Parsers
import java.time.Instant

private const val ME = "11111111-1111-1111-1111-111111111111"
private const val YOU = "22222222-2222-2222-2222-222222222222"

private fun id(n: Int) = "00000000-0000-0000-0000-%012d".format(n)

private fun msg(n: Int, sender: String = YOU, body: String = "m$n", at: Long = n * 1000L) =
    Message(id(n), sender, body, MessageKind.Text, null, 0, 0, Instant.ofEpochMilli(at))

class ChatLogTest {
    @Test
    fun `deltas append and remove by id, never reset`() {
        val log = ChatLog()
        log.apply(listOf(msg(1), msg(2), msg(3)), null, ME, 0)
        val first = log.messages[0]
        log.apply(listOf(msg(4)), listOf(id(1), id(3), id(4)), ME, 0)
        assertEquals(listOf(id(1), id(3), id(4)), log.messages.map { it.id })
        // Kept items are the same objects (list state and scroll survive).
        assertTrue(first === log.messages[0])
        assertEquals(id(4), log.lastId)
    }

    @Test
    fun `a full window keeps known items and drops vanished ones`() {
        val log = ChatLog()
        log.apply(listOf(msg(1), msg(2)), null, ME, 0)
        val second = log.messages[1]
        log.apply(listOf(msg(2), msg(3)), null, ME, 0)
        assertEquals(listOf(id(2), id(3)), log.messages.map { it.id })
        assertTrue(second === log.messages[0])
    }

    @Test
    fun `at most four pending lines`() {
        val log = ChatLog()
        repeat(4) { assertNotNull(log.addPending("t$it", 0)) }
        assertNull(log.addPending("fifth", 0))
        assertFalse(log.canSend())
    }

    @Test
    fun `pending line is dropped on its echo`() {
        val log = ChatLog()
        log.addPending("hello", 10_000)
        log.apply(listOf(msg(9, YOU, "hello", 10_500)), null, ME, 11_000)
        assertEquals(1, log.pending.size, "someone else's message is not the echo")
        log.apply(listOf(msg(10, ME, "hello", 13_000)), listOf(id(9), id(10)), ME, 13_000)
        assertEquals(0, log.pending.size)
    }

    @Test
    fun `an echo outside five seconds does not count`() {
        val log = ChatLog()
        log.addPending("hi", 10_000)
        log.apply(listOf(msg(1, ME, "hi", 20_000)), null, ME, 20_000)
        assertEquals(1, log.pending.size)
    }

    @Test
    fun `failure returns the text`() {
        val log = ChatLog()
        val line = log.addPending("keep me", 0)!!
        assertEquals("keep me", log.fail(line.localId))
        assertTrue(log.pending.isEmpty())
        assertNull(log.fail(line.localId))
    }

    @Test
    fun `runs of one author`() {
        val list = listOf(msg(1, YOU, at = 0), msg(2, YOU, at = 60_000), msg(3, ME, at = 70_000), msg(4, ME, at = 70_000 + 6 * 60_000))
        assertEquals(listOf(true, false, true, true), ChatLog.runStarts(list))
    }
}

class ChatPartTest {
    @Test
    fun `spoilers and links`() {
        val parts = ChatPart.parse("see https://example.com/x, then ||Snape|| ok")
        assertEquals(
            listOf(
                ChatPart.Plain("see "),
                ChatPart.Link("https://example.com/x"),
                ChatPart.Plain(", then "),
                ChatPart.Spoiler("Snape"),
                ChatPart.Plain(" ok"),
            ),
            parts,
        )
    }

    @Test
    fun `only http and https become links`() {
        assertTrue(ChatPart.parse("javascript:alert(1)").all { it is ChatPart.Plain })
        assertTrue(ChatPart.parse("https://user@evil.com/").none { it is ChatPart.Link })
    }
}

class InviteTokenTest {
    private val token = "A".repeat(20) + "b-_" + "9".repeat(20)

    @Test
    fun `links and bare codes`() {
        assertEquals(token, InviteToken.parse(token))
        assertEquals(token, InviteToken.parse(" https://katsodi.watch/join#$token "))
        assertNull(InviteToken.parse("http://katsodi.watch/join#$token"))
        assertNull(InviteToken.parse("https://katsodi.watch/room#$token"))
        assertNull(InviteToken.parse("https://katsodi.watch/join#short"))
        assertNull(InviteToken.parse("nope"))
    }
}

class CreateRulesTest {
    private val base = RoomInput("Movie night", "", RoomFormat.Video, Visibility.Public, "", "orbit", "cinema-0")

    @Test
    fun problems() {
        assertNull(CreateRules.problem(base))
        assertEquals("createNameInvalid", CreateRules.problem(base.copy(name = "ab")))
        assertEquals("createDescriptionInvalid", CreateRules.problem(base.copy(description = "x".repeat(501))))
        // A public room without a fandom gets the "Other" tag (migration 2400).
        assertNull(CreateRules.problem(base.copy(fandomId = "")))
        assertNull(CreateRules.problem(base.copy(fandomId = "", visibility = Visibility.Private)))
        assertEquals("createUrlInvalid", CreateRules.problem(base.copy(url = "https://example.com/page")))
        assertNull(CreateRules.problem(base.copy(url = "https://youtu.be/dQw4w9WgXcQ")))
    }

    @Test
    fun `music playlists are imported, not used as the source`() {
        val music = base.copy(format = RoomFormat.Music, url = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", musicMode = MusicMode.Synced)
        assertNull(CreateRules.problem(music))
        val body = CreateRules.body(music)
        assertEquals("", body["url"])
        assertEquals(music.url, body["import"])
        assertEquals(setOf("name", "description", "format", "visibility", "url", "art", "fandomId", "import"), body.keys)
        assertTrue(CreateRules.isPlaylistLink("https://www.youtube.com/playlist?list=PL123"))
        assertTrue(CreateRules.isPlaylistLink("https://soundcloud.com/artist/sets/best"))
        assertFalse(CreateRules.isPlaylistLink("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `a shared music room needs its music mode, a draft does not`() {
        val music = base.copy(format = RoomFormat.Music)
        assertEquals("musicModeRequired", CreateRules.problem(music))
        assertNull(CreateRules.problem(music, shared = false))
        assertEquals("own", CreateRules.body(music.copy(musicMode = MusicMode.Own))["musicMode"])
        // "synced" is the server's default and is not sent (older servers refuse the field).
        assertNull(CreateRules.body(music.copy(musicMode = MusicMode.Synced))["musicMode"])
        // Video rooms never send a mode.
        assertNull(CreateRules.body(base.copy(musicMode = MusicMode.Own))["musicMode"])
    }

    @Test
    fun `body has only the server's keys, all strings`() {
        val body = CreateRules.body(base.copy(fandomId = "", visibility = Visibility.Private))
        assertEquals(setOf("name", "description", "format", "visibility", "url", "art"), body.keys)
        assertEquals("private", body["visibility"])
    }

    @Test
    fun usernames() {
        assertEquals("alice_1", PeopleRules.username(" @Alice_1 "))
        assertNull(PeopleRules.username("1alice"))
        assertNull(PeopleRules.username("al"))
        assertTrue(PeopleRules.displayNameOk("Al"))
        assertFalse(PeopleRules.displayNameOk("A"))
    }
}

class SnapshotParseTest {
    private val json = """
        {"serverTime":"2026-11-30T10:00:00Z",
         "room":{"id":"${id(1)}","owner_id":"$ME","name":"Night","description":"","format":"video","visibility":"private",
                 "url":"","art":"moon","fandom_id":"anime-1","created_at":"2026-11-30T09:00:00.123456+00:00","closed_at":null},
         "userId":"$ME","joined":true,"mediaEnabled":true,
         "members":[{"user_id":"$ME","role":"owner","status":"active"},{"user_id":"$YOU","role":"boss","status":"active"}],
         "messages":[{"id":"${id(5)}","sender_id":"$YOU","body":"","created_at":"2026-11-30T09:30:00Z","kind":"sticker","sticker_id":"hype"},
                     {"id":"${id(6)}","sender_id":"$YOU","body":"x","created_at":"2026-11-30T09:31:00Z","kind":"video"}],
         "messageIds":["${id(5)}","bad"],
         "profiles":[{"id":"$ME","display_name":"Me","username":"me_me","avatar_path":"a/b.webp","is_bot":false}],
         "invites":[{"id":"${id(7)}","expires_at":"2026-12-01T10:00:00Z","max_uses":10,"uses":2,"revoked_at":null}]}
    """.trimIndent()

    @Test
    fun `strict snapshot`() {
        val s = RoomSnapshot.parse(Json.parseToJsonElement(json) as JsonObject)!!
        assertTrue(s.joined)
        assertEquals(1, s.members.size, "an unknown role is dropped")
        assertEquals(Role.Owner, s.roleOf(ME))
        assertTrue(s.canModerate)
        assertEquals(1, s.messages.size, "an unknown kind is dropped")
        assertEquals("hype", s.messages[0].stickerId)
        assertEquals(listOf(id(5)), s.messageIds)
        assertTrue(s.profiles[0].hasAvatar)
        assertEquals(1, s.invites.size)
    }

    @Test
    fun `outside the room`() {
        val outside = json.replace("\"joined\":true", "\"joined\":false").replace("\"userId\":\"$ME\"", "\"userId\":null")
        val s = RoomSnapshot.parse(Json.parseToJsonElement(outside) as JsonObject)!!
        assertFalse(s.joined)
        assertNull(s.userId)
    }
}

class ImageRulesTest {
    @Test
    fun signatures() {
        assertEquals("image/jpeg", ImageRules.contentType(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)))
        assertEquals("image/png", ImageRules.contentType(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals("image/webp", ImageRules.contentType("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)))
        assertNull(ImageRules.contentType("GIF89a".toByteArray()))
        assertNull(ImageRules.contentType(ByteArray(0)))
    }

    @Test
    fun `centre crops`() {
        assertArrayEquals(doubleArrayOf(0.25, 0.0, 0.5, 1.0), ImageRules.centreCrop(200, 100, 1.0), 1e-9)
        assertArrayEquals(doubleArrayOf(0.0, 1.0 / 3, 1.0, 1.0 / 3), ImageRules.centreCrop(300, 300, 3.0), 1e-9)
    }
}

class PeopleParsersTest {
    @Test
    fun friends() {
        val o = Parsers.friends(
            Json.parseToJsonElement(
                """{"friends":[{"id":"$YOU","username":"you","display_name":"You","since":"2026-01-01T00:00:00Z"}],
                   "incoming":[{"id":"${id(1)}","user_id":"$YOU","username":"you","display_name":"You","created_at":"x"}],
                   "outgoing":[],"blocked":[{"id":"bad","username":"x","display_name":"X"}]}""",
            ) as JsonObject,
        )!!
        assertEquals(1, o.friends.size)
        assertEquals(1, o.incoming.size)
        assertEquals(0, o.blocked.size)
        assertEquals(0, o.friends[0].seconds)
    }

    @Test
    fun `friends carry the time spent together`() {
        val o = Parsers.friends(
            Json.parseToJsonElement(
                """{"friends":[{"id":"$YOU","username":"you","display_name":"You","seconds":5400},
                   {"id":"${id(2)}","username":"b","display_name":"B","seconds":-3}],"incoming":[],"outgoing":[],"blocked":[]}""",
            ) as JsonObject,
        )!!
        assertEquals(listOf(5400, 0), o.friends.map { it.seconds })
    }

    @Test
    fun `profile time in rooms, and none before migration 2900`() {
        val p = Parsers.profile(
            Json.parseToJsonElement(
                """{"id":"$YOU","username":"you","display_name":"You","bio":"","fandoms":[],"self":false,"together":3600,
                   "stats":{"minutes":95,"watch_minutes":40,"fandoms":[{"id":"anime-1","minutes":60}],
                   "sites":[{"host":"youtube.com","minutes":80},{"minutes":3}]}}""",
            ) as JsonObject,
        )!!
        assertEquals(95, p.stats!!.minutes)
        assertEquals(listOf("anime-1" to 60), p.stats!!.fandoms)
        assertEquals(listOf("youtube.com" to 80), p.stats!!.sites)
        assertEquals(3600, p.together)
        val old = Parsers.profile(
            Json.parseToJsonElement("""{"id":"$YOU","username":"you","display_name":"You","bio":"","fandoms":[]}""") as JsonObject,
        )!!
        assertEquals(null, old.stats)
        assertEquals(null, old.together)
    }

    @Test
    fun profile() {
        val p = Parsers.profile(
            Json.parseToJsonElement(
                """{"id":"$YOU","username":"you","display_name":"You","bio":"hi","created_at":"2026-01-01T00:00:00Z",
                   "fandoms":["anime-1"],"progress":{"xp":250,"level":2,"into_level":150,"next_level":283,
                   "achievements":[{"id":"a","rarity":"rare","xp":10,"unlocked_at":"2026-01-02T00:00:00Z"},{"id":"b","rarity":"epic","xp":5,"unlocked_at":null}]},
                   "hasAvatar":true,"hasBanner":false,"self":false}""",
            ) as JsonObject,
        )!!
        assertEquals(2, p.level)
        assertEquals(1, p.achievementsUnlocked)
        assertEquals(2, p.achievementsTotal)
        assertTrue(p.hasAvatar)
    }

    @Test
    fun videos() {
        val v = Parsers.videos(
            Json.parseToJsonElement(
                """{"videos":[{"source":"youtube","url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ","title":"T","author":"A",
                   "cover":"https://i.ytimg.com/x.jpg","duration":212,"live":false},
                   {"source":"other","url":"https://x.com","title":"","author":"","cover":"","duration":0,"live":false},
                   {"source":"rutube","url":"http://rutube.ru/video/x","title":"","author":"","cover":"","duration":0,"live":true}]}""",
            ) as JsonObject,
        )!!
        assertEquals(1, v.size)
        assertEquals(212, v[0].durationSeconds)
    }
}

class RoomPollTest {
    @Test
    fun `fast while active or playing, slower while quiet, doubled in low mode`() {
        assertEquals(3_000L, RoomPoll.delayMillis(0, playing = false, low = false))
        assertEquals(3_000L, RoomPoll.delayMillis(4, playing = false, low = false))
        assertEquals(6_000L, RoomPoll.delayMillis(5, playing = false, low = false))
        assertEquals(10_000L, RoomPoll.delayMillis(15, playing = false, low = false))
        assertEquals(3_000L, RoomPoll.delayMillis(40, playing = true, low = false), "a host's pause must arrive quickly")
        assertEquals(20_000L, RoomPoll.delayMillis(15, playing = false, low = true))
    }

    @Test
    fun `a moving server time and playing position are a quiet poll`() {
        fun snapshot(at: String, position: Double, playing: Boolean = true) = RoomSnapshot.parse(
            Json.parseToJsonElement(
                """
                {"serverTime":"$at",
                 "room":{"id":"${id(1)}","owner_id":"$ME","name":"Night","description":"","format":"video","visibility":"private",
                         "url":"https://youtu.be/x","art":"moon","fandom_id":"","created_at":"2026-11-30T09:00:00Z","closed_at":null},
                 "userId":"$ME","joined":true,"mediaEnabled":true,
                 "members":[{"user_id":"$ME","role":"owner","status":"active"}],
                 "messages":[],"profiles":[],"invites":[],
                 "playback":{"state":"${if (playing) "playing" else "paused"}","position":$position,
                             "updated_at":"2026-11-30T09:59:00Z","source_url":"https://youtu.be/x"}}
                """.trimIndent(),
            ) as JsonObject,
        )!!
        val first = RoomPoll.quietKey(snapshot("2026-11-30T10:00:00Z", 60.0))
        assertEquals(first, RoomPoll.quietKey(snapshot("2026-11-30T10:00:30Z", 90.0)))
        assertFalse(first == RoomPoll.quietKey(snapshot("2026-11-30T10:00:30Z", 90.0, playing = false)))
    }
}
