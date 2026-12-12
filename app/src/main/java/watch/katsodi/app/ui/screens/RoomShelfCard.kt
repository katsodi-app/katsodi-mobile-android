package watch.katsodi.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.shell.AmbientArt
import watch.katsodi.app.ui.shell.KatsodiMark
import watch.katsodi.app.ui.shell.rememberArtTone
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled
import watch.katsodi.app.ui.theme.displayStyle
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What a room plays, as its card shows it: a picture and a title. */
data class Peek(val picture: String?, val title: String?)

/**
 * The picture and title of what a room plays, from the provider's public
 * oEmbed (YouTube, SoundCloud, Spotify: no key, only the link is sent, as
 * playing it would). Kept in memory for an hour, then asked again, so a
 * music room's card follows the track that plays.
 */
object Peeks {
    private const val HOUR_MS = 3_600_000L
    private const val TITLE_MAX = 200
    private const val TIMEOUT_MS = 6000
    private const val BUFFER_SIZE = 8192
    private const val MAX_BYTES = 64 * 1024
    private val cache = HashMap<String, Pair<Long, Peek>>()

    fun youtubeId(url: String): String? =
        Regex("""^https://(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
            .find(url)?.groupValues?.get(1)

    /** The picture known without a request (YouTube's thumbnail). */
    fun quick(url: String): Peek = Peek(youtubeId(url)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }, null)

    fun cachedHead(roomId: String): Peek? = cached("room:$roomId")

    fun keepHead(roomId: String, peek: Peek) = synchronized(cache) { cache["room:$roomId"] = System.currentTimeMillis() to peek }

    fun cached(url: String): Peek? = synchronized(cache) {
        cache[url]?.takeIf { System.currentTimeMillis() - it.first < HOUR_MS }?.second
    }

    suspend fun load(url: String): Peek {
        cached(url)?.let { return it }
        val endpoint = when {
            youtubeId(url) != null -> "https://www.youtube.com/oembed?format=json&url="
            url.startsWith("https://soundcloud.com/") -> "https://soundcloud.com/oembed?format=json&url="
            url.startsWith("https://open.spotify.com/") -> "https://open.spotify.com/oembed?url="
            else -> null
        }
        val found = endpoint?.let { fetch(it + URLEncoder.encode(url, "UTF-8")) }
        val peek = Peek(found?.optString("thumbnail_url")?.takeIf { it.startsWith("https://") } ?: quick(url).picture,
            found?.optString("title")?.takeIf { it.isNotBlank() }?.take(TITLE_MAX))
        synchronized(cache) { cache[url] = System.currentTimeMillis() to peek }
        return peek
    }

    private suspend fun fetch(address: String): JSONObject? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val text = connection.inputStream.use { input ->
                    val bytes = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (bytes.size() < MAX_BYTES) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        bytes.write(buffer, 0, read)
                    }
                    bytes.toString(Charsets.UTF_8.name())
                }
                JSONObject(text)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}

/**
 * A room as the desktop shows it (RoomCard.qml): its name in Oswald capitals
 * top left, what plays on the right (a music room: the current track), and a
 * record that turns slowly bottom left with the fandom's poster as its label,
 * or the music mark for a music room and the Katsodi mark for a video room.
 * Beside the record, the title of what plays and how long the room is open.
 * Its colours come from the preview (top) and the poster (bottom).
 */
@Composable
fun RoomShelfCard(
    room: RoomRecord,
    people: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    head: (suspend (String) -> Peek?)? = null,
) {
    val c = K.colors
    val s = K.strings
    val fandom = LocalBundled.current.fandom(room.fandomId)
    val music = room.format == RoomFormat.Music
    var peek by remember(room.url) { mutableStateOf(Peeks.cached(room.url) ?: Peeks.quick(room.url)) }
    LaunchedEffect(room.url) {
        when {
            room.url.isNotBlank() -> peek = Peeks.load(room.url)
            // A music room without a current link: its first track, asked again after an hour.
            music && head != null -> Peeks.cachedHead(room.id)?.let { peek = it } ?: head(room.id)?.let { peek = it; Peeks.keepHead(room.id, it) }
        }
    }
    val poster = fandom?.posterFile?.let(watch.katsodi.app.data.bundled.BundledAssets::posterUri)
    AmbientArt(peek.picture ?: poster)
    val fallback = roomTones(room.art)
    val topTone by animateColorAsState(rememberArtTone(peek.picture ?: poster) ?: fallback.first, tween(K.motion.slow * 2), label = "top")
    val bottomTone by animateColorAsState(rememberArtTone(poster) ?: fallback.second, tween(K.motion.slow * 2), label = "bottom")
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.width(300.dp).height(184.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(darken(topTone, 1.25f), darken(bottomTone, 2.6f))))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        // The name and what the room is about, top left.
        Column(Modifier.padding(start = 16.dp, top = 14.dp).width(128.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                room.name.ifBlank { "Katsodi" }.uppercase(),
                color = Color.White,
                style = displayStyle(phone = true).copy(fontSize = 22.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                fandom?.name ?: s[if (music) "roomMusic" else "roomVideo"],
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // What plays, right: the preview (a track's cover in a music room).
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 14.dp).width(136.dp).aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            val picture = peek.picture
            if (picture != null) {
                AsyncImage(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                if (fandom != null) Poster(fandom, Modifier.fillMaxSize().graphicsLayer { alpha = 0.85f }, RoundedCornerShape(12.dp))
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                Icon(KIcons.get(if (music) "music" else "video"), null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(26.dp))
            }
            Box(
                Modifier.align(Alignment.TopStart).padding(7.dp).size(24.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KIcons.get(if (music) "music" else "video"), null, tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }
        // The record and, beside it, what plays and how long the room is open.
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 14.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Record(music = music, poster = fandom, spinning = true, modifier = Modifier.size(70.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                peek.title?.let {
                    Text(
                        (if (music) "♪ " else "") + it,
                        color = Color.White.copy(alpha = 0.92f),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (people > 0) {
                        watch.katsodi.app.ui.components.LiveDot(c.live)
                        Text(
                            s.format("roomInside", "count" to people.toString()),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    } else {
                        Icon(KIcons.get("clock"), null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(13.dp))
                        Text(roomAge(s, room.createdAt), color = Color.White.copy(alpha = 0.66f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * A vinyl record with grooves, turning slowly (one turn in 20 s; still with
 * reduced motion). Its label: the fandom's poster, else the music mark on a
 * music room's record and the Katsodi mark on a video room's.
 */
@Composable
fun Record(music: Boolean, poster: watch.katsodi.app.data.bundled.Fandom?, spinning: Boolean, modifier: Modifier = Modifier) {
    val still = K.motion.still
    val turn = if (spinning && !still) {
        val clock = rememberInfiniteTransition(label = "record")
        clock.animateFloat(0f, 360f, infiniteRepeatable(tween(20_000, easing = LinearEasing)), label = "turn").value
    } else {
        0f
    }
    Box(modifier.graphicsLayer { rotationZ = turn }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(Color(0xFF121212), r)
            drawCircle(Color.White.copy(alpha = 0.12f), r, style = Stroke(1.dp.toPx()))
            repeat(4) { i -> drawCircle(Color.White.copy(alpha = 0.06f + i * 0.015f), r * (0.9f - i * 0.09f), style = Stroke(1.dp.toPx())) }
            drawCircle(
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.1f), Color.Transparent), start = Offset.Zero, end = Offset(0f, r)),
                r,
            )
        }
        val label = Modifier.fillMaxSize(0.56f).clip(CircleShape)
        when {
            poster?.posterFile != null -> Poster(poster, label, RoundedCornerShape(50))
            music -> Box(label.background(Color(0xFFD8F18C)), contentAlignment = Alignment.Center) {
                Icon(KIcons.get("music", KIcons.Weight.Fill), null, tint = Color(0xFF11150E), modifier = Modifier.fillMaxSize(0.55f))
            }
            else -> Box(label.background(Color(0xFF1B1E16)), contentAlignment = Alignment.Center) {
                KatsodiMark(Modifier.fillMaxSize(0.72f))
            }
        }
        // The spindle hole.
        Box(Modifier.size(5.dp).background(Color(0xFF0B0B0B), CircleShape).border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape))
    }
}

/** The room's lights when no picture gives a colour (desktop RoomCard tones). */
@Composable
private fun roomTones(art: String): Pair<Color, Color> {
    val c = K.colors
    return when (art) {
        "wave" -> c.info to c.success
        "moon" -> c.warning to c.accent
        "sun" -> c.danger to c.warning
        else -> c.accent to c.info
    }
}

private fun darken(color: Color, factor: Float) = Color(color.red / factor, color.green / factor, color.blue / factor, 1f)
