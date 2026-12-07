package watch.katsodi.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.Text
import watch.katsodi.app.domain.VideoHit
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.Tag
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.screens.RoomArt
import watch.katsodi.app.ui.screens.RoomCard
import watch.katsodi.app.ui.theme.LocalBundled
import watch.katsodi.app.ui.theme.K

private enum class SearchTab { All, Videos, Rooms, Fandoms }

private sealed interface VideoState {
    data object Idle : VideoState
    data object Loading : VideoState
    data class Done(val videos: List<VideoHit>) : VideoState
    data class Failed(val key: String) : VideoState
}

/** Search (spec §7.5): rooms and fandoms locally, videos from GET search (signed in). */
@Composable
fun SearchScreen(
    vm: ShellViewModel,
    onClose: () -> Unit,
    onRoom: (String) -> Unit,
    onFandom: (String) -> Unit,
    onWatchTogether: (url: String, title: String) -> Unit,
    onSignIn: () -> Unit,
) {
    val c = K.colors
    val s = K.strings
    val auth by vm.auth.collectAsStateWithLifecycle()
    val rooms by vm.roomsState.collectAsStateWithLifecycle()
    val saved by vm.savedRooms.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(SearchTab.All) }
    var videos by remember { mutableStateOf<VideoState>(VideoState.Idle) }
    val focus = remember { FocusRequester() }
    val signedIn = auth is AuthState.SignedIn
    val typed = query.trim().length >= 2

    LaunchedEffect(Unit) { focus.requestFocus() }
    // Debounced 350 ms; a newer query cancels the older request.
    LaunchedEffect(query, signedIn) {
        if (!typed || !signedIn) {
            videos = VideoState.Idle
            return@LaunchedEffect
        }
        delay(350)
        videos = VideoState.Loading
        videos = when (val result = vm.people.searchVideos(query.trim().take(120))) {
            is ApiResult.Ok -> VideoState.Done(result.value)
            is ApiResult.Failed -> VideoState.Failed("searchVideosFailed")
        }
    }

    val roomMatches = if (!typed) emptyList() else rooms.rooms.filter {
        Text.matchesSearch(query, listOf(it.name, it.description, vm.bundled.fandom(it.fandomId)?.name.orEmpty()))
    }
    val fandomMatches = if (!typed) emptyList() else vm.bundled.fandoms.filter { Text.matchesSearch(query, listOf(it.name)) }
    val limit = if (tab == SearchTab.All) 8 else Int.MAX_VALUE

    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = gutter()), verticalAlignment = Alignment.CenterVertically) {
            KIconButton(KIcons.get("back"), s["close"], onClose)
            KTextField(
                query,
                { query = it },
                s["searchPlaceholder"],
                Modifier.weight(1f).focusRequester(focus),
                icon = "search",
                maxLength = 120,
                trailing = if (query.isEmpty()) null else {
                    { KIconButton(KIcons.get("close"), s["androidSearchClear"], { query = "" }, tint = c.muted) }
                },
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = gutter()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KChip(s["searchAll"], tab == SearchTab.All, { tab = SearchTab.All })
            KChip(s["searchTabVideos"], tab == SearchTab.Videos, { tab = SearchTab.Videos })
            KChip(s["searchTabRooms"], tab == SearchTab.Rooms, { tab = SearchTab.Rooms })
            KChip(s["searchTabFandoms"], tab == SearchTab.Fandoms, { tab = SearchTab.Fandoms })
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = gutter(), vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!typed) {
                item { Text(s["searchHintAll"], color = c.muted, style = MaterialTheme.typography.bodyMedium) }
                // Before typing: the rooms open now, a real list to start from (the app keeps no search history).
                val open = rooms.rooms.sortedByDescending { rooms.live[it.id] ?: 0 }.take(8)
                if (open.isNotEmpty() && tab != SearchTab.Fandoms && tab != SearchTab.Videos) {
                    item { SectionTitle(s["homeRooms"], Modifier.padding(top = 12.dp)) }
                    items(open, key = { "o" + it.id }) { room -> RoomRow(room, rooms.live[room.id] ?: 0) { onRoom(room.id) } }
                }
                return@LazyColumn
            }
            val all = tab == SearchTab.All
            // On "All" a kind with no matches is left out; one line says when nothing matched at all.
            val videosQuiet = videos is VideoState.Done && (videos as VideoState.Done).videos.isEmpty()
            val localQuiet = roomMatches.isEmpty() && fandomMatches.isEmpty()
            val nothing = localQuiet && (!signedIn || videosQuiet)
            if (all && nothing) {
                item { Text(s["searchEmpty"], color = c.muted, style = MaterialTheme.typography.bodyLarge) }
            }
            if (tab == SearchTab.Videos || (all && !videosQuiet)) {
                item { SectionTitle(s["searchVideos"]) }
                when (val v = videos) {
                    VideoState.Idle -> item {
                        if (!signedIn) StateMessage(s["searchVideosSignIn"], action = s["signIn"], onAction = onSignIn)
                    }
                    VideoState.Loading -> item { Text(s["loading"], color = c.muted) }
                    is VideoState.Failed -> item { StateMessage(s[v.key]) }
                    is VideoState.Done -> {
                        if (v.videos.isEmpty()) item { StateMessage(s["searchVideosNone"]) }
                        items(v.videos.take(if (tab == SearchTab.All) 4 else 60), key = { "v" + it.url }) { video ->
                            VideoRow(video) { onWatchTogether(video.url, video.title) }
                        }
                    }
                }
            }
            if (tab == SearchTab.Rooms || (all && roomMatches.isNotEmpty())) {
                item { SectionTitle(s["searchTabRooms"]) }
                if (roomMatches.isEmpty()) item { Text(s["searchEmpty"], color = c.muted) }
                items(roomMatches.take(limit), key = { "r" + it.id }) { room ->
                    RoomCard(room, saved.any { it.roomId == room.id }, { onRoom(room.id) }, { vm.toggleSaved(room) }, people = rooms.live[room.id] ?: 0)
                }
            }
            if (tab == SearchTab.Fandoms || (all && fandomMatches.isNotEmpty())) {
                item { SectionTitle(s["searchTabFandoms"]) }
                if (fandomMatches.isEmpty()) item { Text(s["searchEmpty"], color = c.muted) }
                items(fandomMatches.take(limit), key = { "f" + it.id }) { fandom ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onFandom(fandom.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Poster(fandom, Modifier.width(44.dp).aspectRatio(2f / 3f), Shapes.small)
                        Spacer(Modifier.width(12.dp))
                        Text(fandom.name, color = c.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoRow(video: VideoHit, onWatch: () -> Unit) {
    val c = K.colors
    val s = K.strings
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onWatch), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f).background(c.raised, Shapes.small)) {
            if (video.cover.isNotEmpty()) {
                AsyncImage(video.cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
            val badge = when {
                video.live -> s["roomLive"]
                video.durationSeconds > 0 -> duration(video.durationSeconds)
                else -> null
            }
            if (badge != null) {
                Text(
                    badge,
                    color = c.text,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(c.scrim, Shapes.tiny).padding(horizontal = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(video.title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(video.author, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tag(if (video.source == "youtube") "YouTube" else "Rutube")
        }
        // The row's one action, named for TalkBack; it no longer squeezes (and clipped) a labelled button.
        KIconButton(KIcons.get("play"), s["searchWatchTogether"], onWatch, tint = c.accent)
    }
}

/** A room as one line: its picture, its name, and its fandom and format. */
@Composable
private fun RoomRow(room: RoomRecord, people: Int, onOpen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val fandom = LocalBundled.current.fandom(room.fandomId)
    Row(
        Modifier.fillMaxWidth().clip(Shapes.small).clickable(role = Role.Button, onClick = onOpen).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoomArt(room, Modifier.size(56.dp), Shapes.small)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // User content: plain text only.
            Text(room.name, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Who is inside now, when anyone is, in place of the format.
            Text(
                (fandom?.name ?: s["roomOther"]) + " · " +
                    if (people > 0) s.format("roomInside", "count" to people.toString())
                    else s[if (room.format == RoomFormat.Music) "roomMusic" else "roomVideo"],
                color = if (people > 0) c.text else c.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun duration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val sec = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
