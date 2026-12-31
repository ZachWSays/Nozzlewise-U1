package android.media

import android.view.Surface
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.*
import org.bytedeco.ffmpeg.global.avutil.*
import org.bytedeco.ffmpeg.global.swscale.*
import org.bytedeco.ffmpeg.swscale.SwsContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.DoublePointer
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

class MediaFormat private constructor(val width: Int, val height: Int) {
    fun setInteger(k: String, v: Int) {}
    companion object { const val MIMETYPE_VIDEO_AVC = "video/avc"; const val KEY_MAX_INPUT_SIZE = "max-input-size"; const val KEY_PRIORITY = "priority"; const val KEY_LOW_LATENCY = "low-latency"
        fun createVideoFormat(mime: String, w: Int, h: Int) = MediaFormat(w, h) }
}

/** Android's video decoder as far as the camera uses it, with FFmpeg's H.264 decoder doing the work. Used by one thread at a time. */
class MediaCodec private constructor() {
    class BufferInfo
    private val ctx: AVCodecContext; private val packet: AVPacket = av_packet_alloc(); private val frame: AVFrame = av_frame_alloc()
    private var sws: SwsContext? = null; private var shape = Triple(0, 0, 0)
    private val input = ByteBuffer.allocateDirect(2 * 1024 * 1024); private var surface: Surface? = null; private var held = false

    init {
        av_log_set_level(AV_LOG_FATAL)
        val c = avcodec_find_decoder(AV_CODEC_ID_H264) ?: throw IOException("No H.264 decoder")
        ctx = avcodec_alloc_context3(c); ctx.flags(ctx.flags() or AV_CODEC_FLAG_LOW_DELAY); ctx.thread_type(AVCodecContext.FF_THREAD_SLICE); ctx.thread_count(2) // whole pictures in parallel would each wait for the next ones
        if (avcodec_open2(ctx, c, null as org.bytedeco.ffmpeg.avutil.AVDictionary?) < 0) { release(); throw IOException("The H.264 decoder didn't start") }
    }
    fun configure(f: MediaFormat, s: Surface?, crypto: Any?, flags: Int) { surface = s }
    fun start() {}
    fun stop() {}
    fun dequeueInputBuffer(wait: Long) = 0
    fun getInputBuffer(i: Int): ByteBuffer? = input
    fun queueInputBuffer(i: Int, offset: Int, size: Int, time: Long, flags: Int) {
        if (av_new_packet(packet, size) < 0) throw IOException("No memory for video")
        input.position(offset).limit(offset + size); packet.data().capacity(size.toLong()).asByteBuffer().put(input); input.clear()
        avcodec_send_packet(ctx, packet); av_packet_unref(packet) // a damaged picture is skipped; the next whole one puts it right
    }
    fun dequeueOutputBuffer(info: BufferInfo, wait: Long): Int { if (!held) held = avcodec_receive_frame(ctx, frame) == 0; return if (held) 0 else INFO_TRY_AGAIN_LATER }
    fun releaseOutputBuffer(i: Int, render: Boolean) { if (held && render) draw(); held = false; av_frame_unref(frame) }

    private fun draw() {
        val to = surface ?: return; val w = frame.width(); val h = frame.height(); val now = Triple(w, h, frame.format())
        if (sws == null || now != shape) {
            sws?.let(::sws_freeContext); shape = now
            sws = sws_getContext(w, h, frame.format(), w, h, AV_PIX_FMT_BGRA, SWS_BILINEAR, null, null, null as DoublePointer?) ?: throw IOException("Unknown kind of video")
            // Cameras differ in how they store colors. What the stream says counts; without a word, large pictures are usually BT.709.
            val space = sws_getCoefficients(if (frame.colorspace() == AVCOL_SPC_BT709 || frame.colorspace() == AVCOL_SPC_UNSPECIFIED && h >= 720) SWS_CS_ITU709 else SWS_CS_ITU601); val full = if (frame.color_range() == AVCOL_RANGE_JPEG || frame.format() == AV_PIX_FMT_YUVJ420P) 1 else 0
            sws_setColorspaceDetails(sws, space, full, space, 1, 0, 1 shl 16, 1 shl 16)
        }
        val b = to.next(w, h); val pix = b.peekPixels() ?: return
        BytePointer(object : org.bytedeco.javacpp.Pointer() { init { address = pix.addr } }).use { p ->
            org.bytedeco.javacpp.PointerPointer<BytePointer>(4L).use { data -> org.bytedeco.javacpp.IntPointer(4L).use { line ->
                data.put(0L, p); line.put(0L, pix.rowBytes)
                if (sws_scale(sws, frame.data(), frame.linesize(), 0, h, data, line) < 0) throw IOException("Couldn't read the video's colors")
            } }
        }
        b.notifyPixelsChanged(); to.show(b)
    }
    fun release() { sws?.let(::sws_freeContext); sws = null; av_frame_free(frame); av_packet_free(packet); avcodec_free_context(ctx) }

    companion object { const val INFO_TRY_AGAIN_LATER = -1; fun createDecoderByType(mime: String) = MediaCodec() }
}

/** Only what says which way up a photo is. */
class ExifInterface(s: InputStream) {
    private val turn = runCatching { Data.makeFromBytes(s.readBytes()).use { d -> Codec.makeFromData(d).use { it.encodedOrigin.ordinal } } }.getOrDefault(1)
    fun getAttributeInt(k: String, otherwise: Int) = if (turn == 0) otherwise else turn
    companion object { const val TAG_ORIENTATION = "Orientation" }
}
