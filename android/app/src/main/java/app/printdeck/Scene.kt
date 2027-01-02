package app.printdeck

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/** Where the owner looks from. [yaw] 0 is from the front of the printer, [pitch] 90 from straight above. Angles in degrees, the rest in mm. */
data class Eye(val yaw: Double, val pitch: Double, val far: Double, val x: Double, val y: Double, val z: Double) {
    private val a = Math.toRadians(yaw); private val b = Math.toRadians(pitch)
    /** From what is looked at towards the eye. */
    val back = doubleArrayOf(sin(a) * cos(b), -cos(a) * cos(b), sin(b))
    private val right = doubleArrayOf(cos(a), sin(a), 0.0)
    private val up = doubleArrayOf(-sin(a) * sin(b), cos(a) * sin(b), cos(b))
    private val at = doubleArrayOf(x + back[0] * far, y + back[1] * far, z + back[2] * far)

    fun orbit(dx: Double, dy: Double) = copy(yaw = (yaw - dx * 0.35) % 360, pitch = (pitch + dy * 0.35).coerceIn(-80.0, 89.0))
    /** Two fingers: [dx] and [dy] are pixels on a view [high] pixels high. */
    fun pinch(zoom: Double, dx: Double, dy: Double, high: Int): Eye {
        val s = 2 * far * TAN / high
        return copy(far = (far / zoom).coerceIn(15.0, 1500.0), x = (x - (right[0] * dx - up[0] * dy) * s).coerceIn(-600.0, 600.0), y = (y - (right[1] * dx - up[1] * dy) * s).coerceIn(-600.0, 600.0), z = (z + up[2] * dy * s).coerceIn(-100.0, 500.0))
    }

    /** Two fingers with their middle at [cx], [cy] after moving by [dx], [dy]. What is between them stays there, also while they zoom. */
    fun slide(zoom: Double, dx: Double, dy: Double, cx: Double, cy: Double, wide: Int, high: Int) = zoom(zoom, cx - dx, cy - dy, wide, high).pinch(1.0, dx, dy, high)
    fun zoom(zoom: Double, cx: Double, cy: Double, wide: Int, high: Int): Eye { val by = ((far / zoom).coerceIn(15.0, 1500.0)).let { far / it }; return pinch(by, (cx - wide / 2.0) * (1 - by) / by, (cy - high / 2.0) * (1 - by) / by, high) }
    /** How many pixels a millimetre takes at this distance from the eye, straight ahead. */
    fun pixels(away: Double, high: Int) = high / (2 * TAN * max(away, 0.1))

    /** What turns printer coordinates into places on the screen, column by column as OpenGL wants it. */
    fun matrix(aspect: Double): FloatArray {
        val near = max(1.0, far * 0.04); val end = far + 1500
        val rows = arrayOf(row(right, 1 / (TAN * aspect)), row(up, 1 / TAN), row(back, (end + near) / (near - end)).also { it[3] += 2 * end * near / (near - end) }, row(back, -1.0))
        return FloatArray(16) { rows[it % 4][it / 4].toFloat() }
    }
    /** From the same side, so near that all [points] just fit between these edges of the picture, which go from -1 to 1. */
    fun framed(points: List<DoubleArray>, aspect: Double, left: Double, right: Double, low: Double, high: Double): Eye {
        var e = this
        repeat(12) {
            val m = e.matrix(aspect); var x0 = 1e9; var x1 = -1e9; var y0 = 1e9; var y1 = -1e9
            for (p in points) { val on = { r: Int -> m[r] * p[0] + m[r + 4] * p[1] + m[r + 8] * p[2] + m[r + 12] }; val w = on(3).coerceAtLeast(1.0); val u = on(0) / w; val v = on(1) / w; x0 = minOf(x0, u); x1 = max(x1, u); y0 = minOf(y0, v); y1 = max(y1, v) }
            val k = max((x1 - x0) / (right - left), (y1 - y0) / (high - low)).coerceIn(0.5, 2.0)
            e = e.pinch(1.0, ((left + right) / 2 * k - (x0 + x1) / 2) * 500 * aspect, -((low + high) / 2 * k - (y0 + y1) / 2) * 500, 1000).let { it.copy(far = (it.far * k).coerceIn(15.0, 1500.0)) }
        }
        return e
    }
    private fun row(v: DoubleArray, k: Double) = doubleArrayOf(v[0] * k, v[1] * k, v[2] * k, -(v[0] * at[0] + v[1] * at[1] + v[2] * at[2]) * k)

    /** The line of sight through a point on the screen, as where it starts and which way it goes. */
    fun ray(px: Double, py: Double, wide: Int, high: Int): Pair<DoubleArray, DoubleArray> {
        val u = (2 * px / wide - 1) * TAN * wide / high; val v = (1 - 2 * py / high) * TAN
        return at to DoubleArray(3) { right[it] * u + up[it] * v - back[it] }
    }
    /** Where that line meets the bed, or null when it doesn't in any useful place. */
    fun onBed(px: Double, py: Double, wide: Int, high: Int): Pair<Double, Double>? {
        val (o, d) = ray(px, py, wide, high); val t = -o[2] / d[2]
        return if (t.isFinite() && t > 0 && t < 3000) o[0] + d[0] * t to o[1] + d[1] * t else null
    }

    companion object {
        private val TAN = tan(Math.toRadians(17.5))
        /** Far enough back to see a ball of this size around a point. */
        fun seeing(x: Double, y: Double, z: Double, radius: Double, aspect: Double, yaw: Double = -25.0, pitch: Double = 35.0) =
            Eye(yaw, pitch, (radius / sin(atan(TAN * minOf(1.0, aspect)))).coerceIn(15.0, 1500.0), x, y, z)
    }
}

/** Turns the model file's coordinates into the printer's for one copy, column by column. */
fun Turned.matrix(percent: Double, at: Spot): FloatArray {
    val k = percent / 100; val m = turn.m; val move = doubleArrayOf(at.x - low[0] * k, at.y - low[1] * k, -low[2] * k)
    return FloatArray(16) { i -> val c = i / 4; val r = i % 4; (if (r == 3) (if (c == 3) 1.0 else 0.0) else if (c == 3) move[r] else m[r * 3 + c] * k).toFloat() }
}

/** The face of the model under a line of sight, as the way it points on the bed, or null. */
fun Mesh.face(t: Turned, percent: Double, spots: List<Spot>, o: DoubleArray, d: DoubleArray): DoubleArray? = faceAt(t, percent, spots, o, d)?.second
/** A line of sight in the model file's own coordinates, for the copy at [at]. One step along it is as far as before. */
fun Turned.sight(percent: Double, at: Spot, o: DoubleArray, d: DoubleArray): Pair<DoubleArray, DoubleArray> {
    val k = percent / 100; val i = turn.back(); fun back(v: DoubleArray) = doubleArrayOf(i.x(v[0], v[1], v[2]), i.y(v[0], v[1], v[2]), i.z(v[0], v[1], v[2]))
    return back(doubleArrayOf((o[0] - at.x) / k + low[0], (o[1] - at.y) / k + low[1], o[2] / k + low[2])) to back(DoubleArray(3) { d[it] / k })
}
/** The same, with which triangle it is. */
fun Mesh.faceAt(t: Turned, percent: Double, spots: List<Spot>, o: DoubleArray, d: DoubleArray): Pair<Int, DoubleArray>? {
    val (triangle, _) = spots.mapNotNull { s -> t.sight(percent, s, o, d).let { (a, b) -> hit(a, b) } }.minByOrNull { it.second } ?: return null
    val n = facing(FloatArray(9).also { f -> for (c in 0..2) { val x = xyz.get(9 * triangle + 3 * c).toDouble(); val y = xyz.get(9 * triangle + 3 * c + 1).toDouble(); val z = xyz.get(9 * triangle + 3 * c + 2).toDouble(); f[3 * c] = t.turn.x(x, y, z).toFloat(); f[3 * c + 1] = t.turn.y(x, y, z).toFloat(); f[3 * c + 2] = t.turn.z(x, y, z).toFloat() } }); if (n.all { it == 0f }) return null
    val w = DoubleArray(3) { n[it].toDouble() }
    return triangle to if (w[0] * d[0] + w[1] * d[1] + w[2] * d[2] > 0) DoubleArray(3) { -w[it] } else w // some files have their triangles inside out
}

/** Something painted on a model, drawn over it at each of its [copies]. */
class Coat(val look: Drawn, val copies: List<FloatArray>)

/** A piece of the model drawn by itself: [count] points of it from [from] on, or all with none, at [place]. A [wrong] one is red. */
class Chunk(val place: FloatArray, val from: Int = 0, val count: Int? = null, val wrong: Boolean = false)

/** Where a model is going to be cut: across [axis] at [at] mm on the bed. A half that isn't kept is drawn faintly. */
class Knife(val axis: Int, val at: Double, val low: Boolean, val high: Boolean)

/**
 * Everything in one picture. Colors are 0xRRGGBB. [tints] are those of the model's filaments, or none to draw it all in [body]. With [spools], by nozzle,
 * the layers are in the colors they print in. [tower] is the room kept for the tower, drawn in [ground] with an edge in [edge].
 * [coats] are what is painted on the model, for its supports or in color, in the colors [dyes], which are [glow] times as bright as the model's own. [parts], if there are any, are drawn instead of the [copies], the wrong ones in
 * [alarm]. [ring] goes around what is being moved, as a strip of points. The [knife] shows as a line around the model, and [ghosts] as see-through shapes over it.
 */
class Scene(val eye: Eye, val bed: Bed, val mesh: Mesh?, val copies: List<FloatArray>, val path: Toolpath?, val layer: Int, val paper: Int, val plate: Int, val line: Int, val body: Int, val tints: List<Int> = emptyList(), val spools: List<Int> = emptyList(), val tower: DoubleArray? = null, val edge: Int = body, val ground: Int = plate, val coats: List<Coat> = emptyList(), val dyes: List<Int> = emptyList(), val glow: Float = 1.4f, val parts: List<Chunk> = emptyList(), val alarm: Int = body, val ring: FloatArray? = null, val knife: Knife? = null, val ghosts: List<Ghost> = emptyList(), /** Gives each line a color of its own, in place of the other two ways. */ val shades: Shades? = null)

object Shaders {
    const val MODEL = """#version 300 es
precision highp float;
layout(location=0) in vec3 aAt;
layout(location=1) in float aTone;
uniform mat4 uEye, uPlace;
out vec3 vAt;
flat out int vTone;
void main() { vec4 p = uPlace * vec4(aAt, 1.0); vAt = p.xyz; vTone = int(aTone + 0.5); gl_Position = uEye * p; }"""
    /** The way each triangle faces is worked out from its slope on the screen, so the file's own arrows needn't be right or kept. */
    const val FACET = """#version 300 es
precision highp float;
in vec3 vAt;
flat in int vTone;
uniform vec3 uTints[32], uBack, uPaper, uEdge;
// Without a cut, all of this is zero.
uniform vec3 uKnife, uFade;
out vec4 color;
void main() {
  vec3 n = normalize(cross(dFdx(vAt), dFdy(vAt)));
  if (dot(n, uBack) < 0.0) n = -n;
  float l = 0.38 + 0.42 * max(dot(n, uBack), 0.0) + 0.24 * max(dot(n, normalize(vec3(-0.35, -0.45, 0.82))), 0.0);
  color = vec4(uTints[vTone] * l, 1.0);
  if (dot(uKnife, uKnife) > 0.5) {
    float d = dot(uKnife, vAt) - uFade.z;
    color.rgb = mix(color.rgb, uPaper, d < 0.0 ? uFade.x : uFade.y);
    if (abs(d) < fwidth(d) * 1.6) color.rgb = uEdge;
  }
}"""
    /** See-through, and lit like the model. */
    const val GHOST = """#version 300 es
precision highp float;
in vec3 vAt;
flat in int vTone;
uniform vec3 uColor, uBack;
uniform float uAlpha;
out vec4 color;
void main() {
  vec3 n = normalize(cross(dFdx(vAt), dFdy(vAt)));
  float l = 0.62 + 0.42 * abs(dot(n, uBack));
  color = vec4(min(uColor * l, vec3(1.0)) * uAlpha, uAlpha);
}"""
    const val FLAT = """#version 300 es
precision highp float;
uniform vec3 uColor;
out vec4 color;
void main() { color = vec4(uColor, 1.0); }"""
    /** One printed line, stretched from a small four-sided bar with a point at each end. */
    const val LINE = """#version 300 es
precision highp float;
layout(location=0) in vec4 aCorner;
layout(location=1) in vec4 aEnds;
layout(location=2) in vec4 aShape;
layout(location=3) in float aShade;
uniform mat4 uEye;
uniform vec3 uBack, uKinds[16], uSpools[4], uRamp[${Ramp.COLORS}];
uniform float uTop, uDim;
uniform int uByNozzle;
out vec3 vColor;
void main() {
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
  int w = int(aShape.w + 0.5);
  float r = aShade / 255.0 * ${Ramp.COLORS - 1}.0; int a = min(int(r), ${Ramp.COLORS - 2});
  vColor = (uByNozzle == 2 ? mix(uRamp[a], uRamp[a + 1], r - float(a)) : uByNozzle == 1 ? uSpools[(w >> 4) & 3] : uKinds[w & 15]) * l * (size.x < uTop ? (uByNozzle == 2 ? max(uDim, 0.85) : uDim) : 1.0);
  gl_Position = uEye * vec4(p, z, 1.0);
}"""
    const val PLAIN = """#version 300 es
precision highp float;
in vec3 vColor;
out vec4 color;
void main() { color = vec4(vColor, 1.0); }"""

    /** The bar's corners as triangles: which end, sideways, up, and whether it is the point beyond the end. The points come last and can be left out. */
    val BAR: FloatArray = run {
        val ring = listOf(-1f to 0f, 0f to 1f, 1f to 0f, 0f to -1f); val out = ArrayList<Float>()
        fun add(end: Float, r: Pair<Float, Float>, tip: Float) { out += listOf(end, r.first, r.second, tip) }
        for (i in 0..3) { val a = ring[i]; val b = ring[(i + 1) % 4]; add(0f, a, 0f); add(1f, a, 0f); add(1f, b, 0f); add(0f, a, 0f); add(1f, b, 0f); add(0f, b, 0f) }
        for (e in 0..1) for (i in 0..3) { add(e.toFloat(), ring[i], 0f); add(e.toFloat(), ring[(i + 1) % 4], 0f); add(e.toFloat(), 0f to 0f, 1f) }
        out.toFloatArray()
    }

    /** The bed's grid: a line every 10 mm, counted from the front left corner, and the edges. */
    fun grid(b: Bed): FloatArray {
        val out = ArrayList<Float>()
        fun line(x0: Double, y0: Double, x1: Double, y1: Double) { out += listOf(x0.toFloat(), y0.toFloat(), 0f, x1.toFloat(), y1.toFloat(), 0f) }
        for (i in 0..(b.wide / 10).toInt()) line(b.left + i * 10, b.front, b.left + i * 10, b.back)
        for (i in 0..(b.deep / 10).toInt()) line(b.left, b.front + i * 10, b.right, b.front + i * 10)
        line(b.right, b.front, b.right, b.back); line(b.left, b.back, b.right, b.back)
        return out.toFloatArray()
    }
    fun sheet(b: Bed) = floatArrayOf(b.left.toFloat(), b.front.toFloat(), -0.15f, b.right.toFloat(), b.front.toFloat(), -0.15f, b.left.toFloat(), b.back.toFloat(), -0.15f, b.right.toFloat(), b.back.toFloat(), -0.15f)
    /** A filament's color, with very dark ones lifted: pure black shows no light or shadow, so no shape. */
    fun lit(c: Int): Int { val v = listOf(c shr 16 and 255, c shr 8 and 255, c and 255); val up = (56 - v.max()).coerceAtLeast(0); return v.fold(0) { a, x -> (a shl 8) or (x + up) } }
    fun rgb(c: Int) = floatArrayOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
}

/** What drawing with OpenGL takes. All of it runs on OpenGL's own thread. */
abstract class Drawer(private val broken: () -> Unit) : GLSurfaceView.Renderer {
    protected var wide = 1; protected var high = 1; protected var dead = false
    protected class Failed(why: String) : Exception(why)
    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { wide = w; high = h; GLES30.glViewport(0, 0, w, h) }
    protected fun guard(f: () -> Unit) { try { f() } catch (e: Failed) { android.util.Log.e("PrintDeck", "3D view: ${e.message}"); dead = true; broken() } }

    protected fun at(p: Int, name: String) = GLES30.glGetUniformLocation(p, name)
    protected fun set(p: Int, name: String, m: FloatArray) = GLES30.glUniformMatrix4fv(at(p, name), 1, false, m, 0)
    protected fun color(p: Int, c: Int) = GLES30.glUniform3fv(at(p, "uColor"), 1, Shaders.rgb(c), 0)
    protected fun points(b: Int) { GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0) }
    protected fun drop(b: Int) { if (b != 0) GLES30.glDeleteBuffers(1, intArrayOf(b), 0) }
    protected fun floats(a: FloatArray) = Mesh.room(a.size).apply { put(a); rewind() }
    protected fun buffer(b: java.nio.FloatBuffer) = buffer(b, b.capacity() * 4)
    protected fun buffer(b: java.nio.Buffer, bytes: Int): Int {
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit
        val id = IntArray(1); GLES30.glGenBuffers(1, id, 0); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes, b, GLES30.GL_STATIC_DRAW)
        if (GLES30.glGetError() != GLES30.GL_NO_ERROR) { drop(id[0]); throw Failed("no room for $bytes bytes") }
        return id[0]
    }
    protected fun program(vertex: String, fragment: String): Int {
        val p = GLES30.glCreateProgram(); val ok = IntArray(1)
        for ((kind, text) in listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val s = GLES30.glCreateShader(kind); GLES30.glShaderSource(s, text); GLES30.glCompileShader(s); GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) throw Failed(GLES30.glGetShaderInfoLog(s)); GLES30.glAttachShader(p, s); GLES30.glDeleteShader(s)
        }
        GLES30.glLinkProgram(p); GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0); if (ok[0] == 0) throw Failed(GLES30.glGetProgramInfoLog(p))
        return p
    }
}

/** Draws [scene] each time it is asked to. */
class SceneDrawer(broken: () -> Unit) : Drawer(broken) {
    @Volatile var scene: Scene? = null
    private var model = 0; private var flat = 0; private var line = 0; private var glass = 0
    private val shapes = HashMap<FloatArray, Int>()
    private var bar = 0; private var body = 0; private var bodyOf: java.nio.FloatBuffer? = null; private var tones = 0
    /** What is painted, with its places and its tones in the graphics memory. */
    private var coats = HashMap<Drawn, Pair<Int, Int>>()
    private var plate = 0; private var plateOf: Bed? = null; private var gridPoints = 0
    private var lines = IntArray(0); private var linesOf: Toolpath? = null; private var shades = IntArray(0); private var shadesOf: Shades? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new surface has lost everything that was put in the graphics memory.
        bodyOf = null; plateOf = null; linesOf = null; coats.clear(); shapes.clear(); lines = IntArray(0); shadesOf = null; shades = IntArray(0); body = 0; tones = 0; plate = 0; dead = false
        guard {
            model = program(Shaders.MODEL, Shaders.FACET); flat = program(Shaders.MODEL, Shaders.FLAT); line = program(Shaders.LINE, Shaders.PLAIN); glass = program(Shaders.MODEL, Shaders.GHOST)
            bar = buffer(floats(Shaders.BAR))
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    override fun onDrawFrame(gl: GL10?) {
        val s = scene
        val c = Shaders.rgb(s?.paper ?: 0); GLES30.glClearColor(c[0], c[1], c[2], 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (s != null && !dead) guard { draw(s) }
    }

    private fun draw(s: Scene) {
        val eye = s.eye.matrix(wide.toDouble() / high); val back = FloatArray(3) { s.eye.back[it].toFloat() }
        if (plateOf != s.bed) {
            drop(plate); val g = Shaders.grid(s.bed); gridPoints = g.size / 3; plate = buffer(floats(Shaders.sheet(s.bed) + g)); plateOf = s.bed
        }
        // Whatever isn't shown any more gives its graphics memory back first.
        if (s.path == null && linesOf != null) { lines.forEach(::drop); lines = IntArray(0); linesOf = null }
        val shade = s.shades?.takeIf { s.path != null && it.of === s.path }; if (shadesOf != null && shadesOf !== shade) { shades.forEach(::drop); shades = IntArray(0); shadesOf = null }
        if (s.mesh == null && bodyOf != null) { drop(body); drop(tones); body = 0; tones = 0; bodyOf = null }

        GLES30.glUseProgram(flat); set(flat, "uEye", eye); set(flat, "uPlace", STILL)
        points(plate)
        if (s.eye.pitch > 0) { color(flat, s.plate); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4) } // from below, the bed would hide the print
        color(flat, s.line); GLES30.glDrawArrays(GLES30.GL_LINES, 4, gridPoints)

        s.tower?.let { r ->
            val f = r.map { it.toFloat() }; val b = buffer(floats(floatArrayOf(f[0], f[1], 0.03f, f[2], f[1], 0.03f, f[0], f[3], 0.03f, f[2], f[3], 0.03f, f[0], f[1], 0.05f, f[2], f[1], 0.05f, f[2], f[3], 0.05f, f[0], f[3], 0.05f, f[0], f[1], 0.05f)))
            points(b); if (s.eye.pitch > 0) { color(flat, s.ground); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4) }; color(flat, s.edge); GLES30.glDrawArrays(GLES30.GL_LINE_STRIP, 4, 5); drop(b)
        }

        s.ring?.let { r -> val b = buffer(floats(r)); points(b); color(flat, s.edge); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, r.size / 3); drop(b) }

        s.mesh?.let { m ->
            val look = if (s.tints.isEmpty()) null else m.make?.drawn; val xyz = look?.xyz ?: m.xyz
            if (bodyOf !== xyz) {
                drop(body); drop(tones); body = 0; tones = 0; bodyOf = null; body = buffer(xyz, xyz.capacity() * 4)
                if (look != null) tones = tones(look)
                bodyOf = xyz
            }
            GLES30.glUseProgram(model); set(model, "uEye", eye); GLES30.glUniform3fv(at(model, "uBack"), 1, back, 0); (s.tints.takeIf { look != null }?.map(Shaders::lit) ?: listOf(s.body)).take(32).flatMap { Shaders.rgb(it).toList() }.toFloatArray().let { GLES30.glUniform3fv(at(model, "uTints"), it.size / 3, it, 0) }
            val k = s.knife; GLES30.glUniform3fv(at(model, "uKnife"), 1, FloatArray(3) { if (k?.axis == it) 1f else 0f }, 0)
            if (k != null) { GLES30.glUniform3fv(at(model, "uFade"), 1, floatArrayOf(if (k.low) 0f else 0.75f, if (!k.high) 0.75f else if (k.low) 0.28f else 0f, k.at.toFloat()), 0); GLES30.glUniform3fv(at(model, "uPaper"), 1, Shaders.rgb(s.paper), 0); GLES30.glUniform3fv(at(model, "uEdge"), 1, Shaders.rgb(s.alarm), 0) }
            points(body)
            if (tones != 0) { GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, tones); GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 1, GLES30.GL_UNSIGNED_BYTE, false, 0, 0) } else GLES30.glVertexAttrib1f(1, 0f)
            fun draw(p: Chunk) { set(model, "uPlace", p.place); GLES30.glDrawArrays(GLES30.GL_TRIANGLES, p.from, p.count ?: (xyz.capacity() / 3)) }
            if (s.parts.isEmpty()) s.copies.forEach { draw(Chunk(it)) } else { val (bad, good) = s.parts.partition { it.wrong }; good.forEach(::draw)
                if (bad.isNotEmpty()) { FloatArray(96) { Shaders.rgb(s.alarm)[it % 3] }.let { GLES30.glUniform3fv(at(model, "uTints"), 32, it, 0) }; bad.forEach(::draw) } }
            GLES30.glDisableVertexAttribArray(1)
        }
        coats.keys.filter { k -> s.coats.none { it.look === k } }.forEach { k -> coats.remove(k)?.let { (a, b) -> drop(a); drop(b) } }
        if (s.coats.isNotEmpty() && model != 0) {
            // It lies in the model's own surface, so it is drawn a touch nearer. What is painted for supports is brighter too, as it is mostly underneath.
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(-1f, -2f)
            GLES30.glUseProgram(model); set(model, "uEye", eye); GLES30.glUniform3fv(at(model, "uKnife"), 1, FloatArray(3), 0); GLES30.glUniform3fv(at(model, "uBack"), 1, back, 0); s.dyes.flatMap { Shaders.rgb(it).map { v -> v * s.glow } }.toFloatArray().let { GLES30.glUniform3fv(at(model, "uTints"), it.size / 3, it, 0) }
            for (c in s.coats) {
                val (xyz, tone) = coats.getOrPut(c.look) { buffer(c.look.xyz) to tones(c.look) }; points(xyz)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, tone); GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 1, GLES30.GL_UNSIGNED_BYTE, false, 0, 0)
                for (p in c.copies) { set(model, "uPlace", p); GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, c.look.tone.size * 3) }
            }
            GLES30.glDisableVertexAttribArray(1); GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }
        shapes.keys.filter { k -> s.ghosts.none { it.xyz === k } }.forEach { k -> shapes.remove(k)?.let(::drop) }
        if (s.ghosts.isNotEmpty()) {
            GLES30.glUseProgram(glass); set(glass, "uEye", eye); GLES30.glUniform3fv(at(glass, "uBack"), 1, back, 0); GLES30.glVertexAttrib1f(1, 0f); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            // Faintly through the model first, then what is in front of it.
            for (through in listOf(true, false)) { if (through) GLES30.glDisable(GLES30.GL_DEPTH_TEST) else GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                for (g in s.ghosts) { points(shapes.getOrPut(g.xyz) { buffer(floats(g.xyz)) }); set(glass, "uPlace", g.place); color(glass, g.color); GLES30.glUniform1f(at(glass, "uAlpha"), (if (through) 0.16f else 0.3f) * if (g.strong) 1.5f else 1f); GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, g.xyz.size / 3) } }
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        s.path?.let { p ->
            if (linesOf !== p) { lines.forEach(::drop); lines = IntArray(0); linesOf = null; lines = IntArray(p.chunks.size) { buffer(p.chunks[it], p.chunks[it].capacity()) }; linesOf = p }
            val shown = p.starts[s.layer + 1]
            GLES30.glUseProgram(line); set(line, "uEye", eye); GLES30.glUniform3fv(at(line, "uBack"), 1, back, 0)
            GLES30.glUniform3fv(at(line, "uKinds"), Toolpath.kinds.size, COLORS, 0)
            GLES30.glUniform1i(at(line, "uByNozzle"), if (shade != null) 2 else if (s.spools.isEmpty()) 0 else 1)
            if (shade != null) { if (shadesOf == null) { shades = IntArray(shade.chunks.size) { buffer(shade.chunks[it], shade.chunks[it].capacity()) }; shadesOf = shade }; GLES30.glUniform3fv(at(line, "uRamp"), Ramp.COLORS, RAMP, 0); GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribDivisor(3, 1) } else GLES30.glVertexAttrib1f(3, 0f)
            if (s.spools.isNotEmpty()) FloatArray(12) { i -> Shaders.rgb(Shaders.lit(s.spools.getOrElse(i / 3) { 0x808080 }))[i % 3] }.let { GLES30.glUniform3fv(at(line, "uSpools"), 4, it, 0) }
            GLES30.glUniform1f(at(line, "uTop"), p.heights[s.layer] - 0.02f); GLES30.glUniform1f(at(line, "uDim"), if (s.layer == p.layers - 1) 1f else 0.55f)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bar); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, 16, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribDivisor(1, 1); GLES30.glVertexAttribDivisor(2, 1)
            val corners = if (shown > 1_200_000) 24 else 48
            for (i in lines.indices) {
                val n = (shown - i * Toolpath.CHUNK).coerceAtMost(Toolpath.CHUNK); if (n <= 0) break
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lines[i])
                GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, Toolpath.EACH, 0); GLES30.glVertexAttribPointer(2, 4, GLES30.GL_UNSIGNED_SHORT, false, Toolpath.EACH, 16)
                if (shade != null) { GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shades[i]); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_UNSIGNED_BYTE, false, 0, 0) }
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, corners, n)
            }
            if (shade != null) { GLES30.glVertexAttribDivisor(3, 0); GLES30.glDisableVertexAttribArray(3) }
            GLES30.glVertexAttribDivisor(1, 0); GLES30.glVertexAttribDivisor(2, 0); GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(2)
        }
    }

    /** One for each corner. */
    private fun tones(d: Drawn) = java.nio.ByteBuffer.allocateDirect(d.tone.size * 3).let { b -> for (v in d.tone) { b.put(v); b.put(v); b.put(v) }; b.rewind(); buffer(b, b.capacity()) }

    private companion object {
        val STILL = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        val RAMP = Ramp.all.flatMap { Shaders.rgb(it).toList() }.toFloatArray()
        val COLORS = Toolpath.kinds.flatMap { Shaders.rgb(it.second).toList() }.toFloatArray()
    }
}
