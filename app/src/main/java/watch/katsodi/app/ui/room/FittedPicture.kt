package watch.katsodi.app.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import watch.katsodi.app.ui.components.Shapes

/**
 * A shared screen or browser at its own shape: the box takes the stream's
 * width/height ratio (16:9 until the first frame), never stretching it, so
 * no black bars surround it at any size. A tall stream (a phone shared in
 * portrait) is capped at most of the screen's height and centred.
 */
@Composable
fun FittedPicture(
    width: Int,
    height: Int,
    modifier: Modifier = Modifier,
    /** Full screen: as large as the screen allows, on black. */
    full: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val ratio = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.3f, 4f) else 16f / 9f
    if (full) {
        Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(ratio).background(Color.Black), contentAlignment = Alignment.Center, content = content)
        }
        return
    }
    val tallest = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            // No fillMaxWidth here: a capped height must be able to narrow the box.
            Modifier.heightIn(max = tallest).aspectRatio(ratio)
                .background(Color.Black, Shapes.card),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}
