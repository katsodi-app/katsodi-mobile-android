package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class TimelineTest {
    private val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
    private var now = 1_000_000L
    private fun sync() = TimelineSync { now }
    private fun state(playing: Boolean, position: Double, ready: Boolean = true, events: List<String> = emptyList()) =
        PlayerState(1, ready, playing, position, 300.0, "", events)

    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `playback is extrapolated with the server clock`() {
        val server = Instant.parse("2026-11-30T10:00:10Z").toEpochMilli()
        val p = Playback.parse(
            json("""{"state":"playing","position":20,"updated_at":"2026-11-30T10:00:00Z","source_url":"$url"}"""),
            url,
            server,
        )!!
        assertEquals(30.0, p.position, 1e-9)
        assertEquals(35.0, Playback.expected(p, 5_000), 1e-9)
        val paused = Playback.parse(
            json("""{"state":"paused","position":20,"updated_at":"2026-11-30T10:00:00Z","source_url":"$url"}"""),
            url,
            server,
        )!!
        assertEquals(20.0, Playback.expected(paused, 5_000), 1e-9)
    }

    @Test
    fun `a timeline of an earlier source does not apply`() {
        assertNull(
            Playback.parse(
                json("""{"state":"playing","position":1,"updated_at":"2026-11-30T10:00:00Z","source_url":"https://other"}"""),
                url,
                null,
            ),
        )
        assertNull(Playback.parse(json("""{"state":"stopped","position":1,"updated_at":"x","source_url":"$url"}"""), url, null))
    }

    @Test
    fun `ready applies the server state, seeking when far`() {
        val s = sync()
        s.onSnapshot(Playback(playing = true, position = 60.0, stamp = 1))
        val actions = s.onPlayer(state(playing = false, position = 0.0))
        assertEquals(listOf(SyncAction.Seek(60.0), SyncAction.Play), actions)
    }

    @Test
    fun `members seek only when over 3 s off, waiting longer after each seek that did not help`() {
        val s = sync()
        s.onSnapshot(Playback(true, 10.0, 1))
        s.onPlayer(state(true, 10.0)) // ready, already there: no seek
        now += 3_000
        assertTrue(s.onPlayer(state(true, 13.0)).isEmpty(), "on time")
        now += 5_000
        // Stalled at 13 (buffering) while the room is at 18: a catch-up seek.
        assertEquals(listOf(SyncAction.Seek(18.0)), s.onPlayer(state(true, 13.0)))
        now += 3_000
        // The seek did not help (still 7 s behind): the next one waits 16 s, not 8.
        assertTrue(s.onPlayer(state(true, 14.0)).isEmpty())
        now += 9_000
        assertTrue(s.onPlayer(state(true, 23.0)).none { it is SyncAction.Seek }, "12 s later: still waiting")
        now += 5_000
        assertTrue(s.onPlayer(state(true, 28.0)).any { it is SyncAction.Seek }, "17 s later")
        assertTrue(s.onPlayer(state(true, 28.0)).none { it is SyncAction.Publish })
    }

    @Test
    fun `a gap under 3 s changes speed at most, never position`() {
        val s = sync()
        s.onSnapshot(Playback(true, 10.0, 1))
        s.onPlayer(state(true, 10.0))
        now += 3_000
        assertEquals(listOf(SyncAction.Rate(0.9)), s.onPlayer(state(true, 15.0)), "ahead by 2 s: slower")
        now += 500
        assertTrue(s.onPlayer(state(true, 14.0)).isEmpty(), "within a second: left as it is")
        now += 500
        assertEquals(listOf(SyncAction.Rate(1.0)), s.onPlayer(state(true, 14.1)), "on time: normal speed")
    }

    @Test
    fun `a member who seeks away is brought back at once`() {
        val s = sync()
        s.onSnapshot(Playback(true, 10.0, 1))
        s.onPlayer(state(false, 10.0))
        now += 3_000
        s.onPlayer(state(true, 13.0))
        now += 500
        val back = s.onPlayer(state(true, 60.0))
        assertEquals(listOf(SyncAction.Seek(13.5)), back)
    }

    @Test
    fun `a member's own play or pause is undone at once`() {
        val s = sync()
        s.onSnapshot(Playback(false, 40.0, 1))
        s.onPlayer(state(false, 40.0))
        now += 3_000
        assertEquals(listOf(SyncAction.Pause), s.onPlayer(state(true, 40.2)))
    }

    @Test
    fun `hosts publish their own play, pause and seeks but not echoes`() {
        val s = sync()
        s.canControl = true
        s.onSnapshot(Playback(false, 0.0, 1))
        s.onPlayer(state(false, 0.0)) // ready, applies pause (suppressed)
        now += 1_000
        assertTrue(s.onPlayer(state(true, 1.0)).isEmpty(), "inside the 2.5 s suppression")
        now += 2_000
        assertTrue(s.onPlayer(state(false, 2.0)).isEmpty(), "paused, as the room is")
        now += 500
        assertEquals(listOf(SyncAction.Publish(true, 2.0)), s.onPlayer(state(true, 2.0)), "a play the room has not")
        now += 500
        // A jump that time does not explain is a seek.
        assertEquals(listOf(SyncAction.Publish(true, 100.0)), s.onPlayer(state(true, 100.0)))
    }

    @Test
    fun `a host's device that buffers or starts late follows instead of pulling the room back`() {
        val s = sync()
        s.canControl = true
        s.onSnapshot(Playback(true, 50.0, 1))
        s.onPlayer(state(false, 50.0)) // ready: play (suppressed)
        now += 9_000
        // Started late: playing at 50.5 while the room is at 59.
        val late = s.onPlayer(state(true, 50.5))
        assertTrue(late.none { it is SyncAction.Publish })
        assertTrue(late.any { it is SyncAction.Seek })
        now += 3_000
        // A stall: the position stays behind; never a seek of the room.
        assertTrue(s.onPlayer(state(true, 53.2)).none { it is SyncAction.Publish })
    }

    @Test
    fun `a host's own catch-up seek that lands late is not published`() {
        val s = sync()
        s.canControl = true
        s.onSnapshot(Playback(true, 100.0, 1))
        s.onPlayer(state(true, 100.0))
        now += 9_000
        // Buffered: 6 s behind -> a catch-up seek to 109.
        assertEquals(listOf(SyncAction.Seek(109.0)), s.onPlayer(state(true, 103.0)))
        now += 3_000
        assertTrue(s.onPlayer(state(true, 103.5)).isEmpty(), "still buffering")
        now += 1_000
        // The seek lands after the 2.5 s suppression: a jump, but to where the room is.
        assertTrue(s.onPlayer(state(true, 113.0)).none { it is SyncAction.Publish })
    }

    @Test
    fun `a host's pause right after a catch-up seek reaches the room`() {
        val s = sync()
        s.canControl = true
        s.onSnapshot(Playback(true, 100.0, 1))
        s.onPlayer(state(true, 100.0))
        now += 9_000
        assertTrue(s.onPlayer(state(true, 103.0)).any { it is SyncAction.Seek })
        now += 1_000
        assertTrue(s.onPlayer(state(true, 110.0)).isEmpty(), "playing again, as asked")
        now += 500
        // Pause pressed inside the 2.5 s after the seek: still the host's own pause.
        assertEquals(listOf(SyncAction.Publish(false, 110.2)), s.onPlayer(state(false, 110.2)))
    }

    @Test
    fun `a member's play while the room is paused is undone even right after a sync`() {
        val s = sync()
        s.onSnapshot(Playback(false, 40.0, 1))
        s.onPlayer(state(false, 40.0)) // ready: pause
        now += 1_000
        s.onPlayer(state(false, 40.0)) // paused, as asked
        now += 500
        // Inside the suppression after the ready, and still undone.
        assertEquals(listOf(SyncAction.Pause), s.onPlayer(state(true, 40.1)))
        // The app's own play button does nothing for a member while the room has a timeline.
        assertTrue(s.toggle().isEmpty())
    }

    @Test
    fun `host toggle applies locally and publishes`() {
        val s = sync()
        s.canControl = true
        s.onPlayer(state(false, 42.0))
        assertEquals(listOf(SyncAction.Play, SyncAction.Publish(true, 42.0)), s.toggle())
        assertEquals(listOf(SyncAction.Seek(10.0), SyncAction.Publish(false, 10.0)), s.seek(10.0))
    }

    @Test
    fun `members cannot seek and the end moves hosts to the next link`() {
        val s = sync()
        s.onPlayer(state(true, 1.0))
        assertTrue(s.seek(5.0).isEmpty())
        s.canControl = true
        assertEquals(listOf(SyncAction.Next), s.onPlayer(state(false, 300.0, events = listOf("ended"))))
    }

    @Test
    fun `a stale timeline past the end never seeks beyond the source`() {
        val s = sync()
        s.onSnapshot(Playback(true, 233.5, 1))
        // The player reports its length (146 s) when it becomes ready.
        assertEquals(listOf(SyncAction.Seek(146.0), SyncAction.Play), s.onPlayer(PlayerState(1, true, false, 0.0, 146.0, "", emptyList())))
    }

    @Test
    fun `a host whose player stalls at the end moves on`() {
        val s = sync()
        s.canControl = true
        s.onPlayer(state(true, 298.5))
        now += 1_000
        assertTrue(s.onPlayer(state(true, 299.0)).none { it == SyncAction.Next })
        now += 2_000
        assertTrue(s.onPlayer(state(true, 299.0)).none { it == SyncAction.Next }, "stalled only 2 s")
        now += 1_500
        assertEquals(listOf(SyncAction.Next), s.onPlayer(state(true, 299.0)))
    }

    @Test
    fun `without a timeline everyone watches on their own`() {
        val s = sync()
        s.onPlayer(state(true, 1.0))
        now += 5_000
        assertTrue(s.onPlayer(state(true, 99.0)).isEmpty())
    }
}
