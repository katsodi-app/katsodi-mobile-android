@file:Suppress("MatchingDeclarationName") // The adaptive background: its state, backdrop and helpers.

package watch.katsodi.app.ui.shell

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import watch.katsodi.app.ui.theme.K
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The adaptive background (desktop Backdrop + Kawarp, Settings → Background):
 * the page takes the colours of the art on screen. Every poster and room
 * card shown registers its picture ([AmbientArt]); the background moves
 * through them slowly. A screen may name its own ([ScreenAmbient]: a track's
 * cover, a fandom's poster), which always leads.
 */
@Stable
class AmbientState {
    private val counts = HashMap<String, Int>()
    /** Pictures of the cards on screen, in the order they arrived. */
    val arts = mutableStateListOf<String>()
    /** The screen's own picture (stack: the newest screen leads). */
    private val screens = mutableStateListOf<Pair<Any, String>>()
    var index by mutableIntStateOf(0)

    val screenArt: String? get() = screens.lastOrNull()?.second

    fun add(url: String) {
        val n = (counts[url] ?: 0) + 1
        counts[url] = n
        if (n == 1) arts.add(url)
    }

    fun remove(url: String) {
        val n = (counts[url] ?: return) - 1
        if (n <= 0) {
            counts.remove(url)
            arts.remove(url)
        } else {
            counts[url] = n
        }
    }

    fun setScreen(owner: Any, url: String?) {
        screens.removeAll { it.first === owner }
        if (!url.isNullOrEmpty()) screens.add(owner to url)
    }

    /** What the background shows now (null: the palette's own fields only). */
    fun current(adaptive: Boolean): String? =
        screenArt ?: if (adaptive && arts.isNotEmpty()) arts[index.mod(arts.size)] else null
}

val LocalAmbient = staticCompositionLocalOf { AmbientState() }

/** Registers a card's picture for the adaptive background while it is shown. */
@Composable
fun AmbientArt(url: String?) {
    if (url.isNullOrEmpty()) return
    val ambient = LocalAmbient.current
    DisposableEffect(url) {
        ambient.add(url)
        onDispose { ambient.remove(url) }
    }
}

/** The screen's own picture for the background (a cover, a poster) while it is shown. */
@Composable
fun ScreenAmbient(url: String?) {
    val ambient = LocalAmbient.current
    val owner = remember { Any() }
    DisposableEffect(url) {
        ambient.setScreen(owner, url)
        onDispose { ambient.setScreen(owner, null) }
    }
}

/** A picture prepared for the background: a soft colour field and its main tone. */
private class Field(val image: ImageBitmap, val tone: Color)

/**
 * The background behind every page: colour fields in the palette (or the
 * art's tone) that slowly flow into each other, with the art itself as a
 * soft, slowly turning colour field over them. Still with reduced motion,
 * in Low resource mode and while the app is in the background.
 */
@Composable
fun AmbientBackdrop(state: AmbientState, adaptive: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = K.colors
    val still = K.motion.still
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val running = !still && resumed.isAtLeast(Lifecycle.State.RESUMED)

    // The cards' pictures take turns every 14 s (as on desktop).
    LaunchedEffect(running, state.arts.size, adaptive) {
        if (!running || state.arts.size < 2 || !adaptive) return@LaunchedEffect
        while (isActive) {
            delay(14_000)
            state.index += 1
        }
    }

    val wanted = state.current(adaptive)
    // Screens without art (Settings) keep the last picture: no jump.
    var shownUrl by remember { mutableStateOf<String?>(null) }
    if (wanted != null && wanted != shownUrl) shownUrl = wanted
    val keep = wanted != null || (adaptive && shownUrl != null)

    var field by remember { mutableStateOf<Field?>(null) }
    LaunchedEffect(shownUrl) {
        val url = shownUrl ?: return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).size(64, 64).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        field = withContext(Dispatchers.Default) { prepare(result.image.toBitmap()) }
    }

    val shown = field.takeIf { keep }
    val toneA by animateColorAsState(shown?.tone ?: c.accent, tween(if (still) 0 else 3200), label = "toneA")
    val toneB by animateColorAsState(
        shown?.tone?.let { darker(it, 1.6f) } ?: c.info,
        tween(if (still) 0 else 3200),
        label = "toneB",
    )
    val third = c.foreground

    // The clock of the fields: 20 steps a second, only while visible.
    var time by remember { mutableFloatStateOf(7f) }
    LaunchedEffect(running) {
        while (running && isActive) {
            delay(50)
            time += 0.025f
        }
    }

    Box(modifier.background(c.background)) {
        // Colour fields: three soft lights drift over the background (desktop backdrop.frag).
        Box(
            Modifier.fillMaxSize().drawBehind {
                val t = time
                val w = size.width
                val h = size.height
                val r = max(w, h) * 0.42f
                val strength = if (c.dark) 0.30f else 0.20f
                fun light(color: Color, x: Float, y: Float, radius: Float, alpha: Float) {
                    drawRect(
                        Brush.radialGradient(
                            0f to color.copy(alpha = alpha),
                            0.5f to color.copy(alpha = alpha * 0.45f),
                            1f to color.copy(alpha = 0f),
                            center = Offset(x * w, y * h),
                            radius = radius,
                        ),
                    )
                }
                light(toneA, 0.78f + 0.16f * sin(t * 0.21f), 0.16f + 0.12f * cos(t * 0.17f), r, strength)
                light(toneB, 0.14f + 0.14f * cos(t * 0.13f + 1.1f), 0.82f + 0.10f * sin(t * 0.19f), r * 0.9f, strength * 0.8f)
                light(third, 0.50f + 0.28f * sin(t * 0.09f + 2.3f), 0.50f + 0.22f * cos(t * 0.12f + 0.6f), r * 1.2f, strength * 0.3f)
            },
        )
        // The art as a living field: two copies turning slowly against each other.
        Crossfade(shown, animationSpec = tween(if (still) 0 else 1800), label = "ambient") { current ->
            if (current != null) {
                val base = if (c.dark) 0.55f else 0.38f
                Box(Modifier.fillMaxSize()) {
                    Image(
                        current.image, null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val t = time
                            scaleX = 1.5f + 0.08f * sin(t * 0.23f)
                            scaleY = scaleX
                            rotationZ = 8f * sin(t * 0.11f)
                            translationX = size.width * 0.06f * cos(t * 0.17f)
                            translationY = size.height * 0.04f * sin(t * 0.13f)
                            alpha = base
                        },
                    )
                    Image(
                        current.image, null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val t = time
                            scaleX = -(1.9f + 0.1f * cos(t * 0.19f))
                            scaleY = 1.9f + 0.1f * cos(t * 0.19f)
                            rotationZ = 180f - 12f * sin(t * 0.07f + 1f)
                            translationX = -size.width * 0.08f * sin(t * 0.15f)
                            alpha = base * 0.45f
                        },
                    )
                }
            }
        }
        // Calmer towards the bottom, where lists and the bars sit (text stays readable).
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to c.background.copy(alpha = if (c.dark) 0.18f else 0.30f),
                    0.55f to c.background.copy(alpha = if (c.dark) 0.48f else 0.56f),
                    1f to c.background.copy(alpha = if (c.dark) 0.70f else 0.74f),
                ),
            ),
        )
        content()
    }
}

/**
 * A cover's tone (desktop coverTone): vivid, mid-bright pixels count most,
 * averaged and darkened to sit under light text. Plus the picture itself,
 * blurred in software to a soft field (no GPU blur needed, Android 8+).
 */
@Suppress("MagicNumber") // Pixel arithmetic ported from the desktop coverTone.
private fun prepare(source: Bitmap): Field {
    val small = Bitmap.createScaledBitmap(source, 24, 24, true)
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var weight = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until 24) for (x in 0 until 24) {
        val p = small.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        val w = 0.05 + hsv[1] * hsv[1] * (1.0 - abs(hsv[2] - 0.6))
        r += ((p shr 16) and 0xFF) / 255.0 * w
        g += ((p shr 8) and 0xFF) / 255.0 * w
        b += (p and 0xFF) / 255.0 * w
        weight += w
    }
    val avg = android.graphics.Color.rgb((r / weight * 255).toInt(), (g / weight * 255).toInt(), (b / weight * 255).toInt())
    android.graphics.Color.colorToHSV(avg, hsv)
    hsv[1] = (hsv[1] * 1.25f + 0.1f).coerceAtMost(1f)
    hsv[2] = hsv[2].coerceIn(0.32f, 0.5f)
    val tone = Color(android.graphics.Color.HSVToColor(hsv))
    return Field(blurred(small), tone)
}

/** 24 px upscaled to 72 px and box-blurred three times: a smooth colour field. */
@Suppress("MagicNumber")
private fun blurred(small: Bitmap): ImageBitmap {
    val size = 72
    val big = Bitmap.createScaledBitmap(small, size, size, true)
    val pixels = IntArray(size * size)
    big.getPixels(pixels, 0, size, 0, 0, size, size)
    repeat(3) {
        boxPass(pixels, size, horizontal = true)
        boxPass(pixels, size, horizontal = false)
    }
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, size, 0, 0, size, size)
    return out.asImageBitmap()
}

@Suppress("MagicNumber")
private fun boxPass(pixels: IntArray, size: Int, horizontal: Boolean) {
    val radius = 5
    val line = IntArray(size)
    for (row in 0 until size) {
        for (i in 0 until size) line[i] = pixels[if (horizontal) row * size + i else i * size + row]
        for (i in 0 until size) {
            var r = 0
            var g = 0
            var b = 0
            var n = 0
            for (k in -radius..radius) {
                val p = line[(i + k).coerceIn(0, size - 1)]
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                n++
            }
            pixels[if (horizontal) row * size + i else i * size + row] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
    }
}

private fun darker(color: Color, factor: Float): Color =
    Color(color.red / factor, color.green / factor, color.blue / factor, color.alpha)

/**
 * A cover as a living backdrop on its own (the full player, desktop Kawarp):
 * the picture as a soft field, two copies turning slowly against each other,
 * a new cover fading in over the old one.
 */
@Composable
fun LivingCover(url: String?, modifier: Modifier = Modifier, strength: Float = 0.9f) {
    val c = K.colors
    val still = K.motion.still
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val running = !still && resumed.isAtLeast(Lifecycle.State.RESUMED)
    var field by remember { mutableStateOf<Field?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrEmpty()) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).size(64, 64).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        field = withContext(Dispatchers.Default) { prepare(result.image.toBitmap()) }
    }
    var time by remember { mutableFloatStateOf(3f) }
    LaunchedEffect(running) {
        while (running && isActive) {
            delay(33)
            time += 0.03f
        }
    }
    Box(modifier.background(field?.tone?.let { darker(it, 1.8f) } ?: c.background)) {
        Crossfade(field, animationSpec = tween(if (still) 0 else 1400), label = "cover") { current ->
            if (current != null) {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        current.image, null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val t = time
                            scaleX = 1.4f + 0.1f * sin(t * 0.31f)
                            scaleY = scaleX
                            rotationZ = 14f * sin(t * 0.13f)
                            translationX = size.width * 0.08f * cos(t * 0.21f)
                            translationY = size.height * 0.05f * sin(t * 0.17f)
                            alpha = strength
                        },
                    )
                    Image(
                        current.image, null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            val t = time
                            scaleX = -(1.8f + 0.12f * cos(t * 0.23f))
                            scaleY = 1.8f + 0.12f * cos(t * 0.23f)
                            rotationZ = 180f - 20f * sin(t * 0.09f + 1f)
                            translationY = -size.height * 0.06f * sin(t * 0.19f)
                            alpha = strength * 0.5f
                        },
                    )
                }
            }
        }
        // Darker towards the bottom, where the controls sit.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.18f), 0.6f to Color.Black.copy(alpha = 0.32f), 1f to Color.Black.copy(alpha = 0.55f)),
            ),
        )
    }
}

private val toneCache = android.util.LruCache<String, Color>(TONE_CACHE_SIZE)
private const val TONE_CACHE_SIZE = 96

/** The main tone of a picture (desktop coverTone), once loaded; null until then or without a picture. */
@Composable
fun rememberArtTone(url: String?): Color? {
    val context = LocalContext.current
    var tone by remember(url) { mutableStateOf(url?.let(toneCache::get)) }
    LaunchedEffect(url) {
        if (url.isNullOrEmpty() || tone != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).size(32, 32).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val found = withContext(Dispatchers.Default) { prepare(result.image.toBitmap()).tone }
        toneCache.put(url, found)
        tone = found
    }
    return tone
}
