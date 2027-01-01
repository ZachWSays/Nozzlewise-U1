@file:Suppress("unused", "FunctionName")
package android.opengl

import java.nio.Buffer

// The phone draws with OpenGL ES 3, a browser with WebGL 2, which is the same thing under other names. What is drawn is then
// copied into the page, since the page is one picture and can't have another one lying in it.

@JsFun("""() => { const c = document.createElement('canvas'), g = c.getContext('webgl2', { antialias: true, alpha: false, preserveDrawingBuffer: false }); if (!g) return false;
  const n = [null]; globalThis.nzGl = { c, g, n, keep: o => n.push(o) - 1, u: (p, name) => { const k = p + name, m = globalThis.nzGl.m; return m[k] ?? (m[k] = n.push(g.getUniformLocation(n[p], name)) - 1); }, m: {}, f: new Float32Array(256), b: null, px: null, heap: null }; return true; }""")
private external fun begin(): Boolean
@JsFun("(w, h) => { const z = globalThis.nzGl; z.c.width = w; z.c.height = h; z.g.viewport(0, 0, w, h); }") private external fun size(w: Int, h: Int)
@JsFun("""(at, w, h) => { const z = globalThis.nzGl, g = z.g; g.finish(); const all = z.heap.HEAPU8, n = w * 4; const t = z.px && z.px.length === n * h ? z.px : z.px = new Uint8Array(n * h);
  g.readPixels(0, 0, w, h, g.RGBA, g.UNSIGNED_BYTE, t); for (let y = 0; y < h; y++) all.set(t.subarray(y * n, y * n + n), at + (h - 1 - y) * n); }""") private external fun take(at: Int, w: Int, h: Int)
@JsFun("(k, v) => { globalThis.nzGl.f[k] = v; }") private external fun f(k: Int, v: Float)
@JsFun("(n) => { globalThis.nzGl.b = new Int32Array(n); }") private external fun room(n: Int)
@JsFun("(i, v) => { globalThis.nzGl.b[i] = v; }") private external fun word(i: Int, v: Int)
@JsFun("(t, bytes) => { const z = globalThis.nzGl; z.g.bufferData(t, new Uint8Array(z.b.buffer, 0, bytes), 35044); z.b = null; }") private external fun fill(t: Int, bytes: Int)
@JsFun("(p, n, k) => { const z = globalThis.nzGl; z.g.uniform3fv(z.n[p], z.f.subarray(0, n * 3)); }") private external fun u3(p: Int, n: Int, k: Int)
@JsFun("(p) => { const z = globalThis.nzGl; z.g.uniformMatrix4fv(z.n[p], false, z.f.subarray(0, 16)); }") private external fun u16(p: Int)
@JsFun("(p, n) => { const z = globalThis.nzGl; z.g.uniform1iv(z.n[p], Int32Array.from(z.f.subarray(0, n))); }") private external fun ints(p: Int, n: Int)
@JsFun("(p, v) => { const z = globalThis.nzGl; z.g.uniform1f(z.n[p], v); }") private external fun u1(p: Int, v: Float)
@JsFun("(p, v) => { const z = globalThis.nzGl; z.g.uniform1i(z.n[p], v); }") private external fun i1(p: Int, v: Int)
@JsFun("(p, name) => globalThis.nzGl.u(p, name)") private external fun where(p: Int, name: String): Int
@JsFun("(k) => { const z = globalThis.nzGl, g = z.g; return z.keep(k === 0 ? g.createBuffer() : k === 1 ? g.createProgram() : g.createShader(k)); }") private external fun make(k: Int): Int
@JsFun("(t, b) => { const z = globalThis.nzGl; z.g.bindBuffer(t, z.n[b]); }") private external fun bind(t: Int, b: Int)
@JsFun("(b) => { const z = globalThis.nzGl; z.g.deleteBuffer(z.n[b]); z.n[b] = null; }") private external fun lose(b: Int)
@JsFun("(s, t) => { const z = globalThis.nzGl; z.g.shaderSource(z.n[s], t); z.g.compileShader(z.n[s]); }") private external fun source(s: Int, t: String)
@JsFun("(p, s) => { const z = globalThis.nzGl; z.g.attachShader(z.n[p], z.n[s]); }") private external fun attach(p: Int, s: Int)
@JsFun("(p) => { const z = globalThis.nzGl; z.g.linkProgram(z.n[p]); return z.g.getProgramParameter(z.n[p], z.g.LINK_STATUS) ? '' : 'no: ' + z.g.getProgramInfoLog(z.n[p]); }") private external fun link(p: Int): String
@JsFun("(s) => { const z = globalThis.nzGl; return z.g.getShaderParameter(z.n[s], z.g.COMPILE_STATUS) ? '' : 'no: ' + z.g.getShaderInfoLog(z.n[s]); }") private external fun built(s: Int): String
@JsFun("(p) => { const z = globalThis.nzGl; z.g.useProgram(z.n[p]); }") private external fun use(p: Int)
/** Everything that takes nothing but numbers. */
@JsFun("(k, a, b, c, d) => { const g = globalThis.nzGl.g; switch (k) { case 0: g.clear(a); break; case 1: g.enable(a); break; case 2: g.disable(a); break; case 3: g.blendFunc(a, b); break; case 4: g.depthFunc(a); break; case 5: g.polygonOffset(a, b); break; case 6: g.colorMask(!!a, !!b, !!c, !!d); break; case 7: g.drawArrays(a, b, c); break; case 8: g.drawArraysInstanced(a, b, c, d); break; case 9: g.enableVertexAttribArray(a); break; case 10: g.disableVertexAttribArray(a); break; case 11: g.vertexAttribDivisor(a, b); break; } }")
private external fun plain(k: Int, a: Int, b: Int, c: Int, d: Int)
@JsFun("(a, n, t, s, o) => globalThis.nzGl.g.vertexAttribPointer(a, n, t, false, s, o)") private external fun lies(a: Int, n: Int, t: Int, s: Int, o: Int)
@JsFun("(a, v) => globalThis.nzGl.g.vertexAttrib1f(a, v)") private external fun still(a: Int, v: Float)
@JsFun("(r, g, b) => globalThis.nzGl.g.clearColor(r, g, b, 1)") private external fun paper(r: Float, g: Float, b: Float)

object GLES30 {
    const val GL_ARRAY_BUFFER = 0x8892; const val GL_BLEND = 0x0BE2; const val GL_COLOR_BUFFER_BIT = 0x4000; const val GL_COMPILE_STATUS = 0x8B81; const val GL_DEPTH_BUFFER_BIT = 0x100; const val GL_DEPTH_TEST = 0x0B71; const val GL_FLOAT = 0x1406
    const val GL_FRAGMENT_SHADER = 0x8B30; const val GL_LEQUAL = 0x0203; const val GL_LINES = 1; const val GL_LINE_STRIP = 3; const val GL_LINK_STATUS = 0x8B82; const val GL_NO_ERROR = 0; const val GL_ONE = 1; const val GL_ONE_MINUS_SRC_ALPHA = 0x0303
    const val GL_POLYGON_OFFSET_FILL = 0x8037; const val GL_STATIC_DRAW = 0x88E4; const val GL_TRIANGLES = 4; const val GL_TRIANGLE_STRIP = 5; const val GL_UNSIGNED_BYTE = 0x1401; const val GL_UNSIGNED_SHORT = 0x1403; const val GL_VERTEX_SHADER = 0x8B31

    /** False where the browser can't draw in 3D. */
    val there by lazy { begin() }
    fun resize(w: Int, h: Int) = size(w, h)
    /** Puts what was drawn at [address] in the memory of what draws the page. */
    fun copyTo(address: Int, w: Int, h: Int) = take(address, w, h)

    private var why = ""
    fun glViewport(x: Int, y: Int, w: Int, h: Int) {}
    fun glGetError() = GL_NO_ERROR
    fun glClearColor(r: Float, g: Float, b: Float, a: Float) = paper(r, g, b)
    fun glClear(a: Int) = plain(0, a, 0, 0, 0)
    fun glEnable(a: Int) = plain(1, a, 0, 0, 0)
    fun glDisable(a: Int) = plain(2, a, 0, 0, 0)
    fun glBlendFunc(a: Int, b: Int) = plain(3, a, b, 0, 0)
    fun glDepthFunc(a: Int) = plain(4, a, 0, 0, 0)
    fun glPolygonOffset(a: Float, b: Float) = plain(5, a.toInt(), b.toInt(), 0, 0)
    fun glColorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean) { fun n(v: Boolean) = if (v) 1 else 0
        plain(6, n(r), n(g), n(b), n(a)) }
    fun glDrawArrays(a: Int, b: Int, c: Int) = plain(7, a, b, c, 0)
    fun glDrawArraysInstanced(a: Int, b: Int, c: Int, d: Int) = plain(8, a, b, c, d)
    fun glEnableVertexAttribArray(a: Int) = plain(9, a, 0, 0, 0)
    fun glDisableVertexAttribArray(a: Int) = plain(10, a, 0, 0, 0)
    fun glVertexAttribDivisor(a: Int, b: Int) = plain(11, a, b, 0, 0)
    fun glVertexAttribPointer(a: Int, n: Int, t: Int, @Suppress("UNUSED_PARAMETER") norm: Boolean, s: Int, o: Int) = lies(a, n, t, s, o)
    fun glVertexAttrib1f(a: Int, v: Float) = still(a, v)
    fun glGenBuffers(n: Int, into: IntArray, at: Int) { for (i in 0 until n) into[at + i] = make(0) }
    fun glDeleteBuffers(n: Int, of: IntArray, at: Int) { for (i in 0 until n) lose(of[at + i]) }
    fun glBindBuffer(t: Int, b: Int) = bind(t, b)
    fun glBufferData(t: Int, bytes: Int, from: Buffer, @Suppress("UNUSED_PARAMETER") how: Int) {
        val r = from.raw; val n = (bytes + 3) / 4; room(n); fun b(i: Int) = if (i < r.size) r[i].toInt() and 255 else 0
        for (i in 0 until n) { val k = 4 * i; word(i, b(k) or (b(k + 1) shl 8) or (b(k + 2) shl 16) or (b(k + 3) shl 24)) }
        fill(t, bytes)
    }
    fun glCreateProgram() = make(1)
    fun glCreateShader(k: Int) = make(k)
    fun glShaderSource(s: Int, t: String) = source(s, t)
    fun glCompileShader(@Suppress("UNUSED_PARAMETER") s: Int) {}
    fun glGetShaderiv(s: Int, k: Int, into: IntArray, at: Int) { why = built(s); into[at] = if (why.isEmpty()) 1 else 0 }
    fun glGetShaderInfoLog(s: Int) = why
    fun glGetProgramInfoLog(p: Int) = why
    fun glDeleteShader(s: Int) {}
    fun glAttachShader(p: Int, s: Int) = attach(p, s); private val linked = HashMap<Int, String>()
    fun glLinkProgram(p: Int) { linked[p] = link(p) }
    fun glGetProgramiv(p: Int, k: Int, into: IntArray, at: Int) { why = linked[p].orEmpty(); into[at] = if (why.isEmpty()) 1 else 0 }
    fun glUseProgram(p: Int) = use(p)
    fun glGetUniformLocation(p: Int, name: String) = where(p, name)
    private fun put(a: FloatArray, n: Int) { for (i in 0 until n) f(i, a[i]) }
    fun glUniform1f(u: Int, v: Float) = u1(u, v)
    fun glUniform1i(u: Int, v: Int) = i1(u, v)
    fun glUniform1iv(u: Int, n: Int, a: IntArray, at: Int) { for (i in 0 until n) f(i, a[at + i].toFloat()); ints(u, n) }
    fun glUniform3fv(u: Int, n: Int, a: FloatArray, @Suppress("UNUSED_PARAMETER") at: Int) { put(a, 3 * n); u3(u, n, 0) }
    fun glUniformMatrix4fv(u: Int, @Suppress("UNUSED_PARAMETER") n: Int, @Suppress("UNUSED_PARAMETER") turned: Boolean, a: FloatArray, @Suppress("UNUSED_PARAMETER") at: Int) { put(a, 16); u16(u) }
}
object GLSurfaceView { interface Renderer { fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?); fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, w: Int, h: Int); fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?) } }
