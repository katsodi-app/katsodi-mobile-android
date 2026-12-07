package watch.katsodi.app.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import watch.katsodi.app.domain.LinkCheck
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/** Whether the add button may send for this check (a failed check does not block: the server checks again). */
fun LinkCheck.allowsAdd() = this !is LinkCheck.Done || canAdd

/**
 * The "add to room" preview under a queue field: checking, the provider's
 * player facts per client (this one marked), limits, or a safe next step.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkCheckCard(
    check: LinkCheck,
    onRetry: () -> Unit,
    /** A link the room's player cannot show: screen sharing with it filled in. */
    onUseScreen: ((String) -> Unit)? = null,
    /** …or the shared browser. */
    onUseBrowser: ((String) -> Unit)? = null,
) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    if (check is LinkCheck.Idle) return
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).border(1.dp, c.hairline, Shapes.card)
            .padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (check) {
            LinkCheck.Idle -> Unit
            LinkCheck.Checking -> Text(s["mediaChecking"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            LinkCheck.Network -> {
                Text(s["mediaNetworkError"], color = c.text, style = MaterialTheme.typography.bodySmall)
                KButton(s["mediaRetry"], onRetry, icon = "repeat")
            }
            is LinkCheck.Done -> {
                if (check.title.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (check.cover.isNotEmpty()) {
                            AsyncImage(
                                model = check.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(64.dp, 36.dp).clip(RoundedCornerShape(6.dp)),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(check.title, color = c.text, style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (check.author.isNotEmpty())
                                Text(check.author, color = c.muted, style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                val good = check.status == "ready" || check.status == "lookup"
                val type = check.typeKey?.let { s[it] + " · " } ?: ""
                Text(type + s[check.statusKey].replace("{provider}", check.providerName),
                    color = if (good) c.text else c.muted, style = MaterialTheme.typography.bodySmall)
                if (check.clients.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        check.clients.forEach { client ->
                            Text(
                                s[client.labelKey] + " · " + s[client.supportKey],
                                color = if (client.here) c.text else c.muted,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(c.panel)
                                    .then(if (client.here) Modifier.border(1.dp, c.muted, RoundedCornerShape(50)) else Modifier)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (check.facts.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(s[check.factsKey] + ":", color = c.muted, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(vertical = 2.dp))
                        check.facts.forEach { fact ->
                            Text(
                                fact.key?.let { s[it].replace("{n}", fact.value).replace("{list}", fact.value) } ?: fact.text,
                                color = c.text,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.border(1.dp, c.hairline, RoundedCornerShape(50))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                check.limits.forEach { key ->
                    Text(s[key], color = c.muted, style = MaterialTheme.typography.labelSmall)
                }
                // Only an honest "cannot play here" gets the other ways to show a page; nothing works around a block.
                val elsewhere = if (!check.canAdd && check.status != "invalid") check.url else ""
                if (elsewhere.isNotEmpty() && (onUseScreen != null || onUseBrowser != null)) {
                    Column(
                        Modifier.fillMaxWidth().clip(Shapes.small).background(c.accent.copy(alpha = 0.08f))
                            .border(1.dp, c.accent.copy(alpha = 0.28f), Shapes.small).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(s["roomUnsupportedTitle"], color = c.text, style = MaterialTheme.typography.titleSmall)
                        Text(s["roomUnsupportedHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            onUseScreen?.let { use -> KButton(s["roomUseScreen"], { use(elsewhere) }, kind = ButtonKind.Ghost, icon = "monitor") }
                            onUseBrowser?.let { use -> KButton(s["roomUseBrowser"], { use(elsewhere) }, kind = ButtonKind.Ghost, icon = "globe") }
                        }
                    }
                }
                if (check.openSite) {
                    KButton(s["mediaOpenSite"], { openExternal(context, check.url) }, kind = ButtonKind.Ghost, icon = "link")
                }
            }
        }
    }
}
