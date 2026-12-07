package watch.katsodi.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class TextTest {
    @Test
    fun `search text folds case, accents, yo and spaces`() {
        assertEquals("ежик в тумане", Text.searchText("  Ёжик   в ТУМАНЕ "))
        assertEquals("pokemon", Text.searchText("Pokémon"))
    }

    @Test
    fun `search matches words in any order`() {
        assertTrue(Text.matchesSearch("potter harry", listOf("Harry Potter")))
        assertTrue(Text.matchesSearch("ежик", listOf("Ёжик в тумане")))
        assertFalse(Text.matchesSearch("zelda", listOf("Harry Potter")))
    }

    @Test
    fun `search matches another alphabet by sound`() {
        assertTrue(Text.matchesSearch("гарри поттер", listOf("Harry Potter")))
        assertTrue(Text.matchesSearch("блич", listOf("Bleach")))
        assertTrue(Text.matchesSearch("хоббит", listOf("The Hobbit")))
        // Keys shorter than three symbols never match by sound.
        assertFalse(Text.matchesSearch("аб", listOf("Abba Bee")))
    }

    @Test
    fun uuids() {
        assertTrue(Text.isUuid("0f8e6b77-3012-45f8-b108-7505eb32bb50"))
        assertFalse(Text.isUuid("0f8e6b77-3012-45f8-b108-7505eb32bb5"))
        assertFalse(Text.isUuid("../rooms"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://youtube.com/watch?v=abcdefghijk",
            "https://user:pass@youtube.com/watch?v=abcdefghijk",
            "https://localhost/video",
            "https://127.0.0.1/video",
            "https://example.test/video",
            "https://youtube.com:8443/watch?v=abcdefghijk",
            "https://you tube.com/x",
            "javascript:alert(1)",
            "",
        ],
    )
    fun `link check refuses`(url: String) {
        assertFalse(Text.isAcceptableSource(url))
    }

    @Test
    fun `link check accepts a public https page`() {
        assertTrue(Text.isAcceptableSource("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(Text.isAcceptableSource("https://vimeo.com:443/123"))
    }

    @ParameterizedTest
    @CsvSource(
        "https://www.youtube.com/watch?v=dQw4w9WgXcQ, dQw4w9WgXcQ",
        "https://youtu.be/dQw4w9WgXcQ, dQw4w9WgXcQ",
        "https://youtube.com/shorts/dQw4w9WgXcQ, dQw4w9WgXcQ",
        "https://m.youtube.com/live/dQw4w9WgXcQ, dQw4w9WgXcQ",
    )
    fun `youtube ids`(url: String, id: String) {
        assertEquals(id, Text.youtubeVideoId(url))
    }

    @Test
    fun `youtube refuses wrong ids and hosts`() {
        assertNull(Text.youtubeVideoId("https://www.youtube.com/watch?v=short"))
        assertNull(Text.youtubeVideoId("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
    }

    @ParameterizedTest
    @CsvSource(
        "https://www.youtube.com/watch?v=dQw4w9WgXcQ, youtube",
        "https://vimeo.com/76979871, vimeo",
        "https://vk.com/video-123_456, vk",
        "https://www.netflix.com/watch/1, service",
        "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC, spotify",
        "https://soundcloud.com/artist/track-name, soundcloud",
        "https://www.twitch.tv/somechannel, twitch",
        "https://clips.twitch.tv/SomeClipSlug, twitch",
        "https://rutube.ru/video/0123456789abcdef0123456789abcdef/, frame",
        "https://ok.ru/video/123456, frame",
        "https://kick.com/streamer, frame",
        "https://www.tiktok.com/@scout2015/video/6718335390845095173, tiktok",
        "https://www.tiktok.com/@scout2015/video/6718335390845095173?is_from_webapp=1, tiktok",
        "https://m.tiktok.com/v/6718335390845095173.html, tiktok",
        "https://www.tiktok.com/embed/v2/6718335390845095173, tiktok",
        "https://vm.tiktok.com/ZMhvqA1bC/, tiktok",
        "https://vt.tiktok.com/ZSabc123/, tiktok",
    )
    fun `sync sources`(url: String, kind: String) {
        assertEquals(kind, Text.syncSource(url))
    }

    @Test
    fun `reserved paths are not sources`() {
        assertNull(Text.syncSource("https://www.twitch.tv/directory"))
        assertNull(Text.syncSource("https://kick.com/browse"))
        assertNull(Text.syncSource("https://www.tiktok.com/@scout2015"))
        assertNull(Text.syncSource("https://www.tiktok.com/@scout2015/video/123"))
        assertNull(Text.syncSource("https://www.tiktok.com.evil.org/@a/video/6718335390845095173"))
        assertNull(Text.syncSource("http://www.tiktok.com/@a/video/6718335390845095173"))
        assertNull(Text.syncSource("https://example.com/page"))
        assertEquals("stream", Text.syncSource("https://cdn.example.org/v/master.m3u8"))
        assertEquals("stream", Text.syncSource("https://cdn.example.org/v/master.M3U8?token=a"))
        assertNull(Text.syncSource("http://cdn.example.org/v/master.m3u8"))
        assertNull(Text.syncSource("https://cdn.example.org/live/manifest.mpd"))
    }

    @Test
    fun initials() {
        assertEquals("HP", Text.initials("harry potter wizard"))
        assertEquals("K", Text.initials("  !! "))
    }

    @Test
    fun `format replaces placeholders as plain text`() {
        assertEquals("Open for 3 h", Text.format("Open for {age}", "age" to "3 h"))
        assertEquals("<b>x</b>", Text.format("{name}", "name" to "<b>x</b>"))
    }
}
