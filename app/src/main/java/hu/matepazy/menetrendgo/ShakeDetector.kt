package hu.matepazy.menetrendgo

import kotlin.math.sqrt

/**
 * Recognises a deliberate shake from accelerometer samples: [peaks] jolts above [threshold] g within [window],
 * at least [gap] apart so one jolt's ringing counts once. Bus and tram bumps rarely pass 2 g more than once, so
 * riding along does not trigger it. After a shake it stays quiet for [cooldown].
 */
internal class ShakeDetector(
    private val threshold: Float = 2.6f,
    private val peaks: Int = 3,
    private val window: Long = 1_200_000_000L,
    private val gap: Long = 100_000_000L,
    private val cooldown: Long = 3_000_000_000L,
) {
    private val times = ArrayDeque<Long>()
    private var quietUntil = Long.MIN_VALUE

    /** Feeds one sample in m/s² with its timestamp in nanoseconds; true once per detected shake. */
    fun sample(x: Float, y: Float, z: Float, nanos: Long): Boolean {
        if (nanos < quietUntil) return false
        val g = sqrt(x * x + y * y + z * z) / Gravity
        if (g < threshold) return false
        if (times.isNotEmpty() && nanos - times.last() < gap) return false
        times.addLast(nanos)
        while (nanos - times.first() > window) times.removeFirst()
        if (times.size < peaks) return false
        times.clear()
        quietUntil = nanos + cooldown
        return true
    }

    private companion object { const val Gravity = 9.80665f }
}
