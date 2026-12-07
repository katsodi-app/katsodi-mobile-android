package watch.katsodi.app.domain

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import watch.katsodi.app.domain.Records.text
import kotlin.math.abs
import kotlin.math.max

/**
 * The room's shared timeline from a snapshot (`playback`: state, position,
 * updated_at, source_url). [position] is already extrapolated to the
 * snapshot's server time with the server's own clock; [stamp] tells changes apart.
 */
data class Playback(val playing: Boolean, val position: Double, val stamp: Long) {
    companion object {
        const val MAX_SECONDS = 172_800.0

        /** Null when there is no timeline, or it belongs to an earlier source. */
        fun parse(json: JsonObject?, roomUrl: String, serverTimeMillis: Long?): Playback? {
            json ?: return null
            val state = json.text("state", 10)
            if (state != "playing" && state != "paused") return null
            if (json.text("source_url", 4096) != roomUrl) return null
            val position = (json["position"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return null
            if (!position.isFinite() || position < 0 || position > MAX_SECONDS) return null
            val updated = json.text("updated_at", 40)?.let(Records::parseTimestamp)?.toEpochMilli() ?: return null
            val elapsed = if (state == "playing" && serverTimeMillis != null) max(0L, serverTimeMillis - updated) / 1000.0 else 0.0
            return Playback(state == "playing", position + elapsed, updated)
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
 * Port of desktop PlayerController's rules (spec §8.4): every device follows
 * the shared timeline (hosts too: a host's device that buffered catches up
 * instead of pulling the room back). Further than [SEEK_SECONDS] off, a seek
 * that aims ahead by the learned lead (what the last seek missed by while
 * the player buffered), at most every [FIX_GAP_MILLIS]; closer, a speed of up
 * to 10 % more or less until the gap closes. Hosts publish their own seeks
 * and a play or pause the room does not have yet; a stall is not a seek. A
 * member's own play or pause is undone at once. A programmatic change is never
 * published back (2.5 s suppression); without a timeline everyone watches
 * independently until a host presses play.
 */
class TimelineSync(private val clock: () -> Long = System::currentTimeMillis) {
    var canControl = false
    private var playback: Playback? = null
    private var receivedAt = 0L
    private var appliedStamp = -1L
    private var suppressUntil = 0L
    private var lastDriftFix = Long.MIN_VALUE / 2
    private var lead = 0.0
    private var measureLead = false
    private var rate = 1.0
    private var lastPositionAt = 0L
    private var lastPosition = 0.0
    /** When the position last moved (a stall at the end counts as ended). */
    private var movedAt = 0L

    var ready = false
        private set
    var playing = false
        private set
    var position = 0.0
        private set
    var duration = 0.0
        private set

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
    }

    private fun rateTo(value: Double): List<SyncAction> {
        val rounded = Math.round(value * 100) / 100.0
        if (rounded == rate) return emptyList()
        rate = rounded
        return listOf(SyncAction.Rate(rounded))
    }

    private fun suppress() {
        suppressUntil = clock() + SUPPRESS_MILLIS
    }

    private fun suppressed() = clock() < suppressUntil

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
        var expected = Playback.expected(p, clock() - receivedAt)
        // A timeline left running past the end of the source: not beyond its length.
        if (duration > 0 && expected > duration) expected = duration
        suppress()
        val actions = rateTo(1.0).toMutableList()
        if (abs(expected - position) > SEEK_SECONDS) {
            measureLead = p.playing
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
        if (suppressed() || !ready) return emptyList()
        val p = playback
        // A host's own actions in the provider's controls become the room's: a seek, or a play or pause
        // the room does not have yet (a player starting along with the room is following it).
        if (canControl && (jumped || (changedPlaying && (p == null || p.playing != playing)))) {
            return listOf(SyncAction.Publish(playing, position))
        }
        p ?: return emptyList()
        return follow(p, now, changedPlaying)
    }

    private fun follow(p: Playback, now: Long, changedPlaying: Boolean): List<SyncAction> {
        var expected = Playback.expected(p, now - receivedAt)
        if (duration > 0 && expected > duration) expected = duration
        val due = now - lastDriftFix > FIX_GAP_MILLIS
        if (p.playing != playing) {
            // A member's own play or pause: the room's state comes back at once.
            if (canControl || (!changedPlaying && !due)) return emptyList()
            lastDriftFix = now
            suppress()
            val actions = rateTo(1.0).toMutableList()
            if (p.playing) {
                measureLead = true
                actions += SyncAction.Seek(expected + lead)
                actions += SyncAction.Play
            } else {
                actions += SyncAction.Pause
            }
            return actions
        }
        if (!p.playing) return emptyList()
        val drift = expected - position // > 0: behind the room
        if (measureLead) {
            // The first sample after a seek: what it missed by is the lead.
            measureLead = false
            if (abs(drift) < 3) lead = (lead + drift * 0.8).coerceIn(0.0, MAX_LEAD_SECONDS)
        }
        if (abs(drift) > SEEK_SECONDS) {
            if (!due) return emptyList()
            lastDriftFix = now
            suppress()
            measureLead = true
            return rateTo(1.0) + SyncAction.Seek(expected + lead)
        }
        return when {
            abs(drift) > NUDGE_SECONDS -> rateTo(1 + (drift * 0.25).coerceIn(-0.1, 0.1))
            abs(drift) < SETTLED_SECONDS -> rateTo(1.0)
            else -> emptyList()
        }
    }

    /** The host pressed play or pause in the app: applied locally at once, then published. */
    fun toggle(): List<SyncAction> {
        if (!ready) return emptyList()
        val play = !playing
        val actions = mutableListOf<SyncAction>(if (play) SyncAction.Play else SyncAction.Pause)
        if (canControl) {
            suppress()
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
        const val SEEK_SECONDS = 0.75
        const val NUDGE_SECONDS = 0.2
        const val SETTLED_SECONDS = 0.08
        const val MAX_LEAD_SECONDS = 2.0
        const val FIX_GAP_MILLIS = 2_000L
        const val SUPPRESS_MILLIS = 2_500L
        const val JUMP_SECONDS = 2.5
        const val BACK_SECONDS = 1.0
        const val END_STALL_MILLIS = 3_000L
    }
}
