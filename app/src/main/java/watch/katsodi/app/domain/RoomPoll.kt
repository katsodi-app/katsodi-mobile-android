package watch.katsodi.app.domain

/**
 * How often an open room is polled (the website's rule, room-sync.ts): every
 * 3 s while something happens or a shared video plays (a host's pause must
 * arrive quickly), 6 s and then 10 s while the room stays quiet. Low resource
 * mode doubles each step. Any change brings it back to 3 s.
 */
object RoomPoll {
    const val ACTIVE_MILLIS = 3_000L
    const val QUIET_MILLIS = 6_000L
    const val IDLE_MILLIS = 10_000L
    /** Off the room screen with the app in the background. */
    const val BACKGROUND_MILLIS = 10_000L
    /** Quiet polls in a row before each slower step. */
    const val QUIET_AFTER = 5
    const val IDLE_AFTER = 15

    fun delayMillis(quietPolls: Int, playing: Boolean, low: Boolean): Long {
        val base = when {
            playing || quietPolls < QUIET_AFTER -> ACTIVE_MILLIS
            quietPolls < IDLE_AFTER -> QUIET_MILLIS
            else -> IDLE_MILLIS
        }
        return if (low) base * 2 else base
    }

    /**
     * What a poll returned minus what moves on its own (the server time and a
     * playing position extrapolated to it): equal keys mean a quiet poll.
     */
    fun quietKey(snapshot: RoomSnapshot): RoomSnapshot =
        snapshot.copy(serverTime = null, playback = snapshot.playback?.copy(position = 0.0))
}
