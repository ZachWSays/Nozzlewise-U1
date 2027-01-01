package android.graphics

import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

class Bitmap(val skia: org.jetbrains.skia.Bitmap) {
    val width get() = skia.width; val height get() = skia.height
    fun getPixels(into: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val b = skia.readPixels(ImageInfo(ColorInfo(ColorType.BGRA_8888, ColorAlphaType.UNPREMUL, ColorSpace.sRGB), w, h), w * 4, x, y) ?: return
        for (r in 0 until h) for (c in 0 until w) { val i = (r * w + c) * 4; into[offset + r * stride + c] = (b[i].toInt() and 255) or (b[i + 1].toInt() and 255 shl 8) or (b[i + 2].toInt() and 255 shl 16) or (b[i + 3].toInt() and 255 shl 24) }
    }
}
object BitmapFactory {
    fun decodeByteArray(b: ByteArray, offset: Int, length: Int): Bitmap? = runCatching { Bitmap(org.jetbrains.skia.Bitmap.makeFromImage(Image.makeFromEncoded(b))) }.getOrNull()
}
object Color {
    fun colorToHSV(c: Int, into: FloatArray) {
        val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f; val max = maxOf(r, g, b); val span = max - minOf(r, g, b)
        val h = if (span == 0f) 0f else 60 * when (max) { r -> (g - b) / span; g -> 2 + (b - r) / span; else -> 4 + (r - g) / span }
        into[0] = if (h < 0) h + 360 else h; into[1] = if (max == 0f) 0f else span / max; into[2] = max
    }
}
