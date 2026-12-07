package watch.katsodi.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import watch.katsodi.app.domain.ApiError
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.Records
import watch.katsodi.app.domain.ServerClock
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Gives the client an access token; the session implements it. */
interface TokenProvider {
    /** The current access token, refreshed first when it is about to expire; null when signed out. */
    suspend fun accessToken(): String?

    /** Called once after a 401: refresh and return the new token, or null (then the session signs out). */
    suspend fun refreshAfterRejection(): String?
}

/**
 * The HTTP client of the native API (rules of desktop ApiClient and spec §4.1):
 * one origin, redirects never followed, 15 s timeout, 4 MiB response limit,
 * the error envelope mapped to interface keys, reads retried with backoff.
 */
class ApiClient(
    private val origin: HttpUrl,
    private val http: OkHttpClient,
    private val userAgent: String,
    private val clock: ServerClock,
) {
    var tokens: TokenProvider? = null

    private val _reachable = MutableStateFlow<Boolean?>(null)

    /** null until the first answer; then whether the server answered the last request. */
    val reachable: StateFlow<Boolean?> = _reachable.asStateFlow()

    /** The last X-Request-Id, for "Copy details" on error states. Memory only. */
    @Volatile
    var lastRequestId: String? = null
        private set

    enum class Auth { None, Optional, Required }

    suspend fun get(path: ApiPath, auth: Auth = Auth.Optional): ApiResult<JsonObject> {
        var attempt = 0
        while (true) {
            val result = send("GET", path, null, auth)
            if (result !is ApiResult.Failed || !result.error.retryable || attempt >= RETRY_DELAYS.size) return result
            delay(RETRY_DELAYS[attempt++])
        }
    }

    /**
     * Writes are never retried automatically: the user decides. They need a
     * session; a read-only POST (recommendations) may pass Auth.Optional.
     */
    suspend fun post(path: ApiPath, body: JsonObject = JsonObject(emptyMap()), auth: Auth = Auth.Required): ApiResult<JsonObject> =
        send("POST", path, body.toString().toRequestBody(JSON), auth)

    suspend fun postBytes(path: ApiPath, bytes: ByteArray, contentType: String): ApiResult<JsonObject> =
        send("POST", path, bytes.toRequestBody(contentType.toMediaType()), Auth.Required)

    suspend fun delete(path: ApiPath): ApiResult<JsonObject> = send("DELETE", path, null, Auth.Required)

    /** Image bytes (chat pictures, profile media), with the bearer token. Never cached on disk. */
    suspend fun getBytes(path: ApiPath): ApiResult<ByteArray> {
        if (!ApiPath.isValid(path.value)) return ApiResult.Failed(ApiError.Invalid)
        val token = tokens?.accessToken()
            ?: return ApiResult.Failed(ApiError("auth_required", "errorAuth", 401, retryable = false))
        val request = Request.Builder()
            .url(origin.newBuilder().encodedPath(path.value).build())
            .header("User-Agent", userAgent)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val response = try {
            http.newCall(request).await()
        } catch (_: IOException) {
            return ApiResult.Failed(ApiError.Network)
        }
        // Bodies are read off the main thread; a dropped connection mid-body is a network error.
        return try {
            withContext(Dispatchers.IO) { readBytes(response) }
        } catch (_: IOException) {
            ApiResult.Failed(ApiError.Network)
        }
    }

    private fun readBytes(response: Response): ApiResult<ByteArray> {
        return response.use {
            lastRequestId = it.header("X-Request-Id")?.take(80)
            if (it.code !in 200..299) {
                val code = if (it.code == 404) "not_found" else "server_error"
                return@use ApiResult.Failed(ApiError(code, if (it.code == 404) "errorNotFound" else "errorServer", it.code, it.code >= 500))
            }
            val source = it.body?.source() ?: return@use ApiResult.Failed(ApiError.Invalid)
            val buffer = Buffer()
            while (buffer.size <= MAX_RESPONSE_BYTES) {
                if (source.read(buffer, 64 * 1024) == -1L) return@use ApiResult.Ok(buffer.readByteArray())
            }
            ApiResult.Failed(ApiError("invalid_response", "errorServer", it.code, retryable = false))
        }
    }

    private suspend fun send(method: String, path: ApiPath, body: RequestBody?, auth: Auth): ApiResult<JsonObject> {
        if (!ApiPath.isValid(path.value)) return ApiResult.Failed(ApiError.Invalid)
        val provider = tokens
        var token = if (auth != Auth.None) provider?.accessToken() else null
        if (auth == Auth.Required && token == null) {
            return ApiResult.Failed(ApiError("auth_required", "errorAuth", 401, retryable = false))
        }
        var result = execute(method, path, body, token)
        if (result is ApiResult.Failed && result.error.status == 401 && token != null && provider != null &&
            result.error.code in setOf("auth_required", "auth_malformed")
        ) {
            // The server refused before acting, so one retry with a fresh token is safe.
            token = provider.refreshAfterRejection()
            result = if (token != null) {
                execute(method, path, body, token)
            } else {
                ApiResult.Failed(ApiError("auth_required", "errorAuth", 401, retryable = false))
            }
        }
        return result
    }

    private suspend fun execute(method: String, path: ApiPath, body: RequestBody?, token: String?): ApiResult<JsonObject> {
        val query = path.value.indexOf('?')
        val url = origin.newBuilder()
            .encodedPath(if (query < 0) path.value else path.value.substring(0, query))
            .encodedQuery(if (query < 0) null else path.value.substring(query + 1))
            .build()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
        if (token != null) builder.header("Authorization", "Bearer $token")
        when (method) {
            "POST" -> builder.post(body ?: ByteArray(0).toRequestBody(JSON))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        val started = System.currentTimeMillis()
        val response = try {
            http.newCall(builder.build()).await()
        } catch (e: IOException) {
            // Only a failure to reach the server marks it offline; a dropped keep-alive
            // connection is one failed request (reads are retried by get()).
            if (isUnreachable(e)) _reachable.value = false
            return ApiResult.Failed(ApiError.Network)
        }
        _reachable.value = true
        return withContext(Dispatchers.IO) { response.use { parse(it, started) } }
    }

    private fun parse(response: Response, started: Long): ApiResult<JsonObject> {
        val requestId = response.header("X-Request-Id")?.take(80)
        lastRequestId = requestId
        val status = response.code
        val text = try {
            readLimited(response)
        } catch (_: IOException) {
            null
        }
        val json = text?.let {
            try {
                JSON_PARSER.parseToJsonElement(it) as? JsonObject
            } catch (_: Exception) {
                null
            }
        }
        if (json == null) {
            return ApiResult.Failed(ApiError("invalid_response", "errorServer", status, retryable = status >= 500, requestId))
        }
        (json["serverTime"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.let { Records.parseTimestamp(it) }
            ?.let { clock.sample(it.toEpochMilli(), started, System.currentTimeMillis()) }
        if (status in 200..299) return ApiResult.Ok(json)
        val envelope = json["error"] as? JsonObject
        return ApiResult.Failed(
            ApiError.fromEnvelope(
                status = status,
                code = (envelope?.get("code") as? JsonPrimitive)?.content,
                messageKey = (envelope?.get("messageKey") as? JsonPrimitive)?.content,
                retryable = (envelope?.get("retryable") as? JsonPrimitive)?.booleanOrNull,
                requestId = requestId,
            ),
        )
    }

    /** Reads at most [MAX_RESPONSE_BYTES]; a longer body is refused. */
    private fun readLimited(response: Response): String? {
        val source = response.body?.source() ?: return null
        val buffer = Buffer()
        while (buffer.size <= MAX_RESPONSE_BYTES) {
            if (source.read(buffer, 64 * 1024) == -1L) return buffer.readUtf8()
        }
        return null
    }

    companion object {
        const val TIMEOUT_SECONDS = 15L
        const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
        val RETRY_DELAYS = longArrayOf(1_000, 3_000, 9_000)
        private val JSON = "application/json".toMediaType()
        private val JSON_PARSER = Json { ignoreUnknownKeys = true }

        /** The shared HTTP stack: no redirects (the bearer token must not leave the origin). */
        fun httpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // Writes must never be resent silently, so no automatic retry; instead idle
            // connections are dropped before servers close them (Node: 5 s).
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(5, 4, TimeUnit.SECONDS))
            .build()

        /** The server could not be reached at all (not a stale or reset connection). */
        fun isUnreachable(e: IOException): Boolean =
            e is java.net.ConnectException || e is java.net.UnknownHostException ||
                e is java.net.NoRouteToHostException || e is java.net.SocketTimeoutException ||
                e is javax.net.ssl.SSLException || e.cause?.let { it is IOException && isUnreachable(it) } == true
    }
}

/** Runs an OkHttp call, cancelling it with the coroutine. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response)
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) continuation.resumeWith(Result.failure(e))
        }
    })
}
