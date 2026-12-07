package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnnotationsTest {
    private fun signal(json: String) = Annotations.parse(Json.parseToJsonElement(json))

    @Test
    fun `messages are checked like the website's schema`() {
        assertEquals(Signal.Stroke("s1", "pen", listOf(0.1 to 0.2)), signal("""{"t":"stroke","id":"s1","tool":"pen","points":[[0.1,0.2]]}"""))
        assertNull(signal("""{"t":"stroke","id":"s1","tool":"laser","points":[[0.1,0.2]]}"""), "unknown tool")
        assertNull(signal("""{"t":"stroke","id":"s1","tool":"pen","points":[[1.5,0.2]]}"""), "outside the picture")
        assertNull(signal("""{"t":"stroke","id":"s1","tool":"pen","points":[]}"""), "no points")
        assertNull(signal("""{"t":"stamp","id":"m","stamp":"skull","x":0.1,"y":0.1}"""))
        assertNull(signal("""{"t":"text","id":"t","text":"   ","x":0.1,"y":0.1}"""), "blank text")
        assertNull(signal("""{"t":"text","id":"t","text":"${"a".repeat(81)}","x":0.1,"y":0.1}"""), "over 80 characters")
        assertEquals(Signal.Text("t", "hi", 0.5, 0.5), signal("""{"t":"text","id":"t","text":"  hi ","x":0.5,"y":0.5}"""))
        assertNull(signal("""{"t":"pointer","x":"0.1","y":0.1}"""), "a number as a string")
        assertNull(signal("""{"t":"clear","scope":"others"}"""))
        assertNull(signal("""{"t":"erase","ids":[]}"""))
        assertNull(signal("""{"t":"stamp","id":"${"x".repeat(41)}","stamp":"star","x":0.1,"y":0.1}"""), "id over 40")
        assertNull(signal("""{"t":"snapshot","marks":[{"kind":"stamp","id":"a","author":"u","stamp":"star","x":2,"y":0}]}"""))
        assertNull(signal("""{"t":"html","id":"x"}"""))
    }

    @Test
    fun `everyone changes only their own marks`() {
        var marks = Annotations.apply(emptyList(), Signal.Stroke("s1", "pen", listOf(0.1 to 0.1)), "ann", false)
        // Another person cannot replace or erase Ann's stroke.
        marks = Annotations.apply(marks, Signal.Stroke("s1", "pen", listOf(0.9 to 0.9)), "bob", false)
        marks = Annotations.apply(marks, Signal.Erase(listOf("s1")), "bob", false)
        marks = Annotations.apply(marks, Signal.Clear(all = false), "bob", false)
        assertEquals(listOf(Mark.Stroke("s1", "ann", "pen", listOf(0.1 to 0.1))), marks)
        // Ann's growing stroke replaces its earlier copy.
        marks = Annotations.apply(marks, Signal.Stroke("s1", "pen", listOf(0.1 to 0.1, 0.2 to 0.2)), "ann", false)
        assertEquals(2, (marks.single() as Mark.Stroke).points.size)
        // A second stamp with a used id is ignored.
        marks = Annotations.apply(marks, Signal.Stamp("m", "star", 0.5, 0.5), "bob", false)
        marks = Annotations.apply(marks, Signal.Stamp("m", "check", 0.1, 0.1), "bob", false)
        assertEquals("star", (marks[1] as Mark.Stamp).stamp)
        marks = Annotations.apply(marks, Signal.Erase(listOf("s1")), "ann", false)
        assertEquals(listOf("m"), marks.map { it.id })
    }

    @Test
    fun `clear all and snapshots only from hosts or the presenter`() {
        val marks = Annotations.apply(emptyList(), Signal.Hint("h", 0.5, 0.5), "ann", false)
        assertEquals(marks, Annotations.apply(marks, Signal.Clear(all = true), "bob", trusted = false))
        assertTrue(Annotations.apply(marks, Signal.Clear(all = true), "host", trusted = true).isEmpty())
        val snapshot = Signal.Snapshot(listOf(Mark.Text("t", "ann", "look", 0.2, 0.2)))
        assertEquals(marks, Annotations.apply(marks, snapshot, "bob", trusted = false))
        assertEquals(snapshot.marks, Annotations.apply(marks, snapshot, "host", trusted = true))
        assertEquals(marks, Annotations.apply(marks, Signal.Pointer(0.1, 0.1), "ann", false), "pointers are never stored")
    }

    @Test
    fun `at most 300 marks, the oldest dropped`() {
        var marks = emptyList<Mark>()
        repeat(305) { marks = Annotations.apply(marks, Signal.Hint("h$it", 0.5, 0.5), "ann", false) }
        assertEquals(300, marks.size)
        assertEquals("h5", marks.first().id)
    }

    @Test
    fun `encoded signals read back the same`() {
        val all = listOf(
            Signal.Stroke("s", "arrow", listOf(0.0 to 0.0, 1.0 to 0.5)),
            Signal.Stamp("m", "question", 0.25, 0.75),
            Signal.Text("t", "Привет", 0.1, 0.9),
            Signal.Hint("h", 0.3, 0.3),
            Signal.Pointer(0.4, 0.6),
            Signal.Erase(listOf("a", "b")),
            Signal.Clear(all = true),
            Signal.Snapshot(listOf(Mark.Stroke("s", "ann", "box", listOf(0.1 to 0.1, 0.2 to 0.2)), Mark.Hint("h", "bob", 0.5, 0.5))),
        )
        for (signal in all) assertEquals(signal, signal(Annotations.encode(signal)))
        val json = Json.parseToJsonElement(Annotations.encode(Signal.Stamp("m", "star", 0.5, 0.5))).jsonObject
        assertFalse(json.containsKey("author"), "the author is never a field of a message")
    }

    @Test
    fun `colours match the website's hash`() {
        // Hand-checked with the website's authorColor.
        assertEquals(0xFFD4EF8B, Annotations.authorColor(""))
        assertEquals(Annotations.COLORS[(97 % 6)], Annotations.authorColor("a"))
        val uuid = "0f8e6b77-3012-45f8-b108-7505eb32bb50"
        var hash = 0
        for (ch in uuid) hash = hash * 31 + ch.code
        assertEquals(Annotations.COLORS[(kotlin.math.abs(hash.toLong()) % 6).toInt()], Annotations.authorColor(uuid))
        assertTrue(Annotations.newId("s").length <= 40)
        assertEquals(0.123, Annotations.round(0.12345))
        assertEquals(1.0, Annotations.round(1.7))
        assertTrue(Json.parseToJsonElement(Annotations.encode(Signal.Clear(false))) is JsonObject)
    }
}
