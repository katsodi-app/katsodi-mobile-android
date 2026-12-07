package watch.katsodi.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import watch.katsodi.app.domain.Links
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/**
 * A section planned for a later milestone. It says so honestly and offers
 * the website instead of pretending to work.
 */
@Composable
fun ComingSoonScreen(
    eyebrowKey: String?,
    displayKey: String,
    accentKey: String,
    introKey: String?,
    websiteUrl: String = Links.WEBSITE,
    onBack: (() -> Unit)? = null,
) {
    val s = K.strings
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = gutter(), vertical = 16.dp)
            .then(if (onBack != null) Modifier.statusBarsPadding() else Modifier),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onBack != null) KIconButton(KIcons.get("back"), s["back"], onBack)
        PageHero(eyebrowKey?.let { s[it] }, s[displayKey], s[accentKey], introKey?.let { s[it] })
        StateMessage(s["androidComingSoon"], action = s["androidOpenWebsite"], onAction = { openExternal(context, websiteUrl) })
    }
}

/** /meta says this version is too old: block with an update prompt. */
@Composable
fun UpdateRequiredScreen() {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Katsodi", color = c.text, style = MaterialTheme.typography.displayMedium)
        Text(s["androidUpdateRequired"], color = c.muted, style = MaterialTheme.typography.bodyLarge)
        KButton(s["androidUpdateOpen"], { openExternal(context, Links.WEBSITE) }, kind = ButtonKind.Accent)
    }
}
