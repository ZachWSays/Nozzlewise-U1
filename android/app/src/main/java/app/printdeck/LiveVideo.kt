package app.printdeck

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import okhttp3.Call
import okhttp3.Response
import okio.BufferedSource
import java.io.IOException

/** Splits a raw H.264 byte stream into whole pictures, each ready for a decoder. */
class AnnexB(private val onPicture: (ByteArray) -> Unit) {
    private var buf = ByteArray(256 * 1024)
    private var len = 0
    private var scan = 0
    private var hasPicture = false

    fun feed(data: ByteArray, n: Int) {
        if (len + n > buf.size) {
            if (len + n > 8 * 1024 * 1024) throw IOException("Not a video stream")
            buf = buf.copyOf(maxOf(buf.size * 2, len + n))
        }
        System.arraycopy(data, 0, buf, len, n); len += n
        // A start code, the unit's header and one payload byte are needed to judge a boundary.
        while (scan + 5 <= len) {
            if (buf[scan + 2] > 1) { scan += 3; continue }
            if (buf[scan].toInt() != 0 || buf[scan + 1].toInt() != 0 || buf[scan + 2].toInt() != 1) { scan++; continue }
            val type = buf[scan + 3].toInt() and 31
            val coded = type == 1 || type == 5
            val startsPicture = type in 6..9 || coded && buf[scan + 4] < 0 // first_mb_in_slice == 0
            if (hasPicture && startsPicture) {
                val cut = if (scan > 0 && buf[scan - 1].toInt() == 0) scan - 1 else scan
                onPicture(buf.copyOf(cut))
                System.arraycopy(buf, cut, buf, 0, len - cut)
                len -= cut; scan -= cut; hasPicture = false
            }
            if (coded) hasPicture = true
            scan += 4
        }
    }

    companion object {
        /** The bytes of the first unit of [type] in a picture, without its start code. */
        fun unit(p: ByteArray, type: Int): ByteArray? {
            fun code(i: Int) = p[i].toInt() == 0 && p[i + 1].toInt() == 0 && p[i + 2].toInt() == 1
            var i = 0
            while (i + 3 < p.size) {
                if (code(i) && (p[i + 3].toInt() and 31) == type) {
                    var e = i + 4
                    while (e + 2 < p.size && !(p[e].toInt() == 0 && p[e + 1].toInt() == 0 && p[e + 2] in 0..1)) e++
                    return p.copyOfRange(i + 3, if (e + 2 >= p.size) p.size else e)
                }
                i++
            }
            return null
        }

        /** Picture width and height from a sequence parameter set. */
        fun size(sps: ByteArray): Pair<Int, Int> {
            val d = ArrayList<Byte>()
            for (i in sps.indices) if (!(i >= 2 && sps[i].toInt() == 3 && sps[i - 1].toInt() == 0 && sps[i - 2].toInt() == 0)) d += sps[i]
            var bit = 8
            fun u(n: Int): Int { var v = 0; repeat(n) { v = v shl 1 or (d[bit shr 3].toInt() shr (7 - (bit and 7)) and 1); bit++ }; return v }
            fun ue(): Int { var z = 0; while (u(1) == 0 && z < 31) z++; return (1 shl z) - 1 + u(z) }
            fun se() { ue() }
            val profile = u(8); u(16); ue()
            var chroma = 1
            if (profile in setOf(100, 110, 122, 244, 44, 83, 86, 118, 128)) {
                chroma = ue(); if (chroma == 3) u(1)
                ue(); ue(); u(1)
                if (u(1) == 1) repeat(if (chroma == 3) 12 else 8) { k ->
                    if (u(1) == 1) { var last = 8; var next = 8; repeat(if (k < 6) 16 else 64) { if (next != 0) { val c = ue(); next = (last + (if (c % 2 == 1) (c + 1) / 2 else -c / 2) + 256) % 256 }; if (next != 0) last = next } }
                }
            }
            ue()
            when (ue()) { 0 -> ue(); 1 -> { u(1); se(); se(); repeat(ue()) { se() } } }
            ue(); u(1)
            val w = (ue() + 1) * 16; val mapH = ue() + 1; val frames = u(1)
            if (frames == 0) u(1)
            u(1)
            val h = mapH * 16 * (2 - frames)
            if (u(1) == 0) return w to h
            val cx = if (chroma == 1 || chroma == 2) 2 else 1; val cy = (if (chroma == 1) 2 else 1) * (2 - frames)
            val l = ue(); val r = ue(); val t = ue(); val b = ue()
            return w - (l + r) * cx to h - (t + b) * cy
        }
    }
}

/** Reads one picture at a time from a "multipart/x-mixed-replace" camera stream. */
class MjpegReader(private val src: BufferedSource) {
    fun next(): ByteArray {
        var length = -1L
        var headers = false
        while (true) {
            val line = src.readUtf8LineStrict(4096)
            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toLong()
            if (line.startsWith("Content-Type:", true)) headers = true
            if (line.isEmpty() && headers) break
        }
        if (length > 16 * 1024 * 1024) throw IOException("Not a camera stream")
        if (length > 0) return src.readByteArray(length)
        // Some cameras leave the length out: read up to the JPEG end marker followed by the next boundary.
        val end = src.indexOf(END)
        if (end < 0) throw IOException("The camera stream ended")
        return src.readByteArray(end + 2)
    }
    private companion object { val END = okio.ByteString.of(0xFF.toByte(), 0xD9.toByte(), 13, 10, '-'.code.toByte(), '-'.code.toByte()) }
}

object LiveVideo {
    /** Runs a blocking stream, closing it at once when the screen goes away. */
    suspend fun <T> stream(call: Call, read: suspend (Response) -> T): T = coroutineScope {
        val closer = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                call.execute().use { r -> if (!r.isSuccessful) throw IOException("The camera answered ${r.code}"); read(r) }
            }
        } finally { closer.cancel() }
    }

    /** Decodes H.264 straight onto [surface] with the phone's video hardware until the stream ends. */
    suspend fun playH264(call: Call, surface: Surface, onSize: (Int, Int) -> Unit, onPicture: () -> Unit): Unit = stream(call) { r ->
        if (r.header("Content-Type").orEmpty().startsWith("text/")) throw IOException("Not a video stream")
        val job = kotlinx.coroutines.currentCoroutineContext()
        var codec: MediaCodec? = null
        var time = 0L
        val info = MediaCodec.BufferInfo()
        try {
            val parser = AnnexB { p ->
                val c = codec ?: run {
                    val sps = AnnexB.unit(p, 7) ?: return@AnnexB // wait for the first complete picture
                    val (w, h) = AnnexB.size(sps)
                    onSize(w, h)
                    val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
                        setInteger(MediaFormat.KEY_PRIORITY, 0)
                        if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    }
                    MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { codec = it; it.configure(f, surface, null, 0); it.start() }
                }
                var queued = false
                while (!queued) {
                    job.ensureActive()
                    val i = c.dequeueInputBuffer(20_000)
                    if (i >= 0) {
                        c.getInputBuffer(i)!!.apply { clear(); put(p) }
                        time += 40_000
                        c.queueInputBuffer(i, 0, p.size, time, 0); queued = true
                    }
                    while (true) {
                        val o = c.dequeueOutputBuffer(info, 0)
                        if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                        if (o >= 0) { c.releaseOutputBuffer(o, true); onPicture() }
                    }
                }
            }
            val chunk = ByteArray(32 * 1024)
            val input = r.body!!.byteStream()
            while (true) { job.ensureActive(); val n = input.read(chunk); if (n < 0) break; parser.feed(chunk, n) }
            throw IOException("The camera stream ended")
        } finally { codec?.let { runCatching { it.stop() }; it.release() } }
    }
}
