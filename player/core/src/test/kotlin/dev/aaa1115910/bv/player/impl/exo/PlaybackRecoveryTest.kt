package dev.aaa1115910.bv.player.impl.exo

import dev.aaa1115910.bv.player.PlaybackUrls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackRecoveryTest {
    @Test
    fun retriesHaveIndependentBudgetsAndBoundedBackoff() {
        val policy = PlaybackRecovery()
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 8000L, 8000L, null),
            List(7) { policy.nextDelayMs(false) })
        assertEquals(listOf(0L, 0L, null), List(3) { policy.nextDelayMs(true) })
        policy.reset()
        assertEquals(1000L, policy.nextDelayMs(false))
    }

    @Test
    fun shortBurstsAndPausesDoNotResetTheBudget() {
        val policy = PlaybackRecovery()
        policy.nextDelayMs(false)
        repeat(20) {
            policy.stalled(it * 2000L, 0, 0, true)
            policy.stalled(it * 2000L + 1000, 1000, 2000, true)
            policy.interrupt()
        }
        assertEquals(2000L, policy.nextDelayMs(false))
        repeat(20) { policy.stalled(it * 1000L, it * 1000L, 10000, true) }
        assertEquals(1000L, policy.nextDelayMs(false))
    }

    @Test
    fun detectsStuckBufferingAndFrozenPlaybackButNotLoadingOrPausedTime() {
        val policy = PlaybackRecovery()
        repeat(60) { assertFalse(policy.stalled(it * 1000L, 200, it * 1000L, false)) }
        assertTrue(policy.stalled(84_000, 200, 59_000, false))
        policy.interrupt()
        assertFalse(policy.stalled(100_000_000, 200, 59_000, true))
        assertTrue(policy.stalled(100_025_000, 200, 100_000, true))
    }

    @Test
    fun repeatedOutagesAcrossTwelveHoursOfPlayback() {
        val policy = PlaybackRecovery()
        repeat(12 * 3600) {
            val now = it * 1000L
            if (it % 120 == 0) assertEquals(1000L, policy.nextDelayMs(false))
            assertFalse(policy.stalled(now, now, now + 8_000, true))
        }
    }

    @Test
    fun rotateAudioAndVideoIndependently() {
        val urls = PlaybackUrls(listOf("primary", "backup"), listOf("a", "b", "c"))
        assertEquals("backup" to "b", urls.at(1))
        assertEquals("primary" to "c", urls.at(2))
        assertNull(PlaybackUrls(listOf("primary"), emptyList()).at(3).second)
    }

    @Test
    fun lowHeapAndLowRamUseBoundedBufferTargets() {
        val mib = 1024 * 1024
        assertEquals(6 * mib, playbackBufferBytes(32L * mib, false))
        assertEquals(12 * mib, playbackBufferBytes(256L * mib, true))
        assertEquals(16 * mib, playbackBufferBytes(96L * mib, false))
        assertEquals(32 * mib, playbackBufferBytes(512L * mib, false))
    }
}
