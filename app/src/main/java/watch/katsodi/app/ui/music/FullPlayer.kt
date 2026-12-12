@file:Suppress("MatchingDeclarationName") // The full player; LyricsTuning is its small settings object.

package watch.katsodi.app.ui.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import watch.katsodi.app.domain.Lyrics
import watch.katsodi.app.ui.components.KSlider
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.search.duration
import watch.katsodi.app.ui.shell.LivingCover
import watch.katsodi.app.ui.theme.K
import java.util.Locale
import kotlin.math.roundToInt

/** The lyrics settings of this run: the word-by-word light and each track's offset (s). */
object LyricsTuning {
    var words by mutableStateOf(true)
    val offsets = mutableStateMapOf<String, Double>()
    const val STEP = 0.5
}

/** White on the living cover, whatever the palette: the backdrop is always dark. */
private val Ink = Color.White
private val InkMuted = Color.White.copy(alpha = 0.62f)

/**
 * The full player over the whole screen (desktop NowPlaying and the
 * "desktop lyrics player" design): the cover's colours flowing behind, the
 * cover or the lyrics in the middle, then title, progress and [transport].
 * At the top, the lyrics tools: word by word or by lines, find again, the
 * offset (− 0.0 s +) and "wrong lyrics". A timed line seeks there when
 * tapped (when [canSeek]).
 */
@Composable
fun FullPlayer(
    cover: String?,
    title: String,
    artist: String,
    position: Double,
    duration: Double,
    canSeek: Boolean,
    onSeek: (Double) -> Unit,
    lyricsKey: String,
    loadLyrics: suspend () -> Lyrics?,
    onDismiss: () -> Unit,
    note: String? = null,
    transport: @Composable RowScope.() -> Unit,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val s = K.strings
    val still = K.motion.still
    val context = LocalContext.current
    // The player rises in; closing lets it slide away before the dialog goes.
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val close = { shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.targetState) {
        if (!shown.currentState && !shown.targetState) onDismiss()
    }
    var reload by remember { mutableIntStateOf(0) }
    var lyrics by remember(lyricsKey) { mutableStateOf<Lyrics?>(null) }
    var done by remember(lyricsKey) { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    LaunchedEffect(lyricsKey, reload) {
        if (lyricsKey.isEmpty()) return@LaunchedEffect
        done = false
        lyrics = loadLyrics()
        done = true
    }
    val offset = LyricsTuning.offsets[lyricsKey] ?: 0.0

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // Edge to edge: the cover's colours run under the status and navigation bars.
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { window ->
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setDimAmount(0f)
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                androidx.core.view.WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            }
        }
        AnimatedVisibility(
            shown,
            enter = if (still) fadeIn(tween(0)) else fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 6 },
            exit = if (still) fadeOut(tween(0)) else fadeOut(tween(180)) + slideOutVertically(tween(240)) { it / 5 },
        ) {
            Box(Modifier.fillMaxSize()) {
                LivingCover(cover, Modifier.fillMaxSize())
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TopBar(
                        offset = offset,
                        hasLyrics = lyrics?.synced?.isNotEmpty() == true,
                        onClose = close,
                        onReload = { reload++ },
                        onOffset = { delta ->
                            val next = ((offset + delta) * 10).roundToInt() / 10.0
                            LyricsTuning.offsets[lyricsKey] = next.coerceIn(-30.0, 30.0)
                        },
                        onReport = {
                            val q = java.net.URLEncoder.encode("$artist $title".trim(), "UTF-8")
                            openExternal(context, "https://lrclib.net/search/$q")
                        },
                    )
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            showLyrics,
                            transitionSpec = {
                                if (still) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                else (fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.94f)) togetherWith
                                    (fadeOut(tween(160)) + scaleOut(tween(200), targetScale = 1.04f))
                            },
                            label = "middle",
                        ) { lyricsView ->
                            if (lyricsView) {
                                LyricsPane(lyrics, done, position - offset, canSeek, { onSeek((it + offset).coerceAtLeast(0.0)) }, Modifier.fillMaxSize())
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    // A slow breath while it plays: the cover lifts a little.
                                    Cover(
                                        cover,
                                        Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f)
                                            .clickable(role = Role.Button, onClickLabel = s["musicRoomLyrics"]) { showLyrics = true },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Ink, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(artist, color = InkMuted, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PillButton(KIcons.get("text"), s["musicRoomLyrics"], showLyrics) { showLyrics = !showLyrics }
                    }
                    note?.let { Text(it, color = InkMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) }
                    Progress(position, duration, canSeek, onSeek)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                        content = transport,
                    )
                    below()
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

/** The lyrics tools in one pill, as in the reference (mode, find again, − 0.0 s +, wrong lyrics). */
@Composable
private fun TopBar(offset: Double, hasLyrics: Boolean, onClose: () -> Unit, onReload: () -> Unit, onOffset: (Double) -> Unit, onReport: () -> Unit) {
    val s = K.strings
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(KIcons.get("down"), s["playerClose"], false, onClose)
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.28f)).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                s[if (LyricsTuning.words) "lyricsModeWords" else "lyricsModeLines"],
                color = Ink,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).clickable(role = Role.Switch) { LyricsTuning.words = !LyricsTuning.words }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            )
            ToolIcon("undo", s["lyricsReload"], onReload)
            if (hasLyrics) {
                ToolIcon("minimize", s["lyricsEarlier"]) { onOffset(-LyricsTuning.STEP) }
                Text(
                    String.format(Locale.ROOT, "%+.1fs", offset).replace("+0.0", "0.0"),
                    color = if (offset == 0.0) InkMuted else Ink,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { contentDescription = s["lyricsOffset"] },
                )
                ToolIcon("plus", s["lyricsLater"]) { onOffset(LyricsTuning.STEP) }
            }
            ToolIcon("info", s["lyricsReport"], onReport)
        }
    }
}

@Composable
private fun ToolIcon(name: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(KIcons.get(name), null, tint = Ink, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val fill by androidx.compose.animation.animateColorAsState(if (on) Ink else Color.Black.copy(alpha = 0.28f), label = "pill")
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(fill).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (on) Color.Black else Ink, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Progress(position: Double, duration: Double, canSeek: Boolean, onSeek: (Double) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf(0f) }
    val max = duration.toFloat().coerceAtLeast(1f)
    KSlider(
        value = if (dragging) drag else position.toFloat().coerceIn(0f, max),
        onValueChange = { dragging = true; drag = it },
        onValueChangeFinished = { dragging = false; onSeek(drag.toDouble()) },
        valueRange = 0f..max,
        enabled = canSeek && duration > 0,
    )
    Row(Modifier.fillMaxWidth()) {
        Text(duration(position.toInt()), color = InkMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text(duration(duration.toInt()), color = InkMuted, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * The lyrics large: timed lines follow the music, the sung one lit (word by
 * word, filling across the line, in "word by word"), the others at 30 %.
 */
@Composable
private fun LyricsPane(lyrics: Lyrics?, done: Boolean, position: Double, canSeek: Boolean, onSeek: (Double) -> Unit, modifier: Modifier) {
    val s = K.strings
    val big = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 38.sp)
    when {
        !done -> Text(s["lyricsLoading"], color = InkMuted, modifier = modifier.padding(top = 24.dp))
        lyrics == null -> Text(s["lyricsNone"], color = InkMuted, modifier = modifier.padding(top = 24.dp))
        lyrics.instrumental -> Text(s["lyricsInstrumental"], color = InkMuted, style = big, modifier = modifier.padding(top = 24.dp))
        lyrics.synced.isEmpty() -> LazyColumn(modifier) {
            item { Text(lyrics.plain ?: s["lyricsNone"], color = Ink, style = MaterialTheme.typography.titleLarge) }
        }
        else -> {
            val current = lyrics.lineAt(position)
            val list = rememberLazyListState()
            LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 1).coerceAtLeast(0)) }
            LazyColumn(modifier, state = list, contentPadding = PaddingValues(vertical = 24.dp)) {
                itemsIndexed(lyrics.synced) { i, (time, text) ->
                    val sung = i == current
                    val alpha by animateFloatAsState(if (sung) 1f else if (i < current) 0.38f else 0.3f, tween(300), label = "line")
                    val scale by animateFloatAsState(if (sung) 1f else 0.96f, spring(dampingRatio = 0.8f), label = "scale")
                    val words = LyricsTuning.words && sung
                    val end = lyrics.synced.getOrNull(i + 1)?.first ?: (time + 5.0)
                    val fraction = ((position - time) / (end - time).coerceAtLeast(0.1)).coerceIn(0.0, 1.0)
                    val line = text.ifBlank { "♪" }
                    Text(
                        if (words) litWords(line, fraction) else buildAnnotatedString { append(line) },
                        color = Ink,
                        style = big,
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                            .alpha(if (words) 1f else alpha)
                            .clickable(enabled = canSeek, role = Role.Button) { onSeek(time) }
                            .padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}

/** The line with its words lit up to [fraction] of the way through it (by letters, so long words take longer). */
private fun litWords(line: String, fraction: Double) = buildAnnotatedString {
    val words = line.split(' ')
    val total = line.length.coerceAtLeast(1)
    var seen = 0
    words.forEachIndexed { i, word ->
        val start = seen.toDouble() / total
        val lit = start < fraction
        withStyle(SpanStyle(color = if (lit) Ink else Ink.copy(alpha = 0.32f))) { append(word) }
        if (i < words.lastIndex) append(' ')
        seen += word.length + 1
    }
}
