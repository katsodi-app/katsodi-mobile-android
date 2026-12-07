package watch.katsodi.app.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import watch.katsodi.app.data.bundled.BundledAssets
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.domain.Records
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.Poster
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.StateMessage
import watch.katsodi.app.ui.components.Tag
import watch.katsodi.app.ui.room.DrawTools
import watch.katsodi.app.ui.screens.RoomCard
import watch.katsodi.app.ui.screens.RoomTile
import watch.katsodi.app.ui.theme.K
import watch.katsodi.app.ui.theme.KatsodiTheme

/**
 * Screenshots of the design system (spec §13): the shared components, room
 * cards, posters and the drawing bar in every palette and both languages,
 * plus 200 % font scale. Record with `./gradlew recordRoborazziDebug`, check
 * with `./gradlew verifyRoborazziDebug`; the images live in
 * `app/src/test/screenshots`. A plain test run renders without saving.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi", application = Application::class)
class ScreenshotTest(private val palette: String, private val language: Language, private val fontScale: Float) {
    @get:Rule
    val compose = createComposeRule()

    private val bundled: BundledData = BundledAssets.load(ApplicationProvider.getApplicationContext())

    @Test
    fun gallery() {
        RuntimeEnvironment.setFontScale(fontScale)
        // Bundled posters load at once, on the test thread, so they are in the picture.
        val context = ApplicationProvider.getApplicationContext<Application>()
        coil3.SingletonImageLoader.setUnsafe(
            coil3.ImageLoader.Builder(context).coroutineContext(kotlinx.coroutines.Dispatchers.Unconfined).build(),
        )
        compose.setContent {
            KatsodiTheme(bundled = bundled, theme = palette, language = language, interfaceScale = 100, lowResources = true) {
                Gallery(bundled)
            }
        }
        repeat(10) {
            Thread.sleep(50)
            compose.waitForIdle()
        }
        val scale = if (fontScale > 1f) "-font200" else ""
        compose.onRoot().captureRoboImage("src/test/screenshots/gallery-$palette-${language.code}$scale.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}-{2}")
        fun cases(): List<Array<Any>> =
            BundledData.PALETTES.flatMap { p -> Language.entries.map { arrayOf<Any>(p, it, 1f) } } +
                Language.entries.map { arrayOf<Any>("obsidian", it, 2f) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@androidx.compose.runtime.Composable
private fun Gallery(bundled: BundledData) {
    val s = K.strings
    val video = Records.parseRoom(Json.parseToJsonElement(ScreenshotTestRooms.VIDEO))!!
    val music = Records.parseRoom(Json.parseToJsonElement(ScreenshotTestRooms.MUSIC))!!
    Column(
        Modifier.fillMaxSize().background(K.colors.background).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PageHero(s["homeEyebrow"], s["homeDisplay"], s["homeAccent"], s["homeIntro"])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton(s["homeCreate"], {}, kind = ButtonKind.Accent, icon = "plus")
            KButton(s["roomJoin"], {}, kind = ButtonKind.Primary, icon = "signin")
            KButton(s["cancel"], {}, kind = ButtonKind.Ghost)
            KButton(s["demoEnd"], {}, kind = ButtonKind.Danger, icon = "close")
            KButton(s["drawShowTools"], {}, kind = ButtonKind.Quiet, icon = "pen")
            KButton(s["roomJoin"], {}, kind = ButtonKind.Accent, enabled = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KChip(s["navHome"], true, {})
            KChip(s["navMusic"], false, {})
            KChip(s["navFandoms"], false, {})
        }
        KTextField("", {}, s["demoPlaceholder"], icon = "link")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(s["voiceSpeaking"], dot = K.colors.success)
            Tag(s["voiceMuted"])
        }
        SectionTitle(s["navRooms"])
        RoomCard(video, saved = true, onOpen = {}, onToggleSaved = {})
        RoomCard(music, saved = false, onOpen = {}, onToggleSaved = {})
        // Home's shelf tiles with the people inside now.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoomTile(video, people = 3, onOpen = {})
            RoomTile(music, people = 1, onOpen = {})
        }
        SectionTitle(s["navFandoms"])
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            bundled.fandoms.take(3).forEach { Poster(it, Modifier.width(110.dp).aspectRatio(2f / 3f)) }
        }
        DrawTools(
            tool = "pen", onTool = {}, onUndo = {}, onClearMine = {}, host = true, open = false,
            onClearAll = {}, onOpen = {}, onHide = {}, busy = false,
        )
        StateMessage(s["androidComingSoon"], Modifier.fillMaxWidth(), action = s["androidOpenWebsite"], onAction = {})
    }
}

private object ScreenshotTestRooms {
    const val VIDEO = """{"id":"0f8e6b77-3012-45f8-b108-7505eb32bb50","owner_id":"1f8e6b77-3012-45f8-b108-7505eb32bb50",
        "name":"Movie night","description":"Friday classics","format":"video","visibility":"public",
        "url":"https://youtu.be/dQw4w9WgXcQ","art":"orbit","fandom_id":"star-wars",
        "created_at":"2026-11-30T10:00:00.123456+00:00","closed_at":null}"""
    const val MUSIC = """{"id":"2f8e6b77-3012-45f8-b108-7505eb32bb50","owner_id":"1f8e6b77-3012-45f8-b108-7505eb32bb50",
        "name":"Late tunes","description":"","format":"music","visibility":"private",
        "url":"https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M","art":"wave","fandom_id":null,
        "created_at":"2026-11-29T21:00:00+00:00","closed_at":null}"""
}
