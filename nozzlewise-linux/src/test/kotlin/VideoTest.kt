package app.printdeck

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.jetbrains.skia.Bitmap as Skia

class VideoTest {
    /** Decodes a file and gives the last picture. */
    private fun play(bytes: ByteArray): Pair<Int, Skia?> {
        var last: Skia? = null; var n = 0; val s = Surface(SurfaceTexture().apply { show = { last = it; n++ } })
        val c = MediaCodec.createDecoderByType("video/avc"); c.configure(MediaFormat.createVideoFormat("video/avc", 0, 0), s, null, 0); c.start()
        val all = ArrayList<ByteArray>(); val a = AnnexB { all += it }
        var at = 0; while (at < bytes.size) { val k = minOf(4096, bytes.size - at); a.feed(bytes.copyOfRange(at, at + k), k); at += k }
        val info = MediaCodec.BufferInfo()
        for (u in all) { val b = c.getInputBuffer(c.dequeueInputBuffer(0))!!; b.clear(); b.put(u); c.queueInputBuffer(0, 0, u.size, 0, 0); while (true) { val i = c.dequeueOutputBuffer(info, 0); if (i < 0) break; c.releaseOutputBuffer(i, true) } }
        c.stop(); c.release(); return n to last
    }
    @Test fun `H264 comes out as pictures with color`() {
        val (n, p) = play(java.io.File("src/test/resources/small.h264").readBytes())
        assertTrue("$n pictures", n > 3); assertEquals(640 to 360, p!!.width to p.height)
        val seen = (0 until 360 step 20).flatMap { y -> (0 until 640 step 20).map { x -> p.getColor(x, y) } }.toSet()
        assertTrue("${seen.size} colors", seen.size > 5); assertTrue(seen.all { it ushr 24 == 255 })
    }
}
