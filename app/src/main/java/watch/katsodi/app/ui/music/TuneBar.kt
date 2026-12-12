package watch.katsodi.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.Repeat
import watch.katsodi.app.media.TunePlayer
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.theme.K

/** The personal player's bar above the navigation (desktop MusicBar). */
@Composable
fun TuneBar(tune: TunePlayer, onOpen: () -> Unit, modifier: Modifier = Modifier, audioHost: watch.katsodi.app.media.PlayerHost? = null) {
    val c = K.colors
    val s = K.strings
    val ui by tune.ui.collectAsStateWithLifecycle()
    val track = ui.track ?: return
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .background(c.railFill, Shapes.card)
            .clickable(role = Role.Button, onClickLabel = s["tuneOpen"], onClick = onOpen).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            // The personal player stays attached, hidden under the cover.
            if (audioHost != null) watch.katsodi.app.ui.room.PlayerSurface(audioHost, Modifier.size(1.dp))
            Cover(track.cover, Modifier.size(44.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                ui.errorKey?.let { s[it] } ?: track.artist,
                color = if (ui.errorKey != null) c.warning else c.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        KIconButton(
            KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
            s[if (ui.playing) "tunePause" else "tunePlay"],
            tune::toggle,
        )
        KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["tuneNext"], tune::next)
    }
}

/**
 * The full player (desktop NowPlaying): the cover's colours flowing behind,
 * the cover or its lyrics, seek, transport, up next and stop.
 */
@Composable
fun NowPlayingSheet(tune: TunePlayer, loadLyrics: suspend (String, String, Int) -> watch.katsodi.app.domain.Lyrics?, onDismiss: () -> Unit) {
    val s = K.strings
    val ui by tune.ui.collectAsStateWithLifecycle()
    val track = ui.track
    if (track == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val white = androidx.compose.ui.graphics.Color.White
    val dim = white.copy(alpha = 0.6f)
    FullPlayer(
        cover = track.cover,
        title = track.title,
        artist = track.artist,
        position = ui.position,
        duration = ui.duration,
        canSeek = ui.duration > 0,
        onSeek = tune::seek,
        lyricsKey = track.id,
        loadLyrics = { loadLyrics(track.title, track.artist, track.durationSeconds) },
        onDismiss = onDismiss,
        note = listOfNotNull(s["tuneSpotifyPreview"].takeIf { track.kind == "spotify" }, ui.errorKey?.let { s[it] }).joinToString(" · ").ifEmpty { null },
        transport = {
            KIconButton(KIcons.get("shuffle"), s["tuneShuffle"], { tune.setShuffle(!ui.shuffle) }, tint = if (ui.shuffle) K.colors.accent else dim)
            KIconButton(KIcons.get("previous", KIcons.Weight.Fill), s["tunePrevious"], tune::previous, tint = white)
            KIconButton(
                KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                s[if (ui.playing) "tunePause" else "tunePlay"],
                tune::toggle,
                tint = androidx.compose.ui.graphics.Color.Black,
                fill = white,
            )
            KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["tuneNext"], tune::next, tint = white)
            KIconButton(
                KIcons.get(if (ui.repeat == Repeat.One) "repeatOne" else "repeat"),
                s[
                    when (ui.repeat) {
                        Repeat.Off -> "tuneRepeatOff"
                        Repeat.All -> "tuneRepeatAll"
                        Repeat.One -> "tuneRepeatOne"
                    },
                ],
                tune::cycleRepeat,
                tint = if (ui.repeat == Repeat.Off) dim else K.colors.accent,
            )
        },
        below = {
            if (ui.upNext.isNotEmpty()) {
                // What plays next, one tap away (the first three; the queue goes on).
                ui.upNext.take(2).forEachIndexed { i, next ->
                    Row(
                        Modifier.fillMaxWidth().clip(Shapes.small).clickable(role = Role.Button) { tune.playAt(ui.index + 1 + i) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(next.cover, Modifier.size(36.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(next.title, color = white, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(next.artist, color = dim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
            }
            TextButtonLike(s["tuneStop"]) {
                tune.stop()
                onDismiss()
            }
        },
    )
}

@Composable
private fun TextButtonLike(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f),
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(Shapes.small).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
