package watch.katsodi.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.domain.Collection
import watch.katsodi.app.domain.Text
import watch.katsodi.app.domain.Track
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.components.isPhone
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.Strings

private enum class Sort { Rank, Title, Artist }

fun shelfTitle(strings: Strings, shelf: Collection): String = when (shelf.titleKey) {
    "musicShelfChart" -> strings.format("musicShelfChart", "provider" to (shelf.provider ?: "").replaceFirstChar { it.uppercase() })
    else -> strings[shelf.titleKey]
}

/** Music (spec §7.8): shelves and the open collection as a playlist page, played by the personal player. */
@Composable
fun MusicScreen(vm: ShellViewModel, onRoom: (String) -> Unit, onSignIn: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val music by vm.music.collectAsStateWithLifecycle()
    val auth by vm.auth.collectAsStateWithLifecycle()
    val rooms by vm.roomsState.collectAsStateWithLifecycle()
    val musicRooms = rooms.rooms.filter { it.format == watch.katsodi.app.domain.RoomFormat.Music }
        .sortedByDescending { rooms.live[it.id] ?: 0 }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.Rank) }
    LaunchedEffect(Unit) {
        vm.loadMusic()
        vm.takeMusicShelf()?.let { open = it }
        if (!rooms.loaded) vm.refreshRooms()
    }
    val shelves = music.shelves
    val shelf = shelves.firstOrNull { it.key == open } ?: shelves.firstOrNull()
    val tracks = shelf?.tracks.orEmpty()
        .filter { query.isBlank() || Text.matchesSearch(query, listOf(it.title, it.artist)) }
        .let { list ->
            when (sort) {
                Sort.Rank -> list
                Sort.Title -> list.sortedBy { it.title.lowercase() }
                Sort.Artist -> list.sortedBy { it.artist.lowercase() }
            }
        }
    val tune by vm.tune.ui.collectAsStateWithLifecycle()
    // What plays leads the background, else the open playlist's cover.
    watch.katsodi.app.ui.shell.ScreenAmbient((tune.track?.cover ?: shelf?.tracks?.firstOrNull()?.cover)?.takeIf(String::isNotEmpty))
    val pad = gutter()

    fun listen(track: Track) {
        if (auth !is AuthState.SignedIn) {
            onSignIn()
            return
        }
        scope.launch { vm.listenInRoom(track)?.let(onRoom) }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PageHero(s["musicEyebrow"], s["musicDisplay"], s["musicAccent"], s["musicIntro"], Modifier.padding(horizontal = pad)) }
        // Open music rooms first: listening together is what this page is for; the collections follow.
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(s["musicRoomsOpen"], Modifier.padding(horizontal = pad))
                if (musicRooms.isNotEmpty()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(musicRooms.take(12), key = { it.id }) { room ->
                            watch.katsodi.app.ui.screens.RoomShelfCard(
                                room,
                                rooms.live[room.id] ?: 0,
                                onOpen = { onRoom(room.id) },
                                modifier = Modifier.animateItem(),
                                head = vm::roomHead,
                            )
                        }
                    }
                } else if (rooms.error != null && !rooms.loaded) {
                    StateMessage(s[rooms.error!!.messageKey], Modifier.padding(horizontal = pad), action = s["retry"], onAction = vm::refreshRooms)
                } else {
                    StateMessage(s[if (rooms.loaded) "musicRoomsNone" else "loading"], Modifier.padding(horizontal = pad))
                }
            }
        }
        item { SectionTitle(s["musicShelvesTitle"], Modifier.padding(horizontal = pad, vertical = 8.dp)) }
        if (shelves.isEmpty()) {
            item {
                val error = music.errorKey
                StateMessage(
                    s[error ?: "loading"],
                    Modifier.padding(horizontal = pad),
                    action = if (error != null) s["retry"] else null,
                    onAction = { vm.loadMusic(force = true) },
                )
            }
            return@LazyColumn
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shelves, key = { it.key }) { item ->
                    val chosen = item.key == shelf?.key
                    Column(Modifier.width(140.dp).clickable(role = Role.Tab) { open = item.key; query = "" }) {
                        Cover(item.tracks.firstOrNull()?.cover, Modifier.size(140.dp).border(if (chosen) 3.dp else 0.dp, if (chosen) c.focusRing else c.background, Shapes.card))
                        Spacer(Modifier.height(6.dp))
                        Text(shelfTitle(s, item), color = if (chosen) c.text else c.muted, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                }
            }
        }
        shelf ?: return@LazyColumn
        item {
            PlaylistHeader(shelf, vm, query, { query = it }, sort, { sort = it }, pad)
        }
        if (tracks.isEmpty()) item { StateMessage(s["musicEmpty"], Modifier.padding(horizontal = pad)) }
        itemsIndexed(tracks, key = { _, t -> shelf.key + t.id }) { i, track ->
            TrackRow(
                track = track,
                playable = track.kind != null,
                onPlay = { vm.tune.playList(tracks, i) },
                onPlayNext = { vm.tune.playNext(track) },
                onAdd = { vm.tune.add(track) },
                onListen = { listen(track) },
                onOpen = { openExternal(context, track.url) },
                modifier = Modifier.animateItem().padding(horizontal = pad),
            )
        }
    }
}

@Composable
private fun PlaylistHeader(
    shelf: Collection,
    vm: ShellViewModel,
    query: String,
    onQuery: (String) -> Unit,
    sort: Sort,
    onSort: (Sort) -> Unit,
    pad: androidx.compose.ui.unit.Dp,
) {
    val c = K.colors
    val s = K.strings
    val phone = isPhone()
    val total = shelf.tracks.sumOf { it.durationSeconds }
    Column(Modifier.padding(horizontal = pad).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Cover(shelf.tracks.firstOrNull()?.cover, Modifier.size(if (phone) 120.dp else 180.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(shelfTitle(s, shelf), color = c.text, style = MaterialTheme.typography.displayMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val meta = s.format("tuneTracks", "n" to shelf.tracks.size.toString()) +
                    if (total > 0) " · " + duration(total) else ""
                Text(meta, color = c.muted, style = MaterialTheme.typography.labelMedium)
                Text(
                    s.format("musicChecked", "date" to shelf.checked.take(10)) + if (shelf.stale) " · " + s["musicStale"] else "",
                    color = c.faint,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton(s["tunePlayAll"], { vm.tune.playList(shelf.tracks, 0) }, kind = ButtonKind.Primary, icon = "play")
            KButton(s["tuneShuffle"], { vm.tune.playList(shelf.tracks, 0, shuffled = true) }, icon = "shuffle")
        }
        KTextField(query, onQuery, s["tuneSearchPlaylist"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KChip(s["tuneSortRank"], sort == Sort.Rank, { onSort(Sort.Rank) })
            KChip(s["tuneSortTitle"], sort == Sort.Title, { onSort(Sort.Title) })
            KChip(s["tuneSortArtist"], sort == Sort.Artist, { onSort(Sort.Artist) })
        }
    }
}

@Composable
fun Cover(url: String?, modifier: Modifier = Modifier) {
    val c = K.colors
    Box(modifier.clip(Shapes.card).background(c.raised), contentAlignment = Alignment.Center) {
        if (!url.isNullOrEmpty()) {
            AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            androidx.compose.material3.Icon(KIcons.get("music", KIcons.Weight.Fill), null, tint = c.faint)
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    playable: Boolean,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAdd: () -> Unit,
    onListen: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = K.colors
    val s = K.strings
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().alpha(if (playable) 1f else 0.5f).clickable(enabled = playable, role = Role.Button, onClick = onPlay).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(track.rank.toString(), color = c.faint, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(32.dp))
        Cover(track.cover, Modifier.size(56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (playable) track.artist else s["tuneNoPlayer"],
                color = c.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (track.plays > 0) {
                Text(s.format("musicPlays", "n" to "%,d".format(track.plays)), color = c.faint, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (track.durationSeconds > 0) Text(duration(track.durationSeconds), color = c.muted, style = MaterialTheme.typography.labelSmall)
        Box {
            KIconButton(KIcons.get("more"), s["tuneMore"], { menu = true }, tint = c.muted)
            DropdownMenu(menu, { menu = false }, containerColor = c.raised) {
                if (playable) {
                    DropdownMenuItem(text = { Text(s["tunePlayNext"]) }, onClick = { menu = false; onPlayNext() })
                    DropdownMenuItem(text = { Text(s["tuneAddToQueue"]) }, onClick = { menu = false; onAdd() })
                    DropdownMenuItem(text = { Text(s["musicListen"]) }, onClick = { menu = false; onListen() })
                }
                if (track.url.isNotEmpty()) DropdownMenuItem(text = { Text(s["tuneOpenSource"]) }, onClick = { menu = false; onOpen() })
            }
        }
    }
}
