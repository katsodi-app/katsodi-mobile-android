package watch.katsodi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The device record behind "For you", in the website's katsodi_taste shape. */
class TasteTest {
    private val day = LocalDate.parse("2026-12-03")

    @Test
    fun `a room counts once a day and old visits fade`() {
        var t = Taste(day).add(day, roomId = "r1", fandomId = "anime-0", url = "https://www.youtube.com/watch?v=1", format = "video")
        t = t.add(day, roomId = "r1", fandomId = "anime-0")
        assertEquals(1.0 to day, t.rooms["r1"])
        assertEquals(1.0, t.fandoms["anime-0"])
        assertEquals(1.0, t.sites["youtube.com"])
        val later = t.add(day.plusDays(14), fandomId = "games-0")
        assertEquals(0.5, later.fandoms["anime-0"])
        assertEquals(0.5, later.fandoms["games-0"])
    }

    @Test
    fun `the record stays small`() {
        var t = Taste(day)
        repeat(60) { t = t.add(day, roomId = "room-$it", fandomId = "anime-$it") }
        assertEquals(24, t.rooms.size)
        assertEquals(12, t.fandoms.size)
        assertTrue(t.toJson().toString().length < 4096)
    }

    @Test
    fun `round trip, and malformed records start over`() {
        val t = Taste(day).add(day, roomId = "r1", fandomId = "cinema-2", format = "music")
        assertEquals(t, Taste.parse(t.toJson().toString()))
        assertNull(Taste.parse("{\"v\":2}"))
        assertNull(Taste.parse("not json"))
        assertNull(Taste.parse(null))
    }

    @Test
    fun `sites match the server`() {
        assertEquals("twitch.tv", Taste.siteOf("https://m.twitch.tv/x"))
        assertNull(Taste.siteOf("ftp://x"))
    }
}
