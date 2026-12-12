package watch.katsodi.app.ui.room

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.VideoHit
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.theme.K

/**
 * The room's Search tab (as on the website and the Windows app): videos from
 * YouTube and Rutube through the server's lookup. A tap puts one in the
 * queue, which every member may do; starting it stays with the host.
 */
@Composable
fun RoomSearchPane(snapshot: RoomSnapshot, vm: RoomViewModel, busy: Boolean) {
    val c = K.colors
    val s = K.strings
    val focus = LocalFocusManager.current
    var query by rememberSaveable(snapshot.room.id) { mutableStateOf("") }
    // Links put in the queue from here, marked at once (the snapshot follows).
    var added by remember(snapshot.room.id) { mutableStateOf(setOf<String>()) }
    val search by vm.videoSearch.collectAsStateWithLifecycle()
    val queued = remember(snapshot.queue, added) { snapshot.queue.map { it.url }.toSet() + added }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s["searchTabHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        KTextField(
            query,
            { query = it; vm.searchVideos(it) },
            s["searchTabPlaceholder"],
            icon = "search",
            maxLength = 120,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        val typed = query.trim().length
        val status = when {
            typed == 0 -> null
            typed < 2 -> s["searchTabShort"]
            search is RoomVideoSearch.Loading -> s["loading"]
            search is RoomVideoSearch.Failed -> s[(search as RoomVideoSearch.Failed).key]
            search is RoomVideoSearch.Done && (search as RoomVideoSearch.Done).videos.isEmpty() -> s["searchTabEmpty"]
            else -> null
        }
        status?.let { Text(it, color = c.muted, style = MaterialTheme.typography.bodySmall) }
        if (typed >= 2) {
            (search as? RoomVideoSearch.Done)?.videos?.forEach { video ->
                val inQueue = video.url in queued
                SearchHit(video, inQueue, enabled = !busy && !inQueue && snapshot.joined && snapshot.canAddQueue) {
                    if (vm.addToQueue(video.url)) added = added + video.url
                }
            }
        }
        Elsewhere(query)
        Text(s["searchTabMembersHint"], color = c.faint, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Under the results: the same words on VK Video, Yandex Video and Google, opened in the browser
 * (VK searches only for a signed-in person, search engines refuse programs), and where to paste.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Elsewhere(query: String) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val q = Uri.encode(query.trim())
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(s["searchTabElsewhere"], color = c.text, style = MaterialTheme.typography.titleSmall)
        Text(s["searchTabElsewhereHint"], color = c.text, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton(s["searchTabVk"], { openExternal(context, if (q.isEmpty()) "https://vkvideo.ru/" else "https://vkvideo.ru/?q=$q") }, kind = ButtonKind.Ghost, icon = "video")
            KButton(s["searchTabYandex"], { openExternal(context, if (q.isEmpty()) "https://yandex.ru/video/" else "https://yandex.ru/video/search?text=$q") }, kind = ButtonKind.Ghost, icon = "video")
            KButton(s["searchTabWeb"], { openExternal(context, if (q.isEmpty()) "https://www.google.com/" else "https://www.google.com/search?tbm=vid&q=$q") }, kind = ButtonKind.Ghost, icon = "globe")
        }
        Text(s["searchTabElsewhereWhy"], color = c.muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun SearchHit(video: VideoHit, inQueue: Boolean, enabled: Boolean, onAdd: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val action = if (inQueue) s["searchTabAdded"] else s["searchTabAdd"]
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onAdd)
            .semantics { contentDescription = "$action: ${video.title}" }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).background(c.raised, Shapes.small)) {
            if (video.cover.isNotEmpty()) {
                AsyncImage(video.cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
            val badge = when {
                video.live -> s["searchTabLive"]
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
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(video.title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(video.author, if (video.source == "youtube") "YouTube" else "Rutube").filter { it.isNotEmpty() }.joinToString(" · "),
                color = c.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(action, color = if (inQueue) c.success else c.accent, style = MaterialTheme.typography.labelMedium)
        }
        Icon(
            KIcons.get(if (inQueue) "check" else "plus"),
            contentDescription = null,
            tint = if (inQueue) c.success else c.accent,
            modifier = Modifier.padding(start = 8.dp).size(22.dp),
        )
    }
}
