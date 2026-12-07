package watch.katsodi.app.ui.people

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import watch.katsodi.app.data.media.ImagePrep
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.ImageRules
import watch.katsodi.app.domain.PeopleRules
import watch.katsodi.app.domain.PublicProfile
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.room.PersonAvatar
import watch.katsodi.app.ui.theme.K

/** A profile (spec §7.13). The profile response has no friendship state, so "Add friend" sends a request. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    vm: ShellViewModel,
    username: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onFandom: (String) -> Unit,
    onProfile: (String) -> Unit = {},
) {
    val c = K.colors
    val s = K.strings
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<PublicProfile?>(null) }
    var errorKey by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf<String?>(null) }
    var banner by remember { mutableStateOf<ImageBitmap?>(null) }
    var friends by remember { mutableStateOf<List<watch.katsodi.app.domain.Person>?>(null) }

    LaunchedEffect(username) {
        when (val result = vm.people.profile(username)) {
            is ApiResult.Ok -> profile = result.value
            is ApiResult.Failed -> errorKey = if (result.error.status == 404) "profileHidden" else result.error.messageKey
        }
    }
    LaunchedEffect(profile?.id, profile?.hasBanner) {
        val p = profile ?: return@LaunchedEffect
        if (p.hasBanner) banner = vm.images.banner(p.id)
    }
    // Your own profile lists friends with the time spent together.
    LaunchedEffect(profile?.id, profile?.self) {
        if (profile?.self == true) {
            (vm.people.friends() as? ApiResult.Ok)?.let { friends = it.value.friends }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        KIconButton(KIcons.get("back"), s["back"], onBack, Modifier.padding(start = 4.dp))
        val p = profile
        when {
            errorKey != null -> StateMessage(s[errorKey!!], Modifier.padding(gutter()))
            p == null -> StateMessage(s["loading"], Modifier.padding(gutter()))
            else -> {
                Box(Modifier.fillMaxWidth().aspectRatio(3f).background(c.raised)) {
                    banner?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
                }
                Column(Modifier.padding(horizontal = gutter()).offset(y = (-36).dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.border(3.dp, c.background, CircleShape)) {
                        PersonAvatar(p.id, shownName(p.username, p.displayName), p.hasAvatar, vm.images, 72.dp)
                    }
                    Text(shownName(p.username, p.displayName), color = c.text, style = MaterialTheme.typography.displayMedium)
                    Text("@" + p.username + if (p.self) " · " + s["profileYou"] else "", color = c.muted, style = MaterialTheme.typography.bodyMedium)
                    if (p.self) {
                        KButton(s["profileEdit"], onEdit, icon = "pen")
                    } else {
                        KButton(
                            s[requested ?: "profileAddFriend"],
                            {
                                scope.launch {
                                    requested = when (val r = vm.people.request(p.username)) {
                                        is ApiResult.Ok -> when (r.value) {
                                            "sent", "already" -> "profileRequested"
                                            "friends" -> "profileFriend"
                                            else -> "friendsOutcomeUnavailable"
                                        }
                                        is ApiResult.Failed -> r.error.messageKey
                                    }
                                }
                            },
                            kind = ButtonKind.Accent,
                            enabled = requested == null,
                            icon = "friends",
                        )
                    }
                    p.level?.let { level ->
                        Text(s.format("profileLevel", "n" to level.toString()), color = c.text, style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(
                            progress = { (p.intoLevel.toFloat() / p.nextLevel.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            color = c.accent,
                            trackColor = c.line,
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        )
                        Text(
                            s.format("profileXp", "into" to p.intoLevel.toString(), "next" to p.nextLevel.toString()),
                            color = c.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            s.format("profileAchievements", "u" to p.achievementsUnlocked.toString(), "n" to p.achievementsTotal.toString()),
                            color = c.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    p.since?.let { Text(s.format("profileSince", "date" to shortDate(s, it)), color = c.muted, style = MaterialTheme.typography.bodySmall) }
                    SectionTitle(s["profileAbout"])
                    // Other people's text: plain only.
                    Text(p.bio.ifBlank { s["profileNoBio"] }, color = if (p.bio.isBlank()) c.muted else c.text, style = MaterialTheme.typography.bodyLarge)
                    val stats = p.stats
                    stats?.let { TimeSection(it, p.together) }
                    // Followed fandoms, else the ones watched most (from time in rooms).
                    val fandoms = p.fandoms.mapNotNull { vm.bundled.fandom(it) }
                    val watched = if (fandoms.isEmpty()) {
                        stats?.fandoms.orEmpty().mapNotNull { (id, minutes) -> vm.bundled.fandom(id)?.let { it to minutes } }
                    } else {
                        emptyList()
                    }
                    if (fandoms.isNotEmpty() || watched.isNotEmpty()) {
                        SectionTitle(s[if (fandoms.isEmpty()) "profileMostWatched" else "profileFandoms"])
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            fandoms.forEach { f -> KChip(f.name, false, { onFandom(f.id) }) }
                            watched.forEach { (f, minutes) -> KChip(f.name + " · " + duration(s, minutes), false, { onFandom(f.id) }) }
                        }
                    }
                    friends?.let { list ->
                        SectionTitle(s["profileFriendsTitle"])
                        if (list.isEmpty()) {
                            Text(s["friendsEmpty"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
                        }
                        list.sortedByDescending { it.seconds }.take(8).forEach { f ->
                            FriendTimeRow(f, vm, { onProfile(f.username) })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Time as people say it: minutes under an hour, then hours with one
 * decimal under ten ("1,5 ч", "1.5 h"), whole hours after that.
 */
internal fun duration(s: watch.katsodi.app.ui.theme.Strings, minutes: Int): String {
    if (minutes < MINUTES_PER_HOUR) return s.format("durationMinutes", "n" to minutes.coerceAtLeast(0).toString())
    val hours = minutes / MINUTES_PER_HOUR.toDouble()
    val locale = java.util.Locale.forLanguageTag(s.language.code)
    val n = if (hours < DECIMAL_HOURS_BELOW) {
        java.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(hours)
    } else {
        Math.round(hours).toString()
    }
    return s.format("durationHours", "n" to n)
}

private const val MINUTES_PER_HOUR = 60
private const val DECIMAL_HOURS_BELOW = 10

/** Hours in rooms, watched together, with you, and the favourite sites. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeSection(stats: watch.katsodi.app.domain.ProfileStats, together: Int?) {
    val c = K.colors
    val s = K.strings
    SectionTitle(s["profileTimeTitle"])
    if (stats.minutes == 0) {
        Text(s["profileNoTime"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BigNumber(duration(s, stats.minutes), s["profileInRooms"])
        BigNumber(duration(s, stats.watchMinutes), s["profileWatchedTogether"])
        together?.takeIf { it >= 60 }?.let { BigNumber(duration(s, it / 60), s["profileWithYou"]) }
    }
    if (stats.sites.isNotEmpty()) {
        Text(s["profileTopSites"], color = c.text, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.sites.forEach { (host, minutes) ->
                Row(
                    Modifier.clip(Shapes.small).background(c.raised).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(host, color = c.text, style = MaterialTheme.typography.labelLarge)
                    Text(duration(s, minutes), color = c.muted, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun BigNumber(value: String, label: String) {
    Column {
        Text(value, color = K.colors.text, style = MaterialTheme.typography.headlineMedium)
        Text(label, color = K.colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** A friend and the time spent together; opens their profile. */
@Composable
private fun FriendTimeRow(friend: watch.katsodi.app.domain.Person, vm: ShellViewModel, onOpen: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val name = shownName(friend.username, friend.displayName)
    Row(
        Modifier.fillMaxWidth().clip(Shapes.small)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        PersonAvatar(friend.id, name, false, vm.images, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(
                name,
                color = c.text,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                if (friend.seconds >= 60) s.format("profileTogether", "time" to duration(s, friend.seconds / 60)) else s["profileNotTogether"],
                color = c.muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Edit profile: name, username, bio, fandoms, avatar and banner (centre-cropped). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(vm: ShellViewModel, username: String, onBack: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<PublicProfile?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var handle by rememberSaveable { mutableStateOf(username) }
    var bio by rememberSaveable { mutableStateOf("") }
    var fandoms by rememberSaveable { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var mediaKind by remember { mutableStateOf("avatar") }

    LaunchedEffect(username) {
        if (username.isEmpty()) return@LaunchedEffect
        val result = vm.people.profile(username)
        if (result is ApiResult.Ok) {
            loaded = result.value
            name = result.value.displayName
            handle = result.value.username
            bio = result.value.bio
            fandoms = result.value.fandoms.filter { vm.bundled.fandom(it) != null }.take(20)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val prepared = ImagePrep.forUpload(context, uri, ImageRules.PROFILE_MAX_BYTES)
            message = if (prepared == null) {
                "chatImageInvalid"
            } else {
                val crop = ImageRules.centreCrop(prepared.width, prepared.height, if (mediaKind == "avatar") 1.0 else 3.0)
                when (val r = vm.people.uploadMedia(mediaKind, prepared.bytes, prepared.contentType, crop[0], crop[1], crop[2], crop[3])) {
                    is ApiResult.Ok -> "profileSaved"
                    is ApiResult.Failed -> r.error.messageKey
                }
            }
            vm.images.clear()
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = gutter(), vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KIconButton(KIcons.get("back"), s["back"], onBack)
        Text(s["profileEdit"], color = c.text, style = MaterialTheme.typography.displayMedium)
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(s["profileNameLabel"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            KTextField(name, { name = it }, s["profileNameLabel"], Modifier.fillMaxWidth(), maxLength = 40)
            Text(s["profileNameRule"], color = c.faint, style = MaterialTheme.typography.bodySmall)
            Text(s["profileUsernameLabel"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            KTextField(handle, { handle = it.lowercase() }, "@", Modifier.fillMaxWidth(), maxLength = 24)
            Text(s["profileUsernameRule"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Text(s["profileAbout"], color = c.muted, style = MaterialTheme.typography.labelMedium)
            KTextField(bio, { bio = it }, s["profileNoBio"], Modifier.fillMaxWidth(), maxLength = 500, singleLine = false)

            SectionTitle(s["profileFandoms"])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fandoms.mapNotNull { vm.bundled.fandom(it) }.forEach { f -> KChip(f.name + " ✕", true, { fandoms = fandoms - f.id }) }
            }
            KTextField(query, { query = it }, s["profileFandomSearch"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
            if (query.trim().length >= 2) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.bundled.fandoms.filter { it.id !in fandoms && Text.matchesSearch(query, listOf(it.name)) }.take(12).forEach { f ->
                        KChip(f.name, false, {
                            if (fandoms.size < 20) fandoms = fandoms + f.id
                            query = ""
                        })
                    }
                }
            }

            SectionTitle(s["profileAvatarUpload"] + " · " + s["profileBannerUpload"])
            Text(s["profilePictureHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton(s["profileAvatarUpload"], {
                    mediaKind = "avatar"
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = !busy, icon = "image")
                KButton(s["profileBannerUpload"], {
                    mediaKind = "banner"
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = !busy, icon = "image")
            }
            loaded?.let { p ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.hasAvatar) KButton(s["profileRemove"] + " · " + s["profileAvatarUpload"], {
                        scope.launch { vm.people.removeMedia("avatar"); vm.images.clear(); message = "profileSaved" }
                    }, kind = ButtonKind.Quiet)
                    if (p.hasBanner) KButton(s["profileRemove"] + " · " + s["profileBannerUpload"], {
                        scope.launch { vm.people.removeMedia("banner"); vm.images.clear(); message = "profileSaved" }
                    }, kind = ButtonKind.Quiet)
                }
            }

            message?.let { Text(s[it], color = if (it == "profileSaved") c.success else c.danger, style = MaterialTheme.typography.bodyMedium) }
            KButton(s["profileSave"], {
                val validHandle = PeopleRules.username(handle)
                when {
                    !PeopleRules.displayNameOk(name) -> message = "profileNameRule"
                    validHandle == null -> message = "profileUsernameRule"
                    bio.trim().length > 500 -> message = "profileInvalid"
                    else -> {
                        busy = true
                        scope.launch {
                            val result = vm.people.saveProfile(name, validHandle, bio, fandoms)
                            busy = false
                            message = when (result) {
                                is ApiResult.Ok -> "profileSaved"
                                is ApiResult.Failed -> when (result.error.code) {
                                    "conflict" -> "profileTaken"
                                    "invalid_request" -> "profileInvalid"
                                    else -> result.error.messageKey
                                }
                            }
                            if (result is ApiResult.Ok) vm.session.reloadProfile()
                        }
                    }
                }
            }, kind = ButtonKind.Accent, large = true, enabled = !busy)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A guest bot's name in this language (usernames of guest bots are reserved); anyone else as they are. */
@Composable
private fun shownName(username: String, displayName: String): String =
    K.strings.find(watch.katsodi.app.domain.BotNames.key(username)) ?: displayName
