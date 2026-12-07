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
import androidx.compose.runtime.getValue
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

/** The full player (desktop NowPlaying): cover, seek, controls, up next, stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(tune: TunePlayer, onDismiss: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val ui by tune.ui.collectAsStateWithLifecycle()
    val track = ui.track
    var dragging by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceElevated) {
        if (track == null) {
            onDismiss()
            return@ModalBottomSheet
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Cover(track.cover, Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f))
            Text(track.title, color = c.text, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = c.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            if (track.kind == "spotify") Text(s["tuneSpotifyPreview"], color = c.faint, style = MaterialTheme.typography.bodySmall)
            ui.errorKey?.let { Text(s[it], color = c.warning, style = MaterialTheme.typography.bodySmall) }
            watch.katsodi.app.ui.components.KSlider(
                value = if (dragging) drag else ui.position.toFloat().coerceIn(0f, ui.duration.toFloat().coerceAtLeast(1f)),
                onValueChange = { dragging = true; drag = it },
                onValueChangeFinished = { dragging = false; tune.seek(drag.toDouble()) },
                valueRange = 0f..ui.duration.toFloat().coerceAtLeast(1f),
                enabled = ui.duration > 0,
            )
            Row(Modifier.fillMaxWidth()) {
                Text(duration(ui.position.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(duration(ui.duration.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KIconButton(KIcons.get("shuffle"), s["tuneShuffle"], { tune.setShuffle(!ui.shuffle) }, tint = if (ui.shuffle) c.accent else c.muted)
                KIconButton(KIcons.get("previous", KIcons.Weight.Fill), s["tunePrevious"], tune::previous)
                KIconButton(
                    KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                    s[if (ui.playing) "tunePause" else "tunePlay"],
                    tune::toggle,
                    tint = c.lightInk,
                    fill = c.light,
                )
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["tuneNext"], tune::next)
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
                    tint = if (ui.repeat == Repeat.Off) c.muted else c.accent,
                )
            }
            if (ui.upNext.isNotEmpty()) {
                SectionTitle(s["tuneUpNext"])
                ui.upNext.take(20).forEachIndexed { i, next ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { tune.playAt(ui.index + 1 + i) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(next.cover, Modifier.size(40.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(next.title, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(next.artist, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            KButton(s["tuneStop"], {
                tune.stop()
                onDismiss()
            }, kind = ButtonKind.Quiet, icon = "close")
        }
    }
}
