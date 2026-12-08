package watch.katsodi.app.ui.room

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.BotNames
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.Role as MemberRole
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.domain.Visibility
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.KSegmentedTabs
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.Tag
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.screens.roomAge
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled

private enum class RoomTab { Chat, Queue, Members, About }

/**
 * The room (spec §7.10), milestone 2: header, room bar, chat, members with
 * moderation and invitations, about. The stage shows the source with "Open
 * source"; playing it in the app arrives with the player (milestone 3).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RoomScreen(
    shell: ShellViewModel,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onProfile: (String) -> Unit,
    vm: RoomViewModel = hiltViewModel(),
) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by vm.ui.collectAsStateWithLifecycle()
    // Guest bots by their names in this language (domain/BotNames.kt).
    val ui = remember(state, s) { state.snapshot?.let { state.copy(snapshot = BotNames.localize(it, s::find)) } ?: state }
    val saved by shell.savedRooms.collectAsStateWithLifecycle()
    val settings by shell.settings.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(RoomTab.Chat) }
    // People (the chat's people button): members with roles, invitations and the hide-bots switch.
    var peopleSheet by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) } // userId to operation
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    // Full screen for the shared screen or browser being watched (not the player).
    var demoFull by rememberSaveable { mutableStateOf(false) }
    if (demoFull && ui.snapshot?.demoOnStage() != true) demoFull = false
    ImmersiveEffect(fullscreen || demoFull)
    androidx.activity.compose.BackHandler(enabled = fullscreen || demoFull) {
        fullscreen = false
        demoFull = false
    }
    val video = ui.snapshot?.let { it.joined && it.room.format == watch.katsodi.app.domain.RoomFormat.Video } == true
    val music = ui.snapshot?.let { it.joined && it.room.format == watch.katsodi.app.domain.RoomFormat.Music } == true
    var musicPlayer by rememberSaveable { mutableStateOf(false) }
    val stage: @Composable () -> Unit = {
        val snap = ui.snapshot
        when {
            // Video rooms: the stage switch (Player · Services · Screen sharing · Shared browser).
            snap != null && video -> VideoStage(snap, vm, ui.busy, onFullscreen = { fullscreen = it }, onDemoFullscreen = { demoFull = it })
            snap != null && music -> MusicRoomBar(snap, vm, onOpen = { musicPlayer = true })
            snap != null -> Stage(snap.room)
        }
    }
    val queueLabel = if (music) "roomMusic" else "queueTitle"
    val queuePanel: @Composable (watch.katsodi.app.domain.RoomSnapshot) -> Unit = { snap ->
        if (music) MusicRoomPanel(snap, vm, ui.busy) else QueuePanel(snap, vm, ui.busy)
    }
    LaunchedEffect(ui.noticeText) {
        val (key, values) = ui.noticeText ?: return@LaunchedEffect
        vm.noticeTextShown()
        snackbar.showSnackbar(s.format(key, *values.toTypedArray()))
    }

    // Started, not resumed: Picture-in-Picture pauses the activity but the stage stays shown.
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
        vm.setVisible(true)
        onStopOrDispose { vm.setVisible(false) }
    }
    val inPip = watch.katsodi.app.LocalInPip.current
    LaunchedEffect(ui.notice) {
        val key = ui.notice ?: return@LaunchedEffect
        vm.noticeShown()
        if (key == "queueAdded" && (video || music)) {
            // "Added to the queue" leads to the queue itself.
            val label = if (music) s["androidOpenMusicList"] else s["androidOpenQueue"]
            if (snackbar.showSnackbar(s[key], actionLabel = label) == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                tab = RoomTab.Queue
            }
        } else {
            snackbar.showSnackbar(s[key])
        }
    }
    LaunchedEffect(ui.left) { if (ui.left) onBack() }

    val snapshot = ui.snapshot
    if (inPip && video && snapshot != null) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            PlayerStage(snapshot, vm, fullscreen = true, onFullscreen = { fullscreen = it })
        }
        return
    }
    if ((fullscreen || demoFull) && video && snapshot != null) {
        FullscreenRoom(
            snapshot, ui, vm, settings.chatScale, shell::setChatScale, onProfile,
            onFullscreen = {
                fullscreen = it
                if (!it) demoFull = false
            },
            demo = demoFull,
        )
        return
    }
    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Header(
                room = snapshot?.room,
                saved = snapshot != null && saved.any { it.roomId == snapshot.room.id },
                isOwner = snapshot != null && snapshot.userId == snapshot.room.ownerId,
                joined = snapshot?.joined == true,
                onBack = onBack,
                onToggleSaved = { snapshot?.let { shell.toggleSaved(it.room) } },
                onShare = {
                    val room = snapshot?.room ?: return@Header
                    if (room.visibility == Visibility.Public) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${Links.WEBSITE}/room/${room.id}")
                        context.startActivity(Intent.createChooser(send, null))
                    } else {
                        peopleSheet = true
                    }
                },
                onCopy = { snapshot?.room?.let { clipboard.setText(AnnotatedString("${Links.WEBSITE}/room/${it.id}")) } },
                onLeave = { snapshot?.userId?.let { confirm = it to "leave" } },
                onClose = { snapshot?.userId?.let { confirm = it to "close" } },
            )
            when {
                ui.loading && snapshot == null -> StateMessage(s["loading"], Modifier.padding(gutter()))
                ui.errorKey != null -> StateMessage(s[ui.errorKey!!], Modifier.padding(gutter()), action = s["back"], onAction = onBack)
                snapshot == null -> Unit
                !snapshot.joined -> OutsideRoom(snapshot, onSignIn, vm::join, ui.busy)
                wide -> Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(0.6f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(gutter())) {
                        RoomBar(snapshot)
                        Spacer(Modifier.height(12.dp))
                        stage()
                        Spacer(Modifier.height(16.dp))
                        // As in the Windows app: the queue right under the player; people are in the chat's button.
                        val aboutShown = tab == RoomTab.About || !(video || music)
                        KSegmentedTabs(
                            listOfNotNull(
                                if (video || music) Triple(s[queueLabel], !aboutShown) { tab = RoomTab.Queue } else null,
                                Triple(s["roomAbout"], aboutShown) { tab = RoomTab.About },
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                        if (aboutShown) About(snapshot) else queuePanel(snapshot)
                    }
                    Box(Modifier.weight(0.4f).fillMaxHeight().background(c.panel)) {
                        ChatPanel(snapshot, ui, vm, settings.chatScale, shell::setChatScale, onProfile, onPeople = { peopleSheet = true })
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(horizontal = gutter())) {
                        // A video room leads with what is on (the stage); the room bar names it below.
                        if (video) {
                            stage()
                            Spacer(Modifier.height(10.dp))
                            RoomBar(snapshot)
                        } else {
                            RoomBar(snapshot)
                            Spacer(Modifier.height(8.dp))
                            stage()
                        }
                        KSegmentedTabs(
                            RoomTab.entries.filter { it != RoomTab.Members && (it != RoomTab.Queue || video || music) }.map { t ->
                                val key = when (t) {
                                    RoomTab.Chat -> "roomChat"
                                    RoomTab.Queue -> queueLabel
                                    RoomTab.Members -> "roomMembers"
                                    RoomTab.About -> "roomAbout"
                                }
                                Triple(s[key], tab == t) { tab = t }
                            },
                            Modifier.padding(vertical = 8.dp),
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            // Members live behind the chat's people button (a saved Members tab shows the chat).
                            RoomTab.Chat, RoomTab.Members ->
                                ChatPanel(snapshot, ui, vm, settings.chatScale, shell::setChatScale, onProfile, onPeople = { peopleSheet = true })
                            RoomTab.Queue -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter())) {
                                queuePanel(snapshot)
                            }
                            RoomTab.About -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = gutter())) {
                                About(snapshot)
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding())
    }

    if (musicPlayer && snapshot != null && music) MusicRoomPlayerSheet(snapshot, vm, onDismiss = { musicPlayer = false })

    if (peopleSheet && snapshot != null && snapshot.joined) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { peopleSheet = false }, containerColor = c.surfaceElevated) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                SectionTitle(s["roomMembers"] + " · " + snapshot.members.size)
                HideBotsRow(settings.hideBotMessages, vm::setHideBots)
                Spacer(Modifier.height(12.dp))
                MembersPanel(snapshot, ui, vm, onProfile = { peopleSheet = false; onProfile(it) }) { confirm = it }
            }
        }
    }

    confirm?.let { (userId, operation) ->
        val name = snapshot?.profiles?.firstOrNull { it.id == userId }?.displayName.orEmpty()
        val textKey = when (operation) {
            "kick" -> "modConfirmKick"
            "promote" -> "modConfirmPromote"
            "demote" -> "modConfirmDemote"
            "leave" -> "modConfirmLeave"
            else -> "modConfirmClose"
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = c.surfaceElevated,
            shape = Shapes.modal,
            title = { Text(s["modConfirmTitle"], color = c.text) },
            text = { Text(s.format(textKey, "name" to name), color = c.muted) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    vm.moderate(userId, operation)
                }) {
                    Text(s["modConfirm"], color = if (operation == "kick" || operation == "close" || operation == "leave") c.danger else c.accent)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(s["modCancel"], color = c.muted) } },
        )
    }
}

@Composable
private fun Header(
    room: RoomRecord?,
    saved: Boolean,
    isOwner: Boolean,
    joined: Boolean,
    onBack: () -> Unit,
    onToggleSaved: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onLeave: () -> Unit,
    onClose: () -> Unit,
) {
    val c = K.colors
    val s = K.strings
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        KIconButton(KIcons.get("back"), s["back"], onBack)
        Text(
            room?.name.orEmpty(),
            color = c.text,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (room != null) {
            KIconButton(
                KIcons.get("bookmark", if (saved) KIcons.Weight.Fill else KIcons.Weight.Regular),
                s[if (saved) "roomUnsave" else "roomSave"],
                onToggleSaved,
                tint = if (saved) c.accent else c.text,
            )
            KIconButton(KIcons.get("link"), s["inviteCopy"], onShare)
            Box {
                KIconButton(KIcons.get("more"), s["androidAccountSheet"], { menu = true })
                DropdownMenu(menu, { menu = false }, containerColor = c.raised) {
                    if (room.visibility == Visibility.Public) {
                        DropdownMenuItem(text = { Text(s["inviteCopy"]) }, onClick = { menu = false; onCopy() })
                    }
                    if (joined) {
                        DropdownMenuItem(text = { Text(s["modLeave"]) }, onClick = { menu = false; onLeave() })
                    }
                    if (joined && isOwner) {
                        DropdownMenuItem(text = { Text(s["modClose"], color = c.danger) }, onClick = { menu = false; onClose() })
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomBar(snapshot: RoomSnapshot) {
    val c = K.colors
    val s = K.strings
    val room = snapshot.room
    val fandom = LocalBundled.current.fandom(room.fandomId)
    val count = snapshot.members.size
    Row(verticalAlignment = Alignment.CenterVertically) {
        Poster(fandom, Modifier.size(40.dp), Shapes.small)
        Spacer(Modifier.width(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(s[if (room.format == RoomFormat.Music) "roomMusic" else "roomVideo"])
            Tag(s[if (room.visibility == Visibility.Private) "roomPrivate" else "roomPublic"])
            Tag(fandom?.name ?: s["roomOther"])
            if (count > 0) Tag(s["roomLive"] + " · " + people(s, count), c.text, dot = c.live)
            Tag(roomAge(s, room.createdAt))
            snapshot.roleOf(snapshot.userId)?.let { role ->
                Tag(s["roomJoinedShort"] + " · " + s[roleKey(role)], c.accent)
            }
        }
    }
}

/** "{n} people", with the singular where English needs it. */
fun people(s: watch.katsodi.app.ui.theme.Strings, n: Int): String =
    s.format(if (n == 1) "androidPeopleOne" else "roomPeople", "n" to n.toString())

fun roleKey(role: MemberRole) = when (role) {
    MemberRole.Owner -> "roleOwner"
    MemberRole.Moderator -> "roleModerator"
    MemberRole.Member -> "roleMember"
}

/** The stage until the player arrives: the source and "Open source". */
@Composable
private fun Stage(room: RoomRecord) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val youtube = TextRules.youtubeVideoId(room.url)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(c.sunken, Shapes.card),
        contentAlignment = Alignment.Center,
    ) {
        if (youtube != null) {
            coil3.compose.AsyncImage(
                model = "https://i.ytimg.com/vi/$youtube/hqdefault.jpg",
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // A dark veil in every palette: the label sits on the picture, not on the page.
            Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
            if (room.url.isBlank()) {
                Text(s["stageNoSource"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    TextRules.parse(room.url)?.host.orEmpty(),
                    color = if (youtube != null) androidx.compose.ui.graphics.Color.White else c.text,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                KButton(s["stageOpenSource"], { openExternal(context, room.url) }, kind = ButtonKind.Primary, icon = "play")
            }
        }
    }
}

@Composable
private fun About(snapshot: RoomSnapshot) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val room = snapshot.room
    val owner = snapshot.profiles.firstOrNull { it.id == room.ownerId }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 24.dp)) {
        if (room.description.isNotBlank()) Text(room.description, color = c.text, style = MaterialTheme.typography.bodyLarge)
        if (owner != null) Text(s["roleOwner"] + ": " + owner.displayName, color = c.muted, style = MaterialTheme.typography.bodyMedium)
        Text(
            java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                .withLocale(java.util.Locale(s.language.code)).withZone(java.time.ZoneId.systemDefault()).format(room.createdAt),
            color = c.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        if (room.url.isNotBlank()) {
            Text(s["stageSource"] + ": " + TextRules.parse(room.url)?.host.orEmpty(), color = c.muted, style = MaterialTheme.typography.bodyMedium)
            KButton(s["stageOpenSource"], { openExternal(context, room.url) }, icon = "link")
        }
        Text(s["stageAboutPlayer"], color = c.faint, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun OutsideRoom(snapshot: RoomSnapshot, onSignIn: () -> Unit, onJoin: () -> Unit, busy: Boolean) {
    val s = K.strings
    val signedIn = snapshot.userId != null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(gutter()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RoomBar(snapshot)
        Stage(snapshot.room)
        About(snapshot)
        when {
            // Guests never see chat content.
            !signedIn -> StateMessage(s["roomSignInToJoin"], action = s["signIn"], onAction = onSignIn)
            snapshot.room.visibility == Visibility.Public ->
                KButton(s["roomJoin"], onJoin, kind = ButtonKind.Accent, large = true, enabled = !busy, icon = "signin")
            else -> StateMessage(s["inviteJoinTitle"])
        }
    }
}

@Composable
private fun MembersPanel(
    snapshot: RoomSnapshot,
    ui: RoomUi,
    vm: RoomViewModel,
    onProfile: (String) -> Unit,
    onConfirm: (Pair<String, String>) -> Unit,
) {
    val c = K.colors
    val s = K.strings
    val myRole = snapshot.roleOf(snapshot.userId)
    val people = snapshot.members.mapNotNull { m -> snapshot.profiles.firstOrNull { it.id == m.userId && !it.bot }?.let { m to it } }
        .sortedBy { (m, _) -> m.role.ordinal }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 24.dp)) {
        people.forEach { (member, profile) ->
            var menu by remember(member.userId) { mutableStateOf(false) }
            val me = member.userId == snapshot.userId
            val actions = buildList {
                if (!me && myRole == MemberRole.Owner && member.role == MemberRole.Member) add("promote")
                if (!me && myRole == MemberRole.Owner && member.role == MemberRole.Moderator) add("demote")
                if (!me && member.role != MemberRole.Owner &&
                    (myRole == MemberRole.Owner || (myRole == MemberRole.Moderator && member.role == MemberRole.Member))
                ) add("kick")
            }
            Row(
                Modifier.fillMaxWidth().clip(Shapes.card).clickable(role = Role.Button) { onProfile(profile.username) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PersonAvatar(profile.id, profile.displayName, profile.hasAvatar, vm.images, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        profile.displayName + if (me) " · " + s["chatYouMark"] else "",
                        color = c.text,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("@" + profile.username, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                Tag(s[roleKey(member.role)], if (member.role == MemberRole.Member) c.muted else c.accent)
                if (actions.isNotEmpty()) {
                    Box {
                        KIconButton(KIcons.get("more"), s["roomMembers"], { menu = true }, tint = c.muted)
                        DropdownMenu(menu, { menu = false }, containerColor = c.raised) {
                            actions.forEach { op ->
                                val key = when (op) {
                                    "promote" -> "modPromote"
                                    "demote" -> "modDemote"
                                    else -> "modKick"
                                }
                                DropdownMenuItem(
                                    text = { Text(s[key], color = if (op == "kick") c.danger else c.text) },
                                    onClick = {
                                        menu = false
                                        onConfirm(member.userId to op)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (snapshot.bots.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            snapshot.bots.forEach { bot ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonAvatar(bot.id, bot.displayName, false, vm.images, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    watch.katsodi.app.ui.components.EmojiText(
                        "🤖 " + bot.displayName,
                        color = c.text,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Tag(s[if (bot.guest) "roleGuestBot" else "roleRoomBot"])
                }
            }
        }
        if (myRole == MemberRole.Owner && snapshot.room.visibility == Visibility.Private) {
            Spacer(Modifier.height(8.dp))
            InvitePanel(snapshot, ui, vm)
        }
    }
}

/** Bot messages hidden in this chat (only on this device). */
@Composable
private fun HideBotsRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val c = K.colors
    val s = K.strings
    Row(
        Modifier.fillMaxWidth().clip(Shapes.card).background(c.raised)
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(KIcons.get("robot"), contentDescription = null, tint = c.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s["membersHideBots"], color = c.text, style = MaterialTheme.typography.titleSmall)
            Text(s["chatHideBotsHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Switch(
            checked = on,
            onCheckedChange = null,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedTrackColor = c.accent,
                checkedThumbColor = c.accentInk,
                uncheckedTrackColor = c.sunken,
                uncheckedThumbColor = c.muted,
                uncheckedBorderColor = c.line,
            ),
        )
    }
}

@Composable
private fun InvitePanel(snapshot: RoomSnapshot, ui: RoomUi, vm: RoomViewModel) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val dates = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
        .withLocale(java.util.Locale(s.language.code)).withZone(java.time.ZoneId.systemDefault())
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(s["inviteTitle"], color = c.text, style = MaterialTheme.typography.titleSmall)
        Text(s["inviteHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        val invite = ui.newInvite
        if (invite != null) {
            val shared = invite.link ?: invite.token
            Text(s[if (invite.link != null) "inviteLink" else "inviteCode"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            Text(shared, color = c.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.background(c.sunken, Shapes.small).padding(10.dp))
            if (invite.link == null) Text(s["inviteNoLink"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton(s[if (copied) "inviteCopied" else "inviteCopy"], {
                    clipboard.setText(AnnotatedString(shared))
                    copied = true
                }, icon = "copy")
                KButton(s["androidShare"], {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shared)
                    context.startActivity(Intent.createChooser(send, null))
                }, icon = "link")
            }
        }
        KButton(s["inviteCreate"], vm::createInvite, kind = ButtonKind.Accent, enabled = !ui.busy, icon = "plus")
        snapshot.invites.forEach { inv ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    s.format("inviteUses", "uses" to inv.uses.toString(), "max" to inv.maxUses.toString(), "date" to dates.format(inv.expiresAt)),
                    color = c.muted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                KButton(s["inviteRevoke"], { vm.revokeInvite(inv.id) }, kind = ButtonKind.Quiet)
            }
        }
    }
}

/** An avatar: the profile picture when there is one (memory only), else initials. */
@Composable
fun PersonAvatar(
    userId: String,
    name: String,
    hasAvatar: Boolean,
    images: watch.katsodi.app.data.media.PrivateImages,
    size: androidx.compose.ui.unit.Dp,
) {
    var bitmap by remember(userId) { mutableStateOf(if (hasAvatar) images.cached("/api/native/v1/profile-media/$userId/avatar") else null) }
    if (hasAvatar && bitmap == null) {
        LaunchedEffect(userId) { bitmap = images.avatar(userId) }
    }
    val picture = bitmap
    if (picture != null) {
        androidx.compose.foundation.Image(
            picture,
            contentDescription = name,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
    } else {
        watch.katsodi.app.ui.components.Avatar(name, size)
    }
}
