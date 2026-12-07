package watch.katsodi.app.ui.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.FriendsOverview
import watch.katsodi.app.domain.PeopleRules
import watch.katsodi.app.domain.Records
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.Avatar
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.Strings

fun shortDate(strings: Strings, instant: java.time.Instant): String =
    java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
        .withLocale(java.util.Locale(strings.language.code)).withZone(java.time.ZoneId.systemDefault()).format(instant)

/** Friends (spec §7.12): every change asks the server and reloads. */
@Composable
fun FriendsScreen(vm: ShellViewModel, onProfile: (String) -> Unit, onSignIn: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val scope = rememberCoroutineScope()
    val auth by vm.auth.collectAsStateWithLifecycle()
    var overview by remember { mutableStateOf<FriendsOverview?>(null) }
    var errorKey by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val signedIn = auth is AuthState.SignedIn

    LaunchedEffect(signedIn, reload) {
        if (!signedIn) return@LaunchedEffect
        when (val result = vm.people.friends()) {
            is ApiResult.Ok -> {
                overview = result.value
                errorKey = null
            }
            is ApiResult.Failed -> errorKey = if (result.error.code == "unavailable") "friendsUnavailable" else result.error.messageKey
        }
    }

    fun act(block: suspend () -> ApiResult<*>) {
        if (busy) return
        busy = true
        scope.launch {
            val result = block()
            busy = false
            if (result is ApiResult.Failed) message = result.error.messageKey
            reload++
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter(), vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { PageHero(s["friendsEyebrow"], s["friendsDisplay"], s["friendsAccent"], s["friendsIntro"]) }
        if (!signedIn) {
            item { StateMessage(s["friendsSignIn"], action = s["signIn"], onAction = onSignIn) }
            return@LazyColumn
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KTextField(name, { name = it }, s["friendsAddPlaceholder"], Modifier.weight(1f), icon = "friends", maxLength = 25)
                Spacer(Modifier.width(8.dp))
                KButton(s["friendsAdd"], {
                    val username = PeopleRules.username(name)
                    if (username == null) {
                        message = "friendsInvalidName"
                    } else if (!busy) {
                        busy = true
                        scope.launch {
                            message = when (val result = vm.people.request(username)) {
                                is ApiResult.Ok -> when (result.value) {
                                    "sent" -> "friendsOutcomeSent"
                                    "already" -> "friendsOutcomeAlready"
                                    "friends" -> "friendsOutcomeFriends"
                                    else -> "friendsOutcomeUnavailable"
                                }
                                is ApiResult.Failed -> result.error.messageKey
                            }
                            busy = false
                            if (message == "friendsOutcomeSent" || message == "friendsOutcomeFriends") name = ""
                            reload++
                        }
                    }
                }, kind = ButtonKind.Accent, enabled = !busy)
            }
        }
        message?.let { key -> item { Text(s[key], color = c.muted, style = MaterialTheme.typography.bodySmall) } }
        errorKey?.let { key -> item { StateMessage(s[key], action = s["retry"], onAction = { reload++ }) } }
        val data = overview ?: return@LazyColumn
        if (data.incoming.isNotEmpty()) {
            item { SectionTitle(s["friendsIncoming"]) }
            items(data.incoming, key = { "i" + it.id }) { r ->
                PersonRow(r.displayName, r.username, null, { onProfile(r.username) }) {
                    KButton(s["friendsAccept"], { act { vm.people.respond(r.id, true) } }, kind = ButtonKind.Accent)
                    KButton(s["friendsDecline"], { act { vm.people.respond(r.id, false) } }, kind = ButtonKind.Quiet)
                }
            }
        }
        if (data.outgoing.isNotEmpty()) {
            item { SectionTitle(s["friendsOutgoing"]) }
            items(data.outgoing, key = { "o" + it.id }) { r ->
                PersonRow(r.displayName, r.username, null, { onProfile(r.username) }) {
                    KButton(s["friendsWithdraw"], { act { vm.people.withdraw(r.id) } }, kind = ButtonKind.Quiet)
                }
            }
        }
        item { SectionTitle(s["friendsList"]) }
        if (data.friends.isEmpty()) item { StateMessage(s["friendsEmpty"]) }
        items(data.friends, key = { "f" + it.id }) { p ->
            var menu by remember { mutableStateOf(false) }
            // Time together first (migration 2900), then since when.
            val since = listOfNotNull(
                p.seconds.takeIf { it >= 60 }?.let { s.format("profileTogether", "time" to duration(s, it / 60)) },
                p.since?.let(Records::parseTimestamp)?.let { s.format("friendsSince", "date" to shortDate(s, it)) },
            ).joinToString(" · ").ifEmpty { null }
            PersonRow(p.displayName, p.username, since, { onProfile(p.username) }) {
                Box {
                    KIconButton(KIcons.get("more"), s["friendsList"], { menu = true }, tint = c.muted)
                    DropdownMenu(menu, { menu = false }, containerColor = c.raised) {
                        DropdownMenuItem(text = { Text(s["friendsRemove"]) }, onClick = { menu = false; act { vm.people.person(p.id, "remove") } })
                        DropdownMenuItem(text = { Text(s["friendsBlock"], color = c.danger) }, onClick = { menu = false; act { vm.people.person(p.id, "block") } })
                    }
                }
            }
        }
        if (data.blocked.isNotEmpty()) {
            item { SectionTitle(s["friendsBlocked"]) }
            items(data.blocked, key = { "b" + it.id }) { p ->
                PersonRow(p.displayName, p.username, null, null) {
                    KButton(s["friendsUnblock"], { act { vm.people.person(p.id, "unblock") } }, kind = ButtonKind.Quiet)
                }
            }
        }
    }
}

@Composable
private fun PersonRow(name: String, username: String, note: String?, onClick: (() -> Unit)?, actions: @Composable () -> Unit) {
    val c = K.colors
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = c.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("@$username" + (note?.let { " · $it" } ?: ""), color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        actions()
    }
}
