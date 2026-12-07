package watch.katsodi.app.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.data.api.TokenProvider
import watch.katsodi.app.data.api.await
import watch.katsodi.app.domain.Account
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.AuthTokens
import watch.katsodi.app.domain.Records.bool
import watch.katsodi.app.domain.Records.text
import java.io.IOException

/** The server as the shell shows it (spec §6.3). */
enum class ServerStatus { Checking, Online, Offline, Unconfigured, UpdateRequired }

sealed interface AuthState {
    data object Starting : AuthState
    data class SignedOut(val errorKey: String? = null) : AuthState
    data object Authenticating : AuthState
    data class SignedIn(val account: Account) : AuthState
}

/**
 * The account session (port of desktop Session): /meta bootstrap, Supabase
 * e-mail and password sign-in, token refresh ~60 s before expiry, sign-out.
 * The access token stays in memory; only the refresh token is stored.
 */
class Session(
    private val api: ApiClient,
    private val http: OkHttpClient,
    private val store: TokenStore,
    private val scope: CoroutineScope,
    private val appVersion: String,
    private val development: Boolean,
) : TokenProvider {
    private val _auth = MutableStateFlow<AuthState>(AuthState.Starting)
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    private val _server = MutableStateFlow(ServerStatus.Checking)
    val server: StateFlow<ServerStatus> = _server.asStateFlow()

    /** /meta features.voice; false until known. */
    private val _voiceAvailable = MutableStateFlow(false)
    val voiceAvailable: StateFlow<Boolean> = _voiceAvailable.asStateFlow()

    /** Secure storage could not be used: signing in lasts until the app closes. */
    val sessionOnly: Boolean get() = !store.available

    private var authUrl: HttpUrl? = null
    private var publishableKey: String? = null
    @Volatile private var accessToken: String? = null
    @Volatile private var expiresAt: Long = 0
    private var refreshToken: String? = null
    private var generation = 0L
    private var refreshJob: Job? = null
    private val refreshLock = Mutex()

    init {
        api.tokens = this
        scope.launch {
            api.reachable.collect { reachable ->
                if (reachable == null) return@collect
                _server.update { current ->
                    when (current) {
                        ServerStatus.Unconfigured, ServerStatus.UpdateRequired -> current
                        else -> if (reachable) ServerStatus.Online else ServerStatus.Offline
                    }
                }
            }
        }
    }

    /** Bootstrap: /meta, then a stored session if there is one. Safe to call again (Retry). */
    fun start() {
        scope.launch {
            val currentGeneration = generation
            _server.value = ServerStatus.Checking
            val meta = api.get(ApiPath.of("meta"), ApiClient.Auth.None)
            if (currentGeneration != generation) return@launch
            if (meta !is ApiResult.Ok) {
                _server.value = ServerStatus.Offline
                if (_auth.value == AuthState.Starting) _auth.value = AuthState.SignedOut()
                return@launch
            }
            val body = meta.value
            val apiVersion = (body["apiVersion"] as? JsonPrimitive)?.content?.toIntOrNull()
            val supabase = body["supabase"] as? JsonObject
            val url = supabase?.text("url", 400)?.toHttpUrlOrNull()
            val key = supabase?.text("publishableKey", 400, allowEmpty = false)
            _voiceAvailable.value = (body["features"] as? JsonObject)?.bool("voice") == true
            val minimum = body.text("minimumClientVersion", 40)
            when {
                minimum != null && isOlder(appVersion, minimum) -> {
                    _server.value = ServerStatus.UpdateRequired
                    _auth.value = AuthState.SignedOut()
                    return@launch
                }
                apiVersion != 1 || url == null || key == null || !acceptableAuthUrl(url, development) -> {
                    _server.value = ServerStatus.Unconfigured
                    _auth.value = AuthState.SignedOut()
                    return@launch
                }
            }
            authUrl = url
            publishableKey = key
            _server.value = ServerStatus.Online
            if (_auth.value is AuthState.SignedIn) return@launch
            val stored = store.read()
            if (stored == null) {
                _auth.value = AuthState.SignedOut()
                return@launch
            }
            refreshToken = stored
            refresh()
        }
    }

    fun signIn(email: String, password: String) {
        if (_auth.value == AuthState.Authenticating) return
        if (authUrl == null) {
            _auth.value = AuthState.SignedOut("signInNetwork")
            start()
            return
        }
        val address = email.trim()
        if (address.isEmpty() || address.length > 320 || password.isEmpty() || password.length > 128) {
            _auth.value = AuthState.SignedOut("signInFailed")
            return
        }
        _auth.value = AuthState.Authenticating
        val currentGeneration = ++generation
        scope.launch {
            val reply = authRequest("password", buildJsonObject {
                put("email", address)
                put("password", password)
            })
            if (currentGeneration != generation) return@launch
            when {
                reply == null -> _auth.value = AuthState.SignedOut("signInNetwork")
                reply.first != 200 -> _auth.value = AuthState.SignedOut(AuthTokens.signInErrorKey(reply.second))
                else -> {
                    val tokens = AuthTokens.parse(reply.second ?: JsonObject(emptyMap()))
                    when {
                        tokens == null -> _auth.value = AuthState.SignedOut("errorServer")
                        !tokens.emailConfirmed -> _auth.value = AuthState.SignedOut("signInUnconfirmed")
                        else -> accept(tokens)
                    }
                }
            }
        }
    }

    fun signOut() {
        val token = accessToken
        val url = authUrl
        val key = publishableKey
        clear()
        _auth.value = AuthState.SignedOut()
        if (token != null && url != null && key != null) {
            // Best effort: the local session is already gone either way.
            scope.launch {
                try {
                    val request = Request.Builder()
                        .url(url.newBuilder().encodedPath("/auth/v1/logout").build())
                        .header("apikey", key)
                        .header("Authorization", "Bearer $token")
                        .post(ByteArray(0).toRequestBody(null))
                        .build()
                    http.newCall(request).await().close()
                } catch (_: IOException) {
                }
            }
        }
    }

    /** On resume: refresh when expired. */
    fun resume() {
        if (_auth.value is AuthState.SignedIn && System.currentTimeMillis() >= expiresAt - 60_000) {
            scope.launch { refresh() }
        }
    }

    override suspend fun accessToken(): String? {
        if (_auth.value !is AuthState.SignedIn) return null
        if (System.currentTimeMillis() >= expiresAt - 30_000) refresh()
        return accessToken
    }

    override suspend fun refreshAfterRejection(): String? {
        if (!refresh()) {
            clear()
            _auth.value = AuthState.SignedOut("errorAuth")
            return null
        }
        return accessToken
    }

    /** Refreshes the access token; only one refresh runs at a time. */
    private suspend fun refresh(): Boolean = refreshLock.withLock {
        val token = refreshToken ?: return false
        if (authUrl == null) return false
        val currentGeneration = generation
        val reply = authRequest("refresh_token", buildJsonObject { put("refresh_token", token) })
        if (currentGeneration != generation) return false
        when {
            reply == null -> {
                // Offline: keep the session; try again later.
                if (_auth.value == AuthState.Starting) _auth.value = AuthState.SignedOut("signInNetwork")
                schedule(30)
                false
            }
            reply.first == 200 -> {
                val tokens = reply.second?.let { AuthTokens.parse(it) }
                if (tokens == null) {
                    clear()
                    _auth.value = AuthState.SignedOut("errorServer")
                    false
                } else {
                    accept(tokens)
                    true
                }
            }
            else -> {
                // Revoked, rotated elsewhere or expired: the stored session is over.
                clear()
                _auth.value = AuthState.SignedOut("errorAuth")
                false
            }
        }
    }

    private fun accept(tokens: AuthTokens) {
        accessToken = tokens.accessToken
        refreshToken = tokens.refreshToken
        expiresAt = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L
        // Rotation: the new refresh token replaces the old one at once.
        store.write(tokens.refreshToken)
        schedule(maxOf(10, tokens.expiresInSeconds - 60).toLong())
        val previous = (_auth.value as? AuthState.SignedIn)?.account
        val account = previous?.takeIf { it.userId == tokens.userId }
            ?: Account(tokens.userId, tokens.email, tokens.email, "", hasAvatar = false)
        _auth.value = AuthState.SignedIn(account)
        loadProfile()
    }

    /** After the profile was edited: the account's name and @username again. */
    fun reloadProfile() {
        if (_auth.value is AuthState.SignedIn) loadProfile()
    }

    private fun loadProfile() {
        val currentGeneration = generation
        scope.launch {
            val result = api.get(ApiPath.of("me"), ApiClient.Auth.Required)
            if (currentGeneration != generation || result !is ApiResult.Ok) return@launch
            val profile = result.value["profile"] as? JsonObject ?: return@launch
            _auth.update { state ->
                if (state !is AuthState.SignedIn) return@update state
                val account = state.account
                AuthState.SignedIn(
                    account.copy(
                        displayName = profile.text("displayName", 120)?.takeIf { it.isNotEmpty() } ?: account.displayName,
                        username = profile.text("username", 24) ?: account.username,
                        hasAvatar = profile.bool("hasAvatar") == true,
                    ),
                )
            }
        }
    }

    private fun schedule(seconds: Long) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(seconds * 1000)
            refresh()
        }
    }

    private fun clear() {
        generation++
        refreshJob?.cancel()
        accessToken = null
        refreshToken = null
        expiresAt = 0
        store.clear()
    }

    /** POST {supabase}/auth/v1/token?grant_type=…; null when the server was not reached. */
    private suspend fun authRequest(grant: String, body: JsonObject): Pair<Int, JsonObject?>? {
        val url = authUrl ?: return null
        val key = publishableKey ?: return null
        val request = Request.Builder()
            .url(url.newBuilder().encodedPath("/auth/v1/token").addQueryParameter("grant_type", grant).build())
            .header("apikey", key)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            val call = http.newCall(request).await()
            withContext(Dispatchers.IO) { call.use { response ->
                val source = response.body?.source()
                val text = source?.let {
                    it.request(AUTH_REPLY_LIMIT)
                    it.buffer.readUtf8(minOf(it.buffer.size, AUTH_REPLY_LIMIT))
                }
                val json = try {
                    text?.let { Json.parseToJsonElement(it) as? JsonObject }
                } catch (_: Exception) {
                    null
                }
                response.code to json
            } }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        private const val AUTH_REPLY_LIMIT = 256L * 1024

        fun acceptableAuthUrl(url: HttpUrl, development: Boolean): Boolean {
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return false
            if (url.scheme == "https") return true
            return development && url.scheme == "http" && url.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
        }

        /** "0.1.0" < "0.2"? Dotted numbers, missing parts are 0. */
        fun isOlder(version: String, minimum: String): Boolean {
            val a = version.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val b = minimum.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x < y
            }
            return false
        }
    }
}
