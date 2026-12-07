package watch.katsodi.app.ui.theme

import watch.katsodi.app.data.bundled.Palette
import kotlin.math.roundToInt

/**
 * The derived design tokens of desktop/qml/theme/K.qml, computed as
 * ARGB values (pure Kotlin, so they are unit-tested without Android).
 */
object TokenMath {
    fun a(argb: Long) = ((argb shr 24) and 0xFF).toInt()
    fun r(argb: Long) = ((argb shr 16) and 0xFF).toInt()
    fun g(argb: Long) = ((argb shr 8) and 0xFF).toInt()
    fun b(argb: Long) = (argb and 0xFF).toInt()

    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Long =
        (alpha.coerceIn(0, 255).toLong() shl 24) or (red.coerceIn(0, 255).toLong() shl 16) or
            (green.coerceIn(0, 255).toLong() shl 8) or blue.coerceIn(0, 255).toLong()

    /** Qt.rgba(r, g, b, alpha) with components 0..1. */
    fun rgba(red: Double, green: Double, blue: Double, alpha: Double): Long =
        argb((alpha * 255).roundToInt(), (red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt())

    /** K.mix(a, b, t): opaque linear mix. */
    fun mix(x: Long, y: Long, t: Double): Long = argb(
        255,
        (r(x) + (r(y) - r(x)) * t).roundToInt(),
        (g(x) + (g(y) - g(x)) * t).roundToInt(),
        (b(x) + (b(y) - b(x)) * t).roundToInt(),
    )

    /** Qt.alpha(c, a). */
    fun alpha(c: Long, value: Double): Long = argb((value * 255).roundToInt(), r(c), g(c), b(c))

    /** Qt.lighter(c, factor): HSV value × factor; overflow comes out of saturation. */
    fun lighter(c: Long, factor: Double): Long {
        val (h, s, v) = hsv(c)
        var value = v * factor
        var saturation = s
        if (value > 1.0) {
            saturation = (saturation - (value - 1.0)).coerceAtLeast(0.0)
            value = 1.0
        }
        return fromHsv(a(c), h, saturation, value)
    }

    /** Qt.darker(c, factor): HSV value ÷ factor. */
    fun darker(c: Long, factor: Double): Long {
        val (h, s, v) = hsv(c)
        return fromHsv(a(c), h, s, v / factor)
    }

    private fun hsv(c: Long): Triple<Double, Double, Double> {
        val rf = r(c) / 255.0
        val gf = g(c) / 255.0
        val bf = b(c) / 255.0
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val delta = max - min
        val hue = when {
            delta == 0.0 -> 0.0
            max == rf -> 60 * (((gf - bf) / delta).mod(6.0))
            max == gf -> 60 * ((bf - rf) / delta + 2)
            else -> 60 * ((rf - gf) / delta + 4)
        }
        return Triple(hue, if (max == 0.0) 0.0 else delta / max, max)
    }

    private fun fromHsv(alpha: Int, h: Double, s: Double, v: Double): Long {
        val c = v * s
        val x = c * (1 - kotlin.math.abs((h / 60).mod(2.0) - 1))
        val m = v - c
        val (r1, g1, b1) = when ((h / 60).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        return argb(alpha, ((r1 + m) * 255).roundToInt(), ((g1 + m) * 255).roundToInt(), ((b1 + m) * 255).roundToInt())
    }

    /** WCAG relative luminance contrast of two opaque colours. */
    fun contrast(x: Long, y: Long): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        fun luminance(c: Long) = 0.2126 * channel(r(c)) + 0.7152 * channel(g(c)) + 0.0722 * channel(b(c))
        val l1 = luminance(x)
        val l2 = luminance(y)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    /** Composites [top] (with alpha) over an opaque [bottom]. */
    fun over(top: Long, bottom: Long): Long {
        val t = a(top) / 255.0
        return argb(
            255,
            (r(top) * t + r(bottom) * (1 - t)).roundToInt(),
            (g(top) * t + g(bottom) * (1 - t)).roundToInt(),
            (b(top) * t + b(bottom) * (1 - t)).roundToInt(),
        )
    }

    /** All K.qml colour tokens of a palette, as ARGB. */
    fun derive(p: Palette): Map<String, Long> {
        val dark = p.dark
        val surface = p.color("surface")
        val elevated = p.color("surfaceElevated")
        val hoverC = p.color("surfaceHover")
        val background = p.color("background")
        val foreground = p.color("foreground")
        val muted = p.color("mutedForeground")
        val panel = if (dark) alpha(mix(surface, elevated, 0.25), 0.74) else rgba(1.0, 1.0, 1.0, 0.7)
        val hairline = if (dark) rgba(1.0, 1.0, 1.0, 0.07) else rgba(0.0, 0.0, 0.0, 0.07)
        val line = if (dark) rgba(1.0, 1.0, 1.0, 0.14) else rgba(0.0, 0.0, 0.0, 0.14)
        val railFill = if (dark) alpha(surface, 0.8) else rgba(1.0, 1.0, 1.0, 0.78)
        val hover = if (dark) hoverC else mix(surface, hoverC, 0.7)
        return mapOf(
            "railFill" to railFill,
            "panel" to panel,
            "raised" to if (dark) elevated else rgba(1.0, 1.0, 1.0, 0.86),
            "hover" to hover,
            "selected" to if (dark) lighter(hoverC, 1.22) else hoverC,
            "sunken" to if (dark) darker(background, 1.45) else mix(background, elevated, 0.6),
            "light" to if (dark) mix(foreground, rgba(0.902, 0.918, 0.933, 1.0), 0.6) else foreground,
            "lightInk" to if (dark) background else surface,
            "hairline" to hairline,
            "line" to line,
            "live" to 0xFFFF5464,
            "closeHover" to 0xFFE5484D,
            "scrim" to rgba(0.0, 0.0, 0.0, if (dark) 0.55 else 0.35),
            "text" to foreground,
            "muted" to muted,
            "faint" to mix(muted, background, if (dark) 0.38 else 0.3),
            "glass" to panel,
            "glassStrong" to railFill,
            "glassHover" to hover,
            "stroke" to hairline,
            "strokeStrong" to line,
            "highlight" to if (dark) rgba(1.0, 1.0, 1.0, 0.06) else rgba(1.0, 1.0, 1.0, 0.9),
        )
    }
}
