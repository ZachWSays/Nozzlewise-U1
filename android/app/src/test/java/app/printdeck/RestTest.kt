package app.printdeck

import org.junit.Assert.*
import org.junit.Test

class RestTest {
    @Test fun `only a printer that has been silent for a while counts as switched off`() {
        val now = 1_800_000_000_000
        assertFalse(Repo.rested(0, now))
        assertFalse("a short break in the Wi-Fi", Repo.rested(now - 9 * 60_000, now))
        assertTrue(Repo.rested(now - 10 * 60_000, now))
        assertFalse("the clock was put back", Repo.rested(now + 60_000, now))
    }

    @Test fun `one that never answers is given up on in time`() = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { silent ->
        val c = Moonraker(Printer("a", "A", "127.0.0.1", silent.localPort)) { okhttp3.OkHttpClient() }; val from = System.nanoTime()
        assertFalse(kotlinx.coroutines.runBlocking { c.answers(1) })
        assertTrue((System.nanoTime() - from) / 1e9 < 3)
    }
}
