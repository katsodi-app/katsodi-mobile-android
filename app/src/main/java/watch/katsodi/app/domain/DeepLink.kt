package watch.katsodi.app.domain

/** A validated katsodi:// link (port of desktop/src/domain/DeepLink.cpp). */
data class DeepLink(val route: Route, val id: String) {
    enum class Route { Room, Invite, Profile, Fandom }

    companion object {
        private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val invite = Regex("^[A-Za-z0-9_-]{43}$")
        private val username = Regex("^[a-z][a-z0-9_]{2,23}$")
        private val fandom = Regex("^[a-z]+-\\d{1,3}$")

        /** katsodi://room/<uuid>, invite/<43 chars>, profile/<username>, fandom/<id>; anything else is null. */
        fun parse(text: String?): DeepLink? {
            if (text == null || text.length > 300) return null
            val url = Text.parse(text.trim()) ?: return null
            if (url.scheme?.lowercase() != "katsodi" || url.rawUserInfo != null ||
                url.rawQuery != null || url.rawFragment != null
            ) return null
            // katsodi://room/<id>: the route is the "host", the id the one path segment.
            val route = url.host?.lowercase() ?: return null
            var id = url.path ?: return null
            if (id.startsWith('/')) id = id.drop(1)
            if (id.endsWith('/')) id = id.dropLast(1)
            return when {
                route == "room" && uuid.matches(id) -> DeepLink(Route.Room, id.lowercase())
                route == "invite" && invite.matches(id) -> DeepLink(Route.Invite, id)
                route == "profile" && username.matches(id.lowercase()) -> DeepLink(Route.Profile, id.lowercase())
                route == "fandom" && fandom.matches(id) -> DeepLink(Route.Fandom, id)
                else -> null
            }
        }
    }
}
