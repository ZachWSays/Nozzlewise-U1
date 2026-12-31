package android.graphics

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong
import org.jetbrains.skia.Bitmap as Skia

/** A picture in memory. */
class Bitmap(val skia: Skia) {
    val width get() = skia.width; val height get() = skia.height

    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val b = skia.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), w * 4, x, y) ?: return
        var p = 0
        for (r in 0 until h) for (c in 0 until w) { out[offset + r * stride + c] = (b[p].toInt() and 255) or (b[p + 1].toInt() and 255 shl 8) or (b[p + 2].toInt() and 255 shl 16) or (b[p + 3].toInt() shl 24); p += 4 }
    }
    fun compress(f: CompressFormat, quality: Int, to: OutputStream): Boolean = Image.makeFromBitmap(skia).use { i -> i.encodeToData(f.skia, quality)?.use { to.write(it.bytes); true } ?: false }
    enum class CompressFormat(val skia: EncodedImageFormat) { PNG(EncodedImageFormat.PNG), JPEG(EncodedImageFormat.JPEG), WEBP(EncodedImageFormat.WEBP) }

    companion object {
        private val made = AtomicLong()
        /** Pictures live outside Java's own memory, so Java doesn't notice by itself that old camera pictures pile up. */
        fun room(w: Int, h: Int): Skia { if (made.addAndGet(w * h * 4L) > 384_000_000) { made.set(0); System.gc() }; return Skia().apply { if (!allocN32Pixels(w, h)) throw OutOfMemoryError("picture") } }
        private fun drawn(from: Bitmap, w: Int, h: Int, how: (Canvas) -> Unit): Bitmap { val out = room(w, h); out.erase(0); Canvas(out).use { c -> how(c); Image.makeFromBitmap(from.skia).use { i -> Paint().use { p -> c.drawImageRect(i, Rect.makeWH(from.width.toFloat(), from.height.toFloat()), Rect.makeWH(from.width.toFloat(), from.height.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), p, true) } } }; out.setImmutable(); return Bitmap(out) }
        fun createScaledBitmap(b: Bitmap, w: Int, h: Int, smooth: Boolean) = drawn(b, w, h) { it.scale(w.toFloat() / b.width, h.toFloat() / b.height) }
        /** The whole of [b], turned and mirrored by [m]. */
        fun createBitmap(b: Bitmap, x: Int, y: Int, w: Int, h: Int, m: Matrix, smooth: Boolean): Bitmap {
            require(x == 0 && y == 0 && w == b.width && h == b.height)
            val c = listOf(m.map(0f, 0f), m.map(w.toFloat(), 0f), m.map(0f, h.toFloat()), m.map(w.toFloat(), h.toFloat())); val l = c.minOf { it.first }; val t = c.minOf { it.second }
            return drawn(b, Math.round(c.maxOf { it.first } - l), Math.round(c.maxOf { it.second } - t)) { it.translate(-l, -t); it.concat(m.skia) }
        }
    }
}

/** Turning, mirroring and scaling, each done after what was asked before. */
class Matrix {
    var skia = Matrix33.IDENTITY; private set
    private fun then(m: Matrix33) { skia = m.makeConcat(skia) }
    private fun around(m: Matrix33, x: Float, y: Float) { then(Matrix33.makeTranslate(-x, -y)); then(m); then(Matrix33.makeTranslate(x, y)) }
    fun postScale(x: Float, y: Float) = then(Matrix33.makeScale(x, y))
    fun postScale(x: Float, y: Float, cx: Float, cy: Float) = around(Matrix33.makeScale(x, y), cx, cy)
    fun postRotate(d: Float) = then(Matrix33.makeRotate(d))
    fun postRotate(d: Float, cx: Float, cy: Float) = around(Matrix33.makeRotate(d), cx, cy)
    internal fun map(x: Float, y: Float) = skia.mat.let { (it[0] * x + it[1] * y + it[2]) to (it[3] * x + it[4] * y + it[5]) }
}

object BitmapFactory {
    class Options { var inJustDecodeBounds = false; var inSampleSize = 1; var outWidth = -1; var outHeight = -1 }

    fun decodeByteArray(b: ByteArray, from: Int, n: Int, o: Options? = null): Bitmap? = runCatching {
        Data.makeFromBytes(b, from, n).use { d ->
            if (o?.inJustDecodeBounds == true) { Codec.makeFromData(d).use { o.outWidth = it.width; o.outHeight = it.height }; return null }
            val whole = Codec.makeFromData(d).use { c -> Bitmap.room(c.width, c.height).also { c.readPixels(it, 0) } }
            val k = o?.inSampleSize ?: 1
            if (k <= 1) Bitmap(whole.apply { setImmutable() }) else whole.use { Bitmap.createScaledBitmap(Bitmap(it), maxOf(1, it.width / k), maxOf(1, it.height / k), true) }
        }
    }.getOrNull()
    fun decodeStream(s: InputStream, pad: Any?, o: Options?): Bitmap? = s.readBytes().let { decodeByteArray(it, 0, it.size, o) }
    fun decodeFile(path: String): Bitmap? = runCatching { java.io.File(path).readBytes() }.getOrNull()?.let { decodeByteArray(it, 0, it.size) }
}

object Color {
    fun colorToHSV(c: Int, out: FloatArray) { java.awt.Color.RGBtoHSB(c shr 16 and 255, c shr 8 and 255, c and 255, out); out[0] *= 360 }
    fun HSVToColor(v: FloatArray): Int = java.awt.Color.HSBtoRGB(v[0] / 360, v[1], v[2])
}

/** Where a decoder puts its pictures, and a view takes them from. */
class SurfaceTexture { @Volatile var show: ((Skia) -> Unit)? = null }
