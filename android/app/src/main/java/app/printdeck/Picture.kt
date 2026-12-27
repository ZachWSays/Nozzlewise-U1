package app.printdeck

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A picture of one's own behind every page. [file] is a copy in the app's own folder. [x] and [y] say which point of it, from 0 to 1, sits in the
 * middle of the screen, and [zoom] how large it is, 1 being just large enough to fill the screen. [dark] and [light] are about its darkest and
 * brightest colour, from which follows how much of the page colour has to go over it for text to stay readable; [fade] may ask for more, in percent.
 */
data class Picture(val file: String, val dark: Int, val light: Int, val on: Boolean = true, val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f, val fade: Int = 30) {
    fun toJson(): JSONObject = JSONObject().put("file", file).put("dark", dark).put("light", light).put("on", on).put("zoom", zoom.toDouble()).put("x", x.toDouble()).put("y", y.toDouble()).put("fade", fade)

    /** The least fading, in percent, that keeps text readable on a page of colour [bg]. */
    fun least(bg: Int): Int {
        val text = if (Tint.isLight(bg)) 0 else 0xFFFFFF; val aim = min(6.0, Tint.contrast(text, bg) * 0.97)
        return (0..100).first { it == 100 || Tint.contrast(text, over(bg, it)) >= aim }
    }
    fun faded(bg: Int) = max(fade, least(bg))
    /** The colour in the faded picture that is hardest to read on. */
    fun worst(bg: Int) = over(bg, faded(bg))
    private fun over(bg: Int, percent: Int) = Tint.mix(if (Tint.isLight(bg)) dark else light, bg, percent / 100f)

    /** Where a picture of [iw] by [ih] lies on a screen of [w] by [h]. It never leaves a gap that it could fill. */
    fun place(w: Float, h: Float, iw: Int, ih: Int): Spot {
        val s = max(w / iw, h / ih) * zoom; val pw = iw * s; val ph = ih * s
        fun at(room: Float, size: Float, p: Float) = (room / 2 - p * size).coerceIn(min(0f, room - size), max(0f, room - size))
        return Spot(at(w, pw, x), at(h, ph, y), pw, ph)
    }
    /** Dragged by [dx] and [dy], and made [by] times as large around the point [fx], [fy]. */
    fun moved(w: Float, h: Float, iw: Int, ih: Int, dx: Float, dy: Float, by: Float, fx: Float = w / 2, fy: Float = h / 2): Picture {
        val z = (zoom * by).coerceIn(whole(w, h, iw, ih), MOST); val k = z / zoom; val a = place(w, h, iw, ih); val next = copy(zoom = z)
        val left = fx - (fx - a.left) * k + dx; val top = fy - (fy - a.top) * k + dy
        val b = next.copy(x = (w / 2 - left) / (a.width * k), y = (h / 2 - top) / (a.height * k)).place(w, h, iw, ih)
        return next.copy(x = (w / 2 - b.left) / b.width, y = (h / 2 - b.top) / b.height) // where it really ended up, so that dragging back answers at once
    }

    data class Spot(val left: Float, val top: Float, val width: Float, val height: Float)

    companion object {
        const val MOST = 6f
        private const val LONGEST = 2400
        private val NAME = Regex("background-\\d+\\.webp")
        /** The zoom at which the whole picture shows. */
        fun whole(w: Float, h: Float, iw: Int, ih: Int) = min(w / iw, h / ih) / max(w / iw, h / ih)

        /** Null for anything off, as this can come from a backup file that someone else made. */
        fun from(o: JSONObject): Picture? {
            fun f(k: String, d: Float, lo: Float, hi: Float) = o.optDouble(k, d.toDouble()).toFloat().let { if (it.isNaN()) d else it.coerceIn(lo, hi) }
            return Picture(o.optString("file").takeIf(NAME::matches) ?: return null, o.optInt("dark") and 0xFFFFFF, o.optInt("light", 0xFFFFFF) and 0xFFFFFF, o.optBoolean("on", true), f("zoom", 1f, 0.02f, MOST), f("x", 0.5f, -50f, 50f), f("y", 0.5f, -50f, 50f), o.optInt("fade", 30).coerceIn(0, 100))
        }

        fun file(ctx: Context, name: String) = File(ctx.filesDir, name)
        /** Throws away the copies of earlier pictures. */
        fun tidy(ctx: Context, keep: String?) { ctx.filesDir.listFiles { f -> NAME.matches(f.name) && f.name != keep }?.forEach { it.delete() } }

        /** Copies the picture at [from], upright and no larger than needed. Slow. */
        fun import(ctx: Context, from: Uri): Picture {
            val b = read(ctx, from); val name = "background-${System.currentTimeMillis()}.webp"; val part = File(ctx.cacheDir, "$name.part")
            try {
                @Suppress("DEPRECATION") part.outputStream().use { if (!b.compress(Bitmap.CompressFormat.WEBP, 88, it)) throw IOException("not written") }
                part.copyTo(file(ctx, name), true)
            } finally { part.delete() }
            val (dark, light) = range(b)
            return Picture(name, dark, light)
        }

        private fun read(ctx: Context, from: Uri): Bitmap {
            if (Build.VERSION.SDK_INT >= 28) try { return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, from)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = LONGEST / max(info.size.width, info.size.height).toFloat(); if (k < 1) d.setTargetSize(max(1, (info.size.width * k).roundToInt()), max(1, (info.size.height * k).roundToInt()))
            } } catch (_: IOException) { } // the older way may still read it
            fun <T> open(use: (java.io.InputStream) -> T): T = (ctx.contentResolver.openInputStream(from) ?: throw IOException("not there")).use(use)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; open { BitmapFactory.decodeStream(it, null, o) }
            o.inSampleSize = 1; while (max(o.outWidth, o.outHeight) / o.inSampleSize > LONGEST) o.inSampleSize *= 2
            o.inJustDecodeBounds = false; val b = open { BitmapFactory.decodeStream(it, null, o) } ?: throw IOException("not a picture")
            val turn = when (runCatching { open { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> return b }
            return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn) }, true)
        }

        /** About the darkest and the brightest colour, leaving out specks and see-through parts. */
        fun range(b: Bitmap): Pair<Int, Int> {
            val s = Bitmap.createScaledBitmap(b, 64, 64, true); val p = IntArray(64 * 64); s.getPixels(p, 0, 64, 0, 0, 64, 64)
            val c = p.filter { it ushr 24 > 127 }.map { it and 0xFFFFFF }.sortedBy(Tint::luminance).ifEmpty { listOf(0x808080) }
            return c[c.size / 100] to c[c.size - 1 - c.size / 100]
        }
    }
}
