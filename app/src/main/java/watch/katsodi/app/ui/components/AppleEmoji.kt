package watch.katsodi.app.ui.components

import android.content.Context
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import watch.katsodi.app.data.bundled.EmojiSplit

/**
 * Apple emoji images (assets/emoji, from the website's set), so emoji look the
 * same as in the iOS app on every Android phone.
 */
object AppleEmoji {
    private const val PREFIX = "emoji:"
    private const val INLINE_TAG = "androidx.compose.foundation.text.inlineContent"

    @Volatile private var known: Set<String>? = null

    /** The bundled image names, listed once. */
    fun keys(context: Context): Set<String> = known ?: synchronized(this) {
        known ?: (context.assets.list("emoji").orEmpty()
            .filter { it.endsWith(".webp") }
            .map { it.removeSuffix(".webp") }
            .toSet()).also { known = it }
    }

    fun uri(key: String): String = "file:///android_asset/emoji/$key.webp"

    /** The image of one emoji, or null without one. */
    fun uriOf(context: Context, emoji: String): String? =
        EmojiSplit.keyOf(emoji).takeIf { it in keys(context) }?.let(::uri)

    /** Appends [text] with each emoji as an inline image placeholder. */
    fun AnnotatedString.Builder.appendWithEmoji(text: String, keys: Set<String>) {
        for (part in EmojiSplit.split(text, keys)) {
            val key = part.key
            if (key == null) append(part.text) else appendInlineContent(PREFIX + key, part.text)
        }
    }

    /** Images for every emoji placeholder in [text], [size] tall. */
    fun content(text: AnnotatedString, size: TextUnit = 1.2.em): Map<String, InlineTextContent> =
        text.getStringAnnotations(INLINE_TAG, 0, text.length)
            .map { it.item }
            .filter { it.startsWith(PREFIX) }
            .distinct()
            .associateWith { id ->
                InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) { alternate ->
                    AsyncImage(model = uri(id.removePrefix(PREFIX)), contentDescription = alternate)
                }
            }
}

/** [text] with its emoji drawn as Apple images. */
@Composable
fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val context = LocalContext.current
    val annotated = remember(text) {
        with(AppleEmoji) { buildAnnotatedString { appendWithEmoji(text, keys(context)) } }
    }
    Text(
        annotated,
        modifier = modifier,
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
        inlineContent = remember(annotated) { AppleEmoji.content(annotated) },
    )
}
