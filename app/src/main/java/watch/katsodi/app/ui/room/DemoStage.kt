package watch.katsodi.app.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.livekit.android.renderer.TextureViewRenderer
import watch.katsodi.app.domain.DemoStatus
import watch.katsodi.app.domain.Role
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.Signal
import watch.katsodi.app.media.DemoPeople
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K

/** Whether the room's demo takes the stage (live or paused, for members). */
fun RoomSnapshot.demoOnStage(): Boolean =
    joined && (demo?.status == DemoStatus.Live || demo?.status == DemoStatus.Paused)

/**
 * A waiting demo request (spec §8.6): hosts allow or decline it; its author
 * may withdraw it. Shown above the stage while the player keeps playing.
 */
@Composable
fun DemoRequest(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    val demo = snapshot.demo?.takeIf { it.status == DemoStatus.Pending && snapshot.joined } ?: return
    val name = snapshot.profiles.firstOrNull { it.id == demo.userId }?.displayName.orEmpty()
    val mine = demo.userId == snapshot.userId
    if (!mine && !snapshot.canModerate) return
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(c.raised, Shapes.card).border(1.dp, c.line, Shapes.card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (mine) s["demoPendingMine"] else s.format("demoPendingHost", "name" to name), color = c.text, style = MaterialTheme.typography.bodyMedium)
        // User content: the link is shown as plain text.
        demo.url?.let { Text(it, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (snapshot.canModerate && !mine) {
                KButton(s["demoAccept"], { vm.decideDemo(true) }, kind = ButtonKind.Accent, enabled = !busy)
                KButton(s["demoDecline"], { vm.decideDemo(false) }, kind = ButtonKind.Quiet, enabled = !busy)
            }
            if (mine) KButton(s["demoWithdraw"], vm::endDemo, kind = ButtonKind.Quiet, enabled = !busy)
        }
    }
}

/**
 * The shared screen on the stage: the video of the demo SFU room with its
 * sound switch, drawing over it (§8.6) and, for a shared browser that lets
 * this viewer control it, touch and typing (§8.7); hosts pause, resume and
 * end. A host's pause and a deafened voice call silence it.
 */
@Composable
fun DemoStage(
    snapshot: RoomSnapshot,
    vm: RoomViewModel,
    busy: Boolean,
    /** Full screen: only the picture, with its sound and a way back. */
    fullscreen: Boolean = false,
    onFullscreen: (Boolean) -> Unit = {},
) {
    val c = K.colors
    val s = K.strings
    val demo = snapshot.demo ?: return
    val me = snapshot.userId ?: return
    val view by vm.demoViewer.view.collectAsStateWithLifecycle()
    val marks by vm.demoViewer.marks.collectAsStateWithLifecycle()
    val pointers by vm.demoViewer.pointers.collectAsStateWithLifecycle()
    val voice by vm.voice.ui.collectAsStateWithLifecycle()
    val name = snapshot.profiles.firstOrNull { it.id == demo.userId }?.displayName.orEmpty()
    val paused = demo.status == DemoStatus.Paused
    val hosts = snapshot.members.filter { it.role == Role.Owner || it.role == Role.Moderator }.map { it.userId }.toSet()
    val people = DemoPeople(me = me, presenter = demo.userId, hosts = hosts, open = demo.annotationsOpen)
    val canDraw = snapshot.canModerate || demo.userId == me || demo.annotationsOpen
    var tool by rememberSaveable { mutableStateOf<String?>(null) }
    var toolsHidden by rememberSaveable { mutableStateOf(false) }
    if (!canDraw && tool != null) tool = null
    // Left for a moment (full screen on or off re-creates this): the connection stays unless
    // nothing watches again soon.
    DisposableEffect(snapshot.room.id) {
        onDispose { vm.demoViewer.leave() }
    }
    // Drawing rights live in the token: opening drawing to everyone reconnects.
    LaunchedEffect(snapshot.room.id, people) { vm.demoViewer.watch(snapshot.room.id, people) }
    LaunchedEffect(paused, voice.deafened, view.sound, view.video) {
        vm.demoViewer.applyMute(paused || voice.deafened)
    }
    Column(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        FittedPicture(view.frameWidth, view.frameHeight, full = fullscreen) {
            AndroidView(
                factory = { ctx -> TextureViewRenderer(ctx).also { vm.demoViewer.attach(it) } },
                onRelease = { vm.demoViewer.detach(it) },
                modifier = Modifier.fillMaxSize(),
            )
            // Marks and touch cover exactly the picture (the box already has its shape).
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val ratio = if (view.frameWidth > 0 && view.frameHeight > 0) view.frameWidth.toFloat() / view.frameHeight else 16f / 9f
                var w = maxWidth
                var h = maxWidth / ratio
                if (h > maxHeight) {
                    h = maxHeight
                    w = maxHeight * ratio
                }
                Box(Modifier.size(w, h).align(Alignment.Center)) {
                    if (view.youControl && tool == null) {
                        CobrowseLayer(view.frameHeight, vm.demoViewer::control)
                    }
                    DrawLayer(marks, pointers, me, if (canDraw) tool else null, vm.demoViewer::draw)
                }
            }
            val overlay = when {
                paused -> s["demoPausedBy"]
                view.errorKey != null -> s[view.errorKey!!]
                !view.video -> s.format("demoWaiting", "name" to name)
                else -> null
            }
            overlay?.let {
                Text(
                    it,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), Shapes.small).padding(12.dp),
                )
            }
            Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KIconButton(
                    KIcons.get(if (view.sound) "volume" else "volumeOff"),
                    s[if (view.sound) "demoSoundOff" else "demoSoundOn"],
                    { vm.demoViewer.setSound(!view.sound) },
                    tint = Color.White,
                    fill = Color.Black.copy(alpha = 0.5f),
                )
                KIconButton(
                    KIcons.get(if (fullscreen) "collapse" else "expand"),
                    s[if (fullscreen) "stageExitFull" else "stageFull"],
                    { onFullscreen(!fullscreen) },
                    tint = Color.White,
                    fill = Color.Black.copy(alpha = 0.5f),
                )
            }
        }
        if (fullscreen) return@Column
        if (canDraw && view.video) {
            if (toolsHidden) {
                KButton(s["drawShowTools"], { toolsHidden = false }, kind = ButtonKind.Quiet, icon = "pen", modifier = Modifier.padding(top = 6.dp))
            } else {
                DrawTools(
                    tool = tool,
                    onTool = { tool = it },
                    onUndo = {
                        marks.lastOrNull { it.author == me }?.let { vm.demoViewer.draw(Signal.Erase(listOf(it.id))) }
                    },
                    onClearMine = { vm.demoViewer.draw(Signal.Clear(all = false)) },
                    host = snapshot.canModerate,
                    open = demo.annotationsOpen,
                    onClearAll = { vm.demoViewer.draw(Signal.Clear(all = true)) },
                    onOpen = vm::openDrawing,
                    onHide = {
                        toolsHidden = true
                        tool = null
                    },
                    busy = busy,
                )
            }
        }
        Text(s.format("demoLive", "name" to name), color = c.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        when {
            view.sharedBrowser && view.youControl -> {
                Text(s["browserYouControl"], color = c.accent, style = MaterialTheme.typography.bodySmall)
                CobrowseKeyboard(vm.demoViewer::control)
            }
            view.sharedBrowser -> Text(s["browserViewOnly"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            else -> Text(s["demoViewOnlyNote"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
        // Only the presenter decides who controls their browser; an Android host cannot.
        if (view.sharedBrowser && snapshot.canModerate && demo.userId != me) {
            Text(s["browserHostOnly"], color = c.faint, style = MaterialTheme.typography.bodySmall)
        }
        if (snapshot.canModerate || demo.userId == snapshot.userId) {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (snapshot.canModerate) {
                    KButton(s[if (paused) "demoResume" else "demoPause"], { vm.pauseDemo(!paused) }, enabled = !busy, icon = if (paused) "play" else "pause")
                }
                KButton(s["demoEnd"], vm::endDemo, kind = ButtonKind.Danger, enabled = !busy, icon = "close")
            }
        }
    }
}
