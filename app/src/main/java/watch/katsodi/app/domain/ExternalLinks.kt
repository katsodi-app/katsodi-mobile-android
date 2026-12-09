package watch.katsodi.app.domain

/** Website pages and community links (one place, as desktop Links). */
object Links {
    const val WEBSITE = "https://katsodi.watch"
    const val DISCORD = "https://discord.gg/hDpZq49wCU"
    // Paths to confirm with the owner (ANDROID_APP_SPEC.md §15).
    const val SIGN_UP = "$WEBSITE/signup"
    const val FORGOT_PASSWORD = "$WEBSITE/forgot-password"
    const val TERMS = "$WEBSITE/terms"
    const val PRIVACY = "$WEBSITE/privacy"
    const val COOKIES = "$WEBSITE/cookies"
    /** Support: the contact page. */
    const val CONTACT = "$WEBSITE/contact"
    const val SOURCE_WEB = "https://github.com/katsodi-app/katsodi-web"
    const val SOURCE_DESKTOP = "https://github.com/katsodi-app/katsodi-desktop"
    const val SOURCE_LINUX = "https://github.com/katsodi-app/katsodi-linux"
    const val SOURCE_ANDROID = "https://github.com/katsodi-app/katsodi-mobile-android"

    /** Port of Links::openExternal's check: http(s), valid, ≤ 2048 chars, no user info. */
    fun isOpenable(url: String): Boolean {
        if (url.isEmpty() || url.length > 2048) return false
        if (url.any { it.code <= 0x20 || it.code == 0x7f }) return false
        val parsed = Text.parse(url) ?: return false
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return false
        if (parsed.rawUserInfo != null) return false
        return !parsed.host.isNullOrEmpty()
    }

    /** A fandom description's source: https on *.wikipedia.org only. */
    fun isWikipedia(url: String): Boolean {
        val parsed = Text.parse(url) ?: return false
        val host = parsed.host?.lowercase() ?: return false
        return parsed.scheme == "https" && parsed.rawUserInfo == null &&
            (host == "wikipedia.org" || host.endsWith(".wikipedia.org"))
    }
}
