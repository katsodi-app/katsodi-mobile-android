package watch.katsodi.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K

/**
 * The interface language, as on the website: the current flag and name, and a
 * menu of every language with its flag (Apple emoji images) and its own name.
 */
@Composable
fun LanguagePicker(current: Language, label: String, onPick: (Language) -> Unit) {
    val c = K.colors
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(c.raised)
                .border(1.dp, c.hairline, shape)
                .clickable(role = Role.DropdownList) { open = true }
                .semantics { contentDescription = "$label: ${current.nativeName}" }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Flag(current)
            Spacer(Modifier.width(10.dp))
            Text(current.nativeName, color = c.text, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            Icon(
                KIcons.get("down"),
                contentDescription = null,
                tint = c.muted,
                modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f),
            )
        }
        DropdownMenu(open, { open = false }, containerColor = c.raised) {
            for (language in Language.entries) {
                val on = language == current
                DropdownMenuItem(
                    text = {
                        Text(
                            language.nativeName,
                            color = c.text,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    leadingIcon = { Flag(language) },
                    trailingIcon = if (on) {
                        { Icon(KIcons.get("check"), contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        onPick(language)
                    },
                    modifier = Modifier.semantics { selected = on },
                )
            }
        }
    }
}

@Composable
private fun Flag(language: Language) {
    val context = LocalContext.current
    val uri = remember(language) { AppleEmoji.uriOf(context, language.flag) }
    if (uri != null) {
        AsyncImage(model = uri, contentDescription = null, modifier = Modifier.size(22.dp))
    } else {
        Text(language.flag)
    }
}
