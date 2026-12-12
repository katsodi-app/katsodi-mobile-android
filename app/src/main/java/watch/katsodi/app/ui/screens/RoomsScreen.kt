package watch.katsodi.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.LocalBundled

/**
 * "For you" (src/lib/recommend.ts on the server): a shelf of rooms, each
 * with the reason it is there. Without personalization a line offers to
 * turn it on; the account's own history counts either way.
 */
@Composable
private fun ForYouRow(
    picks: List<watch.katsodi.app.data.rooms.RoomsRepository.Pick>,
    personalize: Boolean,
    onRoom: (String) -> Unit,
    onEnable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = K.strings
    val bundled = LocalBundled.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            androidx.compose.material3.Text(s["forYou"], color = K.colors.text, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            androidx.compose.material3.Text(
                if (personalize) s["forYouHint"] else s["forYouOff"],
                color = K.colors.muted,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            )
            if (!personalize) {
                watch.katsodi.app.ui.components.KButton(s["forYouEnable"], onEnable, kind = watch.katsodi.app.ui.components.ButtonKind.Quiet)
            }
        }
        androidx.compose.foundation.lazy.LazyRow(

            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(picks.size, key = { picks[it].room.id }) { i ->
                val pick = picks[i]
                RoomTile(pick.room, reasonText(s, pick, bundled)) { onRoom(pick.room.id) }
            }
        }
    }
}

/** The reason as words; the category key is a category's own name string. */
internal fun reasonText(
    s: watch.katsodi.app.ui.theme.Strings,
    pick: watch.katsodi.app.data.rooms.RoomsRepository.Pick,
    bundled: watch.katsodi.app.data.bundled.BundledData,
): String {
    val filled = pick.values.toMutableMap()
    // Fandom names come from the device's catalogue, in the reader's language.
    bundled.fandom(pick.room.fandomId)?.name?.let { if (filled.containsKey("fandom")) filled["fandom"] = it }
    filled["category"]?.let { filled["category"] = s.find(categoryKey(it)) ?: it }
    return filled.entries.fold(s[pick.reasonKey]) { text, (k, v) -> text.replace("{$k}", v) }
}

/** Shared rooms (spec §7.3): filters, local search, refresh every 30 s while visible. */
@Composable
fun RoomsScreen(vm: ShellViewModel, onRoom: (String) -> Unit, onCreate: () -> Unit, onSignIn: () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val auth by vm.auth.collectAsStateWithLifecycle()
    var invite by rememberSaveable { mutableStateOf("") }
    var inviteError by rememberSaveable { mutableStateOf(false) }
    // The invitation field is rare: one quiet button until it is needed.
    var inviteOpen by rememberSaveable { mutableStateOf(false) }
    val inviteFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val s = K.strings
    val bundled = LocalBundled.current
    val state by vm.roomsState.collectAsStateWithLifecycle()
    val saved by vm.savedRooms.collectAsStateWithLifecycle()
    var format by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val width = LocalConfiguration.current.screenWidthDp
    val columns = when {
        width >= 840 -> 3
        width >= 600 -> 2
        else -> 1
    }
    val forYou by vm.forYou.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    LaunchedEffect(s.language, settings.personalize, auth) {
        while (true) {
            vm.refreshRooms()
            vm.refreshForYou(s.language.code)
            delay(30_000)
        }
    }
    val rooms = state.rooms.filter { room ->
        (format == null || room.format.name.lowercase() == format) &&
            (query.isBlank() || Text.matchesSearch(
                query,
                listOf(room.name, room.description, bundled.fandom(room.fandomId)?.name.orEmpty(), Text.parse(room.url)?.host.orEmpty()),
            ))
    }
    val pad = gutter()
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = pad, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PageHero(s["roomsEyebrow"], s["roomsDisplay"], s["roomsAccent"], s["roomsIntro"])
                // Create beside the room search, as on Home; stacked when large
                // text would squeeze the search to a word.
                val create = @androidx.compose.runtime.Composable {
                    watch.katsodi.app.ui.components.KButton(s["homeCreate"], onCreate, kind = watch.katsodi.app.ui.components.ButtonKind.Accent, icon = "plus")
                }
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.5f) {
                    create()
                    KTextField(query, { query = it }, s["searchRooms"], Modifier.fillMaxWidth(), icon = "search", maxLength = 120)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        create()
                        KTextField(query, { query = it }, s["searchRooms"], Modifier.weight(1f), icon = "search", maxLength = 120)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KChip(s["filterAll"], format == null, { format = null })
                    KChip(s["filterVideo"], format == "video", { format = "video" })
                    KChip(s["filterMusic"], format == "music", { format = "music" })
                }
                if (forYou.isNotEmpty() && format == null && query.isBlank()) {
                    ForYouRow(forYou, settings.personalize, onRoom, { vm.setPersonalize(true) })
                }
                if (!inviteOpen) {
                    // Its label, not its padding, lines up with the gutter.
                    watch.katsodi.app.ui.components.KButton(
                        s["inviteJoinTitle"], { inviteOpen = true },
                        Modifier.offset(x = (-16).dp), kind = watch.katsodi.app.ui.components.ButtonKind.Quiet, icon = "link",
                    )
                } else Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LaunchedEffect(Unit) { inviteFocus.requestFocus() }
                    KTextField(
                        invite, { invite = it; inviteError = false }, s["inviteJoinPlaceholder"],
                        Modifier.weight(1f).focusRequester(inviteFocus), icon = "link", maxLength = 300,
                    )
                    watch.katsodi.app.ui.components.KButton(s["inviteJoin"], {
                        val token = watch.katsodi.app.domain.InviteToken.parse(invite)
                        when {
                            token == null -> inviteError = true
                            auth !is watch.katsodi.app.data.auth.AuthState.SignedIn -> onSignIn()
                            else -> scope.launch {
                                vm.redeemInvite(token)?.let {
                                    invite = ""
                                    onRoom(it)
                                }
                            }
                        }
                    })
                }
                if (inviteError) androidx.compose.material3.Text(s["inviteBad"], color = K.colors.danger)
                // Names the list itself, so it is findable below the shelf and the forms.
                if (rooms.isNotEmpty()) watch.katsodi.app.ui.components.SectionTitle(s["homeRoomsAll"])
            }
        }
        when {
            rooms.isNotEmpty() -> items(rooms, key = { it.id }) { room ->
                RoomCard(
                    room,
                    saved = saved.any { it.roomId == room.id },
                    onOpen = { onRoom(room.id) },
                    onToggleSaved = { vm.toggleSaved(room) },
                    people = state.live[room.id] ?: 0,
                    modifier = Modifier.animateItem(),
                )
            }
            else -> item(span = { GridItemSpan(maxLineSpan) }) {
                val error = state.error
                when {
                    error != null && !state.loaded -> StateMessage(s[error.messageKey], action = s["retry"], onAction = vm::refreshRooms)
                    !state.loaded -> StateMessage(s["loading"])
                    state.rooms.isEmpty() -> StateMessage(s["roomsEmpty"])
                    else -> StateMessage(s["roomsNoMatch"])
                }
            }
        }
    }
}
