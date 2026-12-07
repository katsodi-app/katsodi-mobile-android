package watch.katsodi.app.ui.theme

import android.app.Activity
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.data.bundled.Palette
import watch.katsodi.app.data.bundled.StringTable
import watch.katsodi.app.domain.Text

/** The palette colours and the K.qml tokens derived from them. */
@Immutable
data class KatsodiColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val foreground: Color,
    val accent: Color,
    val accentInk: Color,
    val focusRing: Color,
    val border: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val railFill: Color,
    val panel: Color,
    val raised: Color,
    val hover: Color,
    val selected: Color,
    val sunken: Color,
    val light: Color,
    val lightInk: Color,
    val hairline: Color,
    val line: Color,
    val live: Color,
    val scrim: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
) {
    companion object {
        fun from(p: Palette): KatsodiColors {
            val t = TokenMath.derive(p)
            fun c(v: Long) = Color(v.toInt())
            return KatsodiColors(
                dark = p.dark,
                background = c(p.color("background")),
                surface = c(p.color("surface")),
                surfaceElevated = c(p.color("surfaceElevated")),
                foreground = c(p.color("foreground")),
                accent = c(p.color("primary")),
                accentInk = c(p.color("primaryForeground")),
                focusRing = c(p.color("focusRing")),
                border = c(p.color("border")),
                success = c(p.color("success")),
                warning = c(p.color("warning")),
                danger = c(p.color("danger")),
                info = c(p.color("info")),
                railFill = c(t.getValue("railFill")),
                panel = c(t.getValue("panel")),
                raised = c(t.getValue("raised")),
                hover = c(t.getValue("hover")),
                selected = c(t.getValue("selected")),
                sunken = c(t.getValue("sunken")),
                light = c(t.getValue("light")),
                lightInk = c(t.getValue("lightInk")),
                hairline = c(t.getValue("hairline")),
                line = c(t.getValue("line")),
                live = c(t.getValue("live")),
                scrim = c(t.getValue("scrim")),
                text = c(t.getValue("text")),
                muted = c(t.getValue("muted")),
                faint = c(t.getValue("faint")),
            )
        }
    }
}

/** Interface text in the chosen language. User content never goes through here. */
class Strings(private val table: StringTable, val language: Language) {
    operator fun get(key: String): String = table.get(language, key)

    /** The text of [key], or null when the export has no such key. */
    fun find(key: String): String? = if (table.has(key)) get(key) else null
    fun format(key: String, vararg values: Pair<String, String>): String = Text.format(get(key), *values)
}

/** Motion durations (ms): zero with reduced motion or in Low resource mode. */
@Immutable
data class Motion(val still: Boolean) {
    val fast: Int get() = if (still) 0 else 140
    val base: Int get() = if (still) 0 else 240
    val slow: Int get() = if (still) 0 else 460
}

val LocalColors = staticCompositionLocalOf<KatsodiColors> { error("KatsodiTheme missing") }
val LocalStrings = staticCompositionLocalOf<Strings> { error("KatsodiTheme missing") }
val LocalMotion = staticCompositionLocalOf { Motion(still = false) }
val LocalBundled = staticCompositionLocalOf<BundledData> { error("KatsodiTheme missing") }

object K {
    val colors: KatsodiColors @Composable get() = LocalColors.current
    val strings: Strings @Composable get() = LocalStrings.current
    val motion: Motion @Composable get() = LocalMotion.current
}

/** Whether the system "Remove animations" setting is on. */
@Composable
fun systemAnimationsOff(): Boolean {
    val context = LocalContext.current
    return remember {
        SystemSettings.Global.getFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
fun KatsodiTheme(
    bundled: BundledData,
    theme: String,
    language: Language,
    interfaceScale: Int,
    lowResources: Boolean,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    // "Match system": Obsidian in dark mode, Paper in light mode.
    val paletteName = when (theme) {
        in BundledData.PALETTES -> theme
        else -> if (systemDark) "obsidian" else "paper"
    }
    val colors = remember(paletteName) { KatsodiColors.from(bundled.palettes.getValue(paletteName)) }
    val strings = remember(language) { Strings(bundled.strings, language) }
    val motion = Motion(still = lowResources || systemAnimationsOff())
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !colors.dark
                isAppearanceLightNavigationBars = !colors.dark
            }
        }
    }
    val base = LocalDensity.current
    // Interface size: a density multiplier on top of the system display and font size.
    val density = Density(base.density * interfaceScale / 100f, base.fontScale)
    val scheme = if (colors.dark) {
        darkColorScheme(
            primary = colors.accent, onPrimary = colors.accentInk, background = colors.background,
            onBackground = colors.text, surface = colors.surface, onSurface = colors.text,
            surfaceVariant = colors.raised, onSurfaceVariant = colors.muted, outline = colors.line,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent, onPrimary = colors.accentInk, background = colors.background,
            onBackground = colors.text, surface = colors.surface, onSurface = colors.text,
            surfaceVariant = colors.raised, onSurfaceVariant = colors.muted, outline = colors.line,
            error = colors.danger,
        )
    }
    CompositionLocalProvider(
        LocalColors provides colors,
        LocalStrings provides strings,
        LocalMotion provides motion,
        LocalBundled provides bundled,
        LocalDensity provides density,
    ) {
        MaterialTheme(colorScheme = scheme, typography = katsodiTypography(), content = content)
    }
}
