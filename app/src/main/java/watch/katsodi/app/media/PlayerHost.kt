package watch.katsodi.app.media

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import watch.katsodi.app.BuildConfig
import watch.katsodi.app.domain.Links
import watch.katsodi.app.domain.PlayerState
import watch.katsodi.app.ui.openExternal

/** What the player is doing, for the stage's messages (spec §8.3). */
enum class PlayerStatus { Off, Starting, Loading, Ready, Failed, Blocked, Crashed, Unavailable }

/**
 * The one provider player of the app: a WebView on the API origin's player
 * page (GET /api/native/v1/player), the same page the desktop helper opens.
 * It is driven only through the page's window.katsodi surface with
 * evaluateJavascript (load, play, pause, seek, volume, unload, poll): the
 * page gets no JavaScript interface into the app.
 */
class PlayerHost(private val appContext: Context, private val origin: String) {
    private val playerUrl = origin.trimEnd('/') + "/api/native/v1/player"
    private val main = Handler(Looper.getMainLooper())
    private val context = MutableContextWrapper(appContext)
    private var webView: WebView? = null
    private var pageReady = false
    private val pending = ArrayList<() -> Unit>()
    private var generation = 0L
    private var loadedKey: String? = null
    private var polling = false
    private var polls = 0L
    private var last: Triple<String, String, Boolean>? = null
    /** Where the player is shown now (re-used when a new WebView replaces a crashed one). */
    private var holder: ViewGroup? = null

    private val _state = MutableStateFlow<PlayerState?>(null)
    val state: StateFlow<PlayerState?> = _state.asStateFlow()

    private val _status = MutableStateFlow(PlayerStatus.Off)
    val status: StateFlow<PlayerStatus> = _status.asStateFlow()

    /** The provider asked for full screen (its own button). */
    // The player's volume (0..100), kept for every source: applied when each one is ready.
    private val _level = MutableStateFlow(100)
    val level: StateFlow<Int> = _level.asStateFlow()
    private var levelGeneration = -1L

    private val _fullscreenRequest = MutableStateFlow(false)
    val fullscreenRequest: StateFlow<Boolean> = _fullscreenRequest.asStateFlow()

    fun consumeFullscreenRequest() {
        _fullscreenRequest.value = false
    }

    /** The current generation: answers about an earlier source are dropped. */
    val currentGeneration: Long get() = generation

    /** Shows the player inside [parent] (the stage, the mini player, a 1×1 holder for music). */
    /** When the player last moved between holders (moving can pause a video). */
    @Volatile var movedAt = 0L
        private set

    fun movedRecently(): Boolean = System.currentTimeMillis() - movedAt < MOVE_GRACE_MILLIS

    fun attach(parent: ViewGroup, activityContext: Context) {
        context.baseContext = activityContext
        movedAt = System.currentTimeMillis()
        holder = parent
        val view = ensure() ?: return
        if (view.parent === parent) return
        (view.parent as? ViewGroup)?.removeView(view)
        parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun detach(parent: ViewGroup) {
        movedAt = System.currentTimeMillis()
        if (holder === parent) holder = null
        webView?.let { if (it.parent === parent) parent.removeView(it) }
        context.baseContext = appContext
    }

    /** Loads a source (kind: youtube, vimeo, soundcloud, spotify, embed, vk, twitch, frame). */
    fun load(kind: String, source: String, controls: Boolean) {
        require(kind in KINDS) { "kind $kind" }
        val key = "$kind|$source|$controls"
        if (key == loadedKey && _status.value != PlayerStatus.Failed && _status.value != PlayerStatus.Crashed) return
        loadedKey = key
        generation++
        val asked = generation
        _state.value = null
        _status.value = PlayerStatus.Loading
        last = Triple(kind, source, controls)
        whenReady {
            if (asked == generation) eval("window.katsodi.load($asked, ${js(kind)}, ${js(source)}, $controls)")
        }
    }

    fun play() = whenReady { eval("window.katsodi.play()") }
    fun pause() = whenReady { eval("window.katsodi.pause()") }
    fun seek(seconds: Double) {
        if (seconds.isFinite() && seconds in 0.0..172_800.0) whenReady { eval("window.katsodi.seek($seconds)") }
    }
    fun volume(percent: Int) {
        _level.value = percent.coerceIn(0, 100)
        whenReady { eval("window.katsodi.volume(${_level.value})") }
    }
    /** A gentle catch-up speed for the room's sync (older player pages have no rate()). */
    fun rate(value: Double) {
        if (value.isFinite() && value in 0.85..1.15) whenReady { eval("window.katsodi.rate && window.katsodi.rate($value)") }
    }

    /** Stops whatever plays; the WebView stays for the next source. */
    fun unload() {
        loadedKey = null
        generation++
        _state.value = null
        _status.value = PlayerStatus.Off
        if (pageReady) eval("window.katsodi.unload()")
        pending.clear()
    }

    /** Frees the WebView (room exit, sign-out, 20 s unused). Cookies and storage of the players are cleared. */
    fun destroy() {
        unload()
        polling = false
        webView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        webView = null
        pageReady = false
        CookieManager.getInstance().removeAllCookies(null)
        android.webkit.WebStorage.getInstance().deleteAllData()
    }

    /** Runs [block] once the player page is ready. */
    private fun whenReady(block: () -> Unit) {
        if (ensure() == null) return
        if (pageReady) block() else pending.add(block)
    }

    private fun eval(script: String) {
        webView?.evaluateJavascript("(function(){try{if(window.katsodi){$script}}catch(e){}})()", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensure(): WebView? {
        webView?.let { return it }
        val view = try {
            WebView(context)
        } catch (_: Exception) {
            // WebView disabled or missing: the source opens in the browser instead.
            _status.value = PlayerStatus.Unavailable
            return null
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        view.setBackgroundColor(android.graphics.Color.BLACK)
        view.settings.apply {
            javaScriptEnabled = true
            // The host's play must start everyone.
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }
        // The VK player needs third-party cookies (desktop note 2026-11-20); for this WebView only.
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.setDownloadListener { _, _, _, _, _ -> /* downloads are blocked */ }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                // Only the player page may be the top document; anything else opens in the browser.
                if (request.url.toString() == playerUrl) return false
                if (request.hasGesture()) openExternal(appContext, request.url.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageReady = false
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (url != playerUrl) return
                pageReady = true
                if (_status.value == PlayerStatus.Starting) _status.value = PlayerStatus.Off
                val queued = pending.toList()
                pending.clear()
                queued.forEach { it() }
                startPolling()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // The renderer crashed or was killed: drop this WebView; Retry makes a new one.
                if (webView === view) {
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                    webView = null
                    pageReady = false
                    polling = false
                    loadedKey = null
                    _status.value = PlayerStatus.Crashed
                }
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false
                // Every new window is cancelled; its https address opens in the browser.
                val catcher = WebView(appContext)
                catcher.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        val url = r.url.toString()
                        if (url.startsWith("https://") && Links.isOpenable(url)) openExternal(appContext, url)
                        v.destroy()
                        return true
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = catcher
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                // The provider's own full-screen button: the app's full screen instead.
                _fullscreenRequest.value = true
                callback.onCustomViewHidden()
            }
        }
        webView = view
        _status.value = PlayerStatus.Starting
        view.loadUrl(playerUrl)
        holder?.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return view
    }

    private fun startPolling() {
        if (polling) return
        polling = true
        val tick = object : Runnable {
            override fun run() {
                val view = webView
                if (!polling || view == null) return
                view.evaluateJavascript("window.katsodi ? window.katsodi.poll() : null") { raw -> handle(raw) }
                main.postDelayed(this, POLL_MILLIS)
            }
        }
        main.post(tick)
    }

    private fun handle(raw: String?) {
        if (raw == null || raw == "null" || raw.length > MAX_POLL) return
        val obj = try {
            // poll() returns a JSON string; evaluateJavascript wraps it as a JSON string literal.
            val text = (Json.parseToJsonElement(raw) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
            Json.parseToJsonElement(text) as? JsonObject ?: return
        } catch (_: Exception) {
            return
        }
        val gen = (obj["generation"] as? JsonPrimitive)?.longOrNull ?: return
        if (gen != generation || loadedKey == null) return
        val error = (obj["error"] as? JsonPrimitive)?.content.orEmpty().take(40)
        val state = PlayerState(
            generation = gen,
            ready = (obj["ready"] as? JsonPrimitive)?.booleanOrNull == true,
            playing = (obj["playing"] as? JsonPrimitive)?.booleanOrNull == true,
            position = (obj["position"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            duration = (obj["duration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            error = error,
            events = (obj["events"] as? JsonArray).orEmpty().take(20).mapNotNull { (it as? JsonPrimitive)?.content?.take(20) },
            seq = ++polls,
        )
        if (state.ready && levelGeneration != gen) {
            levelGeneration = gen
            if (_level.value != 100) eval("window.katsodi.volume(${_level.value})")
        }
        _status.value = when {
            error == "embed_blocked" -> PlayerStatus.Blocked
            error.isNotEmpty() -> PlayerStatus.Failed
            state.ready -> PlayerStatus.Ready
            else -> PlayerStatus.Loading
        }
        _state.value = state
    }

    /** Retry after a failure, a crash or a load that hangs. */
    fun retry() {
        // The player page itself never came up: load it again (queued loads run once it is ready).
        if (!pageReady) webView?.loadUrl(playerUrl)
        val (kind, source, controls) = last ?: return
        loadedKey = null
        load(kind, source, controls)
    }

    companion object {
        val KINDS = setOf("youtube", "vimeo", "soundcloud", "spotify", "embed", "vk", "twitch", "frame", "page", "stream", "tiktok")
        const val POLL_MILLIS = 500L
        const val MAX_POLL = 16 * 1024
        const val MOVE_GRACE_MILLIS = 3_000L

        /** A JavaScript string literal: JSON escaping, so nothing in [value] can end the string. */
        fun js(value: String): String = JsonPrimitive(value).toString()
    }
}
