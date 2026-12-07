package watch.katsodi.app.domain

/**
 * Sharing this phone's screen (spec §8.6, presenting): the capture size,
 * frame rate and bitrate, as the desktop picks them.
 */
object ScreenShare {
    /** Every heartbeat (POST demo/beat); a demo without one for a minute is over. */
    const val BEAT_MILLIS = 20_000L

    /** The longest side a phone's hardware H.264 encoder reliably takes. */
    const val MAX_LONG_SIDE = 1920

    /** [picked]: the presenter chose quality or smoothness themselves, which outranks Low resource mode. */
    data class Settings(val quality: Int = 1080, val fps: Int = 15, val audio: Boolean = true, val picked: Boolean = false)

    data class Plan(val width: Int, val height: Int, val fps: Int, val bitrate: Int)

    /** Low resource mode: 720p at 8 fps, until the presenter picks quality or smoothness themselves. */
    fun effective(settings: Settings, lowResource: Boolean): Settings =
        if (lowResource && !settings.picked) settings.copy(quality = 720, fps = 8) else settings

    /**
     * The capture for a screen of [screenWidth]×[screenHeight] pixels: the
     * short side at most [Settings.quality] and the long side at most 1920
     * (what phone H.264 encoders take; never enlarged), the shape kept,
     * both sides multiples of 4; bitrates as desktop (720p 1.5/2.5 Mbit/s,
     * 1080p 2.5/4 Mbit/s at 15/30 fps).
     */
    fun plan(screenWidth: Int, screenHeight: Int, settings: Settings): Plan {
        val short = minOf(screenWidth, screenHeight).coerceAtLeast(4)
        val long = maxOf(screenWidth, screenHeight).coerceAtLeast(4)
        val scale = minOf(1.0, settings.quality.toDouble() / short, MAX_LONG_SIDE.toDouble() / long)
        fun side(v: Int) = ((v * scale).toInt() / 4 * 4).coerceAtLeast(4)
        val smooth = settings.fps > 15
        val bitrate = if (settings.quality >= 1080) {
            if (smooth) 4_000_000 else 2_500_000
        } else {
            if (smooth) 2_500_000 else 1_500_000
        }
        return Plan(side(screenWidth), side(screenHeight), settings.fps, bitrate)
    }

    /**
     * Whether to ask for the screen now: the demo is live and mine, nothing
     * is being shared, and I asked for it in this app session (desktop
     * `autoShare`); otherwise the presenter taps "Start sharing".
     */
    fun autoStart(demo: Demo?, me: String?, sharing: Boolean, asked: Boolean): Boolean =
        demo != null && me != null && demo.userId == me && demo.status != DemoStatus.Pending && !sharing && asked
}
