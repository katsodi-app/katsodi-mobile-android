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
                    details?.title ?: if (snapshot.room.url.isBlank()) s["musicRoomNothing"] else TextRules.parse(snapshot.room.url)?.host.orEmpty(),
                    color = c.text,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (ui.stuck) s["playerFailed"] else details?.author.orEmpty(),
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
            if (snapshot.canModerate && snapshot.queue.isNotEmpty()) {
                KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], { vm.playNow(snapshot.queue.first().id) })
            }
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (snapshot.canModerate) {
                KButton(s["musicRoomPlayAll"], vm::playAll, kind = ButtonKind.Primary, icon = "play", enabled = !busy && snapshot.queue.isNotEmpty())
                KButton(s["musicRoomMix"], { mixing = true }, icon = "shuffle", enabled = !busy)
            }
            KButton(s["addMusicTitle"], { adding = !adding }, icon = "plus")
            if (snapshot.canModerate && MusicRoomRules.duplicates(snapshot.queue).isNotEmpty()) {
                KButton(s["musicRoomDedupe"], vm::dedupe, kind = ButtonKind.Quiet, enabled = !busy)
            }
        }
        if (adding) {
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
            Row(
                Modifier.fillMaxWidth().clickable(enabled = snapshot.canModerate && !busy, role = Role.Button) { vm.playNow(item.id) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(d?.cover, Modifier.size(52.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d?.title ?: TextRules.parse(item.url)?.host.orEmpty(), color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(d?.author.orEmpty(), color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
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
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val ui by vm.playback.ui.collectAsStateWithLifecycle()
    val details = ui.details
    var lyrics by remember(details?.title) { mutableStateOf<Lyrics?>(null) }
    var lyricsDone by remember(details?.title) { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(details?.title, showLyrics) {
        if (!showLyrics || details == null || lyricsDone) return@LaunchedEffect
        lyrics = vm.lyrics(details)
        lyricsDone = true
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surfaceElevated) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!showLyrics) Cover(details?.cover, Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f))
            Text(details?.title ?: s["musicRoomNothing"], color = c.text, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(details?.author.orEmpty(), color = c.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            if (TextRules.syncSource(snapshot.room.url) == "spotify") Text(s["musicRoomSpotifyNote"], color = c.faint, style = MaterialTheme.typography.bodySmall)
            if (showLyrics) {
                LyricsView(lyrics, lyricsDone, ui.position, Modifier.fillMaxWidth().height(320.dp))
            }
            watch.katsodi.app.ui.components.KSlider(
                value = if (dragging) drag else ui.position.toFloat().coerceIn(0f, ui.duration.toFloat().coerceAtLeast(1f)),
                onValueChange = { dragging = true; drag = it },
                onValueChangeFinished = { dragging = false; vm.playback.seek(drag.toDouble()) },
                valueRange = 0f..ui.duration.toFloat().coerceAtLeast(1f),
                enabled = ui.canControl && ui.duration > 0,
            )
            Row(Modifier.fillMaxWidth()) {
                Text(duration(ui.position.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text(duration(ui.duration.toInt()), color = c.muted, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KIconButton(KIcons.get("text"), s["musicRoomLyrics"], { showLyrics = !showLyrics }, tint = if (showLyrics) c.accent else c.muted)
                KIconButton(
                    KIcons.get(if (ui.playing) "pause" else "play", KIcons.Weight.Fill),
                    s[if (ui.playing) "tunePause" else "tunePlay"],
                    vm.playback::toggle,
                    tint = c.lightInk,
                    fill = c.light,
                )
                if (snapshot.canModerate && snapshot.queue.isNotEmpty()) {
                    KIconButton(KIcons.get("next", KIcons.Weight.Fill), s["musicRoomNext"], { vm.playNow(snapshot.queue.first().id) })
                }
                if (snapshot.room.url.isNotBlank()) {
                    KIconButton(
                        KIcons.get("plus"),
                        s.format("playerKeepTrack", "provider" to (details?.provider ?: TextRules.parse(snapshot.room.url)?.host.orEmpty())),
                        { openExternal(context, snapshot.room.url) },
                        tint = c.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsView(lyrics: Lyrics?, done: Boolean, position: Double, modifier: Modifier) {
    val c = K.colors
    val s = K.strings
    when {
        !done -> Text(s["lyricsLoading"], color = c.muted, modifier = modifier)
        lyrics == null -> Text(s["lyricsNone"], color = c.muted, modifier = modifier)
        lyrics.instrumental -> Text(s["lyricsInstrumental"], color = c.muted, modifier = modifier)
        lyrics.synced.isEmpty() -> Column(modifier) {
            Text(lyrics.plain ?: s["lyricsNone"], color = c.text, style = MaterialTheme.typography.bodyLarge)
        }
        else -> {
            val current = lyrics.lineAt(position)
            val list = rememberLazyListState()
            LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
            Column(modifier) {
                LazyColumn(Modifier.weight(1f), state = list) {
                    itemsIndexed(lyrics.synced) { i, (_, text) ->
                        // Inactive lines at 30 % opacity, the sung line full.
                        val alpha by animateFloatAsState(if (i == current) 1f else 0.3f, label = "line")
                        Text(
                            text.ifBlank { "♪" },
                            color = c.text,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.alpha(alpha).padding(vertical = 6.dp),
                        )
                    }
                }
                Text(s["lyricsSource"], color = c.faint, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
