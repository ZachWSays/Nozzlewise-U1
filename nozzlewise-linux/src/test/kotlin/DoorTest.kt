package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class DoorTest {
    @Test fun `a second copy is heard on both systems`() {
        for (windows in listOf(false, true)) {
            val room = kotlin.io.path.createTempDirectory("door").toFile(); val said = LinkedBlockingQueue<String>(); fun next(s: Long = 4) = said.poll(s, TimeUnit.SECONDS)
            assertFalse(Door.knock(room, "show", windows)); val open = Door.open(room, windows) { said += it }!!
            for (w in listOf("show", "quit", "hit " + "a".repeat(50))) { assertTrue(Door.knock(room, w, windows)); assertEquals(w, next()) }
            if (windows) { val port = java.io.File(room, "door").readText().substringBefore(' ').toInt()
                java.net.Socket("127.0.0.1", port).use { it.getOutputStream().write("quit".toByteArray()) } // without the secret
                val silent = java.net.Socket("127.0.0.1", port); assertTrue(Door.knock(room, "show", true)); assertEquals("show", next(6)); silent.close() }
            assertNull(said.poll()); open.close() // the system may take one more caller while it closes
            assertTrue((1..20).any { Thread.sleep(100); !Door.knock(room, "show", windows) }); room.deleteRecursively()
        }
    }
}
