package watch.katsodi.app.ui.room

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.Lyrics
import watch.katsodi.app.domain.MusicMode
import watch.katsodi.app.domain.MusicRoomRules
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.music.Cover
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.theme.K

/** A music room's player bar (desktop 2026-11-22 design): what plays, transport, full player. */
@Composable
fun MusicRoomBar(snapshot: RoomSnapshot, vm: RoomViewModel, onOpen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val ui by vm.playback.ui.collectAsStateWithLifecycle()
    val details = ui.details
    // The album cover flows behind the whole room (desktop: the cover field).
    watch.katsodi.app.ui.shell.ScreenAmbient(details?.cover?.takeIf(String::isNotEmpty))
    Column {
        Row(
            Modifier.fillMaxWidth().background(c.raised, Shapes.card)
                .clickable(role = Role.Button, onClickLabel = s["musicRoomOpenPlayer"], onClick = onOpen).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                // The player itself is kept attached and 1 dp visible (audio only), centred under
                // the cover so the rounded corners never show it.
                if (ui.plan != null) PlayerSurface(vm.playerHost, Modifier.size(1.dp))
                Cover(details?.cover, Modifier.size(52.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    details?.title ?: (if (ui.personal) ui.ownUrl.orEmpty() else snapshot.room.url).let { url ->
                        if (url.isBlank()) s["musicRoomNothing"] else TextRules.parse(url)?.host.orEmpty()
                    },
                    color = c.text,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        ui.stuck -> s["playerFailed"]
                        // "Everyone their own": what plays is this person's alone.
                        ui.personal && ui.ownChosen -> listOf(s["playingForMe"], details?.author.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                        ui.personal -> s["ownMusicEmpty"]
                        else -> details?.author.orEmpty()
                    },
                    color = if (ui.stuck) c.warning else c.muted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            if (ui.plan != null) {
                KIconButton(
                    KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                    s[if (ui.playing) "tunePause" else "tunePlay"],
                    vm.playback::toggle,
                    tint = c.lightInk,
                    fill = c.light,
                )
            }
            if (ui.personal && snapshot.queue.isNotEmpty()) {
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], vm.playback::nextOwn)
            } else if (!ui.personal && snapshot.canModerate && snapshot.queue.isNotEmpty()) {
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], { vm.playNow(snapshot.queue.first().id) })
            }
        }
    }
}

/**
 * Owner and moderators of a music room: one shared player, or everyone their
 * own (migration 3400). The change reaches everyone with the room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MusicModeSetting(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    val own = snapshot.room.musicMode == MusicMode.Own
    Column(Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s["musicModeSetting"], color = c.text, style = MaterialTheme.typography.titleSmall)
        Text(s["musicModeSettingHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton(
                s["musicModeSynced"],
                { vm.setMusicMode(MusicMode.Synced) },
                kind = if (!own) ButtonKind.Accent else ButtonKind.Ghost,
                icon = "friends",
                enabled = !busy && own,
            )
            KButton(
                s["musicModeOwn"],
                { vm.setMusicMode(MusicMode.Own) },
                kind = if (own) ButtonKind.Accent else ButtonKind.Ghost,
                icon = "headphones",
                enabled = !busy && !own,
            )
        }
        // Members add and play tracks, or only the hosts do (migration 3500). The queue stays.
        Row(
            Modifier.fillMaxWidth().toggleable(snapshot.room.membersQueue, enabled = !busy, role = Role.Switch) { vm.setMembersQueue(it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s["membersQueue"], color = c.text, style = MaterialTheme.typography.titleSmall)
                Text(s["membersQueueHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(12.dp))
            androidx.compose.material3.Switch(
                checked = snapshot.room.membersQueue,
                onCheckedChange = null,
                enabled = !busy,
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
}

/** The playlist page of a music room: hero, actions, rows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicRoomPanel(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val player by vm.playback.ui.collectAsStateWithLifecycle()
    // "Everyone their own": the queue is shared, a track plays only on this device, for anyone.
    val own = snapshot.room.ownMusic
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var mixing by remember { mutableStateOf(false) }
    val names = remember(snapshot.profiles) { snapshot.profiles.associate { it.id to it.displayName } }
    LaunchedEffect(snapshot.queue.size, tracks.size) { vm.loadTracks() }
    val total = snapshot.queue.sumOf { tracks[it.id]?.durationSeconds ?: 0.0 }
    val rows = snapshot.queue.filter { item ->
        val d = tracks[item.id]
        query.isBlank() || TextRules.matchesSearch(query, listOf(d?.title.orEmpty(), d?.author.orEmpty(), item.url))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            // The cover: what plays, or a 2×2 mosaic of the first track covers.
            val covers = snapshot.queue.mapNotNull { tracks[it.id]?.cover?.takeIf(String::isNotEmpty) }.take(4)
            if (covers.size == 4) {
                Column(Modifier.size(120.dp)) {
                    Row(Modifier.weight(1f)) { Cover(covers[0], Modifier.weight(1f).aspectRatio(1f)); Cover(covers[1], Modifier.weight(1f).aspectRatio(1f)) }
                    Row(Modifier.weight(1f)) { Cover(covers[2], Modifier.weight(1f).aspectRatio(1f)); Cover(covers[3], Modifier.weight(1f).aspectRatio(1f)) }
                }
            } else {
                Cover(covers.firstOrNull(), Modifier.size(120.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(snapshot.room.name, color = c.text, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val (h, m) = MusicRoomRules.length(total)
                val length = if (h > 0) s.format("musicRoomHours", "h" to h.toString(), "m" to m.toString()) else s.format("musicRoomMinutes", "m" to m.toString())
                Text(
                    s.format("musicRoomTracks", "n" to snapshot.queue.size.toString()) + if (total > 0) " · $length" else "",
                    color = c.muted,
                    style = MaterialTheme.typography.labelMedium,
                )
                snapshot.profiles.firstOrNull { it.id == snapshot.room.ownerId }?.let {
                    Text(s.format("musicRoomPlaylistOf", "owner" to it.displayName), color = c.faint, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (snapshot.canModerate && !snapshot.room.closed) MusicModeSetting(snapshot, vm, busy)
        if (own) Text(s[if (player.ownChosen) "ownMusicHint" else "ownMusicEmpty"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (own) {
                KButton(s["musicRoomPlayAll"], vm::playAll, kind = ButtonKind.Primary, icon = "play", enabled = snapshot.queue.isNotEmpty())
            } else if (snapshot.canModerate) {
                KButton(s["musicRoomPlayAll"], vm::playAll, kind = ButtonKind.Primary, icon = "play", enabled = !busy && snapshot.queue.isNotEmpty())
            }
            if (snapshot.canModerate) {
                KButton(s["musicRoomMix"], { mixing = true }, icon = "shuffle", enabled = !busy)
            }
            if (snapshot.canAddQueue) KButton(s["addMusicTitle"], { adding = !adding }, icon = "plus")
            if (snapshot.canModerate && MusicRoomRules.duplicates(snapshot.queue).isNotEmpty()) {
                KButton(s["musicRoomDedupe"], vm::dedupe, kind = ButtonKind.Quiet, enabled = !busy)
            }
        }
        if (!snapshot.canAddQueue) {
            Text(s[if (own) "membersQueueClosedOwn" else "membersQueueClosed"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (adding && snapshot.canAddQueue) {
            Text(s["addMusicAbout"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                KTextField(link, { link = it.trim() }, s["musicRoomAdd"], Modifier.weight(1f), icon = "link", maxLength = 2048)
                Spacer(Modifier.width(8.dp))
                KButton(s["queueAdd"], { if (vm.addMusic(link)) link = "" }, kind = ButtonKind.Accent, enabled = !busy)
            }
        }
        if (mixing) {
            Column(Modifier.background(c.raised, Shapes.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s["mixAbout"], color = c.text, style = MaterialTheme.typography.bodyMedium)
                val authors = snapshot.queue.mapNotNull { it.addedBy }.distinct()
                if (authors.size < 2) Text(s["mixNeedsTwo"], color = c.warning, style = MaterialTheme.typography.bodySmall)
                else Text(s.format("musicRoomMixOf", "names" to authors.mapNotNull { names[it] }.joinToString(", ")), color = c.muted, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KButton(s["mixDo"], { mixing = false; vm.mix() }, kind = ButtonKind.Accent, enabled = authors.size >= 2 && !busy)
                    KButton(s["cancel"], { mixing = false }, kind = ButtonKind.Quiet)
                }
            }
        }
        KTextField(query, { query = it }, s["musicRoomSearch"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
        if (snapshot.queue.isEmpty()) StateMessage(s["musicRoomEmpty"])
        else if (rows.isEmpty()) StateMessage(s["musicRoomNothingFound"])
        rows.forEach { item ->
            val d = tracks[item.id]
            val mine = item.addedBy == snapshot.userId
            val playingHere = own && player.ownItem == item.id
            val rowModifier = if (own) {
                Modifier.fillMaxWidth()
                    .background(if (playingHere) c.raised else androidx.compose.ui.graphics.Color.Transparent, Shapes.card)
                    .clickable(role = Role.Button, onClickLabel = s[if (playingHere) "playingForMe" else "playForMe"]) { vm.playback.playOwn(item) }
                    .padding(vertical = 4.dp)
            } else {
                Modifier.fillMaxWidth().clickable(enabled = snapshot.canModerate && !busy, role = Role.Button) { vm.playNow(item.id) }.padding(vertical = 4.dp)
            }
            Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
                Cover(d?.cover, Modifier.size(52.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d?.title ?: TextRules.parse(item.url)?.host.orEmpty(), color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(d?.author.orEmpty(), color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    if (playingHere) Text(s["playingForMe"], color = c.accent, style = MaterialTheme.typography.labelSmall)
                    names[item.addedBy]?.let { Text(s.format("musicRoomAddedBy", "name" to it), color = c.faint, style = MaterialTheme.typography.labelSmall) }
                }
                d?.durationSeconds?.takeIf { it > 0 }?.let { Text(duration(it.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall) }
                if (snapshot.canModerate || mine) KIconButton(KIcons.get("trash"), s["queueRemove"], { if (!busy) vm.removeFromQueue(item.id) }, tint = c.muted)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** The full player of a music room: cover, timeline, transport and synced lyrics (LRCLIB). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicRoomPlayerSheet(snapshot: RoomSnapshot, vm: RoomViewModel, onDismiss: () -> Unit) {
    val s = K.strings
    val context = LocalContext.current
    val ui by vm.playback.ui.collectAsStateWithLifecycle()
    val details = ui.details
    val white = androidx.compose.ui.graphics.Color.White
    val dim = white.copy(alpha = 0.6f)
    val source = if (ui.personal) ui.ownUrl.orEmpty() else snapshot.room.url
    val note = listOfNotNull(
        s[if (ui.ownChosen) "playingForMe" else "ownMusicEmpty"].takeIf { ui.personal },
        s["musicRoomSpotifyNote"].takeIf { TextRules.syncSource(source) == "spotify" },
    ).joinToString(" · ").ifEmpty { null }
    watch.katsodi.app.ui.music.FullPlayer(
        cover = details?.cover,
        title = details?.title ?: s["musicRoomNothing"],
        artist = details?.author.orEmpty(),
        position = ui.position,
        duration = ui.duration,
        canSeek = ui.canControl && ui.duration > 0,
        onSeek = vm.playback::seek,
        lyricsKey = details?.let { it.title + "\u0000" + it.author }.orEmpty(),
        loadLyrics = { details?.let { vm.lyrics(it) } },
        onDismiss = onDismiss,
        note = note,
        transport = {
            if (ui.personal && snapshot.queue.isNotEmpty()) {
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], vm.playback::nextOwn, tint = white)
            } else if (!ui.personal && snapshot.canModerate && snapshot.queue.isNotEmpty()) {
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], { vm.playNow(snapshot.queue.first().id) }, tint = white)
            }
            KIconButton(
                KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                s[if (ui.playing) "tunePause" else "tunePlay"],
                vm.playback::toggle,
                tint = androidx.compose.ui.graphics.Color.Black,
                fill = white,
            )
            if (source.isNotBlank()) {
                KIconButton(
                    KIcons.get("plus"),
                    s.format("playerKeepTrack", "provider" to (details?.provider ?: TextRules.parse(source)?.host.orEmpty())),
                    { openExternal(context, source) },
                    tint = dim,
                )
            }
        },
    )
}

