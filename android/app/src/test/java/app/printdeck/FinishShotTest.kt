package app.printdeck

import org.junit.Assert.*
import org.junit.Test

class FinishShotTest {
    private fun at(z: Double, progress: Double, p: Phase = Phase.Printing, left: Double? = null) = Snapshot(phase = p, progress = progress, pos = listOf(1.0, 2.0, z), remaining = left)
    private fun pic(n: Int) = byteArrayOf(n.toByte())
    private fun FinishShot.kept(now: Long) = forFinish(now)?.jpeg?.single()?.toInt()

    @Test fun `keeps the last picture from before the bed drops`() {
        for (height in listOf(40.0, 0.0, 150.0)) { // a good object height, none, and one that includes the end lift
            val f = FinishShot()
            assertTrue(f.offer(pic(1), at(12.0, 0.4), height, 0)); assertTrue(f.offer(pic(2), at(39.8, 0.89), height, 20_000)); assertTrue(f.offer(pic(3), at(40.0, 1.0), height, 23_000))
            assertTrue(f.offer(pic(4), at(41.0, 1.0), height, 26_000)) // nozzle hop at the end
            assertFalse(f.offer(pic(5), at(140.0, 1.0), height, 29_000)) // still "printing", but the bed is on its way down
            assertFalse(f.offer(pic(6), at(140.0, 1.0, Phase.Complete), height, 32_000))
            assertEquals(4, f.kept(33_000)); assertNull(f.kept(30 * 60_000L)) // too old to pass for the finish
            f.clear(); assertNull(f.shot)
        }
    }
    @Test fun `a high start or a jump mid print does not shut later pictures out`() {
        val f = FinishShot()
        f.offer(pic(1), at(50.0, 0.0), 0.0, 0); assertTrue(f.offer(pic(2), at(0.2, 0.01), 0.0, 1)); assertTrue(f.offer(pic(3), at(30.0, 0.5), 0.0, 2)); assertTrue(f.offer(pic(4), at(30.4, 0.95), 0.0, 3))
    }
    @Test fun `speeds up only at the very end`() {
        assertFalse(FinishShot.closing(at(9.0, 0.98, left = 900.0))); assertTrue(FinishShot.closing(at(9.0, 0.98, left = 90.0))); assertTrue(FinishShot.closing(at(9.0, 1.0)))
        assertFalse(FinishShot.closing(at(0.2, 0.0, left = 60.0))); assertFalse(FinishShot.closing(at(9.0, 0.99, Phase.Paused, 60.0)))
    }
}
