package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonObject
import watch.katsodi.app.domain.Records.int
import watch.katsodi.app.domain.Records.text

/** Validated Supabase token response (the limits of desktop Session::acceptTokens). */
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Int,
    val userId: String,
    val email: String,
    val emailConfirmed: Boolean,
) {
    override fun toString(): String = "AuthTokens(userId=$userId, expiresIn=$expiresInSeconds)"

    companion object {
        fun parse(reply: JsonObject): AuthTokens? {
            val access = reply.text("access_token", 8192, allowEmpty = false) ?: return null
            val refresh = reply.text("refresh_token", 1024, allowEmpty = false) ?: return null
            val expiresIn = reply.int("expires_in") ?: return null
            if (expiresIn <= 0) return null
            val user = reply["user"] as? JsonObject ?: return null
            val id = user.text("id", 36) ?: return null
            if (!Text.isUuid(id)) return null
            val email = user.text("email", 320) ?: ""
            val confirmed = !user.text("email_confirmed_at", 40).isNullOrEmpty()
            return AuthTokens(access, refresh, expiresIn, id.lowercase(), email, confirmed)
        }

        /** Supabase's sign-in failure: an unconfirmed address or anything else. */
        fun signInErrorKey(reply: JsonObject?): String =
            if (reply?.text("error_code", 60) == "email_not_confirmed") "signInUnconfirmed" else "signInFailed"
    }
}
