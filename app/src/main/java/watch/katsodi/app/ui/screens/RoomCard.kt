package watch.katsodi.app.ui.screens

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.domain.Visibility
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled
import watch.katsodi.app.ui.theme.Strings
import java.time.Duration
import java.time.Instant

/** "Open for 23 h" (roomOpenFor with roomAge*), or roomJustOpened. */
fun roomAge(strings: Strings, created: Instant, now: Instant = Instant.now()): String {
    val minutes = Duration.between(created, now).toMinutes().coerceAtLeast(0)
    val age = when {
        minutes < 1 -> return strings["roomJustOpened"]
        minutes < 60 -> strings.format("roomAgeMinutes", "n" to minutes.toString())
        minutes < 60 * 24 -> strings.format("roomAgeHours", "n" to (minutes / 60).toString())
        minutes < 60 * 24 * 30 -> strings.format("roomAgeDays", "n" to (minutes / (60 * 24)).toString())
        minutes < 60 * 24 * 365 -> strings.format("roomAgeMonths", "n" to (minutes / (60 * 24 * 30)).toString())
        else -> strings.format("roomAgeYears", "n" to (minutes / (60 * 24 * 365)).toString())
    }
    return strings.format("roomOpenFor", "age" to age)
}

/**
 * The wide room card: the name as its owner typed it, one quiet line of
 * facts (format when music, fandom, private, and who is inside or the age)
 * like Home's tiles, and the preview (YouTube thumbnail or fandom poster).
 * Long press saves the room or copies its invitation link.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RoomCard(
    room: RoomRecord,
    saved: Boolean,
    onOpen: () -> Unit,
    onToggleSaved: () -> Unit,
    modifier: Modifier = Modifier,
    people: Int = 0,
) {
    val c = K.colors
    val s = K.strings
    val fandom = LocalBundled.current.fandom(room.fandomId)
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    val youtube = TextRules.youtubeVideoId(room.url)
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Shapes.card)
                .background(c.panel)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                // User content: plain text only.
                Text(
                    room.name,
                    color = c.text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                // Video and public are the usual case; only the exceptions are named.
                val facts = listOfNotNull(
                    s["roomMusic"].takeIf { room.format == RoomFormat.Music },
                    fandom?.name ?: s["roomOther"],
                    s["roomPrivate"].takeIf { room.visibility == Visibility.Private },
                )
                val inside = people > 0
                Text(
                    (facts + if (inside) s.format("roomInside", "count" to people.toString()) else roomAge(s, room.createdAt))
                        .joinToString(" · "),
                    color = if (inside) c.text else c.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            // 16:9 crops YouTube's letterbox bars out of its 4:3 thumbnail.
            Box(Modifier.width(120.dp).aspectRatio(16f / 9f)) {
                if (youtube != null) {
                    watch.katsodi.app.ui.shell.AmbientArt("https://i.ytimg.com/vi/$youtube/hqdefault.jpg")
                    AsyncImage(
                        model = "https://i.ytimg.com/vi/$youtube/hqdefault.jpg",
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().background(c.raised, Shapes.small),
                    )
                } else if (fandom != null) {
                    Poster(fandom, Modifier.matchParentSize(), Shapes.small)
                } else {
                    // No picture of its own: the room's format, not a generic sparkle.
                    Box(Modifier.matchParentSize().background(c.raised, Shapes.small), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        androidx.compose.material3.Icon(
                            watch.katsodi.app.ui.icons.KIcons.get(if (room.format == RoomFormat.Music) "music" else "play"),
                            contentDescription = null,
                            tint = c.muted,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = c.raised) {
            DropdownMenuItem(
                text = { Text(s[if (saved) "roomUnsave" else "roomSave"]) },
                onClick = {
                    menu = false
                    onToggleSaved()
                },
            )
            if (room.visibility == Visibility.Public) {
                DropdownMenuItem(
                    text = { Text(s["inviteCopy"]) },
                    onClick = {
                        menu = false
                        clipboard.setText(AnnotatedString("${Links.WEBSITE}/room/${room.id}"))
                    },
                )
            }
        }
    }
}
