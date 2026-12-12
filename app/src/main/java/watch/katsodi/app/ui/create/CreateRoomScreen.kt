package watch.katsodi.app.ui.create

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.data.library.DraftEntity
import watch.katsodi.app.data.library.Library
import watch.katsodi.app.data.library.LibraryWrite
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.CreateRules
import watch.katsodi.app.domain.MusicMode
import watch.katsodi.app.domain.RoomFormat
import watch.katsodi.app.domain.RoomInput
import watch.katsodi.app.domain.RoomRecord
import watch.katsodi.app.domain.Text
import watch.katsodi.app.domain.Visibility
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.screens.RoomCard
import watch.katsodi.app.ui.theme.K
import java.time.Instant

/**
 * Create a room (spec §7.6): a shared room through POST rooms, or a draft
 * kept on this device. Also edits and publishes an existing draft.
 */
@Composable
fun CreateRoomScreen(
    vm: ShellViewModel,
    initialUrl: String?,
    initialName: String?,
    initialFandom: String?,
    draftId: String?,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
    onDraftSaved: () -> Unit,
    onSignIn: () -> Unit,
) {
    val c = K.colors
    val s = K.strings
    val scope = rememberCoroutineScope()
    val auth by vm.auth.collectAsStateWithLifecycle()
    val signedIn = auth is AuthState.SignedIn
    var format by rememberSaveable { mutableStateOf(RoomFormat.Video) }
    // Music rooms: one shared player or everyone their own; nothing is chosen at first.
    var musicMode by rememberSaveable { mutableStateOf<MusicMode?>(null) }
    var visibility by rememberSaveable { mutableStateOf(Visibility.Public) }
    var shared by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf(initialName?.trim()?.take(80) ?: "") }
    var description by rememberSaveable { mutableStateOf("") }
    var fandomId by rememberSaveable { mutableStateOf(initialFandom?.takeIf { vm.bundled.fandom(it) != null } ?: "") }
    var fandomQuery by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf(initialUrl?.take(2048) ?: "") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var working by rememberSaveable { mutableStateOf(false) }
    var loadedDraft by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(draftId) {
        if (draftId == null || loadedDraft) return@LaunchedEffect
        vm.library.draft(draftId)?.let { d ->
            name = d.name
            description = d.description
            format = if (d.format == "music") RoomFormat.Music else RoomFormat.Video
            visibility = if (d.visibility == "private") Visibility.Private else Visibility.Public
            url = d.url
            fandomId = d.fandomId.takeIf { vm.bundled.fandom(it) != null } ?: ""
        }
        loadedDraft = true
    }

    // The room's art follows its format, as on the website (src/components/create-room.tsx).
    val art = if (format == RoomFormat.Music) "wave" else "orbit"
    val input = RoomInput(name, description, format, visibility, url, art, fandomId, musicMode)

    fun saveDraft() {
        val problemKey = CreateRules.problem(input, shared = false)
        if (problemKey != null) {
            problem = problemKey
            return
        }
        scope.launch {
            val now = System.currentTimeMillis()
            val result = vm.library.saveDraft(
                DraftEntity(
                    id = draftId ?: Library.newDraftId(),
                    name = name.trim(),
                    description = description.trim(),
                    format = format.name.lowercase(),
                    visibility = visibility.name.lowercase(),
                    url = url.trim(),
                    art = art,
                    fandomId = fandomId,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            when (result) {
                LibraryWrite.Done -> onDraftSaved()
                LibraryWrite.Full -> problem = "draftsFull"
                LibraryWrite.Unavailable -> problem = "libraryUnavailable"
            }
        }
    }

    fun createShared() {
        val problemKey = CreateRules.problem(input)
        if (problemKey != null) {
            problem = problemKey
            return
        }
        working = true
        problem = null
        scope.launch {
            val body = buildJsonObject { CreateRules.body(input).forEach { (k, v) -> put(k, v) } }
            // Not idempotent: never resent automatically after an ambiguous failure.
            val result = vm.api.post(ApiPath.of("rooms"), body)
            working = false
            when (result) {
                is ApiResult.Ok -> {
                    val id = (result.value["id"] as? JsonPrimitive)?.content?.takeIf(Text::isUuid)
                    if (id == null) {
                        problem = "errorServer"
                        return@launch
                    }
                    if ((result.value["importFailed"] as? JsonPrimitive)?.content == "true") vm.showNotice("createImportFailed")
                    if (draftId != null) vm.library.deleteDraft(draftId)
                    vm.refreshRooms()
                    onCreated(id.lowercase())
                }
                is ApiResult.Failed -> {
                    // "Everyone their own" before migration 3400.
                    val modeRefused = result.error.code == "unavailable" || result.error.code == "invalid_request"
                    problem = if (modeRefused && input.musicMode == MusicMode.Own) "musicModeUnavailable" else result.error.messageKey
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = gutter(), vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        KIconButton(KIcons.get("close"), s["cancel"], onBack)
        PageHero(s["createEyebrow"], s["createTitle"], "", s["androidCreateHint"])

        // Three separate choices, each its own radio group with its own heading,
        // so only one card per group is ever selected.
        SectionTitle(s["createFormat"])
        ChoiceGroup {
            Choice(s["roomVideo"], s["createVideoHint"], format == RoomFormat.Video) { format = RoomFormat.Video }
            Choice(s["roomMusic"], s["createMusicHint"], format == RoomFormat.Music) { format = RoomFormat.Music }
        }

        if (format == RoomFormat.Music) {
            SectionTitle(s["musicMode"])
            ChoiceGroup {
                Choice(s["musicModeSynced"], s["musicModeSyncedHint"], musicMode == MusicMode.Synced) { musicMode = MusicMode.Synced }
                Choice(s["musicModeOwn"], s["musicModeOwnHint"], musicMode == MusicMode.Own) { musicMode = MusicMode.Own }
            }
            if (musicMode == null && shared) Text(s["musicModeRequired"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle(s["androidCreateWho"])
        ChoiceGroup {
            Choice(s["roomPublic"], s["createPublicHint"], visibility == Visibility.Public) { visibility = Visibility.Public }
            Choice(s["roomPrivate"], s["createPrivateHint"], visibility == Visibility.Private) { visibility = Visibility.Private }
        }

        SectionTitle(s["androidCreateWhere"])
        ChoiceGroup {
            Choice(s["createShared"], s[if (signedIn) "createSharedHint" else "createSignIn"], shared) { shared = true }
            Choice(s["createDraft"], s["createDraftHint"], !shared) { shared = false }
        }

        SectionTitle(s["androidCreateDetails"])
        KTextField(name, { name = it }, s["createName"], Modifier.fillMaxWidth(), maxLength = 80)
        KTextField(description, { description = it }, s["createDescription"], Modifier.fillMaxWidth(), maxLength = 500, singleLine = false)

        SectionTitle(s["createFandom"])
        Text(
            s["createFandomOptional"],
            color = c.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        KTextField(fandomQuery, { fandomQuery = it }, s["searchFandoms"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
        val matches = vm.bundled.fandoms
            .filter { fandomQuery.isBlank() || Text.matchesSearch(fandomQuery, listOf(it.name)) }
            .sortedByDescending { it.id == fandomId }
            .take(20)
        if (matches.isEmpty()) Text(s["createFandomNone"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            matches.forEach { fandom ->
                val chosen = fandom.id == fandomId
                Column(
                    Modifier.width(88.dp).selectable(selected = chosen, role = Role.RadioButton) {
                        // Tapping the chosen one again clears it.
                        fandomId = if (chosen) "" else fandom.id
                    },
                ) {
                    Poster(
                        fandom,
                        Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                            .border(if (chosen) 3.dp else 0.dp, if (chosen) c.focusRing else c.background, Shapes.card),
                    )
                    Text(fandom.name, color = if (chosen) c.text else c.muted, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        SectionTitle(s[if (format == RoomFormat.Music) "createMusicSource" else "createUrl"])
        KTextField(url, { url = it.trim() }, "https://…", Modifier.fillMaxWidth(), icon = "link", maxLength = 2048)

        SectionTitle(s["androidCreatePreview"])
        RoomCard(
            room = RoomRecord(
                id = "00000000-0000-0000-0000-000000000000",
                ownerId = "00000000-0000-0000-0000-000000000000",
                name = name.trim().ifEmpty { s["createUntitled"] },
                description = description,
                format = format,
                visibility = visibility,
                url = url,
                art = art,
                fandomId = fandomId,
                createdAt = Instant.now(),
                closed = false,
            ),
            saved = false,
            onOpen = {},
            onToggleSaved = {},
            modifier = Modifier.widthIn(max = 520.dp),
        )

        problem?.let { Text(s[it], color = c.danger, style = MaterialTheme.typography.bodyMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (shared) {
                if (signedIn) {
                    KButton(
                        s[if (working) "createWorking" else "createSubmit"], ::createShared, Modifier.fillMaxWidth(),
                        kind = ButtonKind.Accent, large = true, icon = "plus", wide = true,
                        enabled = !working && (format != RoomFormat.Music || musicMode != null),
                    )
                } else {
                    KButton(s["signIn"], onSignIn, Modifier.fillMaxWidth(), kind = ButtonKind.Accent, large = true, icon = "signin", wide = true)
                }
            } else {
                KButton(s["save"], ::saveDraft, Modifier.fillMaxWidth(), kind = ButtonKind.Accent, large = true, icon = "bookmark", wide = true)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One radio group: screen readers hear its cards as a set of options. */
@Composable
private fun ChoiceGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
private fun Choice(title: String, hint: String, selected: Boolean, onClick: () -> Unit) {
    val c = K.colors
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) c.selected else c.raised, Shapes.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.focusRing else c.hairline, Shapes.card)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(14.dp),
    ) {
        Text(title, color = c.text, style = MaterialTheme.typography.titleSmall)
        Text(hint, color = c.muted, style = MaterialTheme.typography.bodySmall)
    }
}
