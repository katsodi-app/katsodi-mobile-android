package watch.katsodi.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import watch.katsodi.app.data.bundled.BundledAssets
import watch.katsodi.app.data.bundled.Fandom
import watch.katsodi.app.domain.Text as TextRules
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.displayStyle

/** Radii and heights of K.qml (dp). */
object Shapes {
    val tiny = RoundedCornerShape(6.dp)
    val small = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(14.dp)
    val panel = RoundedCornerShape(20.dp)
    val modal = RoundedCornerShape(24.dp)
    val hSmall = 32.dp
    val hControl = 40.dp
    val hLarge = 48.dp
}

/** Phones: 16 dp gutter; tablets: 32 dp. */
@Composable
fun gutter(): Dp = if (LocalConfiguration.current.screenWidthDp < 600) 16.dp else 32.dp

@Composable
fun isPhone(): Boolean = LocalConfiguration.current.screenWidthDp < 600

enum class ButtonKind { Primary, Accent, Ghost, Danger, Quiet }

@Composable
fun KButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Ghost,
    icon: String? = null,
    large: Boolean = false,
    enabled: Boolean = true,
    /** Stretch the visible button to the full width it is given (a form's one submit). */
    wide: Boolean = false,
) {
    val c = K.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(K.motion.fast), label = "press")
    val (fill, ink) = when (kind) {
        ButtonKind.Primary -> c.light to c.lightInk
        ButtonKind.Accent -> c.accent to c.accentInk
        ButtonKind.Ghost -> c.raised to c.text
        ButtonKind.Danger -> c.danger.copy(alpha = 0.16f) to c.danger
        ButtonKind.Quiet -> Color.Transparent to c.muted
    }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(Shapes.small)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .then(if (wide) Modifier.fillMaxWidth() else Modifier)
                .height(if (large) Shapes.hLarge else Shapes.hControl)
                .background(fill, Shapes.small)
                .border(BorderStroke(1.dp, if (kind == ButtonKind.Ghost) c.hairline else Color.Transparent), Shapes.small)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(KIcons.get(icon), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** 40 dp visual, 48 dp touch target; the label is the accessible name. */
@Composable
fun KIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = K.colors.text,
    fill: Color = Color.Transparent,
) {
    val still = K.motion.still
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // A press squeezes the button a little; a new icon (play to pause, saved) turns in.
    val press by androidx.compose.animation.core.animateFloatAsState(
        if (pressed && !still) 0.86f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 900f),
        label = "press",
    )
    val tintNow by androidx.compose.animation.animateColorAsState(tint, androidx.compose.animation.core.tween(K.motion.base), label = "tint")
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).graphicsLayer { scaleX = press; scaleY = press }.background(fill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedContent(
                icon,
                transitionSpec = {
                    if (still) {
                        androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                    } else {
                        (
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) +
                                androidx.compose.animation.scaleIn(
                                    androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 700f),
                                    initialScale = 0.4f,
                                )
                            ) togetherWith
                            (
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) +
                                    androidx.compose.animation.scaleOut(targetScale = 0.4f)
                            )
                    }
                },
                label = "icon",
            ) { shown ->
                Icon(shown, contentDescription = null, tint = tintNow, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
fun KTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    maxLength: Int = 200,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
) {
    val c = K.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.take(maxLength)) },
        singleLine = singleLine,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        interactionSource = interaction,
        modifier = modifier,
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .background(c.sunken, Shapes.small)
                    .border(if (focused) 2.dp else 1.dp, if (focused) c.focusRing else c.line, Shapes.small)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Icon(KIcons.get(icon), contentDescription = null, tint = c.muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                }
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = c.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    }
                    inner()
                }
                trailing?.invoke()
            }
        },
    )
}

/**
 * A page's headline as in the desktop app (PageHero.qml): condensed Oswald
 * capitals with the last words in the accent colour, and a short line under
 * it. [eyebrow] is kept for callers and not shown (the desktop has none on
 * its pages either).
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun PageHero(eyebrow: String?, display: String, accent: String, intro: String?, modifier: Modifier = Modifier) {
    val c = K.colors
    Column(modifier.fillMaxWidth()) {
        DisplayTitle(display, accent)
        if (!intro.isNullOrEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(intro, color = c.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The desktop's display headline: Oswald capitals, [accent] in the accent colour. */
@Composable
fun DisplayTitle(display: String, accent: String, modifier: Modifier = Modifier) {
    val c = K.colors
    val locale = java.util.Locale.getDefault()
    Text(
        buildAnnotatedString {
            append(display.uppercase(locale))
            if (accent.isNotEmpty()) {
                append(' ')
                withStyle(SpanStyle(color = c.accent)) { append(accent.uppercase(locale)) }
            }
        },
        color = c.text,
        style = watch.katsodi.app.ui.theme.displayStyle(isPhone()),
        modifier = modifier.semantics { heading() },
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            color = K.colors.text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        // A quiet text action: its label, not its padding, lines up with the gutter.
        action?.let { Box(Modifier.offset(x = 16.dp)) { it() } }
    }
}

/**
 * The app's slider (timelines, volume, interface size): a 4 dp line with a
 * round 16 dp thumb, no stop marker and no tick dots, on a 48 dp touch height.
 * Material's default is a 16 dp track with a tall bar thumb, heavy next to
 * the rest of the player.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = K.colors
    val colors = androidx.compose.material3.SliderDefaults.colors(
        thumbColor = c.light,
        activeTrackColor = c.accent,
        inactiveTrackColor = c.line,
        disabledThumbColor = c.muted,
        disabledActiveTrackColor = c.muted,
        disabledInactiveTrackColor = c.line,
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    val interaction = remember { MutableInteractionSource() }
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interaction,
        thumb = { Box(Modifier.size(16.dp).background(if (enabled) c.light else c.muted, CircleShape)) },
        track = { state ->
            androidx.compose.material3.SliderDefaults.Track(
                sliderState = state,
                modifier = Modifier.height(4.dp),
                enabled = enabled,
                colors = colors,
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
            )
        },
    )
}

/**
 * Tabs that read as one control: a pill track with the selected tab filled.
 * Each option is (label, selected, onClick); labels share the width and elide.
 */
@Composable
fun KSegmentedTabs(options: List<Triple<String, Boolean, () -> Unit>>, modifier: Modifier = Modifier) {
    val c = K.colors
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().background(c.raised, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (label, selected, onClick) ->
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                    .background(if (selected) c.selected else Color.Transparent)
                    .clickable(role = Role.Tab, onClick = onClick)
                    .semantics { this.selected = selected },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) c.text else c.muted,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
fun KChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = K.colors
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            // TalkBack says which filter is on, not only how it looks.
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            // The selected filter is inverted so it reads at a glance in every
            // palette (as on the web); lime stays for Create.
            color = if (selected) c.background else c.muted,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .background(if (selected) c.foreground else c.raised, CircleShape)
                .border(1.dp, if (selected) c.foreground else c.hairline, CircleShape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** A fandom poster from the bundled assets, decoded at display size. */
@Composable
fun Poster(fandom: Fandom?, modifier: Modifier = Modifier, shape: RoundedCornerShape = Shapes.card) {
    val c = K.colors
    Box(modifier.clip(shape).background(c.raised)) {
        val file = fandom?.posterFile
        if (file != null) {
            watch.katsodi.app.ui.shell.AmbientArt(BundledAssets.posterUri(file))
            AsyncImage(
                model = BundledAssets.posterUri(file),
                contentDescription = fandom.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Icon(
                KIcons.get("fandoms", KIcons.Weight.Fill),
                contentDescription = null,
                tint = c.faint,
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )
        }
    }
}

/** Initials on a colour from the name (no picture in milestone 1). */
@Composable
fun Avatar(name: String, size: Dp = 36.dp, modifier: Modifier = Modifier) {
    val hue = (name.hashCode().toLong() and 0xFFFFFFFFL) % 360
    val fill = Color.hsl(hue.toFloat(), 0.45f, if (K.colors.dark) 0.38f else 0.72f)
    Box(modifier.size(size).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        Text(TextRules.initials(name), color = K.colors.text, style = MaterialTheme.typography.labelMedium)
    }
}

/** Empty, error and info states: a message and an optional action. */
@Composable
fun StateMessage(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().background(K.colors.panel, Shapes.card).border(1.dp, K.colors.hairline, Shapes.card).padding(20.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(text, color = K.colors.muted, style = MaterialTheme.typography.bodyMedium)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            KButton(action, onAction)
        }
    }
}

/** A glass card: panel fill and a hairline (no live blur below Android 12). */
@Composable
fun Glass(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = Shapes.card,
        color = K.colors.panel,
        border = BorderStroke(1.dp, K.colors.hairline),
        content = content,
    )
}

@Composable
fun Tag(text: String, color: Color = K.colors.muted, dot: Color? = null) {
    Row(
        Modifier.background(K.colors.raised, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            LiveDot(dot)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A status dot that breathes (a ring grows and fades from it), still with reduced motion. */
@Composable
fun LiveDot(color: Color, size: androidx.compose.ui.unit.Dp = 6.dp) {
    val still = K.motion.still
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (!still) {
            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "live")
            val t by pulse.animateFloat(
                0f, 1f,
                androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600)),
                label = "ring",
            )
            Box(
                Modifier.size(size).graphicsLayer {
                    scaleX = 1f + t * 1.6f
                    scaleY = scaleX
                    alpha = (1f - t) * 0.6f
                }.background(color, CircleShape),
            )
        }
        Box(Modifier.size(size).background(color, CircleShape))
    }
}
