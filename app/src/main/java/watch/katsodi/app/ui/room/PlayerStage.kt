package watch.katsodi.app.ui.room

import android.app.Activity
import android.content.pm.ActivityInfo
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.QueueItem
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.media.PlayerHost
import watch.katsodi.app.media.PlayerStatus
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.theme.K

/** The provider player's view: the shared WebView, re-parented into this box. */
@Composable
fun PlayerSurface(host: PlayerHost, modifier: Modifier = Modifier) {
    var holder by remember { mutableStateOf<FrameLayout?>(null) }
    AndroidView(
        factory = { ctx -> FrameLayout(ctx).also { holder = it; host.attach(it, ctx) } },
        modifier = modifier,
    )
    DisposableEffect(host) {
        onDispose { holder?.let { host.detach(it) } }
    }
}

/** The stage of a video room (spec §7.10 Player): the player, its state, controls and "now playing". */
@Composable
fun PlayerStage(snapshot: RoomSnapshot, vm: RoomViewModel, fullscreen: Boolean, onFullscreen: (Boolean) -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val ui by vm.playback.ui.collectAsStateWithLifecycle()
    val fullscreenRequest by vm.playerHost.fullscreenRequest.collectAsStateWithLifecycle()
    LaunchedEffect(fullscreenRequest) {
        if (fullscreenRequest) {
            vm.playerHost.consumeFullscreenRequest()
            onFullscreen(true)
        }
    }
    val room = snapshot.room
    Column(Modifier.fillMaxWidth()) {
        Box(
            (if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                .background(Color.Black, if (fullscreen) Shapes.tiny else Shapes.card),
            contentAlignment = Alignment.Center,
        ) {
            val plan = ui.plan
            when {
                room.url.isBlank() -> Text(s["stageNoSource"], color = Color.White, style = MaterialTheme.typography.bodyMedium)
                ui.outside -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                    Text(s["servicesSubsTitle"], color = Color.White, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    KButton(s["stageOpenSource"], { openExternal(context, room.url) }, kind = ButtonKind.Primary, icon = "link")
                }
                plan == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(s["playerLoading"], color = Color.White, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    KButton(s["stageOpenSource"], { openExternal(context, room.url) }, kind = ButtonKind.Primary, icon = "link")
                }
                else -> {
                    PlayerSurface(vm.playerHost, Modifier.fillMaxSize())
                    StatusOverlay(
                        ui.status,
                        onRetry = vm.playback::retry,
                        onOpen = { openExternal(context, room.url) },
                        onSupport = { openExternal(context, watch.katsodi.app.domain.Links.CONTACT) },
                    )
                    if (ui.stuck && ui.status == watch.katsodi.app.media.PlayerStatus.Ready) {
                        // The provider loaded the source but will not play it here.
                        Column(
                            Modifier.background(Color.Black.copy(alpha = 0.7f), Shapes.small).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(s["playerFailed"], color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            KButton(s["playerOpenOutside"], { openExternal(context, room.url) }, kind = ButtonKind.Primary)
                        }
                    }
                }
            }
            if (fullscreen) {
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.plan != null) VolumeButton(vm.playerHost, tint = Color.White, fill = Color.Black.copy(alpha = 0.5f))
                    KIconButton(
                        KIcons.get("collapse"),
                        s["stageExitFull"],
                        { onFullscreen(false) },
                        tint = Color.White,
                        fill = Color.Black.copy(alpha = 0.5f),
                    )
                }
            }
        }
        if (!fullscreen && ui.plan != null) {
            Controls(ui, vm, onFullscreen = { onFullscreen(true) })
            ui.details?.let { d ->
                Text(d.title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (d.author.isNotEmpty()) Text(d.author, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            val note = when {
                ui.plan?.synced == false -> "playerEmbedOwn"
                ui.independent -> "playerIndependent"
                !ui.canControl -> "playerHostOnly"
                else -> null
            }
            // The embed is named by its host (a found player is never called official).
            val host = ui.plan?.source?.let { watch.katsodi.app.domain.Text.parse(it)?.host?.removePrefix("www.") } ?: ""
            note?.let { Text(s[it].replace("{provider}", host), color = c.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

@Composable
private fun StatusOverlay(status: PlayerStatus, onRetry: () -> Unit, onOpen: () -> Unit, onSupport: () -> Unit) {
    val s = K.strings
    // Still starting or loading after 10 s: load again, or ask support.
    val loading = status == PlayerStatus.Starting || status == PlayerStatus.Loading
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        slow = false
        if (loading) {
            kotlinx.coroutines.delay(SLOW_LOAD_MILLIS)
            slow = true
        }
    }
    if (loading && slow) {
        Column(
            Modifier.padding(16.dp).background(Color.Black.copy(alpha = 0.7f), Shapes.small).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(s["playerSlow"], color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton(s["playerReload"], onRetry, kind = ButtonKind.Primary, icon = "repeat")
                KButton(s["playerSupport"], onSupport, kind = ButtonKind.Ghost)
            }
        }
        return
    }
    val (key, action) = when (status) {
        PlayerStatus.Starting -> "playerStarting" to null
        PlayerStatus.Loading -> "playerLoading" to null
        PlayerStatus.Failed -> "playerFailed" to ("playerRetry" to onRetry)
        PlayerStatus.Crashed -> "playerCrashed" to ("playerRetry" to onRetry)
        PlayerStatus.Blocked -> "playerBlocked" to ("playerOpenOutside" to onOpen)
        PlayerStatus.Unavailable -> "playerUnavailable" to ("stageOpenSource" to onOpen)
        else -> return
    }
    Column(
        Modifier.background(Color.Black.copy(alpha = 0.7f), Shapes.small).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(s[key], color = Color.White, style = MaterialTheme.typography.bodyMedium)
        action?.let { (label, run) ->
            Spacer(Modifier.height(8.dp))
            KButton(s[label], run, kind = ButtonKind.Primary)
        }
    }
}

@Composable
private fun Controls(ui: PlayerUi, vm: RoomViewModel, onFullscreen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    var dragging by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // Hosts steer the room; members play on their own only before the room has a timeline.
        val canToggle = ui.canControl || ui.independent
        KIconButton(
            KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
            if (canToggle) s[if (ui.playing) "playerPause" else "playerPlay"] else s["playerHostOnly"],
            vm.playback::toggle,
            modifier = Modifier.alpha(if (canToggle) 1f else 0.4f),
            tint = c.lightInk,
            fill = c.light,
        )
        Text(
            duration((if (dragging) drag.toDouble() else ui.position).toInt()),
            color = c.muted,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        watch.katsodi.app.ui.components.KSlider(
            value = if (dragging) drag else ui.position.toFloat().coerceIn(0f, ui.duration.toFloat().coerceAtLeast(1f)),
            onValueChange = {
                dragging = true
                drag = it
            },
            onValueChangeFinished = {
                dragging = false
                vm.playback.seek(drag.toDouble())
            },
            valueRange = 0f..ui.duration.toFloat().coerceAtLeast(1f),
            enabled = ui.canControl && ui.duration > 0,
            modifier = Modifier.weight(1f),
        )
        Text(duration(ui.duration.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp))
        VolumeButton(vm.playerHost)
        KIconButton(KIcons.get("expand"), s["stageFull"], onFullscreen, tint = c.muted)
    }
}

/** The player's volume (every kind of player): a tap opens the slider, which has mute at its left end. */
@Composable
fun VolumeButton(host: PlayerHost, tint: Color = K.colors.text, fill: Color = Color.Transparent) {
    val c = K.colors
    val s = K.strings
    val level by host.level.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf(100) }
    Box {
        KIconButton(KIcons.get(if (level == 0) "volumeOff" else "volume"), s["playerVolume"], { open = true }, tint = tint, fill = fill)
        DropdownMenu(open, { open = false }, containerColor = c.raised) {
            Row(Modifier.padding(horizontal = 8.dp).width(240.dp), verticalAlignment = Alignment.CenterVertically) {
                KIconButton(
                    KIcons.get(if (level == 0) "volumeOff" else "volume"),
                    s["playerVolume"],
                    {
                        if (level == 0) host.volume(before.coerceAtLeast(10)) else { before = level; host.volume(0) }
                    },
                    tint = c.text,
                )
                watch.katsodi.app.ui.components.KSlider(
                    value = level.toFloat(),
                    onValueChange = { host.volume(it.toInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f),
                )
                Text("$level", color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 6.dp).width(28.dp))
            }
        }
    }
}

/** The queue of a video room (spec §7.10.4). */
@Composable
fun QueuePanel(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    var link by remember { mutableStateOf("") }
    val check by vm.linkCheck.collectAsStateWithLifecycle()
    val names = remember(snapshot.profiles) { snapshot.profiles.associate { it.id to it.displayName } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 24.dp)) {
        SectionTitle(s["queueTitle"])
        Row(verticalAlignment = Alignment.CenterVertically) {
            KTextField(link, { link = it.trim(); vm.checkLink(link) }, s["queuePlaceholder"], Modifier.weight(1f), icon = "link", maxLength = 2048)
            Spacer(Modifier.width(8.dp))
            KButton(s["queueAdd"], { if (vm.addToQueue(link)) { link = ""; vm.checkLink("") } }, kind = ButtonKind.Accent,
                enabled = !busy && check.allowsAdd())
        }
        LinkCheckCard(
            check,
            onRetry = { vm.checkLink(link) },
            onUseScreen = { vm.showElsewhere("screen", it) },
            onUseBrowser = { vm.showElsewhere("browser", it) },
        )
        if (snapshot.queue.isEmpty()) StateMessage(s["queueEmpty"])
        val info by vm.queueInfo.collectAsStateWithLifecycle()
        snapshot.queue.forEach { item ->
            val open = info?.first == item.id
            QueueRow(item, names[item.addedBy], snapshot, vm, busy, open)
            if (open) {
                // What the server knows about the link: its player on each app, limits, other ways to show it.
                LinkCheckCard(
                    info!!.second,
                    onRetry = { vm.inspectQueued(null, item.url); vm.inspectQueued(item.id, item.url) },
                    onUseScreen = { vm.showElsewhere("screen", it) },
                    onUseBrowser = { vm.showElsewhere("browser", it) },
                )
            }
        }
    }
}

@Composable
private fun QueueRow(item: QueueItem, addedBy: String?, snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean, open: Boolean) {
    val c = K.colors
    val s = K.strings
    val mine = item.addedBy == snapshot.userId
    Row(
        Modifier.fillMaxWidth().background(c.raised, Shapes.small).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(TextRules.parse(item.url)?.host.orEmpty(), color = c.text, style = MaterialTheme.typography.titleSmall)
            Text(item.url, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            addedBy?.let { Text(s.format("musicRoomAddedBy", "name" to it), color = c.faint, style = MaterialTheme.typography.labelSmall) }
        }
        KIconButton(
            KIcons.get("info", if (open) KIcons.Weight.Fill else KIcons.Weight.Regular),
            s[if (open) "queueInfoHide" else "queueInfo"],
            { vm.inspectQueued(item.id, item.url) },
            tint = if (open) c.accent else c.muted,
        )
        if (snapshot.canModerate) KIconButton(KIcons.get("play", KIcons.Weight.Fill), s["queuePlayNow"], { if (!busy) vm.playNow(item.id) }, tint = c.accent)
        if (snapshot.canModerate || mine) KIconButton(KIcons.get("trash"), s["queueRemove"], { if (!busy) vm.removeFromQueue(item.id) }, tint = c.muted)
    }
}

/** Full screen: landscape and immersive while [on]; restored after. */
@Composable
fun ImmersiveEffect(on: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(on) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, view)
        if (on) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            watch.katsodi.app.ui.shell.ShellChrome.hidden.value = true
        }
        onDispose {
            if (on) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
                watch.katsodi.app.ui.shell.ShellChrome.hidden.value = false
            }
        }
    }
}

/** A player still starting or loading after this offers to load again and support. */
private const val SLOW_LOAD_MILLIS = 10_000L
