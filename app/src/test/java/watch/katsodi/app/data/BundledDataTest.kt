package watch.katsodi.app.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.bundled.EmojiSplit
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.data.prefs.Backdrop
import watch.katsodi.app.data.prefs.ResourceMode
import watch.katsodi.app.data.prefs.Settings
import watch.katsodi.app.domain.LinkCheck
import watch.katsodi.app.ui.theme.TokenMath
import java.io.File

/** The exported resources the build bundles, read from the repository (as the APK gets them). */
class BundledDataTest {
    // Gradle passes the folders the build bundles from (monorepo or shared-resources/).
    private val generated = File(System.getProperty("katsodi.generated") ?: "../../desktop/resources/generated")
    private val posters = File(System.getProperty("katsodi.posters") ?: "../../web/public/images/fandoms")
    private val data = BundledData.parse(
        File(generated, "strings.json").readText(),
        File(generated, "palettes.json").readText(),
        File(generated, "fandoms.json").readText(),
    )

    @Test
    fun `Polish is an interface language with its own strings`() {
        assertEquals("Start", data.strings.get(Language.Pl, "navHome"))
        assertEquals(Language.Pl, Language.forSystem("pl"))
        assertEquals(Language.En, Language.forSystem("de"))
        assertEquals(listOf("🇺🇸", "🇷🇺", "🇵🇱"), Language.entries.map { it.flag })
    }

    @Test
    fun `emoji are split into Apple images by their code points`() {
        val keys = setOf("1f916", "2764", "1f1f5-1f1f1", "1f44d-1f3fd", "1f469-200d-1f4bb", "a9", "31-20e3")
        assertEquals("2764", EmojiSplit.keyOf("❤️"))
        assertEquals(
            listOf(EmojiSplit.Part("hi "), EmojiSplit.Part("🤖", "1f916"), EmojiSplit.Part("!")),
            EmojiSplit.split("hi 🤖!", keys),
        )
        assertEquals(
            listOf("1f1f5-1f1f1", "1f44d-1f3fd", "1f469-200d-1f4bb", "31-20e3"),
            EmojiSplit.split("🇵🇱👍🏽👩‍💻1️⃣", keys).map { it.key },
        )
        assertEquals(listOf(EmojiSplit.Part("❤️", "2764")), EmojiSplit.split("❤️", keys))
        // ©, digits and a bare heart stay text.
        assertEquals(listOf(EmojiSplit.Part("© 1 ❤")), EmojiSplit.split("© 1 ❤", keys))
    }

    @Test
    fun `both locales have the same keys, including the Android ones`() {
        assertEquals(data.strings.keys(Language.Ru), data.strings.keys(Language.En))
        assertEquals(data.strings.keys(Language.Pl), data.strings.keys(Language.En))
        listOf(
            "androidAboutApp", "androidSessionOnly", "signUpOnWebsite", "forgotPasswordOnWebsite", "signInWebsiteHint",
            "androidUpdateRequired", "androidDiscordStatus", "androidScaleHint", "androidComingSoon",
            "androidFollowedFull", "androidSavedFull",
        ).forEach { assertTrue(data.strings.has(it), it) }
    }

    @Test
    fun `every key the Android sources use exists`() {
        val sources = File(System.getProperty("katsodi.sources") ?: "src/main/java")
        val used = Regex("""s\["([A-Za-z0-9]+)"]|s\.format\("([A-Za-z0-9]+)"|"([a-z]+[A-Z][A-Za-z0-9]+)" to "([a-z]+[A-Z][A-Za-z0-9]+)"""")
        val missing = sources.walk().filter { it.extension == "kt" }.flatMap { file ->
            used.findAll(file.readText()).flatMap { m -> m.groupValues.drop(1).filter { it.isNotEmpty() } }
        }.toSet().filterNot { data.strings.has(it) || it in LinkCheck.limitKeys.keys } // limitation codes are server values
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `five palettes with every token`() {
        assertEquals(BundledData.PALETTES.toSet(), data.palettes.keys)
        val tokens = listOf("background", "surface", "surfaceElevated", "surfaceHover", "foreground", "mutedForeground",
            "border", "borderStrong", "primary", "primaryForeground", "focusRing", "selected", "success", "warning",
            "danger", "info", "overlay", "shadow")
        data.palettes.values.forEach { p -> tokens.forEach { p.color(it) } }
        assertEquals(0xFF0C0E11, data.palettes.getValue("obsidian").color("background"))
        // Qt order #aarrggbb is Android's ARGB order.
        assertEquals(0xB8070706, data.palettes.getValue("obsidian").color("overlay"))
    }

    @Test
    fun `150 fandoms with bundled posters and safe sources`() {
        assertEquals(150, data.fandoms.size)
        assertEquals(150, data.fandoms.map { it.id }.toSet().size)
        data.fandoms.forEach { fandom ->
            assertTrue(fandom.category in BundledData.CATEGORIES, fandom.id)
            fandom.posterFile?.let { assertTrue(File(posters, it).isFile, it) }
            fandom.about.values.forEach { assertTrue(it.source.startsWith("https://"), fandom.id) }
        }
    }

    @Test
    fun `readable text contrast in every palette`() {
        data.palettes.values.forEach { p ->
            val t = TokenMath.derive(p)
            val panel = TokenMath.over(t.getValue("panel"), p.color("background"))
            assertTrue(TokenMath.contrast(p.color("mutedForeground"), panel) >= 4.5, "muted on panel: ${p.name}")
            assertTrue(TokenMath.contrast(p.color("foreground"), panel) >= 4.5, "text on panel: ${p.name}")
        }
    }

    @Test
    fun `derived tokens follow K qml`() {
        val obsidian = TokenMath.derive(data.palettes.getValue("obsidian"))
        assertEquals(0xFFFF5464, obsidian.getValue("live"))
        assertEquals(0x12FFFFFFL, obsidian.getValue("hairline"))
        assertEquals(0xFF0C0E11, obsidian.getValue("lightInk"))
        val paper = TokenMath.derive(data.palettes.getValue("paper"))
        assertEquals(data.palettes.getValue("paper").color("foreground"), paper.getValue("light"))
    }

    @Test
    fun `settings read from disk are sanitized`() {
        val s = Settings.sanitize("neon", "Nope", "de", "Turbo", 500, 10)
        assertEquals(Settings(), s.copy(chatScale = 100, interfaceScale = 100))
        assertEquals(130, s.interfaceScale)
        assertEquals(85, s.chatScale)
        val ok = Settings.sanitize("paper", "Theme", "ru", "Low", 110, 120)
        assertEquals("paper", ok.theme)
        assertEquals(Backdrop.Theme, ok.backdrop)
        assertEquals(Language.Ru, ok.language)
        assertEquals(ResourceMode.Low, ok.resourceMode)
    }
}
