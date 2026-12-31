package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class AfterTest {
    private val mark = File.createTempFile("after", null).apply { delete(); deleteOnExit() }
    @Test fun `a stuck copy is ended, and the next one opens`() {
        val stuck = ProcessBuilder("sh", "-c", "trap '' TERM; while :; do sleep 0.2; done").start(); Thread.sleep(300); stuck.destroy()
        val p = Desk.after("touch ${mark.path}", stuck.pid(), 2).getOrThrow()
        Thread.sleep(1000); assertTrue("too early", stuck.isAlive); assertFalse(mark.exists())
        assertTrue(p.waitFor(6, TimeUnit.SECONDS)); assertFalse(stuck.isAlive); assertTrue(mark.exists())
    }
    @Test fun `one that ends by itself is left to it`() {
        val fine = ProcessBuilder("sh", "-c", "sleep 1; exit 7").start(); val p = Desk.after("touch ${mark.path}", fine.pid(), 5).getOrThrow()
        assertTrue(p.waitFor(6, TimeUnit.SECONDS)); assertEquals(7, fine.waitFor()); assertTrue(mark.exists())
    }
}
