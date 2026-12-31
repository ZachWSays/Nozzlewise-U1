package app.printdeck

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallTest {
    private val deb = (Pack.here ?: Pack.Deb).ending
    private fun release(tag: String, vararg files: String) = """{"tag_name":"$tag","body":"- New","assets":[${files.withIndex().joinToString { (i, f) -> """{"name":"$f","id":${i + 1},"size":9,"state":"uploaded","digest":"sha256:ab"}""" }}]}"""

    @Test fun `finds the Linux version among the phone's`() = MockWebServer().use { s ->
        s.enqueue(MockResponse().setBody("[" + listOf(release("v2.1.20", "Nozzlewise-2.1.20.apk"), release("linux-9.0.10", "nozzlewise.txt", "nozzlewise-9$deb"), release("linux-9.0.9", "nozzlewise-9$deb"), release("linux-9.1.0")).joinToString() + "]")); s.start()
        val r = Releases("secret", s.url("/").toString().trimEnd('/')).newest(); assertEquals("9.0.10", r.version); assertEquals(2L, r.asset); assertEquals("• New", r.notes)
        assertEquals("Bearer secret", s.takeRequest().getHeader("Authorization"))
    }
    @Test fun `without a Linux version it says so`() = MockWebServer().use { s -> s.enqueue(MockResponse().setBody("[" + release("v2.1.20", "Nozzlewise-2.1.20.apk") + "]")); s.start()
        assertTrue("no Linux version" in runCatching { Releases("k", s.url("/").toString().trimEnd('/')).newest() }.exceptionOrNull()!!.message!!) }
    @Test fun `only the right package goes in`() {
        val r = Release("99.0", "", 1, 9, null)
        assertNull(Updater.wrong(BuildConfig.APP to "99.0", r)); assertTrue("can read" in Updater.wrong(null, r)!!); assertTrue("isn't Nozzlewise" in Updater.wrong("other" to "99.0", r)!!)
        assertTrue("is version 98.0" in Updater.wrong(BuildConfig.APP to "98.0", r)!!); assertTrue("isn't newer" in Updater.wrong(BuildConfig.APP to "0.0.1", r.copy(version = "0.0.1"))!!)
    }
    @Test fun `reads what a package holds`() { assertEquals("nozzlewise" to "0.2.7", Pack.read("Package: nozzlewise\nVersion: 0.2.7\n")); assertNull(Pack.read("Package: nozzlewise\n")); assertNull(Pack.read(""))
        assertEquals("nozzlewise-u1" to "0.2.7", Pack.read("Name            : nozzlewise-u1\nVersion         : 0.2.7-1\nDescription     : Name: x\n")) }
    @Test fun `says why it didn't go in`() {
        assertNull(Updater.why(126, "")); assertTrue("password" in Updater.why(127, "")!!)
        assertTrue(Updater.why(100, "Reading\nE: Unable to lock\nbye\n")!!.endsWith("E: Unable to lock")); assertTrue(Updater.why(1, "")!!.endsWith("error 1"))
    }
    @Test fun `a new AppImage takes the old one's place`() {
        val d = java.nio.file.Files.createTempDirectory("swap").toFile(); val new = java.io.File(d, "new").apply { writeText("new") }; val old = java.io.File(d, "My app.AppImage").apply { writeText("old") }
        Pack.swap(new, old); assertEquals("new", old.readText()); assertTrue(old.canExecute()); assertEquals(2, d.list()!!.size); assertNull(Pack.AppImage.inside(old)); d.deleteRecursively()
    }
    @Test fun `knows the router behind each connection`() {
        val t = "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\nwlan0\t00000000\t0101A8C0\t0003\t0\t0\t600\t00000000\t0\t0\t0\neth0\t00000000\tFE00A8C0\t0003\t0\t0\t100\t00000000\t0\t0\t0\neth0\t0000A8C0\t00000000\t0001\t0\t0\t100\t00FFFFFF\t0\t0\t0\n"
        assertEquals(listOf("eth0" to "192.168.0.254", "wlan0" to "192.168.1.1"), Nets.routers(t).toList()); assertEquals(0, Nets.routers("").size)
    }
}
