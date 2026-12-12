package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class MusicTest {
    private fun track(n: Int, url: String = "https://soundcloud.com/a/t$n") = Track("t$n", n, "T$n", listOf("A"), url, "", 0, 100)

    @Test
    fun `library shelves in order, Spotify's top 150 last and its week left out`() {
        val json = Json.parseToJsonElement(
            """{"chart":{"checked":"2026-11-08","tracks":[{"rank":1,"slug":"x","title":"Blinding Lights","artists":["The Weeknd"],"spotifyId":"3iRwigDWGH0z3R3wFmYmBW","cover":"https://i/x"}]},
               "charts":[{"provider":"youtube","status":"stale","checked":"c","tracks":[{"id":"y","rank":1,"title":"Y","artists":[],"url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"}]},
                         {"provider":"spotify","checked":"c","tracks":[{"id":"w","rank":1,"title":"W","artists":["A"],"url":"https://open.spotify.com/track/3iRwigDWGH0z3R3wFmYmBW"}]},
                         {"provider":"evil","tracks":[{"title":"Z"}]}],
               "collections":{"popular":{"checked":"c","tracks":[{"id":"s","rank":1,"title":"S","artists":["A"],"url":"https://soundcloud.com/a/b","duration":180}]},
                              "trending":{"checked":"c","tracks":[]}}}""",
        ) as JsonObject
        val shelves = MusicLibrary.parse(json)
        assertEquals(listOf("chart-youtube", "popular", "alltime"), shelves.map { it.key })
        assertEquals("https://open.spotify.com/track/3iRwigDWGH0z3R3wFmYmBW", shelves[2].tracks[0].url)
        assertEquals("spotify", shelves[2].tracks[0].kind)
        assertTrue(shelves[0].stale)
        assertEquals(180, shelves[1].tracks[0].durationSeconds)
    }

    @Test
    fun `unplayable tracks are left out of the queue`() {
        val q = TuneQueue()
        val list = listOf(track(1), track(2, "https://music.apple.com/x"), track(3))
        assertEquals("t3", q.playList(list, 2, shuffled = false)?.id)
        assertEquals(2, q.tracks.size)
    }

    @Test
    fun `next, previous and repeat`() {
        val q = TuneQueue()
        q.playList(listOf(track(1), track(2), track(3)), 0, false)
        assertEquals("t2", q.next()?.id)
        assertEquals("t3", q.next()?.id)
        assertNull(q.next(), "off: the queue ends")
        assertNull(q.finished())
        q.cycleRepeat() // all
        assertEquals("t1", q.finished()?.id)
        q.cycleRepeat() // one
        assertEquals("t1", q.finished()?.id, "one repeats the track")
        assertEquals("t2", q.next()?.id, "next treats one as all")
        assertNull(q.previous(10.0), "past 4 s previous restarts")
        assertEquals("t1", q.previous(1.0)?.id)
        q.cycleRepeat()
        assertEquals(Repeat.Off, q.repeat)
    }

    @Test
    fun `shuffle keeps the current track first`() {
        val q = TuneQueue()
        q.playList((1..10).map { track(it) }, 4, false)
        q.setShuffle(true, Random(7))
        assertEquals("t5", q.current?.id)
        assertEquals(0, q.index)
        assertEquals((1..10).map { "t$it" }.toSet(), q.tracks.map { it.id }.toSet())
    }

    @Test
    fun `play next and add`() {
        val q = TuneQueue()
        q.playList(listOf(track(1), track(2)), 0, false)
        q.playNext(track(9))
        assertEquals(listOf("t1", "t9", "t2"), q.tracks.map { it.id })
        q.add(track(8))
        assertEquals("t8", q.tracks.last().id)
    }

    @Test
    fun following() {
        assertEquals(-1, TuneQueue.following(2, 3, Repeat.Off, true))
        assertEquals(0, TuneQueue.following(0, 3, Repeat.Off, false))
        assertEquals(2, TuneQueue.following(0, 3, Repeat.All, false))
        assertEquals(-1, TuneQueue.following(0, 0, Repeat.All, true))
    }
}
