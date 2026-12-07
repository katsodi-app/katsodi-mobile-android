package watch.katsodi.app.domain

/**
 * The chat list (port of desktop ChatModel): snapshot deltas are applied as
 * inserts at the end and removals by id, never a reset; pending lines show
 * a message at once and disappear when its echo arrives.
 */
class ChatLog {
    /** A message being sent: shown dimmed until the server's copy arrives. */
    data class Pending(val localId: Long, val body: String, val sentAtMillis: Long)

    var messages: List<Message> = emptyList()
        private set
    var pending: List<Pending> = emptyList()
        private set

    private var nextLocal = 1L

    /** The id to ask `?after=` with: the newest message, if any. */
    val lastId: String? get() = messages.lastOrNull()?.id

    /**
     * Applies a snapshot. A full window ([messageIds] null) replaces the list
     * only when [full] — the first load or an unknown `after` id; otherwise
     * new messages are appended and those missing from [messageIds] removed.
     */
    fun apply(incoming: List<Message>, messageIds: List<String>?, myId: String?, nowMillis: Long) {
        messages = if (messageIds == null) {
            // The server sent the whole recent window: keep known items, add new, drop vanished.
            val known = messages.associateBy { it.id }
            incoming.map { known[it.id] ?: it }
        } else {
            val window = messageIds.toHashSet()
            val kept = messages.filter { it.id in window }
            val keptIds = kept.mapTo(HashSet()) { it.id }
            kept + incoming.filter { it.id !in keptIds }
        }
        dropEchoes(myId, nowMillis)
    }

    /** At most [MAX_IN_FLIGHT] texts may be on their way. */
    fun canSend(): Boolean = pending.size < MAX_IN_FLIGHT

    fun addPending(body: String, nowMillis: Long): Pending? {
        if (!canSend()) return null
        val line = Pending(nextLocal++, body, nowMillis)
        pending = pending + line
        return line
    }

    /** The send failed: the line goes, and its text returns to the composer. */
    fun fail(localId: Long): String? {
        val line = pending.firstOrNull { it.localId == localId } ?: return null
        pending = pending - line
        return line.body
    }

    /** The send succeeded but no echo arrived yet: keep the line until it does (or it ages out). */
    private fun dropEchoes(myId: String?, nowMillis: Long) {
        if (pending.isEmpty()) return
        val mine = messages.filter { it.senderId == myId && it.kind == MessageKind.Text }
        val used = HashSet<String>()
        pending = pending.filter { line ->
            val echo = mine.firstOrNull { message ->
                message.id !in used && message.body.trim() == line.body.trim() &&
                    kotlin.math.abs(message.createdAt.toEpochMilli() - line.sentAtMillis) <= ECHO_WINDOW_MILLIS
            }
            if (echo != null) used.add(echo.id)
            // A line whose echo never came (clock skew, filtered) is not kept forever.
            echo == null && nowMillis - line.sentAtMillis < STALE_MILLIS
        }
    }

    fun clear() {
        messages = emptyList()
        pending = emptyList()
    }

    companion object {
        const val MAX_IN_FLIGHT = 4
        const val ECHO_WINDOW_MILLIS = 5_000L
        const val STALE_MILLIS = 60_000L

        /** Runs of one author: true where a message starts a new run (shows "HH:mm  Name"). */
        fun runStarts(messages: List<Message>, gapMillis: Long = 5 * 60_000L): List<Boolean> =
            messages.mapIndexed { i, message ->
                val previous = messages.getOrNull(i - 1)
                previous == null || previous.senderId != message.senderId ||
                    message.createdAt.toEpochMilli() - previous.createdAt.toEpochMilli() > gapMillis
            }
    }
}

/** The parts of a chat text: plain, a ||spoiler||, or an http(s) link. */
sealed interface ChatPart {
    data class Plain(val text: String) : ChatPart
    data class Spoiler(val text: String) : ChatPart
    data class Link(val url: String) : ChatPart

    companion object {
        private val link = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
        private val spoiler = Regex("""\|\|(.+?)\|\|""", RegexOption.DOT_MATCHES_ALL)

        fun parse(text: String): List<ChatPart> {
            val parts = mutableListOf<ChatPart>()
            var index = 0
            for (match in spoiler.findAll(text)) {
                if (match.range.first > index) parts += links(text.substring(index, match.range.first))
                parts += Spoiler(match.groupValues[1])
                index = match.range.last + 1
            }
            if (index < text.length) parts += links(text.substring(index))
            return parts
        }

        private fun links(text: String): List<ChatPart> {
            val parts = mutableListOf<ChatPart>()
            var index = 0
            for (match in link.findAll(text)) {
                // Trailing punctuation is usually the sentence, not the link.
                val url = match.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
                if (match.range.first > index) parts += Plain(text.substring(index, match.range.first))
                if (Links.isOpenable(url)) parts += Link(url) else parts += Plain(url)
                index = match.range.first + url.length
            }
            if (index < text.length) parts += Plain(text.substring(index))
            return parts
        }
    }
}

/** Invitation input: a full https://…/join#<token> link or the bare 43-character code. */
object InviteToken {
    private val token = Regex("^[A-Za-z0-9_-]{43}$")

    fun parse(input: String): String? {
        val trimmed = input.trim()
        if (token.matches(trimmed)) return trimmed
        if (trimmed.length > 300) return null
        val url = Text.parse(trimmed) ?: return null
        if (url.scheme != "https" || url.rawUserInfo != null || url.path != "/join") return null
        return url.rawFragment?.takeIf { token.matches(it) }
    }
}
