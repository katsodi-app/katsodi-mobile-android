package watch.katsodi.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.BrandMarks
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled

/** A service in the slideshow: its name (a brand, not translated) and its mark, if there is one. */
private data class Service(val name: String, val mark: String?)

/** "Watch and listen together", as groups: title key, services, an optional note key, the card's tint. */
private data class ServiceGroup(val title: String, val services: List<Service>, val note: String?, val tint: Long)

// Each group's colour is its services' shared brand hue.
@Suppress("MagicNumber")
private val SERVICE_GROUPS = listOf(
    ServiceGroup(
        "homeGroupSync",
        listOf(
            Service("YouTube", "youtube"), Service("VK Video", "vk"), Service("Twitch", "twitch"), Service("Vimeo", "vimeo"),
            Service("RUTUBE", null), Service("OK", "ok"), Service("TikTok", "tiktok"), Service("SoundCloud", "soundcloud"),
        ),
        "homeServiceSync",
        0xFFFF3B30,
    ),
    ServiceGroup(
        "homeGroupOwn",
        listOf(
            Service("Netflix", "netflix"), Service("HBO Max", "hbomax"), Service("prime video", null),
            Service("Disney+", null), Service("Crunchyroll", "crunchyroll"),
        ),
        "androidServicesOwnApp",
        0xFF7B5CFF,
    ),
    ServiceGroup(
        "homeGroupMusic",
        listOf(Service("Spotify", "spotify"), Service("YouTube", "youtube"), Service("SoundCloud", "soundcloud")),
        "homeServiceMusic",
        0xFF1ED760,
    ),
    ServiceGroup("homeGroupBrowser", emptyList(), "homeServiceBrowser", 0xFF3B82F6),
)

private enum class HomeFilter { All, Video, Music }


/** Home (spec §7.2). Starts from bundled data; the room shelf fills when /rooms answers. */
@Composable
fun HomeScreen(
    vm: ShellViewModel,
    onFandom: (String) -> Unit,
    onAllFandoms: () -> Unit,
    onAllRooms: () -> Unit,
    onRoom: (String) -> Unit,
    onCreate: () -> Unit,
    onSearch: () -> Unit,
    onDraft: (String) -> Unit,
    /** Opens Music, on a collection when one is given. */
    onMusic: (String?) -> Unit = {},
    onSignIn: () -> Unit = {},
) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rooms by vm.roomsState.collectAsStateWithLifecycle()
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val saved by vm.savedRooms.collectAsStateWithLifecycle()
    val forYou by vm.forYou.collectAsStateWithLifecycle()
    val music by vm.music.collectAsStateWithLifecycle()
    val auth by vm.auth.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(HomeFilter.All) }
    val pad = gutter()
    // Again when the session settles: a request before it may go without the account.
    androidx.compose.runtime.LaunchedEffect(s.language.code, auth) {
        vm.loadMusic()
        vm.refreshForYou(s.language.code)
    }
    val picks = forYou.filter {
        filter == HomeFilter.All || (it.room.format == RoomFormat.Music) == (filter == HomeFilter.Music)
    }
    fun listen(track: watch.katsodi.app.domain.Track) {
        if (auth !is watch.katsodi.app.data.auth.AuthState.SignedIn) onSignIn()
        else scope.launch { vm.listenInRoom(track)?.let(onRoom) }
    }
    val shown = rooms.rooms.filter {
        when (filter) {
            HomeFilter.All -> true
            HomeFilter.Video -> it.format == RoomFormat.Video
            HomeFilter.Music -> it.format == RoomFormat.Music
        }
    }.sortedByDescending { rooms.live[it.id] ?: 0 } // rooms with people first, newest first otherwise (stable sort)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // The greeting by the local clock, then the headline (desktop Home).
                val hour = androidx.compose.runtime.remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
                val greeting = s[
                    when {
                        hour < 5 -> "homeNight"
                        hour < 12 -> "homeMorning"
                        hour < 18 -> "homeAfternoon"
                        hour < 23 -> "homeEvening"
                        else -> "homeNight"
                    },
                ]
                watch.katsodi.app.ui.components.DisplayTitle(greeting + ", " + s["homeDisplay"].replaceFirstChar { it.lowercase() }, s["homeAccent"])
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    KButton(s["homeCreate"], onCreate, kind = ButtonKind.Accent, icon = "plus")
                    Row(
                        Modifier.weight(1f).clip(Shapes.small).background(c.raised)
                            .clickable(role = Role.Button, onClick = onSearch).padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(KIcons.get("search"), null, tint = c.muted, modifier = Modifier.size(18.dp))
                        Text(
                            s["searchPlaceholder"],
                            color = c.muted,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KChip(s["androidHomeAll"], filter == HomeFilter.All, { filter = HomeFilter.All })
                    KChip(s["roomVideo"], filter == HomeFilter.Video, { filter = HomeFilter.Video })
                    KChip(s["roomMusic"], filter == HomeFilter.Music, { filter = HomeFilter.Music })
                }
            }
        }
        // Saved rooms as quick tiles, two per row.
        val quick = rooms.rooms.filter { r -> saved.any { it.roomId == r.id } }
            .filter { filter == HomeFilter.All || (it.format == RoomFormat.Music) == (filter == HomeFilter.Music) }
            .take(6)
        if (quick.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    quick.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { QuickTile(it, Modifier.weight(1f)) { onRoom(it.id) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        // Picked for this person first, then what is open now.
        if (picks.isNotEmpty()) item { ForYouShelf(picks, pad, onAllRooms, onRoom) }
        // Rooms: they are what Home is for; what works with Katsodi comes after the fandoms.
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(s["homeRooms"], Modifier.padding(horizontal = pad)) { KButton(s["homeRoomsAll"], onAllRooms, kind = ButtonKind.Quiet) }
                when {
                    shown.isNotEmpty() -> LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shown.take(12), key = { it.id }) { room ->
                            RoomShelfCard(room, rooms.live[room.id] ?: 0, onOpen = { onRoom(room.id) }, modifier = Modifier.animateItem(), head = vm::roomHead)
                        }
                    }
                    rooms.error != null && !rooms.loaded -> StateMessage(
                        s[rooms.error!!.messageKey],
                        Modifier.padding(horizontal = pad),
                        action = s["retry"],
                        onAction = vm::refreshRooms,
                    )
                    rooms.loaded -> StateMessage(s["roomsEmpty"], Modifier.padding(horizontal = pad))
                    else -> TileSkeletons(pad, s["loading"])
                }
            }
        }
        // Music: the collections as covers, then trending and popular tracks.
        if (filter != HomeFilter.Video && music.shelves.isNotEmpty()) {
            item { CollectionsShelf(music.shelves, pad, onMusic) }
            item { TrackShelf(music.shelves.firstOrNull { it.key == "trending" }, pad, onMusic, ::listen) }
            item { TrackShelf(music.shelves.firstOrNull { it.key == "popular" }, pad, onMusic, ::listen) }
        }
        if (drafts.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(s["homeDrafts"])
                    drafts.take(3).forEach { draft ->
                        Text(
                            draft.name.ifEmpty { s["createUntitled"] } + " · " + s["draftLocal"],
                            color = c.text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.clickable(role = Role.Button) { onDraft(draft.id) }.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
        if (filter != HomeFilter.Music) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle(s["homeFandoms"], Modifier.padding(horizontal = pad)) {
                        KButton(s["homeFandomsAll"], onAllFandoms, kind = ButtonKind.Quiet)
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(vm.bundled.fandoms.take(24), key = { it.id }) { fandom ->
                            Column(Modifier.width(128.dp).clickable(role = Role.Button) { onFandom(fandom.id) }) {
                                Poster(fandom, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                                Spacer(Modifier.height(8.dp))
                                Text(fandom.name, color = c.text, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        item { ServicesSlideshow(pad) }
        item {
            Row(
                Modifier.padding(horizontal = pad).fillMaxWidth().clip(Shapes.panel)
                    .background(Brush.linearGradient(listOf(Color(0xFF5865F2).copy(alpha = 0.32f), c.panel)))
                    .clickable(role = Role.Button) { openExternal(context, Links.DISCORD) }
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s["freeWatchTitle"], color = c.text, style = MaterialTheme.typography.titleLarge)
                    Text(s["freeWatchLead"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
                    Text(s["freeWatchJoin"] + "  →", color = c.text, style = MaterialTheme.typography.labelLarge)
                }
                Icon(BrandMarks.get("discord"), null, tint = Color(0xFF8C95FF), modifier = Modifier.size(36.dp))
            }
        }
    }
}

/**
 * While /rooms loads: the shelf's own tiles, empty, so nothing jumps when the
 * rooms arrive. TalkBack hears [label] once.
 */
@Composable
private fun TileSkeletons(pad: androidx.compose.ui.unit.Dp, label: String) {
    val c = K.colors
    Row(
        Modifier.padding(horizontal = pad).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(2) {
            Box(Modifier.width(300.dp).height(184.dp).clip(RoundedCornerShape(22.dp)).background(c.raised))
        }
    }
}

/** A saved room as a compact tile: its picture on the left, the name beside it. */
@Composable
private fun QuickTile(room: RoomRecord, modifier: Modifier, onOpen: () -> Unit) {
    val c = K.colors
    Row(
        modifier.height(56.dp).clip(Shapes.small).background(c.raised).clickable(role = Role.Button, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoomArt(room, Modifier.size(56.dp), RoundedCornerShape(0.dp))
        Text(
            room.name,
            color = c.text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}

/**
 * A room on a shelf: a large picture, its name and what it is about (or
 * [subtitle]). With [people] inside now, that count replaces the age, in
 * full-strength text rather than a coloured dot.
 */
@Composable
internal fun RoomTile(room: RoomRecord, subtitle: String? = null, people: Int = 0, onOpen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val fandom = LocalBundled.current.fandom(room.fandomId)
    Column(Modifier.width(176.dp).clip(Shapes.small).clickable(role = Role.Button, onClick = onOpen)) {
        Box {
            RoomArt(room, Modifier.fillMaxWidth().aspectRatio(1f), Shapes.small)
            Text(
                s[if (room.format == RoomFormat.Music) "roomMusic" else "roomVideo"],
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        // User content: plain text only.
        Text(room.name, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val inside = people > 0 && subtitle == null
        Text(
            subtitle ?: ((fandom?.name ?: s["roomOther"]) + " · " +
                if (inside) s.format("roomInside", "count" to people.toString()) else roomAge(s, room.createdAt)),
            color = if (inside) c.text else c.muted,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The room's picture: its YouTube thumbnail, else its fandom's poster. */
@Composable
internal fun RoomArt(room: RoomRecord, modifier: Modifier, shape: RoundedCornerShape) {
    val c = K.colors
    val youtube = TextRules.youtubeVideoId(room.url)
    if (youtube != null) {
        watch.katsodi.app.ui.shell.AmbientArt("https://i.ytimg.com/vi/$youtube/hqdefault.jpg")
        AsyncImage(
            model = "https://i.ytimg.com/vi/$youtube/hqdefault.jpg",
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).background(c.raised),
        )
    } else {
        Poster(LocalBundled.current.fandom(room.fandomId), modifier, shape)
    }
}

/**
 * What works in Katsodi, a group per slide with the services' marks. It turns
 * only when swiped or a dot is tapped: a page that moves by itself pulls the
 * eye away from the rooms above it.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ServicesSlideshow(pad: androidx.compose.ui.unit.Dp) {
    val c = K.colors
    val s = K.strings
    val pager = rememberPagerState { SERVICE_GROUPS.size }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(s["homeWorksWith"], Modifier.padding(horizontal = pad))
        HorizontalPager(
            pager,
            contentPadding = PaddingValues(horizontal = pad),
            pageSpacing = 12.dp,
        ) { page ->
            val group = SERVICE_GROUPS[page]
            Column(
                // A minimum, not a fixed height: at large font sizes the note grows instead of clipping.
                Modifier.fillMaxWidth().heightIn(min = 220.dp).clip(Shapes.panel)
                    .background(Brush.linearGradient(listOf(Color(group.tint).copy(alpha = if (c.dark) 0.30f else 0.18f), c.panel)))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(s[group.title], color = c.text, style = MaterialTheme.typography.titleLarge)
                if (group.services.isEmpty()) {
                    Icon(KIcons.get("globe"), null, tint = c.text, modifier = Modifier.size(44.dp))
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.services.forEach { ServiceMark(it) }
                    }
                }
                group.note?.let {
                    Spacer(Modifier.weight(1f, fill = false))
                    Text(s[it], color = c.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Where you are in the slideshow; each dot also turns to its slide.
        Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(SERVICE_GROUPS.size) { i ->
                Box(
                    Modifier.size(24.dp).clip(CircleShape)
                        .clickable(role = Role.Tab) { scope.launch { pager.animateScrollToPage(i) } }
                        .semantics { contentDescription = s[SERVICE_GROUPS[i].title] },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) c.accent else c.line),
                    )
                }
            }
        }
    }
}

/** Brands without a Simple Icons mark, drawn as their wordmark in their colour (as on desktop). */
@Suppress("MagicNumber")
private val WORDMARK_COLORS = mapOf("prime video" to 0xFF00A8E1, "Disney+" to 0xFF6E8BFF)

/** A service's logo on a tile (its mark, or its wordmark), named for screen readers. */
@Composable
private fun ServiceMark(service: Service) {
    val c = K.colors
    val mark = service.mark?.takeIf(BrandMarks::has)
    Box(
        Modifier.height(60.dp).then(if (mark != null) Modifier.width(60.dp) else Modifier)
            .clip(RoundedCornerShape(16.dp)).background(c.surface.copy(alpha = 0.85f))
            .border(1.dp, c.hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = if (mark != null) 0.dp else 14.dp)
            .semantics { contentDescription = service.name },
        contentAlignment = Alignment.Center,
    ) {
        if (mark != null) {
            Icon(BrandMarks.get(mark), null, tint = BrandMarks.color(mark) ?: c.text, modifier = Modifier.size(34.dp))
        } else {
            Text(
                service.name,
                color = WORDMARK_COLORS[service.name]?.let(::Color) ?: c.text,
                style = watch.katsodi.app.ui.theme.displayStyle(phone = true).copy(fontSize = 22.sp, letterSpacing = (-0.02).em),
                maxLines = 1,
            )
        }
    }
}
