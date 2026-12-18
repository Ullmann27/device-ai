package at.heinz.deviceai.heat

import at.heinz.deviceai.heat.StageRendererRecovery.Action.REBUILD
import at.heinz.deviceai.heat.StageRendererRecovery.Action.STAY_OFF
import at.heinz.deviceai.heat.StageRendererRecovery.Cause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageRendererRecoveryTest {
    @Test
    fun `two rebuilds within a minute, the third end keeps the stage off`() {
        val recovery = StageRendererRecovery()
        assertEquals(REBUILD, recovery.gone(1_000L, crashed = false))
        assertEquals(REBUILD, recovery.gone(5_000L, crashed = true))
        assertFalse(recovery.stayingOff)
        assertEquals(STAY_OFF, recovery.gone(9_000L, crashed = true))
        assertTrue(recovery.stayingOff)
        // A page that keeps dying never rebuilds itself again on its own within the window.
        assertEquals(STAY_OFF, recovery.gone(9_001L, crashed = true))
        assertEquals(4, recovery.ends)
    }

    @Test
    fun `the window is exactly one minute and slides`() {
        val recovery = StageRendererRecovery()
        assertEquals(REBUILD, recovery.gone(0L, crashed = false))
        assertEquals(REBUILD, recovery.gone(30_000L, crashed = false))
        assertEquals(STAY_OFF, recovery.gone(59_999L, crashed = false))
        // At 60 000 ms the first rebuild is exactly one minute old and no longer counts.
        assertEquals(REBUILD, recovery.gone(60_000L, crashed = false))
        assertFalse(recovery.stayingOff)
        assertEquals(STAY_OFF, recovery.gone(89_999L, crashed = false))
        assertEquals(REBUILD, recovery.gone(90_000L, crashed = false))
    }

    @Test
    fun `rare ends always rebuild`() {
        val recovery = StageRendererRecovery()
        var now = 0L
        repeat(10_000) {
            assertEquals(REBUILD, recovery.gone(now, crashed = it % 2 == 0))
            now += StageRendererRecovery.WINDOW_MS / 2 + 1
        }
        assertFalse(recovery.stayingOff)
    }

    @Test
    fun `the owner's reload is honoured, and a page that dies again at once stays off without another loop`() {
        val recovery = StageRendererRecovery()
        recovery.gone(0L, crashed = true)
        recovery.gone(1_000L, crashed = true)
        assertEquals(STAY_OFF, recovery.gone(2_000L, crashed = true))
        recovery.ownerReload()
        assertFalse(recovery.stayingOff)
        assertEquals(STAY_OFF, recovery.gone(3_000L, crashed = true))
        assertTrue(recovery.stayingOff)
        // Later, after the window, the automatic rebuild is back.
        recovery.ownerReload()
        assertEquals(REBUILD, recovery.gone(70_000L, crashed = false))
    }

    @Test
    fun `a clock that runs backwards never adds a rebuild`() {
        val recovery = StageRendererRecovery()
        assertEquals(REBUILD, recovery.gone(100_000L, crashed = false))
        assertEquals(REBUILD, recovery.gone(10L, crashed = false))
        assertEquals(STAY_OFF, recovery.gone(Long.MIN_VALUE, crashed = false))
        assertEquals(STAY_OFF, recovery.gone(-5L, crashed = false))
    }

    @Test
    fun `extreme times neither overflow nor loop`() {
        val recovery = StageRendererRecovery()
        assertEquals(REBUILD, recovery.gone(Long.MIN_VALUE, crashed = false))
        // The difference overflows; it is far more than a minute and must not count as recent.
        assertEquals(REBUILD, recovery.gone(Long.MAX_VALUE, crashed = false))
        assertEquals(REBUILD, recovery.gone(Long.MAX_VALUE, crashed = false))
        assertEquals(STAY_OFF, recovery.gone(Long.MAX_VALUE, crashed = false))
        assertTrue(recovery.stayingOff)
    }

    @Test
    fun `the cause is kept for the notice and every end is counted with bounded state`() {
        val recovery = StageRendererRecovery()
        recovery.gone(0L, crashed = true)
        assertEquals(Cause.CRASHED, recovery.lastCause)
        recovery.gone(1L, crashed = false)
        assertEquals(Cause.RECLAIMED, recovery.lastCause)
        repeat(200_000) { recovery.gone(2L + it, crashed = false) }
        assertEquals(200_002, recovery.ends)
    }
}
