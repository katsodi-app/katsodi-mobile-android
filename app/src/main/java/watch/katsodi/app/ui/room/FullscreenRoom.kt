package watch.katsodi.app.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import watch.katsodi.app.domain.MessageKind
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.components.Shapes

/** Width limits of the fullscreen chat panel, in dp. */
private const val PANEL_MIN = 220f
private const val PANEL_MAX = 480f

/** How long a message stays over the video when the chat panel is closed. */
private const val OVERLAY_MILLIS = 12_000L
private const val OVERLAY_LINES = 6

/**
 * A video room in full screen: the player with the chat beside it, which
 * opens, closes and is resized by dragging its edge; while it is closed,
 * new messages appear over the video for a few seconds (and can be hidden).
 */
@Composable
fun FullscreenRoom(
    snapshot: RoomSnapshot,
    ui: RoomUi,
    vm: RoomViewModel,
    chatScale: Int,
    onChatScale: (Int) -> Unit,
    onProfile: (String) -> Unit,
    onFullscreen: (Boolean) -> Unit,
    /** The shared screen or browser being watched, instead of the player. */
    demo: Boolean = false,
) {
    val c = K.colors
    val s = K.strings
    var chatOpen by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(true) }
    var width by rememberSaveable { mutableFloatStateOf(300f) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Row(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (demo) {
                DemoStage(snapshot, vm, ui.busy, fullscreen = true, onFullscreen = onFullscreen)
            } else {
                PlayerStage(snapshot, vm, fullscreen = true, onFullscreen = onFullscreen)
            }
            if (!chatOpen && overlay) {
                ChatOverlay(snapshot, ui, Modifier.align(Alignment.TopStart).padding(16.dp).widthIn(max = 360.dp))
            }
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!chatOpen) {
                    KIconButton(
                        KIcons.get("text"),
                        s[if (overlay) "androidChatOverlayHide" else "androidChatOverlayShow"],
                        { overlay = !overlay },
                        tint = if (overlay) Color.White else Color.White.copy(alpha = 0.55f),
                        fill = Color.Black.copy(alpha = 0.5f),
                    )
                }
                KIconButton(
                    KIcons.get(if (chatOpen) "close" else "chat"),
                    s[if (chatOpen) "androidChatClose" else "androidChatOpen"],
                    { chatOpen = !chatOpen },
                    tint = Color.White,
                    fill = Color.Black.copy(alpha = 0.5f),
                )
            }
        }
        if (chatOpen) {
            // The panel's edge: drag left to widen, right to narrow.
            Box(
                Modifier.fillMaxHeight().width(16.dp).background(c.surface)
                    .semantics { contentDescription = s["androidChatResize"] }
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state = rememberDraggableState { delta -> width = (width - delta / density).coerceIn(PANEL_MIN, PANEL_MAX) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(4.dp).height(40.dp).background(c.line, Shapes.tiny))
            }
            Box(
                Modifier.width(width.dp).fillMaxHeight().background(c.surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                    .imePadding(),
            ) {
                ChatPanel(snapshot, ui, vm, chatScale, onChatScale, onProfile, compact = true)
            }
        }
    }
}

/** The latest messages over the video, each fading out after a few seconds (Twitch-style). */
@Composable
private fun ChatOverlay(snapshot: RoomSnapshot, ui: RoomUi, modifier: Modifier) {
    // Always over video, so the colours are fixed rather than the palette's.
    val s = K.strings
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(500)
        }
    }
    // Messages already there when full screen opened stay in the panel only.
    val since = remember { mutableLongStateOf(System.currentTimeMillis() - OVERLAY_MILLIS / 2) }.longValue
    val names = remember(snapshot.profiles, snapshot.bots) {
        snapshot.bots.associate { it.id to it.displayName } + snapshot.profiles.associate { it.id to it.displayName }
    }
    val recent = ui.messages
        .filter { it.createdAt.toEpochMilli() >= since && now - it.createdAt.toEpochMilli() < OVERLAY_MILLIS }
        .takeLast(OVERLAY_LINES)
    Column(modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        recent.forEach { m ->
            val age = now - m.createdAt.toEpochMilli()
            val fade = ((OVERLAY_MILLIS - age) / 1500f).coerceIn(0f, 1f)
            val body = when (m.kind) {
                MessageKind.Text -> spoilerFree(m.body)
                MessageKind.Sticker -> s["androidChatSticker"]
                MessageKind.Image -> s["androidChatPicture"]
            }
            val name = names[m.senderId] ?: "…"
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = authorColor(m.senderId, dark = true), fontWeight = FontWeight.SemiBold)) { append(name) }
                    append(": ")
                    append(body)
                },
                color = Color.White,
                maxLines = 3,
                style = TextStyle(fontSize = 15.sp, shadow = Shadow(Color.Black, blurRadius = 6f)),
                modifier = Modifier.alpha(fade).background(Color.Black.copy(alpha = 0.35f), Shapes.tiny).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/** ||Spoilers|| stay hidden over the video (they can be revealed in the chat panel). */
internal fun spoilerFree(text: String): String =
    text.replace(Regex("\\|\\|(.+?)\\|\\|")) { "▒".repeat(it.groupValues[1].length.coerceIn(SPOILER_MIN, SPOILER_MAX)) }

/** A hidden spoiler shows as a bar of this many blocks, whatever its length. */
private const val SPOILER_MIN = 3
private const val SPOILER_MAX = 12
