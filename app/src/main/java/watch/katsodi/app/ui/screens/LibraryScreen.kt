package watch.katsodi.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.data.library.LibraryHealth
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.Tag
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K

private enum class LibraryFilter { All, Drafts, Saved, Fandoms }

/** Mine (spec §7.9): local only. Editing and publishing drafts arrive with room creation. */
@Composable
fun LibraryScreen(vm: ShellViewModel, onFandom: (String) -> Unit, onRoom: (String) -> Unit, onDraft: (String) -> Unit, onCreate: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val saved by vm.savedRooms.collectAsStateWithLifecycle()
    val followed by vm.followed.collectAsStateWithLifecycle()
    val health by vm.library.health.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    var query by rememberSaveable { mutableStateOf("") }
    fun matches(vararg values: String) = query.isBlank() || Text.matchesSearch(query, values.toList())
    val fandoms = vm.bundled.fandoms.filter { it.id in followed && matches(it.name) }
    val pad = gutter()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = pad, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageHero(null, s["libraryDisplay"], s["libraryAccent"], s["libraryIntro"])
                if (health == LibraryHealth.Unavailable) StateMessage(s["libraryUnavailable"])
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KChip(s["filterAll"], filter == LibraryFilter.All, { filter = LibraryFilter.All })
                    KChip(s["draftsTitle"], filter == LibraryFilter.Drafts, { filter = LibraryFilter.Drafts })
                    KChip(s["savedTitle"], filter == LibraryFilter.Saved, { filter = LibraryFilter.Saved })
                    KChip(s["followedTitle"], filter == LibraryFilter.Fandoms, { filter = LibraryFilter.Fandoms })
                }
                KTextField(query, { query = it }, s["librarySearch"], Modifier.fillMaxWidth(), icon = "search", maxLength = 120)
                watch.katsodi.app.ui.components.KButton(s["homeCreate"], onCreate, kind = watch.katsodi.app.ui.components.ButtonKind.Accent, icon = "plus")
            }
        }
        if (filter == LibraryFilter.All || filter == LibraryFilter.Drafts) {
            item { SectionTitle(s["draftsTitle"]) }
            val shown = drafts.filter { matches(it.name, it.description) }
            if (shown.isEmpty()) item { StateMessage(s["draftsEmpty"]) }
            items(shown, key = { "d" + it.id }) { draft ->
                LibraryRow(
                    title = draft.name.ifEmpty { s["createUntitled"] },
                    subtitle = s["draftLocal"],
                    onClick = { onDraft(draft.id) },
                    action = {
                        watch.katsodi.app.ui.components.KButton(s["draftPublish"], { onDraft(draft.id) }, kind = watch.katsodi.app.ui.components.ButtonKind.Quiet)
                        KIconButton(KIcons.get("trash"), s["androidDraftDelete"], { vm.deleteDraft(draft) }, tint = c.muted)
                    },
                )
            }
        }
        if (filter == LibraryFilter.All || filter == LibraryFilter.Saved) {
            item { SectionTitle(s["savedTitle"]) }
            val shown = saved.filter { matches(it.name) }
            if (shown.isEmpty()) item { StateMessage(s["savedEmpty"]) }
            items(shown, key = { "s" + it.roomId }) { room ->
                LibraryRow(
                    title = room.name,
                    subtitle = vm.bundled.fandom(room.fandomId)?.name ?: s["roomOther"],
                    onClick = { onRoom(room.roomId) },
                    action = { KIconButton(KIcons.get("bookmark", KIcons.Weight.Fill), s["roomUnsave"], { vm.unsaveRoom(room.roomId) }, tint = c.accent) },
                )
            }
        }
        if (filter == LibraryFilter.All || filter == LibraryFilter.Fandoms) {
            item { SectionTitle(s["followedTitle"]) }
            if (fandoms.isEmpty()) item { StateMessage(s["followedEmpty"]) }
            items(fandoms, key = { "f" + it.id }) { fandom ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onFandom(fandom.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Poster(fandom, Modifier.width(48.dp).aspectRatio(2f / 3f), Shapes.small)
                    Spacer(Modifier.width(12.dp))
                    Text(fandom.name, color = c.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Tag(s[categoryKey(fandom.category)])
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(title: String, subtitle: String, onClick: (() -> Unit)? = null, action: @Composable () -> Unit) {
    val c = K.colors
    Row(
        Modifier.fillMaxWidth()
            .background(c.panel, Shapes.card)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        action()
    }
}
