package app.printdeck

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scores a camera frame from 0 (fine) to 1 (failing) with PrintGuard's "Light" model, on the phone.
 * Model: Copyright (C) 2026 Oliver Bravery, AGPL-3.0-only, https://github.com/oliverbravery/PrintGuard
 */
class PrintVision(model: ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) })
    private val input = session.inputNames.first()

    /** @param rgb packed 0xRRGGBB pixels, row by row. A wide frame is scored as overlapping squares; the worst one counts. */
    @Synchronized
    fun risk(rgb: IntArray, w: Int, h: Int): Float = squares(w, h).maxOf { (x, y, side) -> score(prepare(rgb, w, x, y, side)) }

    private fun score(chw: FloatArray): Float =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { t ->
            session.run(mapOf(input to t)).use { r -> (r[0] as OnnxTensor).floatBuffer.get(0) }
        }

    override fun close() = session.close()

    companion object {
        const val SIZE = 256
        private const val RESIZE = 293
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        fun squares(w: Int, h: Int): List<Triple<Int, Int, Int>> {
            val short = min(w, h); val long = max(w, h)
            val span = min(long, short * 4)
            val ratio = span.toDouble() / short
            val starts = if (ratio <= 1.2) listOf((long - short) / 2) else {
                val n = ceil((ratio - 0.2) / 0.8).toInt()
                // Edge to edge, plus the centre, where the print usually is.
                (List(n) { (long - span) / 2 + (it * (span - short).toDouble() / (n - 1)).roundToInt() } + (long - short) / 2).distinct()
            }
            return starts.map { if (w >= h) Triple(it, 0, short) else Triple(0, it, short) }
        }

        /** Antialiased bilinear resize to 293 px, centre crop to 256 px, normalise: the steps the model was trained with. */
        fun prepare(rgb: IntArray, stride: Int, x0: Int, y0: Int, side: Int): FloatArray {
            val scale = side.toDouble() / RESIZE
            val support = max(1.0, scale)
            val off = ((RESIZE - SIZE) / 2.0).roundToInt()
            val from = IntArray(SIZE)
            val weights = Array(SIZE) { i ->
                val c = (i + off + 0.5) * scale
                val a = max(0, floor(c - support + 0.5).toInt()); val b = min(side, floor(c + support + 0.5).toInt())
                from[i] = a
                val k = DoubleArray(b - a) { j -> max(0.0, 1 - kotlin.math.abs((a + j + 0.5 - c) / support)) }
                val sum = k.sum()
                FloatArray(k.size) { (k[it] / sum).toFloat() }
            }
            val rows = Array(3) { FloatArray(SIZE * side) }
            for (y in 0 until side) for (i in 0 until SIZE) {
                var r = 0f; var g = 0f; var b = 0f
                val k = weights[i]; var p = (y0 + y) * stride + x0 + from[i]
                for (v in k) { val c = rgb[p++]; r += v * (c shr 16 and 255); g += v * (c shr 8 and 255); b += v * (c and 255) }
                val o = y * SIZE + i
                rows[0][o] = r; rows[1][o] = g; rows[2][o] = b
            }
            val out = FloatArray(3 * SIZE * SIZE)
            for (c in 0..2) for (i in 0 until SIZE) {
                val k = weights[i]
                for (x in 0 until SIZE) {
                    var v = 0f
                    for (j in k.indices) v += k[j] * rows[c][(from[i] + j) * SIZE + x]
                    out[(c * SIZE + i) * SIZE + x] = (v / 255f - MEAN[c]) / STD[c]
                }
            }
            return out
        }
    }
}
