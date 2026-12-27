package app.printdeck

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The picture of a print that Orca puts at the top of a file, for the printer's own screen and for Nozzlewise. The engine leaves it to the
 * app around it. Drawn without the graphics chip, seen from the front and above, on nothing.
 */
class Preview private constructor(private val argb: IntArray) {
    /** This picture [wide] by [high], the print as large as fits. */
    fun scaled(wide: Int, high: Int): IntArray {
        val side = min(wide, high); val dx = (wide - side) / 2; val dy = (high - side) / 2; val out = IntArray(wide * high)
        for (y in 0 until side) for (x in 0 until side) {
            val x0 = x * SIDE / side; val x1 = max(x0 + 1, (x + 1) * SIDE / side); val y0 = y * SIDE / side; val y1 = max(y0 + 1, (y + 1) * SIDE / side)
            var a = 0; var r = 0; var g = 0; var b = 0
            for (v in y0 until y1) for (u in x0 until x1) { val c = argb[v * SIDE + u]; if (c != 0) { a++; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 } }
            if (a > 0) out[(y + dy) * wide + x + dx] = (a * 255 / ((y1 - y0) * (x1 - x0)) shl 24) or (r / a shl 16) or (g / a shl 8) or b / a
        }
        return out
    }

    /** The lines that go into the file, for each of the [sizes] a printer preset asks for. */
    fun block(sizes: List<Pair<Int, Int>>) = buildString {
        append("; THUMBNAIL_BLOCK_START\n")
        for ((w, h) in sizes) {
            val text = Base64.getEncoder().encodeToString(png(scaled(w, h), w, h))
            append("\n;\n; thumbnail begin ${w}x$h ${text.length}\n"); text.chunked(78).forEach { append("; ").append(it).append('\n') }; append("; thumbnail end\n;\n")
        }
        append("\n; THUMBNAIL_BLOCK_END\n")
    }

    companion object {
        private const val SIDE = 900 // three times the usual 300, for smooth edges
        private const val MOST = 6_000_000

        /** Reads Orca's "48x48/PNG, 300x300/PNG". Every picture is a PNG, which is what Klipper screens read. */
        fun sizes(setting: String): List<Pair<Int, Int>> =
            Regex("(\\d+)\\s*[xX]\\s*(\\d+)").findAll(setting).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.filter { it.first in 16..1024 && it.second in 16..1024 }.distinct().take(6).toList()
                .ifEmpty { listOf(48 to 48, 300 to 300) }

        /** Draws triangles as they stand, at each of the [spots]. [tone] says which of the [colours] each has, the first without it. */
        fun of(p: java.nio.FloatBuffer, t: Turned, k: Double, spots: List<Spot>, tone: ByteArray?, colours: List<Int>): Preview {
            val triangles = p.capacity() / 9; val at = if (spots.size.toLong() * triangles > MOST) spots.take(1) else spots
            val turn = Math.toRadians(35.0); val tilt = Math.toRadians(30.0); val c = cos(turn); val s = sin(turn); val ct = cos(tilt); val st = sin(tilt)
            // Across, up and towards the eye.
            fun u(x: Double, y: Double) = x * c + y * s
            fun back(x: Double, y: Double) = -x * s + y * c
            fun v(x: Double, y: Double, z: Double) = back(x, y) * st + z * ct
            fun d(x: Double, y: Double, z: Double) = -back(x, y) * ct + z * st
            val turned = t.turn
            fun corner(i: Int, to: DoubleArray) {
                val a = p.get(3 * i).toDouble(); val b = p.get(3 * i + 1).toDouble(); val e = p.get(3 * i + 2).toDouble()
                val x = (turned.x(a, b, e) - t.low[0]) * k; val y = (turned.y(a, b, e) - t.low[1]) * k; val z = (turned.z(a, b, e) - t.low[2]) * k
                to[0] = u(x, y); to[1] = v(x, y, z); to[2] = d(x, y, z)
            }
            val q = DoubleArray(3); var u0 = 1e18; var u1 = -1e18; var v0 = 1e18; var v1 = -1e18
            for (i in 0 until triangles * 3) { corner(i, q); u0 = min(u0, q[0]); u1 = max(u1, q[0]); v0 = min(v0, q[1]); v1 = max(v1, q[1]) }
            val du = at.map { u(it.x, it.y) }; val dv = at.map { v(it.x, it.y, 0.0) }; val dd = at.map { d(it.x, it.y, 0.0) }
            val left = u0 + du.min(); val right = u1 + du.max(); val low = v0 + dv.min(); val high = v1 + dv.max()
            val scale = SIDE * 0.92 / max(max(right - left, high - low), 1e-6)
            val ox = SIDE / 2.0 - (left + right) / 2 * scale; val oy = SIDE / 2.0 + (low + high) / 2 * scale

            val argb = IntArray(SIDE * SIDE); val depth = FloatArray(SIDE * SIDE) { Float.NEGATIVE_INFINITY }
            val bases = colours.map(::visible)
            val a = DoubleArray(3); val b = DoubleArray(3); val e = DoubleArray(3)
            for (n in 0 until triangles) {
                corner(3 * n, a); corner(3 * n + 1, b); corner(3 * n + 2, e)
                val ax = b[0] - a[0]; val ay = b[1] - a[1]; val az = b[2] - a[2]; val bx = e[0] - a[0]; val by = e[1] - a[1]; val bz = e[2] - a[2]
                var nx = ay * bz - az * by; var ny = az * bx - ax * bz; var nz = ax * by - ay * bx
                val long = sqrt(nx * nx + ny * ny + nz * nz); if (long == 0.0 || abs(nz) < 1e-12 * long) continue
                val way = if (nz < 0) -1 / long else 1 / long; nx *= way; ny *= way; nz *= way // some models have faces inside out
                val light = (0.46 + 0.6 * max(0.0, -0.40 * nx + 0.72 * ny + 0.57 * nz)).coerceAtMost(1.08)
                val base = bases[tone?.get(n)?.toInt() ?: 0]; fun part(s: Int) = ((base shr s and 255) * light).roundToInt().coerceAtMost(255)
                val paint = (255 shl 24) or (part(16) shl 16) or (part(8) shl 8) or part(0)
                for (copy in at.indices) {
                    val x0 = ox + (a[0] + du[copy]) * scale; val y0 = oy - (a[1] + dv[copy]) * scale; val x1 = ox + (b[0] + du[copy]) * scale; val y1 = oy - (b[1] + dv[copy]) * scale
                    val x2 = ox + (e[0] + du[copy]) * scale; val y2 = oy - (e[1] + dv[copy]) * scale
                    val area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0); if (area == 0.0) continue
                    val za = a[2] + dd[copy]; val zb = b[2] + dd[copy]; val zc = e[2] + dd[copy]
                    for (y in max(0, ceil(min(y0, min(y1, y2)) - 0.5).toInt())..min(SIDE - 1, floor(max(y0, max(y1, y2)) - 0.5).toInt()))
                        for (x in max(0, ceil(min(x0, min(x1, x2)) - 0.5).toInt())..min(SIDE - 1, floor(max(x0, max(x1, x2)) - 0.5).toInt())) {
                            val px = x + 0.5; val py = y + 0.5
                            val wb = ((px - x0) * (y2 - y0) - (x2 - x0) * (py - y0)) / area; val wc = ((x1 - x0) * (py - y0) - (px - x0) * (y1 - y0)) / area
                            if (wb < -1e-9 || wc < -1e-9 || wb + wc > 1 + 1e-9) continue
                            val z = (za + wb * (zb - za) + wc * (zc - za)).toFloat(); val i = y * SIDE + x
                            if (z > depth[i]) { depth[i] = z; argb[i] = paint }
                        }
                }
            }
            return Preview(argb)
        }

        /** Printer screens are dark, so a black spool is drawn grey. */
        private fun visible(c: Int): Int {
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; val bright = max(r, max(g, b)); if (bright >= 110) return c
            val up = 110 - bright; return (r + up shl 16) or (g + up shl 8) or (b + up)
        }

        fun png(argb: IntArray, wide: Int, high: Int): ByteArray {
            val raw = ByteArray(high * (wide * 4 + 1)); var n = 0
            for (y in 0 until high) { raw[n++] = 0; for (x in 0 until wide) { val c = argb[y * wide + x]; raw[n++] = (c shr 16).toByte(); raw[n++] = (c shr 8).toByte(); raw[n++] = c.toByte(); raw[n++] = (c ushr 24).toByte() } }
            val packed = ByteArrayOutputStream(); val z = Deflater(9).apply { setInput(raw); finish() }; val buf = ByteArray(16384)
            while (!z.finished()) packed.write(buf, 0, z.deflate(buf)); z.end()
            val out = ByteArrayOutputStream(); val o = DataOutputStream(out)
            fun chunk(kind: String, data: ByteArray) { val body = kind.toByteArray() + data; o.writeInt(data.size); o.write(body); o.writeInt(CRC32().apply { update(body) }.value.toInt()) }
            o.write(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))
            chunk("IHDR", ByteArrayOutputStream().also { h -> DataOutputStream(h).run { writeInt(wide); writeInt(high); write(byteArrayOf(8, 6, 0, 0, 0)) } }.toByteArray())
            chunk("IDAT", packed.toByteArray()); chunk("IEND", ByteArray(0))
            return out.toByteArray()
        }
    }
}
