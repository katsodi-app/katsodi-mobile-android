package watch.katsodi.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import watch.katsodi.app.data.rooms.RoomsRepository
import watch.katsodi.app.domain.Collection
import watch.katsodi.app.domain.Track
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.music.Cover
import watch.katsodi.app.ui.music.shelfTitle
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled

/*
 * Home's shelves in the manner of a music app's home: a title with "show all",
 * then a row of square covers with one or two lines under each. Each shelf
 * hides itself when it has nothing real to show.
 */

/** "For you": the server's picks, each with the reason it was picked. */
@Composable
internal fun ForYouShelf(picks: List<RoomsRepository.Pick>, pad: Dp, onAll: () -> Unit, onRoom: (String) -> Unit) {
    if (picks.isEmpty()) return
    val s = K.strings
    val bundled = LocalBundled.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(s["forYou"], Modifier.padding(horizontal = pad)) { KButton(s["homeRoomsAll"], onAll, kind = ButtonKind.Quiet) }
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(picks.take(12), key = { it.room.id }) { pick ->
                RoomTile(pick.room, reasonText(s, pick, bundled)) { onRoom(pick.room.id) }
            }
        }
    }
}

/** The music library's collections as covers; one opens Music on it. */
@Composable
internal fun CollectionsShelf(shelves: List<Collection>, pad: Dp, onOpen: (String?) -> Unit) {
    if (shelves.isEmpty()) return
    val s = K.strings
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(s["homeMusicShelves"], Modifier.padding(horizontal = pad)) { KButton(s["navMusic"], { onOpen(null) }, kind = ButtonKind.Quiet) }
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelves, key = { it.key }) { shelf ->
                CoverTile(
                    cover = shelf.tracks.firstOrNull { it.cover.isNotEmpty() }?.cover,
                    title = shelfTitle(s, shelf),
                    subtitle = shelf.tracks.size.toString(),
                    onClick = { onOpen(shelf.key) },
                )
            }
        }
    }
}

/** One collection's first tracks; a cover listens in a room, the title opens the collection. */
@Composable
internal fun TrackShelf(shelf: Collection?, pad: Dp, onAll: (String) -> Unit, onListen: (Track) -> Unit) {
    if (shelf == null || shelf.tracks.isEmpty()) return
    val s = K.strings
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(shelfTitle(s, shelf), Modifier.padding(horizontal = pad)) {
            KButton(s["homeShowAll"], { onAll(shelf.key) }, kind = ButtonKind.Quiet)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelf.tracks.take(15), key = { it.id }) { track ->
                CoverTile(
                    cover = track.cover.takeIf(String::isNotEmpty),
                    title = track.title,
                    subtitle = track.artist,
                    onClick = { onListen(track) },
                    clickLabel = s["musicListen"],
                )
            }
        }
    }
}

/** A square cover with its title and a quieter line under it. */
@Composable
private fun CoverTile(cover: String?, title: String, subtitle: String, onClick: () -> Unit, clickLabel: String? = null, size: Dp = 148.dp) {
    val c = K.colors
    Column(Modifier.width(size).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)) {
        Cover(cover, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.height(8.dp))
        Text(title, color = c.text, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) {
            Text(subtitle, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
