package app.printdeck

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class UpdaterTest {
    private val app = ByteArray(300_000) { (it * 7).toByte() }
    private val sum = MessageDigest.getInstance("SHA-256").digest(app).joinToString("") { "%02x".format(it) }
    private fun release(tag: String, asset: String = "PrintDeck.apk", more: String = "") = """{"tag_name":"$tag","body":"## New\r\n- **Walls** and `infill`"$more,"assets":[{"name":"notes.txt","id":1,"size":3},{"name":"$asset","id":42,"size":${app.size},"state":"uploaded","digest":"sha256:$sum"}]}"""
    private fun <T> with(vararg answers: MockResponse, f: (MockWebServer, String) -> T): T = MockWebServer().use { s -> answers.forEach(s::enqueue); s.start(); f(s, s.url("/").toString().trimEnd('/')) }
    private fun trouble(f: () -> Unit) = try { f(); "" } catch (e: UpdateError) { e.message!! }

    @Test fun `which version is newer`() {
        assertTrue(Release.newer("2.0.0", "1.34")); assertFalse(Release.newer("1.34", "2.0.0")); assertTrue(Release.newer("2.0.1", "2.0.0")); assertTrue(Release.newer("2.1.0", "2.0.1")); assertTrue(Release.newer("1.21", "1.20")); assertTrue(Release.newer("1.21", "1.9")); assertTrue(Release.newer("2.0", "1.99")); assertTrue(Release.newer("1.21.1", "1.21"))
        assertFalse(Release.newer("1.21", "1.21")); assertFalse(Release.newer("1.9", "1.21")); assertFalse(Release.newer("1.21.0", "1.21"))
    }

    @Test fun `finds the newest finished version that has an app`() = with(MockResponse().setBody("[" + listOf(release("v1.30", more = ",\"draft\":true"), release("v1.29", more = ",\"prerelease\":true"), release("v1.28", "source.zip"), release("v1.9"), release("v1.21"), release("v1.20")).joinToString(",") + "]")) { s, at ->
        val r = Releases("secret", at).newest(); assertEquals("1.21", r.version); assertEquals("New\n• Walls and infill", r.notes); assertEquals(42L, r.asset); assertEquals(sum, r.sha256)
        val q = s.takeRequest(); assertEquals("Bearer secret", q.getHeader("Authorization")); assertEquals("/repos/${Releases.REPO}/releases?per_page=20", q.path)
    }

    @Test fun `says what is wrong`() {
        fun say(code: Int, key: String, left: String? = null) = with(MockResponse().setResponseCode(code).apply { left?.let { setHeader("X-RateLimit-Remaining", it) } }) { s, at -> trouble { Releases(key, at).newest() }.also { if (key.isEmpty()) assertNull(s.takeRequest().getHeader("Authorization")) } }
        assertTrue((if (BuildConfig.U1) "no releases" else "without an access key") in say(404, "")); assertTrue((if (BuildConfig.U1) "no releases" else "can't see") in say(404, "k")); assertTrue("expired" in say(401, "k")); assertTrue("an hour" in say(403, "", "0")); assertTrue("503" in say(503, "k"))
        assertTrue("no release" in with(MockResponse().setBody("[]")) { _, at -> trouble { Releases("k", at).newest() } })
    }

    @Test fun `the key stays with GitHub when the download is passed on`() {
        val f = File.createTempFile("update", ".apk")
        try { with(MockResponse().setBody(Buffer().write(app))) { store, there -> with(MockResponse().setResponseCode(302).setHeader("Location", "$there/file")) { s, at ->
            var last = 0; Releases("secret", at).fetch(Release.from(JSONObject(release("v1.21")))!!, f) { last = it }
            assertEquals(100, last); assertArrayEquals(app, f.readBytes()); val q = s.takeRequest(); assertEquals("Bearer secret", q.getHeader("Authorization")); assertEquals("application/octet-stream", q.getHeader("Accept")); assertNull(store.takeRequest().getHeader("Authorization"))
        } } } finally { f.delete() }
    }

    /** GitHub answers for a renamed repository with 301 to its number, on the same address. */
    @Test fun `still updates after the repository is renamed`() {
        val f = File.createTempFile("update", ".apk")
        try { with(MockResponse().setBody(Buffer().write(app))) { store, there -> MockWebServer().use { s ->
            s.start(); val at = s.url("/").toString().trimEnd('/')
            fun moved(rest: String) = s.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "$at/repositories/7/releases$rest").setBody("{}"))
            moved("?per_page=20"); s.enqueue(MockResponse().setBody("[${release("v1.40", "Nozzlewise-1.40.apk")}]")); moved("/assets/42"); s.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$there/file"))
            val r = Releases("secret", at).newest(); assertEquals("1.40", r.version); Releases("secret", at).fetch(r, f) {}; assertArrayEquals(app, f.readBytes())
            repeat(4) { assertEquals("Bearer secret", s.takeRequest().getHeader("Authorization")) }; assertNull(store.takeRequest().getHeader("Authorization"))
        } } } finally { f.delete() }
    }

    @Test fun `a damaged download is thrown away`() {
        val r = Release.from(JSONObject(release("v1.21")))!!
        for (bad in listOf(app.copyOf(1000), app.copyOf(app.size + 5), app.copyOf().also { it[5]++ })) {
            val f = File.createTempFile("update", ".apk"); assertTrue("damaged" in with(MockResponse().setBody(Buffer().write(bad))) { _, at -> trouble { Releases("k", at).fetch(r, f) {} } }); assertFalse(f.exists())
        }
    }

    @Test fun `looks at every start, and again after ten minutes`() {
        val now = 1_766_000_000_000L; assertTrue(Updater.due(now, 0)); assertFalse(Updater.due(now, now)); assertFalse(Updater.due(now + 9 * 60_000, now)); assertTrue(Updater.due(now + 11 * 60_000, now))
        assertTrue(Updater.due(now - 60_000, now)) // the clock was set back
    }
}
