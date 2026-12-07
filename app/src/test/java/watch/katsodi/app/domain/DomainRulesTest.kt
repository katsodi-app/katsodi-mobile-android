package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class DeepLinkTest {
    @Test
    fun `accepted links`() {
        assertEquals(
            DeepLink(DeepLink.Route.Room, "0f8e6b77-3012-45f8-b108-7505eb32bb50"),
            DeepLink.parse("katsodi://room/0F8E6B77-3012-45F8-B108-7505EB32BB50"),
        )
        assertEquals(DeepLink.Route.Invite, DeepLink.parse("katsodi://invite/" + "a".repeat(43))?.route)
        assertEquals(DeepLink(DeepLink.Route.Profile, "alice_1"), DeepLink.parse("katsodi://profile/Alice_1/"))
        assertEquals(DeepLink(DeepLink.Route.Fandom, "anime-12"), DeepLink.parse("katsodi://fandom/anime-12"))
    }

    @Test
    fun `refused links`() {
        listOf(
            "https://katsodi.watch/room/0f8e6b77-3012-45f8-b108-7505eb32bb50",
            "katsodi://room/not-a-uuid",
            "katsodi://room/0f8e6b77-3012-45f8-b108-7505eb32bb50?x=1",
            "katsodi://room/0f8e6b77-3012-45f8-b108-7505eb32bb50#x",
            "katsodi://user@room/0f8e6b77-3012-45f8-b108-7505eb32bb50",
            "katsodi://invite/short",
            "katsodi://profile/1abc",
            "katsodi://settings/x",
            "katsodi://room/" + "a".repeat(300),
            "",
        ).forEach { assertNull(DeepLink.parse(it), it) }
        assertNull(DeepLink.parse(null))
    }
}

class RecordsTest {
    @Test
    fun `timestamps with microseconds`() {
        assertEquals(Instant.parse("2026-11-30T10:00:00.360928Z"), Records.parseTimestamp("2026-11-30T10:00:00.360928+00:00"))
        assertNotNull(Records.parseTimestamp("2026-11-30 10:00:00.360928+00"))
        assertNull(Records.parseTimestamp("yesterday"))
    }

    private val room = """
        {"id":"0f8e6b77-3012-45f8-b108-7505eb32bb50","owner_id":"1f8e6b77-3012-45f8-b108-7505eb32bb50",
         "name":"Movie night","description":"","format":"video","visibility":"public",
         "url":"https://youtu.be/dQw4w9WgXcQ","art":"orbit","fandom_id":null,
         "created_at":"2026-11-30T10:00:00.123456+00:00","closed_at":null}
    """.trimIndent()

    @Test
    fun `live counts keep only rooms with people`() {
        val id = "0f8e6b77-3012-45f8-b108-7505eb32bb50"
        val empty = id.replace("0f8e", "1f8e")
        val text = id.replace("0f8e", "2f8e")
        val json = """{"$id":3,"not-a-room":2,"$empty":0,"$text":"4"}"""
        assertEquals(mapOf(id to 3), Records.parseLive(Json.parseToJsonElement(json)))
        assertTrue(Records.parseLive(null).isEmpty())
        assertTrue(Records.parseLive(Json.parseToJsonElement("[1]")).isEmpty())
    }

    @Test
    fun `room parses strictly`() {
        val parsed = Records.parseRoom(Json.parseToJsonElement(room))!!
        assertEquals("Movie night", parsed.name)
        assertEquals("", parsed.fandomId)
        assertFalse(parsed.closed)
        assertNull(Records.parseRoom(Json.parseToJsonElement(room.replace("\"video\"", "\"game\""))))
        assertNull(Records.parseRoom(Json.parseToJsonElement(room.replace("\"Movie night\"", "\"\""))))
        assertNull(Records.parseRoom(Json.parseToJsonElement(room.replace("\"fandom_id\":null", "\"fandom_id\":5"))))
    }
}

class ApiErrorTest {
    @Test
    fun `envelope keys map to interface keys`() {
        val error = ApiError.fromEnvelope(429, "rate_limited", "native.errorRateLimit", true, "req-1")
        assertEquals("errorRateLimit", error.messageKey)
        assertTrue(error.retryable)
        assertEquals("errorServer", ApiError.fromEnvelope(500, null, "site.other", null, null).messageKey)
        assertEquals("errorServer", ApiError.fromEnvelope(500, null, "native.a-b", null, null).messageKey)
    }

    @Test
    fun `forbidden and missing rooms look identical`() {
        val denied = ApiError.fromEnvelope(403, "access_denied", "native.errorAccess", false, null)
        val missing = ApiError.fromEnvelope(404, "not_found", "native.errorNotFound", false, null)
        assertEquals(ApiError.roomMessageKey(denied), ApiError.roomMessageKey(missing))
    }
}

class AuthTokensTest {
    private fun reply(access: String = "a", refresh: String = "r", expires: Int = 3600, id: String = "0f8e6b77-3012-45f8-b108-7505eb32bb50") =
        Json.parseToJsonElement(
            """{"access_token":"$access","refresh_token":"$refresh","expires_in":$expires,
               "user":{"id":"$id","email":"a@b.c","email_confirmed_at":"2026-01-01T00:00:00Z"}}""",
        ) as JsonObject

    @Test
    fun `valid reply`() {
        val tokens = AuthTokens.parse(reply(access = "SECRET-ACCESS", refresh = "SECRET-REFRESH"))!!
        assertTrue(tokens.emailConfirmed)
        assertFalse(tokens.toString().contains("SECRET"), "tokens are never printed")
    }

    @Test
    fun `limits as desktop`() {
        assertNull(AuthTokens.parse(reply(access = "x".repeat(8193))))
        assertNull(AuthTokens.parse(reply(refresh = "x".repeat(1025))))
        assertNull(AuthTokens.parse(reply(expires = 0)))
        assertNull(AuthTokens.parse(reply(id = "nope")))
    }

    @Test
    fun `unconfirmed address`() {
        val body = Json.parseToJsonElement("""{"error_code":"email_not_confirmed"}""") as JsonObject
        assertEquals("signInUnconfirmed", AuthTokens.signInErrorKey(body))
        assertEquals("signInFailed", AuthTokens.signInErrorKey(null))
    }
}

class ServerClockTest {
    @Test
    fun `offset is the median of the last five`() {
        var device = 0L
        val clock = ServerClock { device }
        // rtt 100 ms: offset = server − (start + 50)
        listOf(1000L, 1010L, 5000L, 990L, 1005L, 1002L).forEach { offset ->
            clock.sample(serverTimeMillis = offset + 50, requestStartMillis = 0, responseMillis = 100)
        }
        assertEquals(1005L, clock.offsetMillis)
        device = 10
        assertEquals(1015L, clock.now())
    }
}

class LinksTest {
    @Test
    fun `external links`() {
        assertTrue(Links.isOpenable("https://katsodi.watch/terms"))
        assertFalse(Links.isOpenable("intent://x"))
        assertFalse(Links.isOpenable("https://user@katsodi.watch"))
        assertFalse(Links.isOpenable("https://x.y/" + "a".repeat(2050)))
        assertTrue(Links.isWikipedia("https://ru.wikipedia.org/wiki/X"))
        assertFalse(Links.isWikipedia("https://wikipedia.org.evil.com/wiki/X"))
        assertFalse(Links.isWikipedia("http://en.wikipedia.org/wiki/X"))
    }
}
