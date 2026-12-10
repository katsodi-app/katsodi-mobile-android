package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import watch.katsodi.app.domain.Records.text
import kotlin.math.abs
import kotlin.math.max

/**
 * The room's shared timeline from a snapshot (`playback`: state, position,
 * updated_at, source_url). The server already extrapolated [position] to its
 * response time (get_room_playback), so it is used as it is: adding the time
 * since updated_at again put members ahead by the time since the host's last
 * action. [stamp] tells changes apart.
 */
data class Playback(val playing: Boolean, val position: Double, val stamp: Long) {
    companion object {
        const val MAX_SECONDS = 172_800.0

        /** Null when there is no timeline, or it belongs to an earlier source. */
        fun parse(json: JsonObject?, roomUrl: String): Playback? {
            json ?: return null
            val state = json.text("state", 10)
            if (state != "playing" && state != "paused") return null
            if (json.text("source_url", 4096) != roomUrl) return null
            val position = (json["position"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return null
            if (!position.isFinite() || position < 0 || position > MAX_SECONDS) return null
            val updated = json.text("updated_at", 40)?.let(Records::parseTimestamp)?.toEpochMilli() ?: return null
            return Playback(state == "playing", position, updated)
        }

        /** Where the room is now, [elapsedMillis] after the snapshot arrived. */
        fun expected(playback: Playback, elapsedMillis: Long): Double =
            playback.position + if (playback.playing) max(0L, elapsedMillis) / 1000.0 else 0.0
    }
}

/** What the player page reports (window.katsodi.poll()). */
data class PlayerState(
    val generation: Long,
    val ready: Boolean,
    val playing: Boolean,
    val position: Double,
    val duration: Double,
    val error: String,
    val events: List<String>,
    /** Poll number: every poll is a new value, so a stalled player still reaches the rules. */
    val seq: Long = 0,
)

/** What the timeline asks the player or the server to do. */
sealed interface SyncAction {
    data object Play : SyncAction
    data object Pause : SyncAction
    data class Seek(val seconds: Double) : SyncAction
    /** A gentle catch-up speed (0.9..1.1; 1 is normal), where the player supports it. */
    data class Rate(val value: Double) : SyncAction
    /** Host only: POST playback. */
    data class Publish(val playing: Boolean, val position: Double) : SyncAction
    /** Host only: the source ended; play the next queued link. */
    data object Next : SyncAction
}

/**
 * Port of desktop PlayerController's rules (spec §8.4); the website
 * (synced-player.tsx) keeps the same ones. Every device follows the shared
 * timeline, hosts too (a host's device that buffered catches up instead of
 * pulling the room back), and a gap of a few seconds is fine: watching
 * together does not need frame accuracy, and every seek makes a player
 * buffer, so chasing a small gap made players stutter in place.
 *
 * - Further than [SEEK_SECONDS] off: a seek aimed ahead by the learned lead
 *   (what the last seek missed by while the player buffered). Seeks are
 *   [FIX_GAP_MILLIS] apart, and each one in a row that did not bring the
 *   player within reach doubles the wait (up to [MAX_FIX_GAP_MILLIS]).
 * - Between [NUDGE_SECONDS] and [SEEK_SECONDS]: a speed up to 10 % more or
 *   less, where the player has one; otherwise the gap stays.
 * - Hosts publish their own play or pause and a seek that leaves the room's
 *   position; a jump that lands where the room is (this device's own catch-up
 *   seek finishing late) is not a seek of the room, so devices never pull
 *   each other back and forth.
 * - A member's own play, pause or seek is undone at once.
 * - Programmatic changes are not read as the person's (2.5 s suppression),
 *   except a play or pause after the player had already reached the state
 *   this device asked for: that is the person's own, even right after a
 *   catch-up seek, so a host's pause is never lost.
 *
 * Without a timeline everyone watches independently until a host presses play.
 */
class TimelineSync(private val clock: () -> Long = System::currentTimeMillis) {
    var canControl = false
    private var playback: Playback? = null
    private var receivedAt = 0L
    private var appliedStamp = -1L
    private var suppressUntil = 0L
    private var lastDriftFix = Long.MIN_VALUE / 2
    private var lastRevert = Long.MIN_VALUE / 2
    /** Catch-up seeks in a row that left the player out of reach. */
    private var misses = 0
    private var lead = 0.0
    private var measureLead = false
    private var rate = 1.0
    private var lastPositionAt = 0L
    private var lastPosition = 0.0
    /** When the position last moved (a stall at the end counts as ended). */
    private var movedAt = 0L
    /** The play or pause this device last asked its player for, and whether the player has been seen in it since. */
    private var commanded: Boolean? = null
    private var commandedAt = 0L
    private var reached = false

    var ready = false
        private set
    var playing = false
        private set
    var position = 0.0
        private set
    var duration = 0.0
        private set

    /** Where the room is now by this device's reckoning (null without a timeline); for the sync log. */
    val roomNow: Double? get() = playback?.let { expectedAt(it, clock() - receivedAt, duration) }

    /** The catch-up speed last asked of the player; for the sync log. */
    val speed: Double get() = rate

    /** A new source was loaded: everything about the previous one is forgotten. */
    fun reset() {
        ready = false
        playing = false
        position = 0.0
        duration = 0.0
        appliedStamp = -1
        lastPosition = 0.0
        movedAt = 0L
        rate = 1.0
        measureLead = false
        misses = 0
        commanded = null
        reached = false
    }

    private fun rateTo(value: Double): List<SyncAction> {
        val rounded = Math.round(value * 100) / 100.0
        if (rounded == rate) return emptyList()
        rate = rounded
        return listOf(SyncAction.Rate(rounded))
    }

    /** The player's next changes are this device's own; with [play], the state it was asked for. */
    private fun suppress(play: Boolean? = null) {
        suppressUntil = clock() + SUPPRESS_MILLIS
        if (play != null) {
            commanded = play
            commandedAt = clock()
            reached = false
        }
    }

    /** Each snapshot: the timeline as the server has it. */
    fun onSnapshot(next: Playback?): List<SyncAction> {
        // Each snapshot re-extrapolates to its server time, so the local clock restarts with each new value.
        if (next == null || next.position != playback?.position || next.stamp != playback?.stamp) receivedAt = clock()
        playback = next
        if (!ready || next == null || next.stamp == appliedStamp) return emptyList()
        return apply()
    }

    private fun apply(): List<SyncAction> {
        val p = playback ?: return emptyList()
        appliedStamp = p.stamp
        val now = clock()
        val expected = expectedAt(p, now - receivedAt, duration)
        suppress(p.playing)
        val actions = rateTo(1.0).toMutableList()
        if (abs(expected - position) > if (p.playing) SEEK_SECONDS else PAUSED_SEEK_SECONDS) {
            measureLead = p.playing
            lastDriftFix = now
            actions += SyncAction.Seek(expected + if (p.playing) lead else 0.0)
        }
        actions += if (p.playing) SyncAction.Play else SyncAction.Pause
        return actions
    }

    /** Each poll of the player page. */
    fun onPlayer(state: PlayerState): List<SyncAction> {
        val now = clock()
        val wasReady = ready
        val elapsed = if (lastPositionAt > 0) (now - lastPositionAt) / 1000.0 else 0.0
        // A stall (buffering) only falls behind: not a seek, or one device that buffers would pull the room back.
        val jumped = state.ready && wasReady &&
            (state.position > lastPosition + (if (playing) elapsed else 0.0) + JUMP_SECONDS || state.position < lastPosition - BACK_SECONDS)
        lastPositionAt = now
        lastPosition = state.position
        if (abs(state.position - position) > 0.05 || movedAt == 0L) movedAt = now
        val changedPlaying = state.playing != playing
        // The player had reached what this device asked for and then changed: the person did it.
        val own = changedPlaying && reached && commanded != null && state.playing != commanded
        commanded?.let { if (state.playing == it && now - commandedAt >= SETTLE_MILLIS) reached = true }
        ready = state.ready
        playing = state.playing
        position = if (state.position.isFinite() && state.position >= 0) state.position else 0.0
        duration = if (state.duration.isFinite() && state.duration >= 0) state.duration else 0.0
        if (ready && !wasReady) {
            appliedStamp = -1
            return apply()
        }
        // Some embeds stop near the end but keep reporting "playing": 3 s without progress
        // within 2 s of the end counts as ended.
        val stalledAtEnd = playing && duration > 0 && position >= duration - 2.0 && now - movedAt > END_STALL_MILLIS
        if (("ended" in state.events || stalledAtEnd) && canControl) {
            movedAt = now
            return listOf(SyncAction.Next)
        }
        if (!ready || (clock() < suppressUntil && !own)) return emptyList()
        val p = playback
        if (canControl) {
            // A host's own actions in the provider's controls become the room's: a seek away from where
            // the room is, or a play or pause the room does not have yet (a player starting along with
            // the room is following it).
            val away = jumped && (p == null || abs(position - expectedAt(p, now - receivedAt, duration)) > if (p.playing) SEEK_SECONDS else PAUSED_SEEK_SECONDS)
            val roomLacks = p == null || p.playing != playing
            if (away || (changedPlaying && roomLacks)) {
                commanded = playing
                reached = true
                return listOf(SyncAction.Publish(playing, position))
            }
        }
        p ?: return emptyList()
        return follow(p, now, changedPlaying, jumped)
    }

    private fun follow(p: Playback, now: Long, changedPlaying: Boolean, jumped: Boolean): List<SyncAction> {
        if (canControl && p.playing != playing) return emptyList()
        if (p.playing != playing) {
            // A member's own play or pause: the room's state comes back at once (then at most every second).
            if (!changedPlaying && now - lastRevert < REVERT_GAP_MILLIS) return emptyList()
            lastRevert = now
            return apply()
        }
        val expected = expectedAt(p, now - receivedAt, duration)
        if (!p.playing) {
            // A member's seek while the room is paused goes back to the room's frame.
            val moved = !canControl && jumped && abs(expected - position) > PAUSED_SEEK_SECONDS
            return if (moved) apply() else emptyList()
        }
        return catchUp(expected, now, jumped)
    }

    /** The room plays and so does this player: keep within a few seconds of it. */
    private fun catchUp(expected: Double, now: Long, jumped: Boolean): List<SyncAction> {
        val drift = expected - position // > 0: behind the room
        if (measureLead) {
            // The first sample after a seek: what it missed by is the lead, and whether it helped.
            measureLead = false
            if (abs(drift) < SEEK_SECONDS) lead = (lead + drift * LEAD_LEARNING).coerceIn(0.0, MAX_LEAD_SECONDS)
            misses = if (abs(drift) > SEEK_SECONDS) misses + 1 else 0
        }
        if (abs(drift) > SEEK_SECONDS) {
            // A member who moved the player away is brought back at once; otherwise seeks wait.
            val memberSeek = jumped && !canControl
            if (!memberSeek && now - lastDriftFix < fixGap(misses)) return emptyList()
            lastDriftFix = now
            suppress(true)
            measureLead = true
            return rateTo(1.0) + SyncAction.Seek(expected + lead)
        }
        if (abs(drift) <= NUDGE_SECONDS) misses = 0
        return when {
            abs(drift) > NUDGE_SECONDS -> rateTo(1 + (drift * NUDGE_GAIN).coerceIn(-MAX_NUDGE, MAX_NUDGE))
            abs(drift) < SETTLED_SECONDS -> rateTo(1.0)
            else -> emptyList()
        }
    }

    /** The host pressed play or pause in the app: applied locally at once, then published. */
    fun toggle(): List<SyncAction> {
        // Members follow the room's timeline; they play on their own only before there is one.
        if (!ready || (!canControl && playback != null)) return emptyList()
        val play = !playing
        val actions = mutableListOf<SyncAction>(if (play) SyncAction.Play else SyncAction.Pause)
        if (canControl) {
            suppress(play)
            actions += SyncAction.Publish(play, position)
        }
        return actions
    }

    fun seek(seconds: Double): List<SyncAction> {
        if (!ready || !canControl || !seconds.isFinite()) return emptyList()
        val target = seconds.coerceIn(0.0, if (duration > 0) duration else Playback.MAX_SECONDS)
        suppress()
        position = target
        lastPosition = target
        return listOf(SyncAction.Seek(target), SyncAction.Publish(playing, target))
    }

    companion object {
        /** Further than this from the room while it plays: a seek. Closer: the gap is fine (or a speed nudge). */
        const val SEEK_SECONDS = 3.0
        /** While the room is paused everyone stops on nearly the same frame. */
        const val PAUSED_SEEK_SECONDS = 1.0
        const val NUDGE_SECONDS = 1.0
        const val SETTLED_SECONDS = 0.3
        const val MAX_LEAD_SECONDS = 2.0
        const val FIX_GAP_MILLIS = 8_000L
        const val MAX_FIX_GAP_MILLIS = 60_000L
        const val REVERT_GAP_MILLIS = 1_000L
        /** A player reported in the asked state this long after the ask has reached it. */
        const val SETTLE_MILLIS = 800L
        const val SUPPRESS_MILLIS = 2_500L
        const val JUMP_SECONDS = 2.5
        const val BACK_SECONDS = 1.0
        const val END_STALL_MILLIS = 3_000L
        /** How much of a seek's miss is added to the lead, and the speed nudge per second of gap (at most ±10%). */
        const val LEAD_LEARNING = 0.8
        const val NUDGE_GAIN = 0.05
        const val MAX_NUDGE = 0.1
        private const val MAX_BACKOFF_STEPS = 3

        /** The wait before the next catch-up seek: longer after each one that did not help. */
        fun fixGap(misses: Int) = (FIX_GAP_MILLIS shl misses.coerceAtMost(MAX_BACKOFF_STEPS)).coerceAtMost(MAX_FIX_GAP_MILLIS)

        /** Where the room is [elapsedMillis] after its snapshot; a timeline left running past the end stops at the end. */
        fun expectedAt(p: Playback, elapsedMillis: Long, duration: Double): Double {
            val expected = Playback.expected(p, elapsedMillis)
            return if (duration > 0 && expected > duration) duration else expected
        }
    }
}
