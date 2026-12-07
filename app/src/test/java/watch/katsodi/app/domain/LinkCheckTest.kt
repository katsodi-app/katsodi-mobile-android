package watch.katsodi.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LinkCheckTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `reads the shared registry answer`() {
        val check = LinkCheck.parse(json("""{
            "status":"ready","providerName":"Twitch","mediaType":"live","url":"https://www.twitch.tv/somechannel",
            "support":{"web":{"embed":true,"sync":false},"desktop":{"embed":true,"sync":true,"seek":false},
                       "android":{"embed":true,"playPause":true,"sync":true,"seek":false}},
            "limitations":["perPersonOnWebsite","livePauseOnly","somethingNew"],
            "details":{"title":"  Stream\n title ","thumbnail":"http://insecure.example/x.jpg"}
        }""")) as LinkCheck.Done
        assertEquals("mediaStatusReady", check.statusKey)
        assertEquals("mediaTypeLive", check.typeKey)
        assertEquals("Stream title", check.title)
        assertEquals("", check.cover)
        assertEquals(listOf("mediaSupportOwn", "mediaSupportPause", "mediaSupportPause"), check.clients.map { it.supportKey })
        assertTrue(check.clients.last().here)
        assertEquals(listOf("mediaLimitWebsite", "mediaLimitLive"), check.limits)
        assertTrue(check.canAdd)
        assertFalse(check.openSite)
    }

    @Test
    fun `blocked, companion and invalid answers`() {
        val blocked = LinkCheck.parse(json("""{"status":"blocked","url":"https://www.dailymotion.com/video/x8abcd"}""")) as LinkCheck.Done
        assertFalse(blocked.canAdd)
        assertTrue(blocked.openSite)
        assertEquals("mediaSupportNone", blocked.clients[2].supportKey)
        val companion = LinkCheck.parse(json("""{"status":"companion","support":{"desktop":{"companion":true,"sync":true}}}""")) as LinkCheck.Done
        assertEquals("mediaSupportCompanion", companion.clients[1].supportKey)
        assertEquals("mediaSupportNone", companion.clients[2].supportKey)
        val invalid = LinkCheck.invalid as LinkCheck.Done
        assertTrue(invalid.clients.isEmpty())
        assertFalse(invalid.canAdd)
    }

    @Test
    fun `anything unexpected is a failed check, never a player`() {
        assertEquals(LinkCheck.Network, LinkCheck.parse(null))
        assertEquals(LinkCheck.Network, LinkCheck.parse(json("""{"status":"iframe"}""")))
        val unsafe = LinkCheck.parse(json("""{"status":"unavailable","url":"javascript:alert(1)"}""")) as LinkCheck.Done
        assertEquals("", unsafe.url)
        assertFalse(unsafe.openSite)
    }

    @Test
    fun `scans describe streams and found players honestly`() {
        val stream = LinkCheck.parse(json("""{
            "status":"protected","providerName":"cdn.example.org","limitations":["encrypted"],
            "scan":{"source":"stream","stream":{"format":"hls","timing":"vod","protection":"sample-aes",
                    "renditions":3,"maxHeight":720,"durationSeconds":634,"features":["subtitles"]}}
        }""")) as LinkCheck.Done
        assertEquals("mediaStatusProtected", stream.statusKey)
        assertFalse(stream.canAdd)
        assertFalse(stream.openSite)
        assertEquals(listOf("mediaLimitEncrypted"), stream.limits)
        assertEquals("mediaScanStream", stream.factsKey)
        assertEquals(
            listOf("HLS", "mediaScanVod", "10:34", "mediaScanRenditions", "720p", "mediaScanCaptions", "SAMPLE-AES"),
            stream.facts.map { it.key ?: it.text },
        )
        val found = LinkCheck.parse(json("""{
            "status":"ready","providerName":"players.brightcove.net","limitations":["discoveredPlayer"],
            "scan":{"source":"page","players":["Brightcove"],"video":1,"embeds":["players.brightcove.net"]}
        }""")) as LinkCheck.Done
        assertEquals("mediaStatusDiscovered", found.statusKey)
        assertTrue(found.canAdd)
        assertEquals(listOf("mediaLimitDiscovered"), found.limits)
        assertEquals("players.brightcove.net", found.facts.last().value)
        // A clear HLS stream plays everywhere on the shared timeline: it may be queued.
        val clear = LinkCheck.parse(json("""{
            "status":"stream","providerName":"cdn.example.org","mediaType":"video","limitations":["livePauseOnly"]
        }""")) as LinkCheck.Done
        assertEquals("mediaStatusStream", clear.statusKey)
        assertTrue(clear.canAdd)
        assertEquals(listOf("mediaLimitLive"), clear.limits)
    }
}
