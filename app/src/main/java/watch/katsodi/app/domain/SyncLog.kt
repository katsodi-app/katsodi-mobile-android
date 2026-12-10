package watch.katsodi.app.domain

import java.time.Instant
import java.util.Locale

/**
 * The sync diagnostic log (Settings → sync log): while it is on, the room's
 * player writes where the room is, where the player is and every action it
 * takes, so two devices' logs show who pulled whom. Kept in memory only, the
 * last [MAX_LINES] lines; it holds positions and actions, no room, link or
 * person. Times are UTC, so logs of two devices line up.
 */
object SyncLog {
    const val MAX_LINES = 1_500
    /** A player sample at most this often (actions are always written). */
    const val SAMPLE_MILLIS = 500L

    @Volatile
    var enabled = false
        set(value) {
            field = value
            if (value) add("log on")
        }

    private val lines = ArrayDeque<String>()
    private var lastSample = 0L

    fun add(line: String, now: Long = System.currentTimeMillis()) {
        if (!enabled) return
        synchronized(lines) {
            lines.addLast("${Instant.ofEpochMilli(now)} $line")
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
    }

    /** A player report, written at most every [SAMPLE_MILLIS]: where it is, where the room is, the gap and the speed. */
    fun player(state: PlayerState, room: Double?, speed: Double, now: Long = System.currentTimeMillis()) {
        if (!enabled || now - lastSample < SAMPLE_MILLIS) return
        lastSample = now
        val events = if (state.events.isEmpty()) "" else " events ${state.events.joinToString(",")}"
        add(
            "player ${if (state.playing) "playing" else "paused"} at ${seconds(state.position)}" +
                " room ${seconds(room)} gap ${seconds(room?.let { it - state.position })}" +
                " speed ${seconds(speed)}${if (state.ready) "" else " not ready"}$events",
            now,
        )
    }

    /** The room's timeline as a snapshot brought it. */
    fun room(playback: Playback?) {
        playback ?: return
        add("room ${if (playback.playing) "playing" else "paused"} at ${seconds(playback.position)} (changed ${playback.stamp})")
    }

    fun describe(action: SyncAction): String = when (action) {
        SyncAction.Play -> "play"
        SyncAction.Pause -> "pause"
        is SyncAction.Seek -> "seek ${seconds(action.seconds)}"
        is SyncAction.Rate -> "speed ${seconds(action.value)}"
        is SyncAction.Publish -> "publish ${if (action.playing) "playing" else "paused"} ${seconds(action.position)}"
        SyncAction.Next -> "next"
    }

    fun text(header: String): String = synchronized(lines) { (listOf(header) + lines).joinToString("\n") }

    fun seconds(value: Double?): String = value?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "-"
}
