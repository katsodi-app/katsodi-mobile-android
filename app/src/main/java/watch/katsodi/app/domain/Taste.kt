package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Rooms and fandoms opened on this device, for "For you" (the website's
 * katsodi_taste cookie, src/lib/taste.ts, in the same shape). Kept only
 * while the person allows personalization in Settings; sent with
 * POST /recommendations and never stored on the server. Counts halve every
 * 14 days; the record stays small.
 */
data class Taste(
    val day: LocalDate,
    val fandoms: Map<String, Double> = emptyMap(),
    val sites: Map<String, Double> = emptyMap(),
    val formats: Map<String, Double> = emptyMap(),
    /** Room id to visits and the last day. */
    val rooms: Map<String, Pair<Double, LocalDate>> = emptyMap(),
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("v", 1)
        put("d", day.toString())
        put("f", counts(fandoms))
        put("s", counts(sites))
        put("o", counts(formats))
        put(
            "r",
            buildJsonObject {
                rooms.forEach { (id, v) ->
                    put(id, buildJsonArray { add(JsonPrimitive(v.first)); add(JsonPrimitive(v.second.toString())) })
                }
            },
        )
    }

    /**
     * One more visit: a room counts once a day, a fandom page half as much.
     * Everything decays to [today] first.
     */
    fun add(
        today: LocalDate,
        roomId: String? = null,
        fandomId: String? = null,
        url: String? = null,
        format: String? = null,
    ): Taste {
        val days = ChronoUnit.DAYS.between(day, today).coerceAtLeast(0)
        val k = 0.5.pow(days / HALF_LIFE_DAYS)
        val f = fandoms.mapValues { round(it.value * k) }.toMutableMap()
        val s = sites.mapValues { round(it.value * k) }.toMutableMap()
        val o = formats.mapValues { round(it.value * k) }.toMutableMap()
        val r = rooms.mapValues { round(it.value.first * k) to it.value.second }.toMutableMap()
        if (roomId != null && ID.matches(roomId)) {
            if (r[roomId]?.second == today) return copy(day = today, fandoms = f, sites = s, formats = o, rooms = r)
            r[roomId] = round((r[roomId]?.first ?: 0.0) + 1) to today
        }
        val weight = if (roomId != null) 1.0 else PAGE_WEIGHT
        fun bump(map: MutableMap<String, Double>, key: String?) {
            if (key != null && ID.matches(key)) map[key] = round((map[key] ?: 0.0) + weight)
        }
        bump(f, fandomId?.takeIf { it.isNotEmpty() })
        bump(s, url?.let(::siteOf))
        if (roomId != null) bump(o, format)
        return Taste(
            day = today,
            fandoms = top(f, LIMIT_FANDOMS),
            sites = top(s, LIMIT_SITES),
            formats = top(o, 2),
            rooms = r.filterValues { it.first >= MIN }.entries
                .sortedByDescending { it.value.first }.take(LIMIT_ROOMS).associate { it.key to it.value },
        )
    }

    companion object {
        private const val HALF_LIFE_DAYS = 14.0
        /** A fandom page counts half as much as a room. */
        private const val PAGE_WEIGHT = 0.5
        /** Counts keep two decimals. */
        private const val CENTS = 100.0
        private const val MIN = 0.05
        private const val LIMIT_FANDOMS = 12
        private const val LIMIT_SITES = 8
        private const val LIMIT_ROOMS = 24
        private val ID = Regex("^[A-Za-z0-9._:-]{1,64}$")
        private val SITE = Regex("^https?://(?:www\\.|m\\.)?([^/:?#]+)", RegexOption.IGNORE_CASE)

        /** The site behind a link without "www." or "m.", as on the server. */
        fun siteOf(url: String): String? = SITE.find(url)?.groupValues?.get(1)?.lowercase()

        /** Reads a stored record; anything malformed starts over. */
        fun parse(text: String?): Taste? = runCatching {
            val obj = Json.parseToJsonElement(text ?: return null) as JsonObject
            if ((obj["v"] as? JsonPrimitive)?.content != "1") return null
            Taste(
                day = LocalDate.parse((obj["d"] as JsonPrimitive).content),
                fandoms = readCounts(obj["f"]),
                sites = readCounts(obj["s"]),
                formats = readCounts(obj["o"]),
                rooms = (obj["r"] as? JsonObject).orEmpty().mapNotNull { (id, v) ->
                    val a = v as? JsonArray ?: return@mapNotNull null
                    val n = (a.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                    val d = (a.getOrNull(1) as? JsonPrimitive)?.content?.let(LocalDate::parse) ?: return@mapNotNull null
                    id to (n to d)
                }.toMap(),
            )
        }.getOrNull()

        private fun readCounts(element: kotlinx.serialization.json.JsonElement?): Map<String, Double> =
            (element as? JsonObject).orEmpty().mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 }?.let { k to it }
            }.toMap()

        private fun counts(map: Map<String, Double>) = buildJsonObject { map.forEach { (k, v) -> put(k, v) } }

        private fun round(v: Double) = (v * CENTS).roundToLong() / CENTS

        private fun top(map: Map<String, Double>, limit: Int) =
            map.filterValues { it >= MIN }.entries.sortedByDescending { it.value }.take(limit).associate { it.key to it.value }
    }
}
