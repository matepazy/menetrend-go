package hu.matepazy.menetrendgo

import org.junit.Assert.*
import org.junit.Test

class ShakeDetectorTest {
    private val ms = 1_000_000L
    private val jolt = 30f // ≈3 g
    private val rest = 9.81f

    @Test fun threeJoltsWithinTheWindowShake() {
        val d = ShakeDetector()
        assertFalse(d.sample(jolt, 0f, 0f, 0))
        assertFalse(d.sample(0f, rest, 0f, 50 * ms))
        assertFalse(d.sample(-jolt, 0f, 0f, 300 * ms))
        assertTrue(d.sample(jolt, 0f, 0f, 600 * ms))
    }

    @Test fun ringingOfOneJoltCountsOnce() {
        val d = ShakeDetector()
        assertFalse((0 until 10).any { d.sample(jolt, 0f, 0f, it * 10 * ms) })
    }

    @Test fun slowBumpsDoNotShake() {
        val d = ShakeDetector()
        assertFalse(listOf(0L, 900L, 1800L, 2700L).any { d.sample(jolt, 0f, 0f, it * ms) })
        assertFalse((0 until 50).any { d.sample(0f, 18f, 0f, it * 150 * ms) }) // ≈1.8 g on a rough road
    }

    @Test fun staysQuietAfterAShake() {
        val d = ShakeDetector()
        listOf(0L, 300L, 600L).forEach { d.sample(jolt, 0f, 0f, it * ms) }
        assertFalse(listOf(900L, 1200L, 1500L).any { d.sample(jolt, 0f, 0f, it * ms) })
        assertTrue(listOf(4000L, 4300L, 4600L).map { d.sample(jolt, 0f, 0f, it * ms) }.last())
    }
}
