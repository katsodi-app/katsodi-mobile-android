package watch.katsodi.app.ui.room

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import watch.katsodi.app.domain.Annotations
import watch.katsodi.app.domain.Cobrowse
import watch.katsodi.app.domain.Mark
import watch.katsodi.app.domain.Signal
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private val Ink = Color(0xFF11150E)

/**
 * Everyone's marks over the shared picture (this composable covers exactly
 * the picture), drawn like the desktop's DrawOverlay. While [tool] is set,
 * touch draws instead of reaching anything underneath.
 */
@Composable
fun DrawLayer(
    marks: List<Mark>,
    pointers: Map<String, Pair<Double, Double>>,
    me: String,
    tool: String?,
    onSend: (Signal) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    // The stroke being drawn: shown at once, sent about ten times a second.
    var live by remember { mutableStateOf<Signal.Stroke?>(null) }
    var textAt by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val input = if (tool == null) {
        Modifier
    } else {
        Modifier.pointerInput(tool) {
            fun unit(o: Offset) = Annotations.round((o.x / size.width).toDouble()) to Annotations.round((o.y / size.height).toDouble())
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val start = unit(down.position)
                when {
                    tool in Annotations.STROKE_TOOLS -> {
                        var stroke = Signal.Stroke(Annotations.newId("s"), tool, listOf(start))
                        live = stroke
                        var lastSent = 0L
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val p = unit(change.position)
                            stroke = if (tool == "arrow" || tool == "box") {
                                stroke.copy(points = listOf(stroke.points.first(), p))
                            } else if (stroke.points.size < Annotations.MAX_POINTS) {
                                stroke.copy(points = stroke.points + p)
                            } else {
                                stroke
                            }
                            live = stroke
                            val now = System.currentTimeMillis()
                            if (now - lastSent > 100) {
                                lastSent = now
                                onSend(stroke)
                            }
                        }
                        onSend(stroke)
                        live = null
                    }
                    tool == "pointer" -> {
                        onSend(Signal.Pointer(start.first, start.second))
                        var lastSent = System.currentTimeMillis()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val now = System.currentTimeMillis()
                            if (now - lastSent > 50) {
                                lastSent = now
                                val p = unit(change.position)
                                onSend(Signal.Pointer(p.first, p.second))
                            }
                        }
                    }
                    tool == "hint" -> onSend(Signal.Hint(Annotations.newId("h"), start.first, start.second))
                    tool == "text" -> textAt = start
                    tool.startsWith("stamp:") -> onSend(Signal.Stamp(Annotations.newId("m"), tool.removePrefix("stamp:"), start.first, start.second))
                }
            }
        }
    }
    Canvas(modifier.fillMaxSize().then(input)) {
        val all = marks + listOfNotNull(live?.let { Mark.Stroke(it.id, me, it.tool, it.points) })
        all.forEach { drawMark(it, measurer) }
        pointers.forEach { (author, p) ->
            val at = Offset((p.first * size.width).toFloat(), (p.second * size.height).toFloat())
            drawCircle(Color(Annotations.authorColor(author)).copy(alpha = 0.35f), 18.dp.toPx(), at)
            drawCircle(Color(Annotations.authorColor(author)), 6.dp.toPx(), at)
        }
    }
    textAt?.let { at ->
        TextMarkDialog(
            onDone = { text ->
                val clean = text.trim().take(80)
                if (clean.isNotEmpty()) onSend(Signal.Text(Annotations.newId("t"), clean, at.first, at.second))
                textAt = null
            },
            onDismiss = { textAt = null },
        )
    }
}

private fun DrawScope.drawMark(mark: Mark, measurer: androidx.compose.ui.text.TextMeasurer) {
    val color = Color(Annotations.authorColor(mark.author))
    val w = size.width
    val h = size.height
    when (mark) {
        is Mark.Stroke -> {
            val p = mark.points.map { Offset((it.first * w).toFloat(), (it.second * h).toFloat()) }
            val highlighter = mark.tool == "highlighter"
            val stroke = Stroke(width = (if (highlighter) 16 else 3.5f).toFloat().dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val path = Path()
            when (mark.tool) {
                "box" -> {
                    val a = p.first()
                    val b = p.last()
                    drawRect(color, Offset(minOf(a.x, b.x), minOf(a.y, b.y)), Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)), style = stroke)
                    return
                }
                "arrow" -> {
                    val a = p.first()
                    val b = p.last()
                    val angle = atan2(b.y - a.y, b.x - a.x)
                    val head = 16.dp.toPx()
                    path.moveTo(a.x, a.y)
                    path.lineTo(b.x, b.y)
                    path.moveTo(b.x - head * cos(angle - 0.45f), b.y - head * sin(angle - 0.45f))
                    path.lineTo(b.x, b.y)
                    path.lineTo(b.x - head * cos(angle + 0.45f), b.y - head * sin(angle + 0.45f))
                }
                else -> {
                    path.moveTo(p.first().x, p.first().y)
                    p.drop(1).forEach { path.lineTo(it.x, it.y) }
                    if (p.size == 1) path.lineTo(p.first().x + 0.1f, p.first().y)
                }
            }
            drawPath(path, color, alpha = if (highlighter) 0.35f else 1f, style = stroke)
        }
        is Mark.Hint -> {
            // "Click here": a ring with a dot.
            val at = Offset((mark.x * w).toFloat(), (mark.y * h).toFloat())
            drawCircle(color, 18.dp.toPx(), at, style = Stroke(3.dp.toPx()))
            drawCircle(color, 5.dp.toPx(), at)
        }
        is Mark.Stamp -> {
            val at = Offset((mark.x * w).toFloat(), (mark.y * h).toFloat())
            drawCircle(color, 17.dp.toPx(), at)
            val glyph = measurer.measure(Annotations.GLYPHS[mark.stamp] ?: "★", TextStyle(color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold))
            drawText(glyph, topLeft = Offset(at.x - glyph.size.width / 2f, at.y - glyph.size.height / 2f))
        }
        is Mark.Text -> {
            val at = Offset((mark.x * w).toFloat(), (mark.y * h).toFloat())
            // User content: measured and drawn as plain text.
            val text = measurer.measure(mark.text, TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
            val pad = 4.dp.toPx()
            val boxHeight = 28.dp.toPx()
            drawRect(Ink.copy(alpha = 0.92f), Offset(at.x - pad, at.y - boxHeight / 2), Size(text.size.width + 4 * pad, boxHeight))
            drawRect(color, Offset(at.x - pad, at.y - boxHeight / 2), Size(3.dp.toPx(), boxHeight))
            drawText(text, topLeft = Offset(at.x + 1.5f * pad, at.y - text.size.height / 2f))
        }
    }
}

@Composable
private fun TextMarkDialog(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val c = K.colors
    val s = K.strings
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceElevated,
        title = { Text(s["drawText"], color = c.text) },
        text = {
            KTextField(
                text, { text = it }, s["drawTextPlaceholder"], maxLength = 80,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(text) }),
            )
        },
        confirmButton = { TextButton({ onDone(text) }) { Text(s["drawText"], color = c.accent) } },
        dismissButton = { TextButton(onDismiss) { Text(s["cancel"], color = c.muted) } },
    )
}

/** The drawing tools (desktop order); hosts also clear everything and open drawing to all. */
@Composable
fun DrawTools(
    tool: String?,
    onTool: (String?) -> Unit,
    onUndo: () -> Unit,
    onClearMine: () -> Unit,
    host: Boolean,
    open: Boolean,
    onClearAll: () -> Unit,
    onOpen: (Boolean) -> Unit,
    onHide: () -> Unit,
    busy: Boolean,
) {
    val c = K.colors
    val s = K.strings
    val tools = listOf(
        Triple("pen", "pen", "drawPen"),
        Triple("highlighter", "highlighter", "drawHighlighter"),
        Triple("arrow", "arrow", "drawArrow"),
        Triple("box", "box", "drawBox"),
        Triple("text", "text", "drawText"),
        Triple("hint", "hint", "drawHint"),
        Triple("pointer", "pointer", "drawPointer"),
        Triple("stamp:check", "stampCheck", "drawStamp"),
        Triple("stamp:cross", "stampCross", "drawStamp"),
        Triple("stamp:star", "star", "drawStamp"),
        Triple("stamp:question", "stampQuestion", "drawStamp"),
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).background(c.raised, watch.katsodi.app.ui.components.Shapes.card)
            .horizontalScroll(rememberScrollState()).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tools.forEach { (value, icon, label) ->
            val picked = tool == value
            KIconButton(
                KIcons.get(icon, if (picked) KIcons.Weight.Fill else KIcons.Weight.Regular),
                s[label],
                { onTool(if (picked) null else value) },
                tint = if (picked) c.accentInk else c.text,
                fill = if (picked) c.accent else Color.Transparent,
            )
        }
        KIconButton(KIcons.get("undo"), s["drawUndo"], onUndo)
        KIconButton(KIcons.get("trash"), s["drawClearMine"], onClearMine)
        if (host) {
            KIconButton(KIcons.get("trash", KIcons.Weight.Fill), s["drawClearAll"], onClearAll, tint = c.danger)
            KIconButton(
                KIcons.get("friends", if (open) KIcons.Weight.Fill else KIcons.Weight.Regular),
                s[if (open) "drawOpenOn" else "drawOpenOff"],
                { if (!busy) onOpen(!open) },
                tint = if (open) c.accentInk else c.text,
                fill = if (open) c.accent else Color.Transparent,
            )
        }
        KIconButton(KIcons.get("collapse"), s["drawHideTools"], onHide)
    }
}

/**
 * Touch for a shared browser this viewer may control (spec §8.7): a tap
 * clicks, a two-finger drag scrolls. Coordinates are fractions of the
 * picture this composable covers; [frameHeight] scales scrolling to the
 * presenter's pixels.
 */
@Composable
fun CobrowseLayer(frameHeight: Int, onInput: (List<Cobrowse.Input>) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    onInput(Cobrowse.click((o.x / size.width).toDouble().coerceIn(0.0, 1.0), (o.y / size.height).toDouble().coerceIn(0.0, 1.0)))
                }
            }
            .pointerInput(frameHeight) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var lastSent = 0L
                    var dx = 0f
                    var dy = 0f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size < 2) continue
                        // Two fingers: scroll the shared page, never this one.
                        val move = pressed.fold(Offset.Zero) { sum, it -> sum + it.positionChange() } / pressed.size.toFloat()
                        pressed.forEach { it.consume() }
                        val scale = if (frameHeight > 0) frameHeight / size.height.toFloat() else 1f
                        dx -= move.x * scale
                        dy -= move.y * scale
                        val now = System.currentTimeMillis()
                        if (now - lastSent > 33 && (dx != 0f || dy != 0f)) {
                            lastSent = now
                            val centre = pressed.fold(Offset.Zero) { sum, it -> sum + it.position } / pressed.size.toFloat()
                            onInput(
                                listOf(
                                    Cobrowse.wheel(
                                        (centre.x / size.width).toDouble().coerceIn(0.0, 1.0),
                                        (centre.y / size.height).toDouble().coerceIn(0.0, 1.0),
                                        dx.toDouble(),
                                        dy.toDouble(),
                                    ),
                                ),
                            )
                            dx = 0f
                            dy = 0f
                        }
                    }
                }
            },
    )
}

/** Typing into the shared browser: a text field sent as insertText, and the special keys. */
@Composable
fun CobrowseKeyboard(onInput: (List<Cobrowse.Input>) -> Unit) {
    val c = K.colors
    val s = K.strings
    var text by remember { mutableStateOf("") }
    fun send() {
        if (text.isNotEmpty()) onInput(Cobrowse.text(text))
        text = ""
    }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        KTextField(
            text, { text = it }, s["androidBrowserType"], maxLength = 500, icon = "text",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            trailing = { KIconButton(KIcons.get("next"), s["androidBrowserSend"], ::send) },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Enter" to "↵", "Backspace" to "⌫", "Tab" to "⇥", "Escape" to "Esc", "ArrowLeft" to "←", "ArrowUp" to "↑", "ArrowDown" to "↓", "ArrowRight" to "→")
                .forEach { (key, label) ->
                    TextButton({ onInput(Cobrowse.key(key)) }) { Text(label, color = c.text, style = MaterialTheme.typography.labelLarge) }
                }
            TextButton({ onInput(Cobrowse.key("a", ctrl = true)) }) { Text("Ctrl+A", color = c.text, style = MaterialTheme.typography.labelLarge) }
            TextButton({ onInput(Cobrowse.key("z", ctrl = true)) }) { Text("Ctrl+Z", color = c.text, style = MaterialTheme.typography.labelLarge) }
        }
    }
}
