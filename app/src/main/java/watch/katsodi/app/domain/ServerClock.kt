package watch.katsodi.app.domain

/**
 * The server clock estimate: offset = serverTime − (requestStart + rtt/2),
 * smoothed as the median of the last five samples. Timeline and demo
 * timeouts use [now], never the device clock alone.
 */
class ServerClock(private val deviceClock: () -> Long = System::currentTimeMillis) {
    private val samples = ArrayDeque<Long>()

    @get:Synchronized
    var offsetMillis: Long = 0
        private set

    @Synchronized
    fun sample(serverTimeMillis: Long, requestStartMillis: Long, responseMillis: Long) {
        if (responseMillis < requestStartMillis) return
        val rtt = responseMillis - requestStartMillis
        samples.addLast(serverTimeMillis - (requestStartMillis + rtt / 2))
        while (samples.size > 5) samples.removeFirst()
        val sorted = samples.sorted()
        offsetMillis = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        }
    }

    fun now(): Long = deviceClock() + offsetMillis
}
