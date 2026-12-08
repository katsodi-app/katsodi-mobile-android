package watch.katsodi.app.data.bundled

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import watch.katsodi.app.domain.Links

/** Interface language, as on the website: its code, flag and own name. */
enum class Language(val code: String, val flag: String, val nativeName: String) {
    En("en", "🇺🇸", "English"),
    Ru("ru", "🇷🇺", "Русский"),
    Pl("pl", "🇵🇱", "Polski"),
    ;

    companion object {
        /** The language for a system language code; English for any other. */
        fun forSystem(code: String?): Language = entries.firstOrNull { it.code == code } ?: En
    }
}

/** The website's `native` strings (assets/generated/strings.json). */
class StringTable(private val tables: Map<Language, Map<String, String>>) {
    fun get(language: Language, key: String): String =
        tables[language]?.get(key) ?: tables[Language.En]?.get(key) ?: key

    fun has(key: String): Boolean = Language.entries.all { tables[it]?.containsKey(key) == true }

    fun keys(language: Language): Set<String> = tables[language]?.keys.orEmpty()
}

/** One palette of src/app/signal.css, resolved (assets/generated/palettes.json). */
data class Palette(val name: String, val dark: Boolean, val colors: Map<String, Long>) {
    /** ARGB; throws for a token the export does not contain (a programming error). */
    fun color(token: String): Long = colors[token] ?: error("palette $name has no $token")
}

data class FandomAbout(val summary: String, val source: String)

data class Fandom(
    val id: String,
    val name: String,
    val category: String,
    /** The poster under assets/fandoms, or null. */
    val posterFile: String?,
    val posterWidth: Int,
    val posterHeight: Int,
    val about: Map<Language, FandomAbout>,
) {
    fun aboutIn(language: Language): FandomAbout? = about[language] ?: about[Language.En]
}

/** Everything the app shows before any network answer. */
class BundledData(val strings: StringTable, val palettes: Map<String, Palette>, val fandoms: List<Fandom>) {
    private val byId = fandoms.associateBy { it.id }

    fun fandom(id: String): Fandom? = byId[id]

    companion object {
        val PALETTES = listOf("obsidian", "ember", "aurora", "violet", "paper")
        val CATEGORIES = listOf("cinema", "anime", "games", "books", "music", "sport")
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(stringsJson: String, palettesJson: String, fandomsJson: String): BundledData =
            BundledData(parseStrings(stringsJson), parsePalettes(palettesJson), parseFandoms(fandomsJson))

        fun parseStrings(text: String): StringTable {
            val root = json.parseToJsonElement(text).jsonObject
            val tables = Language.entries.associateWith { language ->
                root.getValue(language.code).jsonObject.mapValues { it.value.jsonPrimitive.content }
            }
            return StringTable(tables)
        }

        fun parsePalettes(text: String): Map<String, Palette> {
            val root = json.parseToJsonElement(text).jsonObject
            return PALETTES.associateWith { name ->
                val entry = root.getValue(name).jsonObject
                val dark = entry.getValue("scheme").jsonPrimitive.content == "dark"
                val colors = entry.getValue("colors").jsonObject.mapValues { parseColor(it.value.jsonPrimitive.content) }
                Palette(name, dark, colors)
            }
        }

        /**
         * "#rrggbb" → opaque ARGB; "#aarrggbb" (Qt order, as the export writes it) → ARGB
         * unchanged, which is also Android's Color(0xAARRGGBB) order.
         */
        fun parseColor(value: String): Long {
            require(value.startsWith('#')) { "not a colour: $value" }
            val hex = value.drop(1)
            return when (hex.length) {
                6 -> 0xFF000000L or hex.toLong(16)
                8 -> hex.toLong(16)
                else -> throw IllegalArgumentException("not a colour: $value")
            }
        }

        fun parseFandoms(text: String): List<Fandom> =
            json.parseToJsonElement(text).jsonArray.map { element ->
                val obj = element.jsonObject
                val art = obj["art"] as? JsonObject
                val about = buildMap {
                    val aboutObj = obj["about"] as? JsonObject
                    for (language in Language.entries) {
                        val entry = aboutObj?.get(language.code) as? JsonObject ?: continue
                        val summary = (entry["summary"] as? JsonPrimitive)?.content?.trim().orEmpty()
                        val source = (entry["source"] as? JsonPrimitive)?.content.orEmpty()
                        if (summary.isNotEmpty() && Links.isWikipedia(source)) put(language, FandomAbout(summary, source))
                    }
                }
                Fandom(
                    id = obj.getValue("id").jsonPrimitive.content,
                    name = obj.getValue("name").jsonPrimitive.content,
                    category = obj.getValue("category").jsonPrimitive.content,
                    posterFile = (art?.get("file") as? JsonPrimitive)?.content,
                    posterWidth = (art?.get("width") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                    posterHeight = (art?.get("height") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                    about = about,
                )
            }
    }
}
