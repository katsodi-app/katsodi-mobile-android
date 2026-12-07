@file:Suppress("MatchingDeclarationName") // The video stage; StageTab is its small enum.

package watch.katsodi.app.ui.room

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K

/** The ways a video room can play (spec §7.10, stage switch), and Search to fill the queue. */
enum class StageTab(val labelKey: String, val icon: String) {
    Player("stagePlayer", "play"),
    Services("stageServices", "app"),
    Screen("stageScreen", "monitor"),
    Browser("browserStart", "globe"),
    Search("stageSearch", "search"),
}

/**
 * A video room's stage with its switch: Player, Services, Screen sharing and
 * Shared browser, one pane at a time. The room's player stays loaded on the
 * other tabs and keeps playing (out of sight, sound on), so looking at
 * Services never pauses the room. A demo that starts brings Screen sharing
 * forward; when it ends the Player comes back.
 */
@Composable
fun VideoStage(
    snapshot: RoomSnapshot,
    vm: RoomViewModel,
    busy: Boolean,
    onFullscreen: (Boolean) -> Unit,
    onDemoFullscreen: (Boolean) -> Unit = {},
) {
    val s = K.strings
    val c = K.colors
    var tab by rememberSaveable(snapshot.room.id) { mutableStateOf(StageTab.Player) }
    val player by vm.playback.ui.collectAsStateWithLifecycle()
    val demo = snapshot.demo
    // A new demo (asked for or live) brings Screen sharing forward; its end brings the Player back.
    var hadDemo by remember(snapshot.room.id) { mutableStateOf(demo != null) }
    LaunchedEffect(demo != null) {
        if (demo != null && !hadDemo) tab = StageTab.Screen
        val onDemoTab = tab == StageTab.Screen || tab == StageTab.Browser
        if (demo == null && hadDemo && onDemoTab) tab = StageTab.Player
        hadDemo = demo != null
    }
    // A link the player cannot show, sent here from the queue: the tab opens with it filled in.
    val jump by vm.stageJump.collectAsStateWithLifecycle()
    var screenLink by rememberSaveable(snapshot.room.id) { mutableStateOf("") }
    var browserLink by rememberSaveable(snapshot.room.id) { mutableStateOf("") }
    LaunchedEffect(jump) {
        val j = jump ?: return@LaunchedEffect
        if (j.tab == "browser") {
            browserLink = j.url
            tab = StageTab.Browser
        } else {
            screenLink = j.url
            tab = StageTab.Screen
        }
    }

    Column(Modifier.fillMaxWidth()) {
        StageTabs(
            selected = tab,
            live = mapOf(
                StageTab.Player to (player.playing && !snapshot.demoOnStage()),
                StageTab.Screen to (demo != null),
                StageTab.Browser to (demo != null),
            ),
            onSelect = { tab = it },
        )
        Box(Modifier.padding(top = 10.dp)) {
            val onStage = snapshot.demoOnStage()
            // The player: shown on its tab, otherwise kept playing out of sight (never re-created).
            val showPlayer = tab == StageTab.Player && !onStage
            Box(
                if (showPlayer) {
                    Modifier
                } else {
                    Modifier.height(1.dp).clipToBounds().alpha(0f).clearAndSetSemantics { }
                },
            ) {
                Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true)) {
                    PlayerStage(snapshot, vm, fullscreen = false, onFullscreen = onFullscreen)
                }
            }
            // The other panes take the player's footprint (a 16:9 picture, its controls and title) and scroll
            // inside, so switching tabs never moves the chat below.
            val maxPane = (LocalConfiguration.current.screenWidthDp * 9f / 16f + 88f).dp
            if (!showPlayer) {
                Column(Modifier.fillMaxWidth().heightIn(max = maxPane).verticalScroll(rememberScrollState())) {
                    when {
                        // A running demo (screen or shared browser) shows in one place for both tabs,
                        // so switching between them keeps its connection.
                        onStage && (tab == StageTab.Screen || tab == StageTab.Browser) -> ScreenTab(snapshot, vm, busy, onDemoFullscreen)
                        tab == StageTab.Player && onStage ->
                            OtherOnStage(s["stageOtherDemo"].substringBefore('.') + ".", s["stageGoDemo"]) { tab = StageTab.Screen }
                        tab == StageTab.Services -> ServicesPane(snapshot, vm, busy) { tab = StageTab.Player }
                        tab == StageTab.Screen ->
                            if (demo != null) DemoRequest(snapshot, vm, busy) else ScreenIdle(snapshot, vm, busy, prefill = screenLink) {}
                        tab == StageTab.Browser -> BrowserPane(snapshot, vm, busy, demo != null, browserLink) { tab = StageTab.Screen }
                        tab == StageTab.Search -> RoomSearchPane(snapshot, vm, busy)
                    }
                }
            }
        }
        if (tab != StageTab.Player && player.playing && !snapshot.demoOnStage()) {
            Text(
                s["androidStageKeepsPlaying"],
                color = c.faint,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 8.dp).clickable(role = Role.Button) { tab = StageTab.Player },
            )
        }
    }
}

/** The switch: four icon tabs with labels, a filled pill on the selected one and a live dot. */
@Composable
private fun StageTabs(selected: StageTab, live: Map<StageTab, Boolean>, onSelect: (StageTab) -> Unit) {
    val c = K.colors
    val s = K.strings
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StageTab.entries.forEach { t ->
            val on = t == selected
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(Shapes.small)
                    .background(if (on) c.selected else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(t) }
                    .semantics { this.selected = on }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Icon(
                        KIcons.get(t.icon, if (on) KIcons.Weight.Fill else KIcons.Weight.Regular),
                        contentDescription = null,
                        tint = if (on) c.accent else c.muted,
                        modifier = Modifier.size(22.dp),
                    )
                    if (live[t] == true) {
                        Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(c.live, CircleShape))
                    }
                }
                Text(
                    s[t.labelKey],
                    color = if (on) c.text else c.muted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun OtherOnStage(text: String, action: String, onGo: () -> Unit) {
    val c = K.colors
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text, color = c.text, style = MaterialTheme.typography.bodyMedium)
        KButton(action, onGo, kind = ButtonKind.Accent, icon = "monitor")
    }
}

/**
 * Services on Android: players from a link (hosts add to the queue), and the
 * subscription services, which open in their own apps (no DRM-capable web
 * player here, so the room's timeline does not reach them).
 */
@Composable
private fun ServicesPane(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean, onDone: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    var link by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s["stageAboutServices"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        Text(s["linkServicesTitle"], color = c.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        Text(s["linkServicesAbout"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        Text("YouTube · VK Video · Twitch · Kick · Vimeo · Rutube · OK · Google Drive · TikTok", color = c.faint, style = MaterialTheme.typography.labelSmall)
        // Every member may add to the queue (the host starts it); then the Player tab.
        if (snapshot.joined) {
            val check by vm.linkCheck.collectAsStateWithLifecycle()
            fun add() {
                if (!busy && check.allowsAdd() && vm.addToQueue(link)) {
                    link = ""
                    vm.checkLink("")
                    onDone()
                }
            }
            KTextField(
                link, { link = it; vm.checkLink(it) }, s["queuePlaceholder"], icon = "link", maxLength = 2048,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            KButton(s["queueAdd"], ::add, kind = ButtonKind.Accent, icon = "plus", enabled = link.isNotBlank() && check.allowsAdd())
            LinkCheckCard(
                check,
                onRetry = { vm.checkLink(link) },
                onUseScreen = { vm.showElsewhere("screen", it) },
                onUseBrowser = { vm.showElsewhere("browser", it) },
            )
        } else {
            Text(s["servicesHostOnly"], color = c.faint, style = MaterialTheme.typography.bodySmall)
        }
        Text(s["servicesSubsTitle"], color = c.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Text(s["androidServicesOwnApp"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        SUBSCRIPTION_APPS.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (name, packageName) ->
                    Column(
                        Modifier.weight(1f).clip(Shapes.card).background(c.raised)
                            .clickable(role = Role.Button) { openApp(context, packageName) }
                            .padding(12.dp),
                    ) {
                        Text(name, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            s.format("androidServiceOpenApp", "service" to name),
                            color = c.muted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                        )
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** The subscription services and their Android apps (package names). */
private val SUBSCRIPTION_APPS = listOf(
    "Netflix" to "com.netflix.mediaclient",
    "HBO Max" to "com.wbd.stream",
    "Prime Video" to "com.amazon.avod.thirdpartyclient",
    "Disney+" to "com.disney.disneyplus",
    "Crunchyroll" to "com.crunchyroll.crunchyroid",
)

/** Opens the service's app, or its Play Store page when it is not installed. */
private fun openApp(context: Context, packageName: String) {
    val launch = context.packageManager.getLaunchIntentForPackage(packageName)
    val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        watch.katsodi.app.ui.openExternal(context, "https://play.google.com/store/apps/details?id=$packageName")
    }
}

/**
 * Shared browser on Android: viewing and controlling come with a running demo
 * (it shows on this tab); hosting it needs the Windows app, which is said
 * here. "Open on each device" works from a phone: the room's link opens
 * separately on every device (nothing is streamed).
 */
@Composable
private fun BrowserPane(
    snapshot: RoomSnapshot,
    vm: RoomViewModel,
    busy: Boolean,
    otherRunning: Boolean,
    prefill: String,
    onGoDemo: () -> Unit,
) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (otherRunning) {
            OtherOnStage(s["stageOtherDemo"], s["stageGoDemo"], onGoDemo)
        } else {
            Column(
                Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(s["stageAboutBrowser"], color = c.text, style = MaterialTheme.typography.bodyMedium)
                Text(s["browserHostAppOnly"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                Text(s["browserHostPhoneNote"], color = c.faint, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (snapshot.siteAvailable) {
            var link by rememberSaveable(prefill) { mutableStateOf(prefill) }
            Column(
                Modifier.fillMaxWidth().background(c.raised, Shapes.card).border(1.dp, c.hairline, Shapes.card).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(KIcons.get("link"), contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                    Text(s["browserEachTitle"], color = c.text, style = MaterialTheme.typography.titleSmall)
                }
                Text(s["browserEachHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                snapshot.site?.let { site ->
                    Text(s["browserEachNow"], color = c.faint, style = MaterialTheme.typography.labelSmall)
                    Text(site, color = c.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KButton(s["browserEachOpen"], { watch.katsodi.app.ui.openExternal(context, site) }, kind = ButtonKind.Accent, icon = "globe")
                        if (snapshot.canModerate) KButton(s["browserEachClose"], { vm.setSite("") }, kind = ButtonKind.Ghost, enabled = !busy)
                    }
                }
                if (snapshot.canModerate) {
                    val valid = link.trim().startsWith("https://") && watch.katsodi.app.domain.Links.isOpenable(link.trim())
                    KTextField(
                        link, { link = it }, s["browserEachPlaceholder"], icon = "link", maxLength = 2048,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (valid && !busy) vm.setSite(link.trim()) }),
                    )
                    KButton(s["browserEachButton"], { vm.setSite(link.trim()) }, kind = ButtonKind.Accent, enabled = valid && !busy, icon = "globe")
                } else {
                    Text(s["browserEachHostOnly"], color = c.faint, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
