package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OwnMusicTest {
    private fun id(n: Int) = "0f8e6b77-3012-45f8-b108-7505eb32bb5$n"
    private val queue = (1..3).map { QueueItem(id(it), "https://soundcloud.com/a/t$it", null) }

    @Test
    fun `next plays the queue in order, stops after the last and wraps on Next`() {
        assertEquals(OwnTrack(id(1), queue[0].url), OwnMusic.next(queue, null, wrap = false))
        assertEquals(OwnTrack(id(2), queue[1].url), OwnMusic.next(queue, OwnTrack(id(1), queue[0].url), wrap = false))
        assertNull(OwnMusic.next(queue, OwnTrack(id(3), queue[2].url), wrap = false))
        assertEquals(OwnTrack(id(1), queue[0].url), OwnMusic.next(queue, OwnTrack(id(3), queue[2].url), wrap = true))
        // A link no longer queued continues from the start; an empty queue changes nothing.
        assertEquals(id(1), OwnMusic.next(queue, OwnTrack(id(9), "https://x"), wrap = false)?.item)
        val current = OwnTrack(id(2), queue[1].url)
        assertEquals(current, OwnMusic.next(emptyList(), current, wrap = true))
    }

    @Test
    fun `saved tracks round-trip per room and drop anything malformed`() {
        val room = id(7)
        val text = OwnMusic.encode(emptyMap(), room, OwnTrack(id(1), queue[0].url))
        assertEquals(mapOf(room to OwnTrack(id(1), queue[0].url)), OwnMusic.decode(text))
        assertTrue(OwnMusic.decode(OwnMusic.encode(OwnMusic.decode(text), room, null)).isEmpty())
        assertTrue(OwnMusic.decode("""{"not-a-room":{"url":"https://soundcloud.com/a/b"},"${id(5)}":{"url":"javascript:x"}}""").isEmpty())
        assertTrue(OwnMusic.decode("nope").isEmpty())
        assertTrue(OwnMusic.decode(null).isEmpty())
        val many = (0 until OwnMusic.MAX_ROOMS + 5).fold(emptyMap<String, OwnTrack>()) { saved, n ->
            OwnMusic.decode(OwnMusic.encode(saved, "%08d-3012-45f8-b108-7505eb32bb50".format(n), OwnTrack(null, queue[0].url)))
        }
        assertEquals(OwnMusic.MAX_ROOMS, many.size)
        assertFalse("00000000-3012-45f8-b108-7505eb32bb50" in many)
    }

    @Test
    fun `room music mode defaults to one shared player`() {
        val json = """{"id":"${id(1)}","owner_id":"${id(2)}","name":"Songs","description":"","format":"music",
            "visibility":"public","url":"","art":"wave","fandom_id":null,"created_at":"2026-12-10T10:00:00Z","closed_at":null}"""
        val synced = Records.parseRoom(Json.parseToJsonElement(json))!!
        assertEquals(MusicMode.Synced, synced.musicMode)
        assertFalse(synced.ownMusic)
        val own = Records.parseRoom(Json.parseToJsonElement(json.replace("\"art\"", "\"music_mode\":\"own\",\"art\"")))!!
        assertTrue(own.ownMusic)
        val video = Records.parseRoom(Json.parseToJsonElement(json.replace("\"music\"", "\"video\"").replace("\"art\"", "\"music_mode\":\"own\",\"art\"")))!!
        assertFalse(video.ownMusic)
    }

    @Test
    fun `members add tracks unless the hosts keep the queue`() {
        val json = """{"id":"${id(1)}","owner_id":"${id(2)}","name":"Songs","description":"","format":"music",
            "visibility":"public","url":"","art":"wave","fandom_id":null,"created_at":"2026-12-10T10:00:00Z","closed_at":null}"""
        assertTrue(Records.parseRoom(Json.parseToJsonElement(json))!!.membersQueue)
        val closed = Records.parseRoom(Json.parseToJsonElement(json.replace("\"art\"", "\"members_queue\":false,\"art\"")))!!
        assertFalse(closed.membersQueue)
    }

    @Test
    fun `a queue item for oneself plays the registry's embed`() {
        fun media(text: String) = Json.parseToJsonElement(text) as JsonObject
        val vk = "https://vk.com/video-1_2"
        assertEquals(
            "https://vk.com/video_ext.php?oid=-1&id=2&hash=abc" to "embed",
            Embeds.fromMedia(media("""{"status":"ready","embed":{"kind":"iframe","src":"https://vk.com/video_ext.php?oid=-1&id=2&hash=abc"}}"""), vk),
        )
        assertEquals(null to "embed", Embeds.fromMedia(media("""{"status":"ready","embed":{"kind":"iframe","src":"http://vk.com/video_ext.php"}}"""), vk))
        val stream = "https://cdn.example.com/live.m3u8"
        assertEquals(stream to "embed", Embeds.fromMedia(media("""{"status":"stream"}"""), stream))
        assertEquals(null to "embed", Embeds.fromMedia(media("""{"status":"protected"}"""), stream))
        assertEquals(
            "https://player.example.com/e/1" to "page",
            Embeds.fromMedia(media("""{"status":"ready","embed":{"kind":"iframe","src":"https://player.example.com/e/1"}}"""), "https://example.com/watch/1"),
        )
        assertEquals(null to "embed", Embeds.fromMedia(null, vk))
    }
}
