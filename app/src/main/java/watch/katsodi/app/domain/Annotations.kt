package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Drawing over a screen share, the website's protocol (src/lib/annotations.ts,
 * desktop src/domain/Annotations): messages on the demo's data channel, topic
 * "demo". The author of a mark is the sender's LiveKit identity, never a
 * field of the message. Coordinates are 0..1 of the shared picture.
 */
object Annotations {
    const val TOPIC = "demo"
    const val MAX_MARKS = 300
    const val MAX_POINTS = 400
    val STROKE_TOOLS = listOf("pen", "highlighter", "arrow", "box")
    val STAMPS = listOf("check", "cross", "star", "question")
    val GLYPHS = mapOf("check" to "✓", "cross" to "✕", "star" to "★", "question" to "?")
    val COLORS = listOf(0xFFD4EF8B, 0xFFFF8FC7, 0xFF7CC8FF, 0xFFFFB86B, 0xFFB69CFF, 0xFF5EEAD4)

    /** One of six colours (ARGB) per author, the website's hash: h = h * 31 + UTF-16 unit, 32-bit. */
    fun authorColor(author: String): Long {
        var hash = 0
        for (ch in author) hash = hash * 31 + ch.code
        val positive = kotlin.math.abs(hash.toLong())
        return COLORS[(positive % COLORS.size).toInt()]
    }

    fun parse(json: JsonElement?): Signal? {
        val obj = json as? JsonObject ?: return null
        return when (obj.str("t")) {
            "stroke" -> Signal.Stroke(obj.id() ?: return null, obj.tool() ?: return null, points(obj["points"]) ?: return null)
            "stamp" -> Signal.Stamp(obj.id() ?: return null, obj.str("stamp")?.takeIf { it in STAMPS } ?: return null, obj.unit("x") ?: return null, obj.unit("y") ?: return null)
            "text" -> Signal.Text(obj.id() ?: return null, obj.text() ?: return null, obj.unit("x") ?: return null, obj.unit("y") ?: return null)
            "hint" -> Signal.Hint(obj.id() ?: return null, obj.unit("x") ?: return null, obj.unit("y") ?: return null)
            "pointer" -> Signal.Pointer(obj.unit("x") ?: return null, obj.unit("y") ?: return null)
            "erase" -> {
                val ids = (obj["ids"] as? JsonArray)?.takeIf { it.size in 1..50 } ?: return null
                Signal.Erase(ids.map { markId(it) ?: return null })
            }
            "clear" -> when (obj.str("scope")) {
                "mine" -> Signal.Clear(all = false)
                "all" -> Signal.Clear(all = true)
                else -> null
            }
            "snapshot" -> {
                val list = obj["marks"] as? JsonArray ?: return null
                if (list.size > MAX_MARKS) return null
                Signal.Snapshot(list.map { parseMark(it) ?: return null })
            }
            else -> null
        }
    }

    private fun parseMark(json: JsonElement): Mark? {
        val obj = json as? JsonObject ?: return null
        val id = obj.id() ?: return null
        val author = obj.str("author")?.takeIf { it.length <= 64 } ?: return null
        if (obj.str("kind") == "stroke") return Mark.Stroke(id, author, obj.tool() ?: return null, points(obj["points"]) ?: return null)
        val x = obj.unit("x") ?: return null
        val y = obj.unit("y") ?: return null
        return when (obj.str("kind")) {
            "stamp" -> Mark.Stamp(id, author, obj.str("stamp")?.takeIf { it in STAMPS } ?: return null, x, y)
            "text" -> Mark.Text(id, author, obj.text() ?: return null, x, y)
            "hint" -> Mark.Hint(id, author, x, y)
            else -> null
        }
    }

    /** The bytes sent for [signal]. */
    fun encode(signal: Signal): String = when (signal) {
        is Signal.Stroke -> buildJsonObject {
            put("t", "stroke"); put("id", signal.id); put("tool", signal.tool); put("points", pointsJson(signal.points))
        }
        is Signal.Stamp -> buildJsonObject { put("t", "stamp"); put("id", signal.id); put("stamp", signal.stamp); put("x", signal.x); put("y", signal.y) }
        is Signal.Text -> buildJsonObject { put("t", "text"); put("id", signal.id); put("text", signal.text); put("x", signal.x); put("y", signal.y) }
        is Signal.Hint -> buildJsonObject { put("t", "hint"); put("id", signal.id); put("x", signal.x); put("y", signal.y) }
        is Signal.Pointer -> buildJsonObject { put("t", "pointer"); put("x", signal.x); put("y", signal.y) }
        is Signal.Erase -> buildJsonObject { put("t", "erase"); put("ids", buildJsonArray { signal.ids.forEach { add(JsonPrimitive(it)) } }) }
        is Signal.Clear -> buildJsonObject { put("t", "clear"); put("scope", if (signal.all) "all" else "mine") }
        is Signal.Snapshot -> buildJsonObject {
            put("t", "snapshot")
            put("marks", buildJsonArray { signal.marks.forEach { add(markJson(it)) } })
        }
    }.toString()

    private fun markJson(mark: Mark): JsonObject = when (mark) {
        is Mark.Stroke -> buildJsonObject {
            put("kind", "stroke"); put("id", mark.id); put("author", mark.author); put("tool", mark.tool); put("points", pointsJson(mark.points))
        }
        is Mark.Stamp -> buildJsonObject { put("kind", "stamp"); put("id", mark.id); put("author", mark.author); put("stamp", mark.stamp); put("x", mark.x); put("y", mark.y) }
        is Mark.Text -> buildJsonObject { put("kind", "text"); put("id", mark.id); put("author", mark.author); put("text", mark.text); put("x", mark.x); put("y", mark.y) }
        is Mark.Hint -> buildJsonObject { put("kind", "hint"); put("id", mark.id); put("author", mark.author); put("x", mark.x); put("y", mark.y) }
    }

    private fun pointsJson(points: List<Pair<Double, Double>>) = buildJsonArray {
        points.forEach { (x, y) -> add(buildJsonArray { add(JsonPrimitive(x)); add(JsonPrimitive(y)) }) }
    }

    /**
     * Applies one message from [author] to the marks. Everyone changes only
     * their own marks; "clear all" and snapshots count only from hosts or the
     * presenter ([trusted]).
     */
    fun apply(marks: List<Mark>, signal: Signal, author: String, trusted: Boolean): List<Mark> = when (signal) {
        is Signal.Stroke -> {
            val existing = marks.indexOfFirst { it.id == signal.id }
            if (existing >= 0 && marks[existing].author != author) {
                marks
            } else {
                val next = Mark.Stroke(signal.id, author, signal.tool, signal.points)
                // Strokes arrive repeatedly while drawn; the newest copy replaces it.
                if (existing >= 0) marks.toMutableList().also { it[existing] = next } else (marks + next).takeLast(MAX_MARKS)
            }
        }
        is Signal.Stamp, is Signal.Text, is Signal.Hint -> {
            val id = (signal as? Signal.Stamp)?.id ?: (signal as? Signal.Text)?.id ?: (signal as Signal.Hint).id
            if (marks.any { it.id == id }) {
                marks
            } else {
                val next = when (signal) {
                    is Signal.Stamp -> Mark.Stamp(id, author, signal.stamp, signal.x, signal.y)
                    is Signal.Text -> Mark.Text(id, author, signal.text, signal.x, signal.y)
                    else -> Mark.Hint(id, author, (signal as Signal.Hint).x, signal.y)
                }
                (marks + next).takeLast(MAX_MARKS)
            }
        }
        is Signal.Erase -> marks.filterNot { it.id in signal.ids && it.author == author }
        is Signal.Clear -> if (signal.all) (if (trusted) emptyList() else marks) else marks.filterNot { it.author == author }
        is Signal.Snapshot -> if (trusted) signal.marks.takeLast(MAX_MARKS) else marks
        is Signal.Pointer -> marks
    }

    /** A new mark id: a prefix, the time and a counter (≤ 40 characters). */
    private var serial = 0
    fun newId(prefix: String, now: Long = System.currentTimeMillis()): String =
        prefix + now.toString(36) + (++serial).toString(36)

    /** A coordinate as the website rounds it: 0..1, three decimals. */
    fun round(value: Double): Double = kotlin.math.round(value.coerceIn(0.0, 1.0) * 1000) / 1000

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.id(): String? = markId(get("id"))
    private fun JsonObject.tool(): String? = str("tool")?.takeIf { it in STROKE_TOOLS }
    private fun JsonObject.text(): String? = str("text")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 80 }
    private fun JsonObject.unit(key: String): Double? = unit(this[key])
    private fun markId(json: JsonElement?): String? =
        (json as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() && it.length <= 40 }
    private fun unit(json: JsonElement?): Double? =
        (json as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it in 0.0..1.0 }
    private fun points(json: JsonElement?): List<Pair<Double, Double>>? {
        val list = json as? JsonArray ?: return null
        if (list.isEmpty() || list.size > MAX_POINTS) return null
        return list.map { point ->
            val pair = point as? JsonArray ?: return null
            if (pair.size != 2) return null
            (unit(pair[0]) ?: return null) to (unit(pair[1]) ?: return null)
        }
    }
}

sealed interface Mark {
    val id: String
    val author: String

    data class Stroke(override val id: String, override val author: String, val tool: String, val points: List<Pair<Double, Double>>) : Mark
    data class Stamp(override val id: String, override val author: String, val stamp: String, val x: Double, val y: Double) : Mark
    data class Text(override val id: String, override val author: String, val text: String, val x: Double, val y: Double) : Mark
    data class Hint(override val id: String, override val author: String, val x: Double, val y: Double) : Mark
}

sealed interface Signal {
    data class Stroke(val id: String, val tool: String, val points: List<Pair<Double, Double>>) : Signal
    data class Stamp(val id: String, val stamp: String, val x: Double, val y: Double) : Signal
    data class Text(val id: String, val text: String, val x: Double, val y: Double) : Signal
    data class Hint(val id: String, val x: Double, val y: Double) : Signal

    /** The live spotlight pointer: shown briefly, never stored. */
    data class Pointer(val x: Double, val y: Double) : Signal
    data class Erase(val ids: List<String>) : Signal
    data class Clear(val all: Boolean) : Signal

    /** Sent by the presenter to someone who just joined: the current marks. */
    data class Snapshot(val marks: List<Mark>) : Signal
}
