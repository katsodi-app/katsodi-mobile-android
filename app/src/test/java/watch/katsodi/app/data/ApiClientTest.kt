package watch.katsodi.app.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiOrigin
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.api.TokenProvider
import watch.katsodi.app.data.auth.Session
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.ServerClock

class ApiPathTest {
    @Test
    fun `paths are built from encoded segments`() {
        assertEquals("/api/native/v1/rooms/a%2Fb/join", ApiPath.of("rooms", "a/b", "join").value)
        assertEquals("/api/native/v1/search?q=a%20b%26c", ApiPath.of("search", query = listOf("q" to "a b&c")).value)
    }

    @Test
    fun `other paths are refused`() {
        assertThrows(IllegalArgumentException::class.java) { ApiPath.of("..", "admin") }
        assertThrows(IllegalArgumentException::class.java) { ApiPath.of("") }
        assertFalse(ApiPath.isValid("/api/other"))
        assertFalse(ApiPath.isValid("/api/native/v1/../x"))
        assertFalse(ApiPath.isValid("/api/native/v1/a#b"))
        assertFalse(ApiPath.isValid("https://evil/api/native/v1/x"))
    }

    @Test
    fun `release origin is fixed, development origins are checked`() {
        assertEquals("https://katsodi.watch/", ApiOrigin.resolve("http://10.0.2.2:8787", development = false).toString())
        assertEquals("http://10.0.2.2:8787/", ApiOrigin.resolve("http://10.0.2.2:8787", development = true).toString())
        assertNull(ApiOrigin.parse("http://user@10.0.2.2:8787"))
        assertNull(ApiOrigin.parse("http://10.0.2.2:8787/path"))
        assertNull(ApiOrigin.parse("http://10.0.2.2:8787/?q=1"))
    }

    @Test
    fun `only real connect failures mean offline`() {
        assertTrue(ApiClient.isUnreachable(java.net.ConnectException("refused")))
        assertTrue(ApiClient.isUnreachable(java.net.SocketTimeoutException("slow")))
        assertTrue(ApiClient.isUnreachable(java.io.IOException("wrapped", java.net.UnknownHostException("dns"))))
        // A keep-alive connection the server already closed is one failed request, not an outage.
        assertFalse(ApiClient.isUnreachable(java.io.IOException("unexpected end of stream")))
    }

    @Test
    fun `client versions`() {
        assertTrue(Session.isOlder("0.1.0", "0.2"))
        assertFalse(Session.isOlder("1.0.0", "1.0"))
        assertFalse(Session.isOlder("1.10.0", "1.9.9"))
    }
}

class ApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ApiClient

    @BeforeEach
    fun start() {
        server = MockWebServer().apply { start() }
        client = ApiClient(server.url("/"), ApiClient.httpClient(), "Katsodi-Android/test (0)", ServerClock())
    }

    @AfterEach
    fun stop() {
        server.shutdown()
    }

    @Test
    fun `ok answers and headers`() = runTest {
        server.enqueue(MockResponse().setBody("""{"rooms":[]}""").addHeader("X-Request-Id", "req-7"))
        val result = client.get(ApiPath.of("rooms"))
        assertTrue(result is ApiResult.Ok)
        assertEquals("req-7", client.lastRequestId)
        val request = server.takeRequest()
        assertEquals("/api/native/v1/rooms", request.path)
        assertEquals("application/json", request.getHeader("Accept"))
        assertNull(request.getHeader("Authorization"))
        assertEquals(true, client.reachable.value)
    }

    @Test
    fun `redirects are never followed`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/elsewhere")).setBody("{}"))
        val result = client.get(ApiPath.of("meta"), ApiClient.Auth.None)
        assertTrue(result is ApiResult.Failed)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `error envelope`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(409)
                .setBody("""{"error":{"code":"queue_full","messageKey":"native.errorQueueFull","retryable":false,"requestId":"r"}}"""),
        )
        val result = client.post(ApiPath.of("rooms", "x", "queue")) as ApiResult.Failed
        // Without a session a write is refused before it is sent.
        assertEquals("errorAuth", result.error.messageKey)
        assertEquals(0, server.requestCount)

        client.tokens = object : TokenProvider {
            override suspend fun accessToken() = "token"
            override suspend fun refreshAfterRejection(): String? = null
        }
        val sent = client.post(ApiPath.of("rooms", "x", "queue")) as ApiResult.Failed
        assertEquals("errorQueueFull", sent.error.messageKey)
        assertEquals("Bearer token", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `401 refreshes once`() = runTest {
        var refreshed = 0
        client.tokens = object : TokenProvider {
            override suspend fun accessToken() = "old"
            override suspend fun refreshAfterRejection(): String {
                refreshed++
                return "new"
            }
        }
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":"auth_required","messageKey":"native.errorAuth"}}"""))
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(client.get(ApiPath.of("me"), ApiClient.Auth.Required) is ApiResult.Ok)
        assertEquals(1, refreshed)
        server.takeRequest()
        assertEquals("Bearer new", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `responses over 4 MiB are refused`() = runTest {
        val big = Buffer().writeUtf8("{\"x\":\"").writeUtf8("a".repeat(4 * 1024 * 1024 + 10)).writeUtf8("\"}")
        server.enqueue(MockResponse().setBody(big))
        val result = client.get(ApiPath.of("rooms"))
        assertTrue(result is ApiResult.Failed)
    }

    @Test
    fun `no answer is a network error`() = runTest {
        server.shutdown()
        val result = client.get(ApiPath.of("meta"), ApiClient.Auth.None)
        // Reads are retried 1 s, 3 s, 9 s (virtual time in runTest).
        assertEquals("errorNetwork", (result as ApiResult.Failed).error.messageKey)
        assertEquals(false, client.reachable.value)
    }
}
