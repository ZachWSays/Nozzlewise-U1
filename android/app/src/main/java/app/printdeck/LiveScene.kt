package app.printdeck

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A print as far as it has come. Lines before [line] are printed, and [part] of that one; what comes after is drawn as glass. [shell] is [path] without what can't be seen.
 * [nozzle] is where the working toolhead is, number [head] of [heads], which has the colours loaded in each. The others wait at the back, at the height of [dock].
 * [colours] go by the file's own numbers, and [gone] has a bit for each object that is skipped.
 */
class LiveScene(val eye: Eye, val bed: Bed, val path: Toolpath, val shell: Toolpath, val line: Int, val part: Float, val nozzle: Now?, val head: Int, val heads: List<Int?>, val dock: Double, val colours: List<Int>, val gone: IntArray) {
    /** Whether a new picture would look the same. */
    fun same(o: LiveScene?) = o != null && eye == o.eye && path === o.path && line == o.line && part == o.part && nozzle == o.nozzle && head == o.head && heads == o.heads && dock == o.dock && colours == o.colours && gone.contentEquals(o.gone) && bed == o.bed
}

object LiveShaders {
    const val PAPER = 0x16111D
    /** As [Shaders.LINE], lit by the hot nozzle too. As glass it is all one colour. */
    const val LINE = """#version 300 es
precision highp float;
layout(location=0) in vec4 aCorner;
layout(location=1) in vec4 aEnds;
layout(location=2) in vec4 aShape;
uniform mat4 uEye;
uniform vec3 uBack, uSpools[16], uHot;
uniform float uGlass, uHeat;
uniform int uGone[8];
out vec3 vColor;
void main() {
  int w = int(aShape.w + 0.5);
  int part = w >> 8;
  if (part > 0 && ((uGone[part >> 5] >> (part & 31)) & 1) == 1) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); vColor = vec3(0.0); return; }
  vec2 run = aEnds.zw - aEnds.xy;
  float far = length(run);
  vec2 d = far > 0.0 ? run / far : vec2(1.0, 0.0);
  vec2 s = vec2(-d.y, d.x);
  vec3 size = aShape.xyz * ${Toolpath.STEP};
  float out_ = aCorner.x * 2.0 - 1.0;
  vec2 p = mix(aEnds.xy, aEnds.zw, aCorner.x) + (s * aCorner.y + d * out_ * aCorner.w) * size.y * 0.5;
  float z = size.x + (aCorner.z - 1.0) * size.z * 0.5;
  vec3 n = normalize(vec3(s * aCorner.y + d * out_ * aCorner.w, aCorner.z));
  float l = 0.45 + 0.3 * max(dot(n, uBack), 0.0) + 0.3 * max(dot(n, normalize(vec3(-0.35, -0.45, 0.82))), 0.0);
  float r = length(vec3(p, z) - uHot);
  vec3 warm = uHeat * (vec3(1.0, 0.36, 0.08) * 0.55 * exp(-r / 7.0) + vec3(1.0, 0.75, 0.4) * 0.7 * exp(-r / 1.6));
  vColor = uGlass > 0.5 ? vec3(0.62, 0.58, 0.80) * (0.35 + 0.9 * l) : uSpools[(w >> 4) & 15] * l * 0.94 + warm;
  gl_Position = uEye * vec4(p, z, 1.0);
}"""
    const val CLEAR = """#version 300 es
precision highp float;
in vec3 vColor;
uniform float uAlpha;
out vec4 color;
void main() { color = vec4(vColor * uAlpha, uAlpha); }"""
    /** A toolhead, moved to where it is. Corners with an x above 1 in their colour take that of its spool. */
    const val SOLID = """#version 300 es
precision highp float;
layout(location=0) in vec3 aAt;
layout(location=1) in vec3 aWay;
layout(location=2) in vec3 aTint;
uniform mat4 uEye;
uniform vec3 uAt, uSpool, uBack, uHot;
uniform float uHeat;
out vec3 vColor;
void main() {
  vec3 p = aAt + uAt;
  float l = 0.34 + 0.45 * max(dot(aWay, uBack), 0.0) + 0.4 * max(dot(aWay, normalize(vec3(-0.35, -0.45, 0.82))), 0.0);
  vColor = (aTint.x > 1.0 ? uSpool : aTint) * l + uHeat * vec3(1.0, 0.36, 0.08) * 0.6 * exp(-length(p - uHot) / 9.0);
  gl_Position = uEye * vec4(p, 1.0);
}"""
    const val GLOW = """#version 300 es
precision highp float;
layout(location=0) in vec3 aAt;
uniform mat4 uEye;
uniform vec3 uHot, uSize;
out vec2 vAt;
void main() { vAt = aAt.xy; vec4 p = uEye * vec4(uHot, 1.0); p.xy += aAt.xy * uSize.xy; gl_Position = p; }"""
    const val LIGHT = """#version 300 es
precision highp float;
in vec2 vAt;
uniform vec3 uSize;
out vec4 color;
void main() { color = vec4(vec3(1.0, 0.42, 0.12) * pow(max(0.0, 1.0 - length(vAt)), 2.6) * uSize.z, 0.0); }"""
}

/** Simple bodies made of triangles: for each corner where it is, which way it faces and its colour. */
class Body {
    private val out = ArrayList<Float>()
    private fun side(a: FloatArray, b: FloatArray, c: FloatArray, k: FloatArray) {
        val u = FloatArray(3) { b[it] - a[it] }; val v = FloatArray(3) { c[it] - a[it] }; val n = floatArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        val long = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]); if (long == 0f) return
        for (p in listOf(a, b, c)) { p.forEach { out += it }; n.forEach { out += it / long }; k.forEach { out += it } }
    }
    /** From one outline to another above it with as many corners, closed at both ends. */
    fun between(low: List<FloatArray>, high: List<FloatArray>, k: FloatArray) {
        for (i in low.indices) { val j = (i + 1) % low.size; side(low[i], low[j], high[j], k); side(low[i], high[j], high[i], k) }
        for (i in 1 until low.size - 1) { side(high[0], high[i], high[i + 1], k); side(low[0], low[i + 1], low[i], k) }
    }
    fun done() = out.toFloatArray()

    companion object {
        private val WHITE = floatArrayOf(.86f, .85f, .90f); private val DARK = floatArrayOf(.17f, .16f, .20f); private val BRASS = floatArrayOf(.86f, .62f, .28f); val SPOOL = floatArrayOf(2f, 0f, 0f)
        const val EACH = 36
        private fun turn(steps: Int, r: Float, f: (Float, Float) -> FloatArray) = List(steps) { val a = it * 2 * PI / steps; f((r * cos(a)).toFloat(), (r * sin(a)).toFloat()) }
        private fun round(r: Float, z: Float) = turn(20, r) { x, y -> floatArrayOf(x, y, z) }
        private fun box(w: Float, d: Float, r: Float, z: Float) = listOf(Triple(1, 1, 0), Triple(-1, 1, 90), Triple(-1, -1, 180), Triple(1, -1, 270)).flatMap { (sx, sy, from) -> List(6) { i -> val a = Math.toRadians(from + i * 18.0); floatArrayOf((sx * (w / 2 - r) + r * cos(a)).toFloat(), (sy * (d / 2 - r) + r * sin(a)).toFloat(), z) } }

        /** A toolhead with the tip of its nozzle at 0. With [strand], filament goes in at the top. Its front shows the colour of the spool. */
        fun head(strand: Boolean): FloatArray {
            val b = Body(); b.between(round(.45f, 0f), round(1.7f, 2.1f), BRASS); b.between(round(2.5f, 2.1f), round(2.5f, 3.4f), BRASS); b.between(box(9.8f, 9f, 1.6f, 3.4f), box(9.8f, 9f, 1.6f, 7.4f), DARK)
            b.between(box(14f, 14f, 3.3f, 7.4f), box(20.5f, 20.5f, 4f, 11.5f), WHITE); b.between(box(20.5f, 20.5f, 4f, 11.5f), box(20.5f, 20.5f, 4f, 36f), WHITE); b.between(box(20.5f, 20.5f, 4f, 36f), box(15.6f, 15.6f, 4f, 39.4f), WHITE); b.between(round(3.3f, 39.4f), round(3.3f, 42.6f), DARK)
            if (strand) b.between(round(1.3f, 42.6f), round(1.3f, 54f), SPOOL)
            fun disc(r: Float, y: Float, k: FloatArray) = b.between(turn(28, r) { x, z -> floatArrayOf(x, -10.1f, 24.6f + z) }, turn(28, r) { x, z -> floatArrayOf(x, y, 24.6f + z) }, k)
            disc(7f, -10.7f, DARK); disc(5.6f, -11.1f, SPOOL)
            return b.done()
        }
        /** What the waiting toolheads hang from, as wide as the bed and with its middle at 0. */
        fun rail(wide: Float): FloatArray { val b = Body(); fun at(z: Float) = listOf(-.38f to 0f, .38f to 0f, .38f to 5f, -.38f to 5f).map { (x, y) -> floatArrayOf(x * wide, y, z) }
            b.between(at(0f), at(7f), floatArrayOf(.23f, .21f, .28f)); return b.done() }
    }
}

/** Draws a [LiveScene]. */
class LiveDrawer(broken: () -> Unit) : Drawer(broken) {
    @Volatile var scene: LiveScene? = null
    private var flat = 0; private var line = 0; private var solid = 0; private var glow = 0
    private var bar = 0; private var full = 0; private var bare = 0; private var fullMany = 0; private var bareMany = 0; private var spot = 0; private var one = 0
    private var plate = 0; private var gridPoints = 0; private var rail = 0; private var railMany = 0; private var plateOf: Bed? = null
    private var lines = IntArray(0); private var skin = IntArray(0); private var linesOf: Toolpath? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        plate = 0; rail = 0; plateOf = null; lines = IntArray(0); skin = IntArray(0); linesOf = null; dead = false
        guard {
            flat = program(Shaders.MODEL, Shaders.FLAT); line = program(LiveShaders.LINE, LiveShaders.CLEAR); solid = program(LiveShaders.SOLID, LiveShaders.CLEAR); glow = program(LiveShaders.GLOW, LiveShaders.LIGHT)
            bar = buffer(floats(Shaders.BAR)); Body.head(true).let { full = buffer(floats(it)); fullMany = it.size / 9 }; Body.head(false).let { bare = buffer(floats(it)); bareMany = it.size / 9 }
            spot = buffer(floats(floatArrayOf(-1f, -1f, 0f, 1f, -1f, 0f, -1f, 1f, 0f, 1f, 1f, 0f))); one = buffer(ByteBuffer.allocateDirect(Toolpath.EACH), Toolpath.EACH)
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDepthFunc(GLES30.GL_LEQUAL)
    }

    override fun onDrawFrame(gl: GL10?) {
        val c = Shaders.rgb(LiveShaders.PAPER); GLES30.glClearColor(c[0], c[1], c[2], 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val s = scene; if (s != null && !dead) guard { draw(s) }
    }

    private fun draw(s: LiveScene) {
        val p = s.path; val eye = s.eye.matrix(wide.toDouble() / high); val back = FloatArray(3) { s.eye.back[it].toFloat() }; val b = s.bed
        if (plateOf != b) {
            drop(plate); drop(rail); val g = Shaders.grid(b); gridPoints = g.size / 3; val e = floatArrayOf(b.left.toFloat(), b.front.toFloat(), .02f, b.right.toFloat(), b.front.toFloat(), .02f, b.right.toFloat(), b.back.toFloat(), .02f, b.left.toFloat(), b.back.toFloat(), .02f, b.left.toFloat(), b.front.toFloat(), .02f)
            plate = buffer(floats(Shaders.sheet(b) + g + e)); Body.rail(b.wide.toFloat()).let { rail = buffer(floats(it)); railMany = it.size / 9 }; plateOf = b
        }
        if (linesOf !== p) { (lines + skin).forEach(::drop); lines = IntArray(0); skin = IntArray(0); linesOf = null; lines = IntArray(p.chunks.size) { buffer(p.chunks[it], p.chunks[it].capacity()) }; skin = IntArray(s.shell.chunks.size) { buffer(s.shell.chunks[it], s.shell.chunks[it].capacity()) }; linesOf = p }

        val n = s.nozzle; val hot = floatArrayOf(n?.x?.toFloat() ?: 0f, n?.y?.toFloat() ?: 0f, n?.z?.toFloat() ?: 0f); val heat = if (n?.hot == true) 1f else 0f
        GLES30.glUseProgram(flat); set(flat, "uEye", eye); set(flat, "uPlace", STILL); points(plate)
        if (s.eye.pitch > 0) { color(flat, 0x1E1828); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4) }
        color(flat, 0x38304F); GLES30.glDrawArrays(GLES30.GL_LINES, 4, gridPoints); color(flat, 0x735CAD); GLES30.glDrawArrays(GLES30.GL_LINE_STRIP, 4 + gridPoints, 5)

        GLES30.glUseProgram(solid); set(solid, "uEye", eye); GLES30.glUniform3fv(at(solid, "uBack"), 1, back, 0); GLES30.glUniform3fv(at(solid, "uHot"), 1, hot, 0); GLES30.glUniform1f(at(solid, "uHeat"), heat); GLES30.glUniform1f(at(solid, "uAlpha"), 1f)
        if (s.heads.size > 1) {
            body(rail, railMany, floatArrayOf(((b.left + b.right) / 2).toFloat(), b.back.toFloat() + 18f, s.dock.toFloat() + 35f), 0)
            s.heads.forEachIndexed { i, c -> if (i != s.head || n == null) toolhead(c, waiting(b, i, s.heads.size, s.dock)) }
        }

        // The layers near the top are all there, as one can look down between their lines. Of the ones below only the outside is.
        val done = s.line.coerceIn(0, p.total); val layer = p.layerOf(done.coerceAtMost(p.total - 1)); val deep = (layer - DEEP).coerceAtLeast(0)
        GLES30.glUseProgram(line); set(line, "uEye", eye); GLES30.glUniform3fv(at(line, "uBack"), 1, back, 0); GLES30.glUniform3fv(at(line, "uHot"), 1, hot, 0); GLES30.glUniform1f(at(line, "uHeat"), heat)
        FloatArray(48) { i -> Shaders.rgb(Shaders.lit(s.colours.getOrElse(i / 3) { s.colours.lastOrNull() ?: 0x9A80E0 }))[i % 3] }.let { GLES30.glUniform3fv(at(line, "uSpools"), 16, it, 0) }
        GLES30.glUniform1iv(at(line, "uGone"), 8, s.gone, 0); GLES30.glUniform1f(at(line, "uGlass"), 0f); GLES30.glUniform1f(at(line, "uAlpha"), 1f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bar); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribDivisor(1, 1); GLES30.glVertexAttribDivisor(2, 1)
        run(skin, 0, s.shell.starts[deep], 24); run(lines, p.starts[deep], done, 48)
        if (done < p.total && s.part > 0) { // the line it is at, as far as it has come
            val o = ByteBuffer.allocateDirect(Toolpath.EACH).order(ByteOrder.nativeOrder()); val f = p.chunks[done / Toolpath.CHUNK]; val from = done % Toolpath.CHUNK * Toolpath.EACH; for (i in 0 until Toolpath.EACH) o.put(i, f.get(from + i))
            o.putFloat(8, p.end(done, 0) + (p.end(done, 2) - p.end(done, 0)) * s.part); o.putFloat(12, p.end(done, 1) + (p.end(done, 3) - p.end(done, 1)) * s.part)
            drop(one); one = buffer(o, Toolpath.EACH); run(intArrayOf(one), 0, 1, 48)
        }
        // What is still to come: first only how far away it is, so that just the nearest side of the glass gets drawn.
        val next = s.shell.starts[(layer + 1).coerceAtMost(p.layers)]
        if (next < s.shell.total) {
            GLES30.glUniform1f(at(line, "uGlass"), 1f); GLES30.glUniform1f(at(line, "uAlpha"), 0.3f)
            behind { run(skin, next, s.shell.total, 24) }
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA); run(skin, next, s.shell.total, 24); GLES30.glDisable(GLES30.GL_BLEND)
        }
        GLES30.glVertexAttribDivisor(1, 0); GLES30.glVertexAttribDivisor(2, 0); GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(2)

        if (n != null) { // the working toolhead, see-through and always in front
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT); GLES30.glUseProgram(solid); GLES30.glUniform1f(at(solid, "uAlpha"), 0.5f); val c = s.heads.getOrNull(s.head)
            behind { toolhead(c, hot) }
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA); toolhead(c, hot)
            if (n.hot) {
                GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE); GLES30.glUseProgram(glow); set(glow, "uEye", eye); GLES30.glUniform3fv(at(glow, "uHot"), 1, hot, 0); points(spot)
                for ((r, k) in listOf(26f to .55f, 6f to 1f)) { GLES30.glUniform3fv(at(glow, "uSize"), 1, floatArrayOf(r * 3.17f * high / wide, r * 3.17f, k), 0); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4) }
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            }
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    /** Only how far away it is, and a hair further than that: worked out twice, the same place doesn't always come out quite the same. */
    private fun behind(f: () -> Unit) { GLES30.glColorMask(false, false, false, false); GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(1f, 4f); f(); GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glColorMask(true, true, true, true) }

    private fun toolhead(c: Int?, at: FloatArray) = if (c != null) body(full, fullMany, at, Shaders.lit(c)) else body(bare, bareMany, at, 0x4A4654)
    private fun body(b: Int, many: Int, at: FloatArray, spool: Int) {
        GLES30.glUniform3fv(at(solid, "uAt"), 1, at, 0); GLES30.glUniform3fv(at(solid, "uSpool"), 1, Shaders.rgb(spool), 0); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b)
        for (i in 0..2) { GLES30.glEnableVertexAttribArray(i); GLES30.glVertexAttribPointer(i, 3, GLES30.GL_FLOAT, false, Body.EACH, i * 12) }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, many); GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(2)
    }
    /** The printed lines [from] up to [to], which lie spread over several buffers. */
    private fun run(of: IntArray, from: Int, to: Int, corners: Int) {
        var i = from
        while (i < to) {
            val k = i / Toolpath.CHUNK; val first = i % Toolpath.CHUNK; val many = minOf(to - i, Toolpath.CHUNK - first); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, of[k])
            GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, Toolpath.EACH, first * Toolpath.EACH); GLES30.glVertexAttribPointer(2, 4, GLES30.GL_UNSIGNED_SHORT, false, Toolpath.EACH, first * Toolpath.EACH + 16)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, corners, many); i += many
        }
    }

    companion object {
        /** So many layers down everything is drawn. */
        private const val DEEP = 20
        private val STILL = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        /** Where a toolhead that isn't needed waits. */
        fun waiting(b: Bed, i: Int, many: Int, dock: Double) = floatArrayOf((b.left + b.wide * (i + 1.0) / (many + 1)).toFloat(), b.back.toFloat() + 7f, dock.toFloat())
    }
}
