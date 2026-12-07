package watch.katsodi.app.data.api

import java.net.URLEncoder

/**
 * A path under /api/native/v1, built from encoded segments. The client
 * refuses any other path (desktop "API path refusal").
 */
class ApiPath private constructor(val value: String) {
    override fun toString(): String = value
    override fun equals(other: Any?): Boolean = other is ApiPath && other.value == value
    override fun hashCode(): Int = value.hashCode()

    companion object {
        const val PREFIX = "/api/native/v1/"

        /** ApiPath.of("rooms", id, "join"); query values are encoded. */
        fun of(vararg segments: String, query: List<Pair<String, String>> = emptyList()): ApiPath {
            require(segments.isNotEmpty()) { "empty API path" }
            val path = segments.joinToString("/", prefix = PREFIX) { segment ->
                require(segment.isNotEmpty() && segment != "." && segment != "..") { "bad API path segment" }
                encode(segment)
            }
            val full = if (query.isEmpty()) path else path + "?" + query.joinToString("&") { (k, v) -> encode(k) + "=" + encode(v) }
            require(isValid(full)) { "refused API path" }
            return ApiPath(full)
        }

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        /** Fixed API prefix, no scheme or host, no traversal, no control characters. */
        fun isValid(path: String): Boolean {
            if (!path.startsWith(PREFIX) || path.length > 512) return false
            if (path.contains("..") || path.contains('\\') || path.contains('#')) return false
            return path.none { it.code < 0x21 || it.code == 0x7f }
        }
    }
}
