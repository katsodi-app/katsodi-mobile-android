package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Controlling a presenter's shared browser (spec §8.7; website
 * src/lib/cobrowse.ts, desktop ScreenController): the same LiveKit data
 * channel and messages. The presenter applies input only from people on its
 * access list; this side only shows whether it was granted.
 */
object Cobrowse {
    const val TOPIC = "katsodi-cobrowse"
    const val MAX_BYTES = 4096
    const val MAX_PER_SECOND = 80

    /**
     * Whether a control message from [sender] grants [me] control: null when
     * it is not a valid control message from the presenter.
     */
    fun grantsControl(data: JsonElement?, sender: String, presenter: String, me: String): Boolean? {
        if (!sender.equals(presenter, ignoreCase = true)) return null
        val obj = data as? JsonObject ?: return null
        if ((obj["t"] as? JsonPrimitive)?.content != "control") return null
        val all = (obj["all"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return null
        val ids = obj["ids"] as? JsonArray ?: return null
        if (ids.size > 200) return null
        val list = ids.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { s -> s.length <= 64 } ?: return null }
        return all || list.any { it.equals(me, ignoreCase = true) }
    }

    /**
     * A touch point as a fraction of the picture shown "contained" in a box
     * of [boxWidth]×[boxHeight]; outside the picture: null.
     */
    fun pictureFraction(boxWidth: Float, boxHeight: Float, pictureWidth: Int, pictureHeight: Int, x: Float, y: Float): Pair<Double, Double>? {
        if (boxWidth <= 0 || boxHeight <= 0) return null
        val ratio = if (pictureWidth > 0 && pictureHeight > 0) pictureWidth.toFloat() / pictureHeight else boxWidth / boxHeight
        var width = boxWidth
        var height = boxWidth / ratio
        if (height > boxHeight) {
            height = boxHeight
            width = boxHeight * ratio
        }
        val fx = (x - (boxWidth - width) / 2) / width
        val fy = (y - (boxHeight - height) / 2) / height
        if (fx < 0 || fx > 1 || fy < 0 || fy > 1) return null
        return fx.toDouble() to fy.toDouble()
    }

    sealed interface Input {
        /** Pointer moves may be lost; everything else is sent reliably. */
        val lossy: Boolean get() = false

        data class Mouse(
            val action: String,
            val x: Double,
            val y: Double,
            val button: String = "none",
            val clicks: Int? = null,
            val dx: Double? = null,
            val dy: Double? = null,
        ) : Input {
            override val lossy: Boolean get() = action == "move"
        }

        data class Key(val action: String, val key: String, val code: String, val vk: Int, val modifiers: Int, val text: String? = null) : Input

        data class Text(val text: String) : Input
    }

    /** A tap: press and release of the left button at one point. */
    fun click(x: Double, y: Double): List<Input> = listOf(
        Input.Mouse("down", x, y, "left", clicks = 1),
        Input.Mouse("up", x, y, "left", clicks = 1),
    )

    fun wheel(x: Double, y: Double, dx: Double, dy: Double): Input = Input.Mouse("wheel", x, y, dx = dx, dy = dy)

    /** The special keys of the soft keyboard, by the website's key names and Windows virtual-key codes. */
    val SPECIAL = mapOf(
        "Enter" to 13, "Backspace" to 8, "Tab" to 9, "Escape" to 27, "Delete" to 46,
        "ArrowLeft" to 37, "ArrowUp" to 38, "ArrowRight" to 39, "ArrowDown" to 40,
        "Home" to 36, "End" to 35, "PageUp" to 33, "PageDown" to 34,
    )

    /** Ctrl+letter only for select all, undo and redo (word moves are Ctrl+arrows). */
    private val CTRL_LETTERS = setOf('a', 'z', 'y')

    /**
     * A key press and release as shared-browser input: special keys (Ctrl
     * allowed for word moves), Ctrl+A/Z/Y. Alt and Meta are never passed;
     * anything else: empty.
     */
    fun key(name: String, ctrl: Boolean = false, shift: Boolean = false): List<Input> {
        val modifiers = (if (ctrl) 2 else 0) or (if (shift) 8 else 0)
        SPECIAL[name]?.let { vk ->
            return listOf(
                Input.Key("down", name, name, vk, modifiers, if (name == "Enter") "\r" else ""),
                Input.Key("up", name, name, vk, modifiers, ""),
            )
        }
        val letter = name.singleOrNull()?.lowercaseChar()
        if (ctrl && letter != null && letter in CTRL_LETTERS) {
            val code = "Key" + letter.uppercaseChar()
            return listOf(
                Input.Key("down", letter.toString(), code, letter.uppercaseChar().code, modifiers),
                Input.Key("up", letter.toString(), code, letter.uppercaseChar().code, modifiers),
            )
        }
        return emptyList()
    }

    /** Typed text as `insertText` messages, each well under the 4 KiB limit; control characters dropped. */
    fun text(value: String): List<Input> =
        value.filter { it >= ' ' }.chunked(500).filter { it.isNotEmpty() }.map { Input.Text(it) }

    /** The bytes sent on the channel for one input, null when over the size limit. */
    fun encode(input: Input): ByteArray? {
        val json = buildJsonObject {
            put("t", "input")
            when (input) {
                is Input.Mouse -> {
                    put("type", "mouse"); put("action", input.action); put("x", input.x); put("y", input.y); put("button", input.button)
                    input.clicks?.let { put("clicks", it) }
                    input.dx?.let { put("dx", it) }
                    input.dy?.let { put("dy", it) }
                }
                is Input.Key -> {
                    put("type", "key"); put("action", input.action); put("key", input.key); put("code", input.code)
                    put("vk", input.vk); put("modifiers", input.modifiers)
                    input.text?.let { put("text", it) }
                }
                is Input.Text -> {
                    put("type", "text"); put("text", input.text)
                }
            }
        }
        return json.toString().toByteArray(Charsets.UTF_8).takeIf { it.size <= MAX_BYTES }
    }

    /** At most [MAX_PER_SECOND] messages in any second; lossy moves are dropped first. */
    class RateLimit(private val max: Int = MAX_PER_SECOND) {
        private val sent = ArrayDeque<Long>()

        fun allow(now: Long): Boolean {
            while (sent.isNotEmpty() && now - sent.first() >= 1000) sent.removeFirst()
            if (sent.size >= max) return false
            sent.addLast(now)
            return true
        }
    }
}
