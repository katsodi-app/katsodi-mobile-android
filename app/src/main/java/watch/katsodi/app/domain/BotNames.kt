package watch.katsodi.app.domain

/**
 * Guest bots visit any fandom room and have one Russian display name in the
 * database; every client shows them in the reader's language from the
 * `native` strings ("botName" + the username in camel case, as the
 * website's src/lib/bot-names.ts). Fandom bots keep their own names.
 */
object BotNames {
    fun key(username: String): String =
        "botName" + username.split('_').filter(String::isNotEmpty).joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }

    /** The snapshot with guest bots named by [name] (a key's text, or null without one). */
    fun localize(snapshot: RoomSnapshot, name: (String) -> String?): RoomSnapshot {
        fun shown(username: String, fallback: String) = name(key(username)) ?: fallback
        return snapshot.copy(
            profiles = snapshot.profiles.map { if (it.bot) it.copy(displayName = shown(it.username, it.displayName)) else it },
            bots = snapshot.bots.map { it.copy(displayName = shown(it.username, it.displayName)) },
        )
    }
}
