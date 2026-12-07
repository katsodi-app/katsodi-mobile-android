package watch.katsodi.app.data.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The one API origin of a build. */
object ApiOrigin {
    const val RELEASE = "https://katsodi.watch"

    /**
     * Release builds use exactly [RELEASE]. A development build accepts an
     * http(s) origin with no user info, no path other than "/", no query.
     */
    fun resolve(configured: String, development: Boolean): HttpUrl {
        if (!development) return RELEASE.toHttpUrlOrNull()!!
        return parse(configured) ?: RELEASE.toHttpUrlOrNull()!!
    }

    fun parse(value: String): HttpUrl? {
        val url = value.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.encodedPath != "/" || url.query != null || url.fragment != null) return null
        return url
    }
}
