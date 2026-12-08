package watch.katsodi.app.ui.room

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import watch.katsodi.app.data.bundled.BundledAssets
import watch.katsodi.app.domain.ChatLog
import watch.katsodi.app.domain.ChatPart
import watch.katsodi.app.domain.Message
import watch.katsodi.app.domain.MessageKind
import watch.katsodi.app.domain.Profile
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.AppleEmoji
import watch.katsodi.app.ui.components.AppleEmoji.appendWithEmoji
import watch.katsodi.app.ui.components.EmojiText
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

/** A stable colour per author (own name uses the accent). */
internal fun authorColor(id: String, dark: Boolean): Color {
    val hue = ((id.hashCode().toLong() and 0xFFFFFFFFL) % 360).toFloat()
    return Color.hsl(hue, 0.55f, if (dark) 0.72f else 0.36f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatPanel(
    snapshot: RoomSnapshot,
    ui: RoomUi,
    vm: RoomViewModel,
    chatScale: Int,
    onChatScale: (Int) -> Unit,
    onProfile: (String) -> Unit,
    /** Fullscreen side panel: no title row (the panel's width is its size control). */
    compact: Boolean = false,
    /** The people button: members with roles and the hide-bots switch. */
    onPeople: (() -> Unit)? = null,
) {
    val c = K.colors
    val s = K.strings
    // Bot messages hidden (this device's choice, the members list switches it).
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hideBots = settings.hideBotMessages
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var attach by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<ImageBitmap?>(null) }
    val revealed = remember { mutableStateListOf<String>() }
    val profiles = remember(snapshot.profiles, snapshot.bots) {
        // Room bots and chat bots are named in `bots` when their profile is not in `profiles`.
        (snapshot.bots.map { Profile(it.id, it.displayName, it.username, bot = true, hasAvatar = false) } + snapshot.profiles)
            .associateBy { it.id }
    }
    // Hidden bot lines are left out before runs are counted, so headers stay right.
    val shown = remember(ui.messages, hideBots, profiles) {
        if (hideBots) ui.messages.filter { profiles[it.senderId]?.bot != true } else ui.messages
    }
    val starts = remember(shown) { ChatLog.runStarts(shown) }
    val byId = remember(ui.messages) { ui.messages.associateBy { it.id } }
    val canReply = snapshot.joined && ui.messages.any { it.replyKnown }
    var replyTo by remember(snapshot.room.id) { mutableStateOf<Message?>(null) }
    val total = shown.size + ui.pending.size
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.sendImage(uri)
    }
    val atBottom by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 2
        }
    }
    var unseen by remember { mutableStateOf(false) }
    // Pinned to the bottom unless the user scrolled up; then a "new messages" chip.
    LaunchedEffect(total) {
        if (total == 0) return@LaunchedEffect
        if (atBottom || list.layoutInfo.totalItemsCount <= 1) list.scrollToItem(total - 1) else unseen = true
    }
    LaunchedEffect(atBottom) { if (atBottom) unseen = false }
    LaunchedEffect(ui.restoredText) {
        val text = ui.restoredText ?: return@LaunchedEffect
        if (draft.isBlank()) draft = text
        vm.restoredConsumed()
    }
    val bodySize = (13.5f * chatScale / 100f).sp

    fun submit() {
        if (vm.send(draft, replyTo?.id)) {
            draft = ""
            replyTo = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        // The people button keeps the same edge as the composer below it.
        if (!compact) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s["roomChatTitle"], color = c.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            KIconButton(KIcons.get("minimize"), s["chatSmaller"], { onChatScale(chatScale - 10) }, tint = c.muted)
            KIconButton(KIcons.get("plus"), s["chatLarger"], { onChatScale(chatScale + 10) }, tint = c.muted)
            if (onPeople != null) PeopleButton(snapshot, vm, onPeople) else {
                Text(people(s, snapshot.members.size), color = c.muted, style = MaterialTheme.typography.labelSmall)
            }
        }
        // Full screen (compact): the voice strip goes on top, clear of the keyboard and the
        // system's gesture bar at the bottom.
        if (compact) VoiceStrip(snapshot, vm.voice, vm.voiceAvailable, vm.images)
        if (hideBots && snapshot.bots.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).background(c.raised, Shapes.small)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(KIcons.get("robot"), contentDescription = null, tint = c.muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(s["membersBotsHidden"], color = c.muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { vm.setHideBots(false) }) { Text(s["membersShowBots"], color = c.accent) }
            }
        }
        Box(Modifier.weight(1f)) {
            if (total == 0) {
                Text(s["roomNoMessages"], color = c.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                itemsIndexed(shown, key = { _, m -> m.id }) { i, message ->
                    MessageRow(
                        message = message,
                        replied = message.replyTo?.let { byId[it] },
                        replyAuthor = message.replyTo?.let { byId[it] }?.let { profiles[it.senderId]?.displayName },
                        canReply = canReply,
                        onReply = { replyTo = message },
                        author = profiles[message.senderId],
                        mine = message.senderId == snapshot.userId,
                        showHeader = starts.getOrElse(i) { true },
                        bodySize = bodySize.value,
                        revealed = revealed,
                        vm = vm,
                        onProfile = onProfile,
                        onOpenImage = { viewer = it },
                    )
                }
                items(ui.pending, key = { "p" + it.localId }) { line ->
                    Row(Modifier.fillMaxWidth().alpha(0.5f).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(KIcons.get("clock"), contentDescription = s["roomSending"], tint = c.muted, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        EmojiText(line.body, color = c.text, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = bodySize))
                    }
                }
            }
            if (unseen) {
                Text(
                    "↓ " + s["roomChat"],
                    color = c.accentInk,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                        .background(c.accent, Shapes.small)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { scope.launch { list.animateScrollToItem((total - 1).coerceAtLeast(0)) } }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        // The voice strip sits above the composer (spec §7.10.3).
        if (!compact) VoiceStrip(snapshot, vm.voice, vm.voiceAvailable, vm.images)
        replyTo?.let { answered ->
            // Answering a message: whose and what, with a way out.
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(c.accent, Shapes.tiny))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        s.format("chatReplyingTo", "name" to (profiles[answered.senderId]?.displayName ?: "…")),
                        color = c.accent,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(quoteOf(answered), color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                KIconButton(KIcons.get("close"), s["chatReplyCancel"], { replyTo = null }, tint = c.muted)
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            KIconButton(KIcons.get("plus"), s["chatAttach"], { attach = true }, tint = c.muted)
            KTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = s["roomComposer"],
                maxLength = 2000,
                singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
                // Hardware keyboards: Enter sends, Shift+Enter is a new line.
                modifier = Modifier.weight(1f).heightIn(max = 140.dp).onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && !event.isShiftPressed) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
            )
            KIconButton(KIcons.get("arrow"), s["roomSend"], ::submit, tint = c.accentInk, fill = c.accent)
        }
        if (ui.uploading) {
            Text(s["roomSending"], color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        }
    }

    if (attach) {
        ModalBottomSheet(onDismissRequest = { attach = false }, containerColor = c.surfaceElevated) {
            AttachSheet(
                imagesEnabled = snapshot.mediaEnabled,
                onSticker = {
                    attach = false
                    vm.sendSticker(it)
                },
                onPicture = {
                    attach = false
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            )
        }
    }
    viewer?.let { picture -> ImageViewer(picture) { viewer = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: Message,
    /** The message this one answers, when it is still in the window. */
    replied: Message?,
    replyAuthor: String?,
    canReply: Boolean,
    onReply: () -> Unit,
    author: Profile?,
    mine: Boolean,
    showHeader: Boolean,
    bodySize: Float,
    revealed: MutableList<String>,
    vm: RoomViewModel,
    onProfile: (String) -> Unit,
    onOpenImage: (ImageBitmap) -> Unit,
) {
    val c = K.colors
    val s = K.strings
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val avatarSize = (28f * bodySize / 13.5f).dp
    Row(Modifier.fillMaxWidth().padding(top = if (showHeader) 10.dp else 2.dp)) {
    // The author's picture, once per run of messages; later lines keep its gutter.
    Box(Modifier.width(avatarSize + 10.dp)) {
        if (showHeader) PersonAvatar(message.senderId, author?.displayName ?: "…", author?.hasAvatar == true, vm.images, avatarSize)
    }
    Column(
        Modifier.weight(1f).combinedClickable(
            onClick = {},
            onLongClick = { if (canReply || message.kind == MessageKind.Text) menu = true },
            onLongClickLabel = s["chatReply"],
        ),
    ) {
        if (showHeader) {
            val name = author?.displayName ?: "…"
            val color = if (mine) c.accent else authorColor(message.senderId, c.dark)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(clock.format(message.createdAt), color = c.muted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(8.dp))
                val keys = AppleEmoji.keys(context)
                val header = buildAnnotatedString {
                    appendWithEmoji((if (author?.bot == true) "🤖 " else "") + name, keys)
                    if (mine) append(" · " + s["chatYouMark"])
                    if (author?.bot == true) append(" · " + s["chatBotMark"])
                }
                Text(
                    header,
                    inlineContent = AppleEmoji.content(header),
                    color = color,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clickable(enabled = author != null && !author.bot, role = Role.Button) {
                        author?.let { onProfile(it.username) }
                    },
                )
            }
        }
        if (message.replyTo != null) {
            // The answered message: who and what, or that it is gone.
            Row(
                Modifier.padding(top = 2.dp, bottom = 2.dp).clip(Shapes.tiny).background(c.raised).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(c.accent.copy(alpha = 0.7f)))
                Text(
                    if (replied == null) s["chatReplyGone"] else (replyAuthor ?: "…") + ": " + quoteOf(replied),
                    color = c.muted,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Box {
            when (message.kind) {
                MessageKind.Text -> {
                    val text = chatText(message, revealed, c.text, c.accent, c.selected, bodySize)
                    Text(text, color = c.text, fontSize = bodySize.sp, inlineContent = AppleEmoji.content(text))
                }
                MessageKind.Sticker -> {
                    val sticker = message.stickerId
                    if (sticker != null) {
                        AsyncImage(
                            model = BundledAssets.stickerUri(sticker),
                            contentDescription = s["stickerSent"],
                            modifier = Modifier.size(96.dp),
                        )
                    } else {
                        Text(s["stickerSent"], color = c.muted, fontSize = bodySize.sp)
                    }
                }
                MessageKind.Image -> ChatImage(message, vm, onOpenImage)
            }
            DropdownMenu(menu, { menu = false }, containerColor = c.raised) {
                if (canReply) {
                    DropdownMenuItem(
                        text = { Text(s["chatReply"]) },
                        leadingIcon = { Icon(KIcons.get("reply"), contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menu = false
                            onReply()
                        },
                    )
                }
                if (message.kind == MessageKind.Text) {
                    DropdownMenuItem(
                        text = { Text(s["chatCopy"]) },
                        leadingIcon = { Icon(KIcons.get("copy"), contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menu = false
                            clipboard.setText(AnnotatedString(message.body))
                            // Android 13+ shows its own clipboard note; older versions get ours.
                            if (android.os.Build.VERSION.SDK_INT < 33) {
                                android.widget.Toast.makeText(context, s["chatCopied"], android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }
    }
    }
}

/** A short line for a quoted message: its text, or what it is. */
@Composable
private fun quoteOf(message: Message): String = when (message.kind) {
    MessageKind.Text -> message.body.take(140).replace('\n', ' ')
    MessageKind.Image -> K.strings["imageMessage"]
    MessageKind.Sticker -> K.strings["stickerSent"]
}

/** People: up to three faces and the count (bots apart); opens the members sheet. */
@Composable
private fun PeopleButton(snapshot: RoomSnapshot, vm: RoomViewModel, onClick: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val faces = remember(snapshot.members, snapshot.profiles) {
        snapshot.members.mapNotNull { m -> snapshot.profiles.firstOrNull { it.id == m.userId && !it.bot } }
    }
    Row(
        Modifier.padding(start = 4.dp).heightIn(min = 40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(c.raised).border(1.dp, c.hairline, androidx.compose.foundation.shape.RoundedCornerShape(50))
            .clickable(role = Role.Button, onClickLabel = s["membersOpen"], onClick = onClick)
            .semantics { contentDescription = s["membersOpen"] + ": " + people(s, snapshot.members.size) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            faces.take(3).forEach { p ->
                Box(Modifier.size(26.dp).background(c.raised, CircleShape).padding(2.dp)) {
                    PersonAvatar(p.id, p.displayName, p.hasAvatar, vm.images, 22.dp)
                }
            }
        }
        if (faces.isEmpty()) Icon(KIcons.get("rooms"), contentDescription = null, tint = c.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(snapshot.members.size.toString(), color = c.text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        if (snapshot.bots.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Icon(KIcons.get("robot"), contentDescription = null, tint = c.muted, modifier = Modifier.size(15.dp))
            Text(snapshot.bots.size.toString(), color = c.muted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Plain text with tap-to-reveal ||spoilers|| and http(s) links (opened by the external-link rule). */
@Composable
private fun chatText(message: Message, revealed: MutableList<String>, ink: Color, accent: Color, hidden: Color, size: Float): AnnotatedString {
    val context = LocalContext.current
    val s = K.strings
    val keys = AppleEmoji.keys(context)
    return buildAnnotatedString {
        ChatPart.parse(message.body).forEachIndexed { i, part ->
            when (part) {
                is ChatPart.Plain -> appendWithEmoji(part.text, keys)
                is ChatPart.Link -> withLink(
                    LinkAnnotation.Clickable(
                        tag = "link",
                        styles = TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline)),
                    ) { openExternal(context, part.url) },
                ) { append(part.url) }
                is ChatPart.Spoiler -> {
                    val key = message.id + "/" + i
                    if (key in revealed) {
                        withStyle(SpanStyle(background = hidden)) { appendWithEmoji(part.text, keys) }
                    } else {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "spoiler",
                                styles = TextLinkStyles(SpanStyle(color = hidden, background = hidden)),
                            ) { revealed.add(key) },
                        ) {
                            // Colour emoji ignore the text colour: hide them as dots.
                            for (piece in watch.katsodi.app.data.bundled.EmojiSplit.split(part.text, keys))
                                append(if (piece.key == null) piece.text else "•")
                        }
                        withStyle(SpanStyle(color = ink.copy(alpha = 0.6f), fontSize = (size * 0.8f).sp)) { append(" (" + s["chatSpoilerShow"] + ")") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatImage(message: Message, vm: RoomViewModel, onOpen: (ImageBitmap) -> Unit) {
    val c = K.colors
    val s = K.strings
    val key = "/api/native/v1/chat-images/${message.id}"
    var bitmap by remember(message.id) { mutableStateOf(vm.images.cached(key)) }
    var gone by remember(message.id) { mutableStateOf(vm.images.isMissing(key)) }
    if (bitmap == null && !gone) {
        LaunchedEffect(message.id) {
            bitmap = vm.images.chatImage(message.id)
            if (bitmap == null) gone = vm.images.isMissing(key)
        }
    }
    val ratio = if (message.imageWidth > 0 && message.imageHeight > 0) message.imageWidth.toFloat() / message.imageHeight else 4f / 3f
    Box(
        Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(ratio.coerceIn(0.4f, 3f))
            .background(c.sunken, Shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        val picture = bitmap
        when {
            picture != null -> Image(
                picture,
                contentDescription = s["imageMessage"],
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().clickable(role = Role.Image) { onOpen(picture) },
            )
            gone -> Text(s["chatImageGone"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            else -> Text(s["loading"], color = c.faint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ImageViewer(picture: ImageBitmap, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offsetX += pan.x
        offsetY += pan.y
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = K.strings["close"], onClick = onClose), contentAlignment = Alignment.Center) {
            Image(
                picture,
                contentDescription = K.strings["imageMessage"],
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().transformable(state)
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachSheet(imagesEnabled: Boolean, onSticker: (String) -> Unit, onPicture: () -> Unit) {
    val c = K.colors
    val s = K.strings
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(s["chatSticker"], color = c.text, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RoomSnapshot.STICKERS.forEach { id ->
                AsyncImage(
                    model = BundledAssets.stickerUri(id),
                    contentDescription = s["chatSticker"] + " " + id,
                    modifier = Modifier.size(72.dp).background(c.raised, Shapes.small).clickable(role = Role.Button) { onSticker(id) }.padding(6.dp),
                )
            }
        }
        if (imagesEnabled) {
            watch.katsodi.app.ui.components.KButton(s["chatAttachImage"], onPicture, icon = "image")
        } else {
            Text(s["chatImageUnavailable"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
