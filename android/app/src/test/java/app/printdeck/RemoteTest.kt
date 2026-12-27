package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URL
import java.net.URLEncoder

class RemoteTest {
    @Test fun `what the printer says about itself decides whether it can be done`() {
        fun look(vararg l: String) = PrinterLook(l.joinToString("\n"))
        val fine = arrayOf("arch=aarch64", "firmware=stock", "free=900000", "hook=yes")
        look(*fine).let { assertNull(it.trouble); assertTrue(it.stays); assertFalse(it.extended); assertNull(it.have) }; assertTrue("space" in look("arch=aarch64", "firmware=stock", "free=9000", "hook=yes").trouble!!)
        assertNull("the space is already taken by it", look("arch=aarch64", "firmware=stock", "free=9000", "hook=yes", "have=1").trouble); assertTrue("already" in look(*fine, "other=yes").trouble!!); assertFalse(look("arch=aarch64", "firmware=stock", "free=900000").stays)
        assertTrue("kind" in look("arch=mips").trouble!!); assertNotNull(look("hello").trouble); assertTrue("Update" in look("arch=aarch64", "firmware=extended").trouble!!); assertNull(look("arch=aarch64", "firmware=extended", "vpn=yes").trouble)
    }

    /** Against a pretend printer: a small Linux with an SSH server at port 2222, in the folder U1ROOT, and a pretend Tailscale. */
    @Test fun `puts Tailscale on a printer and takes it off again`() {
        val root = File(System.getenv("U1ROOT") ?: return assumeTrue(false)); val tgz = File(System.getenv("U1TGZ")!!); PrinterLook.extraArch = setOf("x86_64")
        val hook = File(root, "etc/init.d/S99input-event-daemon"); val before = hook.readText(); val home = File(root, "userdata/nozzlewise")
        fun ask(what: String) = URL("http://127.0.0.1:7999/$what").readText()
        fun <T> soon(what: String, f: () -> T?): T { val end = System.currentTimeMillis() + 30_000; while (System.currentTimeMillis() < end) { f()?.let { return it }; Thread.sleep(300) }; throw AssertionError(what) }
        assertThrows(WrongPassword::class.java) { PrinterShell("127.0.0.1", 2222, "wrong", null) }; assertThrows(RootClosed::class.java) { PrinterShell("127.0.0.1", 2223, "snapmaker", null) }
        PrinterShell("127.0.0.1", 2222, "snapmaker", null).use { shell ->
            val i = RemoteInstaller(shell, File("src/u1/assets/remote/nozzlewise.sh").readBytes())
            val look = i.look(); println("REMOTE ${look.trouble} ${look.stays}"); assertNull(look.trouble); assertTrue(look.stays); assertNull(i.status())
            var last = 0; i.unpack(tgz) { last = it }; assertEquals(100, last); i.install()
            val s = soon("tailscaled doesn't start") { i.status() }; assertEquals("NeedsLogin", s.state)
            i.up(); val url = soon("no page to sign in on") { i.status()?.url?.ifEmpty { null } }; println("REMOTE sign in at $url"); assertEquals("true", ask("complete?u=" + URLEncoder.encode(url, "UTF-8")))
            val at = soon("not signed in") { i.status()?.takeIf { it.state == "Running" }?.address?.ifEmpty { null } }; println("REMOTE at $at"); assertEquals("moonraker", ask("reach?a=$at"))
            assertTrue(File(root, "oem/.debug").exists()); assertEquals(1, hook.readLines().count { "nozzlewise" in it }); assertEquals("#!/bin/sh", hook.readLines()[0])
            // A second time changes nothing.
            i.install(); assertEquals(1, hook.readLines().count { "nozzlewise" in it }); assertEquals(1, shell.run("pidof tailscaled").text.trim().split(' ').size)
            // The printer stops and starts again.
            shell.run("/etc/init.d/S99input-event-daemon stop; sleep 1; killall tailscaled; rm -f /tmp/input"); assertNull(i.status())
            shell.run("/etc/init.d/S99input-event-daemon start"); assertEquals("started", File(root, "tmp/input").readText().trim())
            assertEquals(at, soon("not back after a restart") { i.status()?.takeIf { it.state == "Running" }?.address?.ifEmpty { null } }); assertEquals("moonraker", ask("reach?a=$at"))
            // Should it crash, it comes back by itself.
            shell.run("killall -9 tailscaled"); soon("not back after a crash") { i.status()?.takeIf { it.state == "Running" } }
            i.remove(); i.tidy(); assertEquals(before, hook.readText()); assertFalse(home.exists()); assertFalse(File(root, "oem/.debug").exists()); assertEquals("", shell.run("pidof tailscaled").text.trim())
            assertEquals(emptyList<String>(), root.walk().onEnter { it.name != "proc" }.filter { "nozzlewise" in it.name }.map { it.path }.toList())
        }
    }
}
