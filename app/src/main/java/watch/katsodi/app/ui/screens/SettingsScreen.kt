package watch.katsodi.app.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.BuildConfig
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.data.prefs.Backdrop
import watch.katsodi.app.data.prefs.ResourceMode
import watch.katsodi.app.data.prefs.Settings
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.SyncLog
import watch.katsodi.app.domain.Text
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.LanguagePicker
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/** One searchable settings block. */
private class Block(val keys: List<String>, val content: @Composable () -> Unit)

/** Settings (spec §7.14). Every change saves at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: ShellViewModel, onSignIn: () -> Unit, onBack: () -> Unit, onEditProfile: (String) -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val auth by vm.auth.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val prefs = vm.preferences
    val clipboard = LocalClipboardManager.current
    var logging by remember { mutableStateOf(SyncLog.enabled) }
    var copied by remember { mutableStateOf(false) }

    val blocks = listOf(
        "settingsGroupAccount" to listOf(
            Block(listOf("account", "accountSignedIn", "signOut")) {
                Group {
                    when (val a = auth) {
                        is AuthState.SignedIn -> {
                            Text(s.format("accountSignedIn", "name" to a.account.displayName), color = c.text, style = MaterialTheme.typography.bodyLarge)
                            if (vm.session.sessionOnly) Text(s["androidSessionOnly"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                            if (a.account.username.isNotEmpty()) {
                                KButton(s["profileEdit"], { onEditProfile(a.account.username) }, icon = "pen")
                            }
                            KButton(s["signOut"], vm::signOut, kind = ButtonKind.Ghost, icon = "leave")
                        }
                        else -> {
                            Text(s["accountSignedOut"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
                            KButton(s["signIn"], onSignIn, kind = ButtonKind.Accent, icon = "signin")
                        }
                    }
                }
            },
        ),
        "settingsGroupInterface" to listOf(
            Block(listOf("appearance", "themeHint", "themeSystem")) {
                Group(s["appearance"], s["themeHint"]) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        (BundledData.PALETTES + Settings.SYSTEM_THEME).forEach { name ->
                            val palette = vm.bundled.palettes[name]
                            val label = if (palette == null) s["themeSystem"] else name.replaceFirstChar { it.uppercase() }
                            Swatch(
                                label = label,
                                fill = palette?.let { Color(it.color("background").toInt()) } ?: c.raised,
                                accent = palette?.let { Color(it.color("primary").toInt()) } ?: c.muted,
                                selected = settings.theme == name,
                                onClick = { prefs.setTheme(name) },
                            )
                        }
                    }
                }
            },
            Block(listOf("backdropTitle", "backdropAdaptive", "backdropTheme")) {
                Group(s["backdropTitle"], s[if (settings.backdrop == Backdrop.Adaptive) "backdropAdaptiveHint" else "backdropThemeHint"]) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KChip(s["backdropAdaptive"], settings.backdrop == Backdrop.Adaptive, { prefs.setBackdrop(Backdrop.Adaptive) })
                        KChip(s["backdropTheme"], settings.backdrop == Backdrop.Theme, { prefs.setBackdrop(Backdrop.Theme) })
                    }
                }
            },
            Block(listOf("language", "languageHint")) {
                Group(s["language"], s["languageHint"]) {
                    LanguagePicker(s.language, s["language"]) { prefs.setLanguage(it) }
                }
            },
            Block(listOf("settingsScaleTitle", "androidScaleHint")) {
                Group(s["settingsScaleTitle"], s["androidScaleHint"]) {
                    // Applied when the thumb is released, so the slider does not jump under the finger.
                    var draft by remember(settings.interfaceScale) { mutableFloatStateOf(settings.interfaceScale.toFloat()) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        watch.katsodi.app.ui.components.KSlider(
                            value = draft,
                            onValueChange = { draft = it },
                            onValueChangeFinished = { prefs.setInterfaceScale(draft.toInt()) },
                            valueRange = Settings.SCALE_RANGE.first.toFloat()..Settings.SCALE_RANGE.last.toFloat(),
                            steps = (Settings.SCALE_RANGE.last - Settings.SCALE_RANGE.first) / 5 - 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${draft.toInt()} %", color = c.muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            },
            Block(listOf("performance", "performanceHint", "resourceAuto", "resourceStandard", "resourceLow")) {
                Group(s["performance"], s["performanceHint"]) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KChip(s["resourceAuto"], settings.resourceMode == ResourceMode.Auto, { prefs.setResourceMode(ResourceMode.Auto) })
                        KChip(s["resourceStandard"], settings.resourceMode == ResourceMode.Standard, { prefs.setResourceMode(ResourceMode.Standard) })
                        KChip(s["resourceLow"], settings.resourceMode == ResourceMode.Low, { prefs.setResourceMode(ResourceMode.Low) })
                    }
                }
            },
            Block(listOf("personalization", "personalizationHint")) {
                Group(s["personalization"], s["personalizationHint"]) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KChip(s["personalizationOn"], settings.personalize, { prefs.setPersonalize(true) })
                        KChip(s["personalizationOff"], !settings.personalize, { prefs.setPersonalize(false) })
                    }
                }
            },
        ),
        "settingsGroupIntegrations" to listOf(
            Block(listOf("discordTitle", "androidDiscordStatus")) {
                Group(s["discordTitle"], s["androidDiscordStatus"]) {
                    KButton(s["freeWatchJoin"], { openExternal(context, Links.DISCORD) }, icon = "discord")
                }
            },
        ),
        "settingsGroupAbout" to listOf(
            Block(listOf("syncLogTitle", "syncLogHint")) {
                Group(s["syncLogTitle"], s["syncLogHint"]) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KChip(s["syncLogOn"], logging, {
                            SyncLog.enabled = true
                            logging = true
                        })
                        KChip(s["syncLogOff"], !logging, {
                            SyncLog.enabled = false
                            logging = false
                        })
                        KButton(s["syncLogCopy"], {
                            val header = "Katsodi ${BuildConfig.VERSION_NAME} Android ${Build.VERSION.RELEASE}, UTC times"
                            clipboard.setText(AnnotatedString(SyncLog.text(header)))
                            copied = true
                        }, kind = ButtonKind.Quiet)
                    }
                    if (copied) Text(s["syncLogCopied"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                }
            },
            Block(listOf("androidAboutApp", "legalTitle", "legalHint", "openSourceTitle", "openSourceHint")) {
                Group(s.format("androidAboutApp", "version" to BuildConfig.VERSION_NAME), s["legalHint"]) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KButton(s["legalTerms"], { openExternal(context, Links.TERMS) }, kind = ButtonKind.Quiet)
                        KButton(s["legalPrivacy"], { openExternal(context, Links.PRIVACY) }, kind = ButtonKind.Quiet)
                        KButton(s["legalCookies"], { openExternal(context, Links.COOKIES) }, kind = ButtonKind.Quiet)
                    }
                    Text(s["openSourceHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KButton(s["openSourceWeb"], { openExternal(context, Links.SOURCE_WEB) }, kind = ButtonKind.Quiet)
                        KButton(s["openSourceAndroid"], { openExternal(context, Links.SOURCE_ANDROID) }, kind = ButtonKind.Quiet)
                        KButton(s["openSourceDesktop"], { openExternal(context, Links.SOURCE_DESKTOP) }, kind = ButtonKind.Quiet)
                        KButton(s["openSourceLinux"], { openExternal(context, Links.SOURCE_LINUX) }, kind = ButtonKind.Quiet)
                    }
                }
            },
        ),
    )

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = gutter(), vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        KIconButton(KIcons.get("back"), s["back"], onBack)
        // No eyebrow: "Just how you like it" would repeat the headline word for word.
        PageHero(null, s["settingsDisplay"], s["settingsAccent"], null)
        KTextField(query, { query = it }, s["settingsSearch"], Modifier.fillMaxWidth(), icon = "search", maxLength = 80)
        var any = false
        blocks.forEach { (group, items) ->
            val shown = items.filter { block -> query.isBlank() || Text.matchesSearch(query, (block.keys + group).map { s[it] }) }
            if (shown.isNotEmpty()) {
                any = true
                SectionTitle(s[group])
                shown.forEach { it.content() }
            }
        }
        if (!any) Text(s["settingsNothing"], color = c.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Group(title: String? = null, hint: String? = null, content: @Composable () -> Unit) {
    val c = K.colors
    Column(
        Modifier.fillMaxWidth().background(c.raised, Shapes.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) Text(title, color = c.text, style = MaterialTheme.typography.titleSmall)
        if (hint != null) Text(hint, color = c.muted, style = MaterialTheme.typography.bodySmall)
        content()
    }
}

@Composable
private fun Swatch(label: String, fill: Color, accent: Color, selected: Boolean, onClick: () -> Unit) {
    val c = K.colors
    Column(
        Modifier.clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).background(fill, CircleShape)
                .border(if (selected) 3.dp else 1.dp, if (selected) c.focusRing else c.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp).background(accent, CircleShape))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (selected) c.text else c.muted, style = MaterialTheme.typography.labelSmall)
    }
}
