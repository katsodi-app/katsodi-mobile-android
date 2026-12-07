package watch.katsodi.app.ui.room

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.livekit.android.renderer.TextureViewRenderer
import watch.katsodi.app.domain.DemoStatus
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.ScreenShare
import watch.katsodi.app.media.SharePhase
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/**
 * The Screen sharing tab of a video room (spec §7.10, §8.6): the idle panel
 * to ask for a demo, a waiting request, my own share, or someone else's.
 */
@Composable
fun ScreenTab(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean, onFullscreen: (Boolean) -> Unit = {}) {
    val demo = snapshot.demo
    val mine = demo != null && demo.userId == snapshot.userId
    when {
        demo == null -> ScreenIdle(snapshot, vm, busy) {}
        demo.status == DemoStatus.Pending -> DemoRequest(snapshot, vm, busy)
        mine -> PresenterStage(snapshot, vm, busy)
        // One LiveKit identity per room: never watch my own share as a viewer.
        else -> DemoStage(snapshot, vm, busy, onFullscreen = onFullscreen)
    }
}

/** Asking to show a link or this screen; [onRequested] after the server took the request. */
@Composable
fun ScreenIdle(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean, prefill: String = "", onRequested: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    // A link the room's player cannot show arrives filled in (from the queue or Services).
    var link by rememberSaveable(prefill) { mutableStateOf(prefill) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s["stageAboutScreen"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        Card {
            Text(s["demoLinkTitle"], color = c.text, style = MaterialTheme.typography.titleSmall)
            Text(s["androidDemoLinkHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            val valid = link.trim().startsWith("https://") && Links.isOpenable(link.trim())
            KTextField(
                link, { link = it }, s["demoPlaceholder"], icon = "link", maxLength = 2048,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (valid) vm.requestDemo(link.trim()) { openExternal(context, link.trim()); onRequested() } }),
            )
            KButton(
                s["demoLinkButton"],
                { vm.requestDemo(link.trim()) { openExternal(context, link.trim()); onRequested() } },
                kind = ButtonKind.Accent,
                enabled = valid && !busy,
                icon = "link",
            )
        }
        Card {
            Text(s["androidDemoScreenTitle"], color = c.text, style = MaterialTheme.typography.titleSmall)
            Text(s["androidDemoScreenHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            KButton(s["demoShare"], { vm.requestDemo(null, onRequested) }, kind = ButtonKind.Accent, enabled = !busy, icon = "monitor")
        }
        ShareSettings(vm)
        Text(s["demoViewOnlyNote"], color = c.faint, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val c = K.colors
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).border(1.dp, c.line, Shapes.card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Quality, smoothness and sound, chosen before sharing (Low resource mode: 720p at 8 fps). */
@Composable
private fun ShareSettings(vm: RoomViewModel) {
    val c = K.colors
    val s = K.strings
    val settings by vm.presenter.settings.collectAsStateWithLifecycle()
    val low = remember { vm.presenter.lowResource() }
    val shown = ScreenShare.effective(settings, low)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s["demoQuality"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            listOf(720, 1080).forEach { q ->
                KChip("${q}p", shown.quality == q, { vm.presenter.setSettings(settings.copy(quality = q, fps = shown.fps, picked = true)) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s["demoSmooth"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            listOf(15, 30).forEach { f ->
                KChip("$f", shown.fps == f, { vm.presenter.setSettings(settings.copy(quality = shown.quality, fps = f, picked = true)) })
            }
        }
        Text(s.format("demoQualityNote", "size" to "${shown.quality}p", "fps" to "${shown.fps}"), color = c.faint, style = MaterialTheme.typography.labelSmall)
        if (low && !settings.picked) Text(s["androidDemoLowHint"], color = c.faint, style = MaterialTheme.typography.labelSmall)
        if (Build.VERSION.SDK_INT >= 29) {
            KChip(s["demoAudio"], settings.audio, { vm.presenter.setSettings(settings.copy(audio = !settings.audio)) })
        }
    }
}

/**
 * My own demo: once it is live, the system asks which screen or app to
 * share (a new consent every time, Android 14+); then a self-preview,
 * "You are sharing your screen" and Stop sharing.
 */
@Composable
private fun PresenterStage(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val demo = snapshot.demo ?: return
    val share by vm.presenter.state.collectAsStateWithLifecycle()
    val settings by vm.presenter.settings.collectAsStateWithLifecycle()
    val paused = demo.status == DemoStatus.Paused
    val sharing = share.phase != SharePhase.Idle && share.roomId == snapshot.room.id
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) vm.presenter.start(snapshot.room.id, data, paused)
    }
    fun askScreen() {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        consent.launch(manager.createScreenCaptureIntent())
    }
    // Sound needs the microphone permission (Android's rule for playback capture); asked first, then the screen.
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askScreen() }
    fun begin() {
        if (settings.audio && Build.VERSION.SDK_INT >= 29 && !vm.presenter.hasAudioPermission()) {
            audioPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            askScreen()
        }
    }
    // Asked for in this session and now live: start at once (desktop autoShare), once.
    var autoAsked by rememberSaveable(snapshot.room.id) { mutableStateOf(false) }
    LaunchedEffect(demo.status, sharing) {
        if (!autoAsked && ScreenShare.autoStart(demo, snapshot.userId, sharing, vm.presenter.wasAsked(snapshot.room.id))) {
            autoAsked = true
            begin()
        }
    }
    // A host's pause stops the frames; the track stays published.
    LaunchedEffect(paused, sharing) { if (sharing) vm.presenter.setPaused(paused) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (share.phase == SharePhase.Sharing && share.roomId == snapshot.room.id) {
            // This phone's own screen is what is shared: its shape, no bars.
            val screen = androidx.compose.ui.platform.LocalConfiguration.current
            FittedPicture(screen.screenWidthDp, screen.screenHeightDp) {
                AndroidView(
                    factory = { ctx -> TextureViewRenderer(ctx).also { vm.presenter.attachPreview(it) } },
                    onRelease = { vm.presenter.detachPreview(it) },
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    s["demoSelfPreview"],
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(Color.Black.copy(alpha = 0.6f), Shapes.small).padding(horizontal = 8.dp, vertical = 4.dp),
                )
                if (paused) {
                    Text(s["demoPausedBy"], color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), Shapes.small).padding(12.dp))
                }
            }
            Text(s["demoYouShare"], color = c.text, style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    share.audio -> s["androidDemoAudioOn"]
                    share.audioKey != null -> s[share.audioKey!!]
                    else -> s["demoAudioOff"]
                },
                color = if (share.audioKey != null) c.warning else c.muted,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 120.dp).background(c.raised, Shapes.card).border(1.dp, c.line, Shapes.card).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        share.errorKey?.let { s[it] } ?: s[if (share.phase == SharePhase.Starting) "voiceJoining" else "androidDemoScreenHint"],
                        color = if (share.errorKey != null) c.warning else c.muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (share.phase == SharePhase.Idle) {
                        KButton(s["demoShare"], { vm.presenter.clearError(); begin() }, kind = ButtonKind.Accent, icon = "monitor")
                    }
                }
            }
            if (share.phase == SharePhase.Idle) ShareSettings(vm)
        }
        demo.url?.let { Text(it, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (snapshot.canModerate) {
                KButton(s[if (paused) "demoResume" else "demoPause"], { vm.pauseDemo(!paused) }, enabled = !busy, icon = if (paused) "play" else "pause")
            }
            KButton(s["demoStopSharing"], vm::stopSharing, kind = ButtonKind.Danger, enabled = !busy, icon = "close")
        }
    }
}
