package watch.katsodi.app.data.bundled

/**
 * Emoji in text, for drawing them with the Apple artwork the website ships
 * (web/public/emoji/apple, bundled as assets/emoji). Images are named by code
 * points in hex joined by "-", without U+FE0F.
 */
object EmojiSplit {
    private const val VARIATION_SELECTOR = 0xFE0F

    /** A plain run ([key] null) or one emoji with an image. */
    data class Part(val text: String, val key: String? = null)

    fun keyOf(emoji: String): String =
        emoji.codePoints().toArray().filter { it != VARIATION_SELECTOR }.joinToString("-") { Integer.toHexString(it) }

    /**
     * Lone symbols drawn as emoji without U+FE0F (Unicode Emoji_Presentation in
     * the Basic Multilingual Plane). Others, like © or ↔, stay text unless the
     * text asks for the emoji form with U+FE0F.
     */
    private fun presentsAsEmoji(c: Int): Boolean = c >= SUPPLEMENTARY_SYMBOLS || PRESENTATION.any { c in it }

    /** From U+1F000 on, emoji have emoji presentation by default. */
    private const val SUPPLEMENTARY_SYMBOLS = 0x1F000

    private const val HEX = 16

    /** Emoji_Presentation code points and ranges below U+1F000, in hex. */
    private const val PRESENTATION_SPANS =
        "231A-231B 23E9-23EC 23F0 23F3 25FD-25FE 2614-2615 2648-2653 267F 2693 26A1 26AA-26AB " +
            "26BD-26BE 26C4-26C5 26CE 26D4 26EA 26F2-26F3 26F5 26FA 26FD 2705 270A-270B 2728 274C 274E " +
            "2753-2755 2757 2795-2797 27B0 27BF 2B1B-2B1C 2B50 2B55"

    private val PRESENTATION: List<IntRange> = PRESENTATION_SPANS.split(' ').map { span ->
        val ends = span.split('-').map { it.toInt(HEX) }
        ends.first()..ends.last()
    }

    /** [text] cut into plain runs and emoji that have an image in [keys], in order. */
    fun split(text: String, keys: Set<String>): List<Part> {
        if (keys.isEmpty() || text.isEmpty()) return listOf(Part(text))
        val longest = keys.maxOf { key -> key.count { it == '-' } + 1 }
        val points = text.codePoints().toArray()
        val parts = mutableListOf<Part>()
        val plain = StringBuilder()
        var i = 0
        while (i < points.size) {
            val match = match(points, i, keys, longest)
            if (match == null) {
                plain.appendCodePoint(points[i++])
                continue
            }
            if (plain.isNotEmpty()) parts += Part(plain.toString()).also { plain.clear() }
            parts += Part(String(points, i, match.end - i), match.key)
            i = match.end
        }
        if (plain.isNotEmpty() || parts.isEmpty()) parts += Part(plain.toString())
        return parts
    }

    private class Match(val end: Int, val key: String)

    /** The longest sequence from [start] that has an image, a trailing selector included. */
    private fun match(points: IntArray, start: Int, keys: Set<String>, longest: Int): Match? {
        if (points[start] == VARIATION_SELECTOR) return null
        var found: Match? = null
        val key = StringBuilder()
        var length = 0
        var selector = false
        var j = start
        while (j < points.size && length <= longest) {
            if (points[j] == VARIATION_SELECTOR) {
                selector = true
            } else {
                if (key.isNotEmpty()) key.append('-')
                key.append(Integer.toHexString(points[j]))
                length++
            }
            val candidate = key.toString()
            val emoji = length > 1 || selector || presentsAsEmoji(points[start])
            if (emoji && candidate in keys) found = Match(j + 1, candidate)
            j++
        }
        val end = found?.end ?: return null
        val withSelector = end < points.size && points[end] == VARIATION_SELECTOR
        return if (withSelector) Match(end + 1, found.key) else found
    }
}
