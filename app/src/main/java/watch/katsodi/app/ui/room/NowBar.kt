package watch.katsodi.app.ui.room

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.media.PlayerHost
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled
import kotlin.math.roundToInt

/**
 * The floating room bar while you are in a room on another screen (desktop
 * NowBar): the room, what is on, Live with the people count, play/pause,
 * back to the room, leave (confirmed).
 */
@Composable
fun NowBar(
    session: RoomSession,
    onReturn: () -> Unit,
    onLeft: () -> Unit,
    modifier: Modifier = Modifier,
    audioHost: PlayerHost? = null,
) {
    val c = K.colors
    val s = K.strings
    val scope = rememberCoroutineScope()
    val snapshot by session.snapshot.collectAsStateWithLifecycle()
    val ui by session.playback.ui.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val snap = snapshot?.takeIf { it.joined } ?: return
    val fandom = LocalBundled.current.fandom(snap.room.fandomId)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .background(c.railFill, Shapes.card)
            .clickable(role = Role.Button, onClickLabel = s["nowReturn"], onClick = onReturn).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // A music room playing off its screen: the player stays attached, hidden under the picture.
            if (audioHost != null) PlayerSurface(audioHost, Modifier.size(1.dp))
            Poster(fandom, Modifier.size(44.dp), Shapes.small)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(snap.room.name, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (snap.members.isNotEmpty()) {
                    Box(Modifier.size(6.dp).background(c.live, CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text(s["roomLive"] + " · ", color = c.text, style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    ui.details?.title ?: if (ui.plan == null) s["nowNothing"] else s["nowInRoom"],
                    color = c.muted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (ui.plan != null) {
            // Hosts steer the room; members toggle only their own player.
            KIconButton(
                KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                s[if (ui.playing) "playerPause" else "playerPlay"],
                session.playback::toggle,
            )
        }
        KIconButton(KIcons.get("leave"), s["nowLeave"], { confirm = true }, tint = c.muted)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = c.surfaceElevated,
            shape = Shapes.modal,
            title = { Text(s["modConfirmTitle"], color = c.text) },
            text = { Text(s["modConfirmLeave"], color = c.muted) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch { if (session.leave()) onLeft() }
                }) { Text(s["modConfirm"], color = c.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(s["modCancel"], color = c.muted) } },
        )
    }
}

/** Picture-in-Picture outside the room screen: only the room's player. */
@Composable
fun PipPlayer(session: RoomSession, host: PlayerHost) {
    androidx.lifecycle.compose.LifecycleStartEffect(session) {
        session.setMiniVisible(true)
        onStopOrDispose { session.setMiniVisible(false) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) { PlayerSurface(host, Modifier.fillMaxSize()) }
}

/**
 * The mini player of a video room: the same WebView as the stage, in a
 * draggable 16:9 card that snaps to the nearest corner; a placeholder while
 * dragging (as on desktop); tap returns to the room; it can be hidden until
 * the next room change.
 */
@Composable
fun MiniPlayer(session: RoomSession, host: PlayerHost, onReturn: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val snapshot by session.snapshot.collectAsStateWithLifecycle()
    val ui by session.playback.ui.collectAsStateWithLifecycle()
    val dismissed by session.miniDismissed.collectAsStateWithLifecycle()
    val video = snapshot?.let { it.joined && it.room.format == RoomFormat.Video } == true
    if (!video || ui.plan == null || dismissed) return
    // Shown while the app is started (also in Picture-in-Picture); stopped: the player pauses.
    androidx.lifecycle.compose.LifecycleStartEffect(session) {
        session.setMiniVisible(true)
        onStopOrDispose { session.setMiniVisible(false) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        val cardWidth = if (maxWidth < 600.dp) 200.dp else 300.dp
        val cardHeight = cardWidth * 9f / 16f
        val maxX = with(density) { (maxWidth - cardWidth).toPx() }
        val maxY = with(density) { (maxHeight - cardHeight).toPx() }
        val position = remember { Animatable(Offset(maxX, maxY), Offset.VectorConverter) }
        var dragging by remember { mutableStateOf(false) }
        Box(
            Modifier
                .offset { IntOffset(position.value.x.roundToInt(), position.value.y.roundToInt()) }
                .size(cardWidth, cardHeight)
                .clip(Shapes.card)
                .background(Color.Black)
                .border(1.dp, c.line, Shapes.card)
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            // Snap to the nearest corner.
                            val target = Offset(
                                if (position.value.x < maxX / 2) 0f else maxX,
                                if (position.value.y < maxY / 2) 0f else maxY,
                            )
                            scope.launch { position.animateTo(target, tween(240)) }
                        },
                        onDragCancel = { dragging = false },
                    ) { change, amount ->
                        change.consume()
                        scope.launch {
                            position.snapTo(
                                Offset(
                                    (position.value.x + amount.x).coerceIn(0f, maxX),
                                    (position.value.y + amount.y).coerceIn(0f, maxY),
                                ),
                            )
                        }
                    }
                },
        ) {
            // The player stays attached while dragging (detaching it pauses the video, and a
            // host's pause would reach the whole room); the placeholder only covers it.
            PlayerSurface(host, Modifier.fillMaxSize())
            if (dragging) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Text(
                        ui.details?.title ?: snapshot?.room?.name.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        modifier = Modifier.align(Alignment.Center).padding(8.dp),
                    )
                }
            } else {
                // Taps go to the room, not to the provider's controls.
                Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = s["nowReturn"], onClick = onReturn))
            }
            KIconButton(
                KIcons.get("close"),
                s["miniClose"],
                session::dismissMini,
                Modifier.align(Alignment.TopEnd),
                tint = Color.White,
                fill = Color.Black.copy(alpha = 0.5f),
            )
        }
    }
}
