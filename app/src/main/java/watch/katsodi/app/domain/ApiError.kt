package watch.katsodi.app.domain

/**
 * A failed API call. [messageKey] is an interface string key (without the
 * server's "native." prefix); [status] is 0 when the server was not reached.
 */
data class ApiError(
    val code: String,
    val messageKey: String,
    val status: Int,
    val retryable: Boolean,
    val requestId: String? = null,
) {
    val reachedServer: Boolean get() = status > 0

    companion object {
        val Network = ApiError("network", "errorNetwork", 0, retryable = true)
        val Invalid = ApiError("invalid_request", "errorInvalid", 0, retryable = false)

        /**
         * Maps the error envelope `{ error: { code, messageKey, retryable, requestId } }`.
         * Only keys in the "native." namespace are accepted; anything else is errorServer.
         */
        fun fromEnvelope(status: Int, code: String?, messageKey: String?, retryable: Boolean?, requestId: String?): ApiError {
            val key = messageKey
                ?.takeIf { it.startsWith("native.") && it.length < 60 }
                ?.removePrefix("native.")
                ?.takeIf { it.matches(Regex("^[A-Za-z0-9]+$")) }
                ?: "errorServer"
            return ApiError(
                code = (code ?: "server_error").take(40),
                messageKey = key,
                status = status,
                retryable = retryable ?: false,
                requestId = requestId?.take(80),
            )
        }

        /** Rooms: forbidden and missing look identical. */
        fun roomMessageKey(error: ApiError): String =
            if (error.code == "access_denied" || error.code == "not_found") "roomNotFound" else error.messageKey
    }
}

/** A call's outcome. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Failed(val error: ApiError) : ApiResult<Nothing>
}
