package watch.katsodi.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.components.isPhone
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/** The category's string key: cinema → catCinema. */
fun categoryKey(category: String) = "cat" + category.replaceFirstChar { it.uppercase() }

/** The fandom catalogue (spec §7.7): bundled, works offline. */
@Composable
fun FandomsScreen(vm: ShellViewModel, onFandom: (String) -> Unit) {
    val c = K.colors
    val s = K.strings
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val fandoms = vm.bundled.fandoms.filter {
        (category == null || it.category == category) && (query.isBlank() || Text.matchesSearch(query, listOf(it.name)))
    }
    val pad = gutter()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (isPhone()) 104.dp else 140.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = pad, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageHero(s["fandomsEyebrow"], s["fandomsDisplay"], s["fandomsAccent"], s["fandomsIntro"])
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KChip(s["androidFandomsAll"], category == null, { category = null })
                    BundledData.CATEGORIES.forEach { cat ->
                        KChip(s[categoryKey(cat)], category == cat, { category = cat })
                    }
                }
                KTextField(query, { query = it }, s["searchFandoms"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
            }
        }
        if (fandoms.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { StateMessage(s["createFandomNone"]) }
        }
        items(fandoms, key = { it.id }) { fandom ->
            Column(Modifier.clickable(role = Role.Button) { onFandom(fandom.id) }) {
                Poster(fandom, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                Spacer(Modifier.height(6.dp))
                Text(fandom.name, color = c.text, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A fandom page: poster, follow (local), Wikipedia excerpt, open rooms. */
@Composable
fun FandomPageScreen(vm: ShellViewModel, id: String, onBack: () -> Unit, onRoom: (String) -> Unit, onCreate: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val fandom = vm.bundled.fandom(id)
    watch.katsodi.app.ui.shell.ScreenAmbient(fandom?.posterFile?.let(watch.katsodi.app.data.bundled.BundledAssets::posterUri))
    // A fandom page counts for "For you" (only while personalization is on).
    androidx.compose.runtime.LaunchedEffect(id) { vm.recordFandomVisit(id) }
    val followed by vm.followed.collectAsStateWithLifecycle()
    val rooms by vm.roomsState.collectAsStateWithLifecycle()
    val saved by vm.savedRooms.collectAsStateWithLifecycle()
    val pad = gutter()
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
        KIconButton(KIcons.get("back"), s["back"], onBack, Modifier.padding(start = pad - 12.dp))
        if (fandom == null) {
            StateMessage(s["errorNotFound"], Modifier.padding(pad))
            return@Column
        }
        Column(Modifier.padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Poster(fandom, Modifier.width(if (isPhone()) 120.dp else 180.dp).aspectRatio(2f / 3f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s[categoryKey(fandom.category)].uppercase(), color = c.muted, style = MaterialTheme.typography.labelMedium)
                    Text(fandom.name, color = c.text, style = MaterialTheme.typography.displayMedium)
                    val following = fandom.id in followed
                    KButton(
                        s[if (following) "following" else "follow"],
                        { vm.toggleFollow(fandom.id) },
                        kind = if (following) ButtonKind.Ghost else ButtonKind.Accent,
                        icon = if (following) "check" else "plus",
                    )
                    KButton(s["fandomCreateRoom"], onCreate, icon = "rooms")
                }
            }
            SectionTitle(s["fandomAbout"])
            val about = fandom.aboutIn(s.language)
            if (about != null) {
                Text(about.summary, color = c.text, style = MaterialTheme.typography.bodyLarge)
                Text(
                    s["fandomSource"],
                    color = c.accent,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(role = Role.Button) { openExternal(context, about.source) }.padding(vertical = 12.dp),
                )
            } else {
                Text(s["fandomNoInfo"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
            }
            FreeWatchCard(fandom.name) { openExternal(context, watch.katsodi.app.domain.Links.DISCORD) }
            SectionTitle(s["fandomRooms"])
            val own = rooms.rooms.filter { it.fandomId == fandom.id }
            if (own.isEmpty()) {
                StateMessage(s["fandomNoRooms"])
            } else {
                own.forEach { room ->
                    RoomCard(room, saved.any { it.roomId == room.id }, { onRoom(room.id) }, { vm.toggleSaved(room) }, people = rooms.live[room.id] ?: 0)
                }
            }
        }
    }
}

/** The fandom's free, legal sources live in the Katsodi Discord (as the website's fandom page). */
@Composable
private fun FreeWatchCard(name: String, onOpen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    Row(
        Modifier.fillMaxWidth()
            .background(c.raised, watch.katsodi.app.ui.components.Shapes.card)
            .border(1.dp, c.line, watch.katsodi.app.ui.components.Shapes.card)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(44.dp).background(androidx.compose.ui.graphics.Color(0xFF5865F2), RoundedCornerShape(12.dp)),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                KIcons.get("discord", watch.katsodi.app.ui.icons.KIcons.Weight.Fill),
                null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(26.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.format("fandomFreeWatchTitle", "name" to name), color = c.text, style = MaterialTheme.typography.titleMedium)
            Text(s["fandomFreeWatchLead"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Text(s["freeWatchJoin"] + "  →", color = c.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
}
