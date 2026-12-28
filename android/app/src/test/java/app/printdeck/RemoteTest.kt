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
            // The real thing takes half a minute to send. This one only points to a copy that is there already.
            fun pack(daemon: String, tool: () -> String): File {
                val f = File.createTempFile("next", ".tgz"); val dir = java.nio.file.Files.createTempDirectory("next").toFile(); File(dir, "t").mkdir()
                File(dir, "t/tailscaled").writeText(daemon); File(dir, "t/tailscale").writeText(tool()); assertEquals(0, ProcessBuilder("tar", "czf", f.path, "-C", dir.path, "t").start().waitFor()); return f
            }
            shell.run("mkdir -p /tmp/next && cp /userdata/nozzlewise/tailscaled /tmp/next/"); val next = pack("#!/bin/sh\nexec /tmp/next/tailscaled \"${'$'}@\"\n") { File(home, "tailscale").readText() }
            // A newer version takes over and stays signed in, also through a restart.
            fun running(what: String) = soon(what) { i.status()?.takeIf { it.state == "Running" }?.address?.ifEmpty { null } }
            val v = File(home, "version").readText()
            i.stage(next) {}; assertTrue(i.swap()); assertEquals(at, running("not back after the update")); assertEquals("moonraker", ask("reach?a=$at")); assertEquals(1, shell.run("pidof tailscaled").text.trim().split(' ').size)
            fun clean() = assertEquals(listOf("nozzlewise"), File(root, "userdata").list()!!.filter { "nozzlewise" in it })
            clean()
            // One that runs but never connects makes way for the one from before.
            val bad = pack("#!/bin/sh\n[ \"${'$'}1\" = --version ] && echo 9.9.9 && exit 0\nexit 1\n") { "#!/bin/sh\nexit 1\n" }
            i.stage(bad) {}; assertEquals(3, shell.run("WAIT=6 sh /tmp/nozzlewise.sh swap").code); assertEquals(at, running("the old one isn't back")); assertEquals(v, File(home, "version").readText()); clean()
            // The power goes off in the middle of it: the printer starts with the old one.
            shell.run("/etc/init.d/S99input-event-daemon stop; while pidof tailscaled || [ -f /var/run/nozzlewise.pid ]; do sleep 1; done; cd /userdata; mkdir nozzlewise.old; cp -a nozzlewise/state nozzlewise.old/; mv nozzlewise/tailscale nozzlewise/tailscaled nozzlewise/version nozzlewise.old/; cp /bin/false nozzlewise/tailscaled; rm -f /tmp/input; /etc/init.d/S99input-event-daemon start")
            assertEquals(at, running("not back after a power cut")); assertEquals(v, File(home, "version").readText()); clean(); println("REMOTE updates fine")
            i.remove(); i.tidy(); assertEquals(before, hook.readText()); assertFalse(home.exists()); assertFalse(File(root, "oem/.debug").exists()); assertEquals("", shell.run("pidof tailscaled").text.trim())
            assertEquals(emptyList<String>(), root.walk().onEnter { it.name != "proc" }.filter { "nozzlewise" in it.name }.map { it.path }.toList())
        }
    }

    @Test fun `reads what Tailscale offers`() {
        fun list(v: String, file: String) = """{"Tarballs":{"arm64":"$file"},"TarballsVersion":"$v"}"""
        assertEquals("1.108.0", RemoteAccess.offered(list("1.108.0", "tailscale_1.108.0_arm64.tgz"))); assertNull(RemoteAccess.offered(list("1.108.0", "other.tgz"))); assertNull(RemoteAccess.offered(list("1.108.0/../x", "tailscale_1.108.0/../x_arm64.tgz"))); assertNull(RemoteAccess.offered("<html>"))
    }
}
