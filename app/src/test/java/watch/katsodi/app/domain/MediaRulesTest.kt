package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import watch.katsodi.app.media.PlayerHost

class MediaRulesTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `embeds only from known hosts`() {
        assertEquals(
            "https://w.soundcloud.com/player/?url=x",
            Embeds.allowed(json("""{"kind":"iframe","src":"https://w.soundcloud.com/player/?url=x"}""")),
        )
        assertEquals(
            "https://ok.ru/videoembed/12345",
            Embeds.allowed(json("""{"kind":"iframe","src":"https://ok.ru/videoembed/12345"}""")),
        )
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"https://evil.example/player/"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"http://w.soundcloud.com/player/"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"external","src":"https://w.soundcloud.com/player/"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"https://ok.ru/videoembed/abc"}""")))
    }

    @Test
    fun `tiktok plays its embed player on the shared timeline`() {
        val player = "https://www.tiktok.com/player/v1/6718335390845095173?rel=0"
        assertEquals(player, Embeds.allowed(json("""{"kind":"iframe","src":"$player"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"https://tiktok.com/player/v1/6718335390845095173"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"https://www.tiktok.com/@a/video/6718335390845095173"}""")))
        assertNull(Embeds.allowed(json("""{"kind":"iframe","src":"https://www.tiktok.com/player/v1/abc"}""")))
        val page = "https://www.tiktok.com/@scout2015/video/6718335390845095173"
        assertNull(Embeds.plan(page, null), "TikTok plays the server's player; none yet")
        assertEquals(PlayPlan("tiktok", player, true), Embeds.plan(page, player))
        val short = "https://vm.tiktok.com/ZMhvqA1bC/"
        assertEquals(PlayPlan("tiktok", player, true), Embeds.plan(short, player))
    }

    @Test
    fun `found players and streams`() {
        val found = """{"kind":"iframe","src":"https://players.brightcove.net/42/p1_default/index.html?videoId=7","presentation":"discovered","sync":false}"""
        assertNull(Embeds.allowed(json(found)), "a found player is not a known embed")
        assertEquals("https://players.brightcove.net/42/p1_default/index.html?videoId=7", Embeds.found(json(found)))
        assertEquals("https://news.example.org/clip", Embeds.found(json("""{"kind":"iframe","src":"https://news.example.org/clip","presentation":"source-page"}""")))
        assertNull(Embeds.found(json("""{"kind":"iframe","src":"http://news.example.org/clip","presentation":"source-page"}""")))
        assertNull(Embeds.found(json("""{"kind":"iframe","src":"https://user:pw@news.example.org/clip","presentation":"discovered"}""")))
        assertNull(Embeds.found(json("""{"kind":"iframe","src":"https://w.soundcloud.com/player/"}""")), "only what the server marked as found")
        val room = "https://cdn.example.org/v/master.m3u8"
        assertEquals(room, Embeds.stream(json("""{"src":"$room","format":"hls","live":false}"""), room))
        assertNull(Embeds.stream(json("""{"src":"$room","format":"dash"}"""), room))
        assertNull(Embeds.stream(json("""{"src":"https://other.example.org/x.m3u8","format":"hls"}"""), room), "only the room's own link")
        assertNull(Embeds.stream(null, room))
        val plain = "http://cdn.example.org/v/master.m3u8"
        assertNull(Embeds.stream(json("""{"src":"$plain","format":"hls"}"""), plain))
    }

    @Test
    fun `play plans follow the desktop`() {
        val yt = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        assertEquals(PlayPlan("youtube", yt, true), Embeds.plan(yt, null))
        val vk = "https://vk.com/video-1_2"
        assertNull(Embeds.plan(vk, null), "VK plays the server's embed; none yet")
        assertEquals(PlayPlan("vk", "https://vk.com/video_ext.php?oid=-1&id=2&hash=h", true), Embeds.plan(vk, "https://vk.com/video_ext.php?oid=-1&id=2&hash=h"))
        assertEquals(PlayPlan("embed", "https://w.soundcloud.com/player/?u", false), Embeds.plan("https://example.com/page", "https://w.soundcloud.com/player/?u"))
        assertNull(Embeds.plan("https://www.netflix.com/watch/1", null), "subscription services do not play on Android")
        val page = "https://news.example.org/clip"
        assertEquals(PlayPlan("page", page, false), Embeds.plan(page, page, "page"))
        val hls = "https://cdn.example.org/v/master.m3u8"
        assertNull(Embeds.plan(hls, null), "a stream plays only once the server read it as clear")
        assertEquals(PlayPlan("stream", hls, true), Embeds.plan(hls, hls))
    }

    @Test
    fun `script arguments are JSON string literals`() {
        assertEquals("\"a\\\"); alert(1); (\\\"\"", PlayerHost.js("a\"); alert(1); (\""))
        assertEquals("\"back\\\\slash\\n\"", PlayerHost.js("back\\slash\n"))
    }

    @Test
    fun `media details`() {
        val d = MediaDetails.parse(json("""{"title":"  A   song ","author":"B","thumbnail":"http://x/y.jpg","duration":200}"""))!!
        assertEquals("A song", d.title)
        assertEquals("", d.cover, "only https covers")
        assertNull(MediaDetails.parse(json("""{"title":""}""")))
    }

    @Test
    fun lyrics() {
        val l = Lyrics.parse(json("""{"lyrics":{"synced":[{"time":5.5,"text":"two"},{"time":1,"text":"one"}],"plain":"one\ntwo","instrumental":false}}"""))!!
        assertEquals(listOf(1.0 to "one", 5.5 to "two"), l.synced)
        assertEquals(-1, l.lineAt(0.5))
        assertEquals(0, l.lineAt(3.0))
        assertEquals(1, l.lineAt(9.0))
        assertNull(Lyrics.parse(json("""{"lyrics":null}""")))
    }

    @Test
    fun `duplicates keep the first`() {
        val q = listOf(
            QueueItem("a", "https://soundcloud.com/x/y", null),
            QueueItem("b", "https://soundcloud.com/x/y/", null),
            QueueItem("c", "https://soundcloud.com/x/z", null),
        )
        assertEquals(listOf("b"), MusicRoomRules.duplicates(q).map { it.id })
        assertEquals(1 to 5, MusicRoomRules.length(3900.0))
        assertTrue(MusicRoomRules.duplicates(emptyList()).isEmpty())
    }

    @Test
    fun `snapshot queue and playback`() {
        val room = """{"id":"00000000-0000-0000-0000-000000000001","owner_id":"00000000-0000-0000-0000-000000000002","name":"Mix","description":"","format":"music","visibility":"public","url":"https://soundcloud.com/a/b","art":"wave","fandom_id":null,"created_at":"2026-11-30T09:00:00Z","closed_at":null}"""
        val s = RoomSnapshot.parse(
            json(
                """{"serverTime":"2026-11-30T10:00:04Z","room":$room,"userId":null,"joined":false,
                   "queue":[{"id":"00000000-0000-0000-0000-000000000003","url":"https://soundcloud.com/a/c","added_by":null,"created_at":"x"},
                            {"id":"bad","url":"https://soundcloud.com/a/d","added_by":null,"created_at":"x"}],
                   "playback":{"state":"playing","position":10,"updated_at":"2026-11-30T10:00:00Z","source_url":"https://soundcloud.com/a/b"}}""",
            ),
        )!!
        assertEquals(1, s.queue.size)
        // The server's position is already moved on to serverTime: it is not extrapolated again.
        assertEquals(10.0, s.playback!!.position, 1e-9)
    }
}
