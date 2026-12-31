package android.opengl

import org.lwjgl.opengles.GLES30 as G
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.FloatBuffer

class GLSurfaceView {
    interface Renderer {
        fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?)
        fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, w: Int, h: Int)
        fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?)
    }
}

/** The part of Android's OpenGL that the 3D view uses. */
@Suppress("ktlint", "FunctionName")
object GLES30 {
    const val GL_ARRAY_BUFFER = G.GL_ARRAY_BUFFER; const val GL_COLOR_BUFFER_BIT = G.GL_COLOR_BUFFER_BIT; const val GL_COMPILE_STATUS = G.GL_COMPILE_STATUS; const val GL_DEPTH_BUFFER_BIT = G.GL_DEPTH_BUFFER_BIT
    const val GL_DEPTH_TEST = G.GL_DEPTH_TEST; const val GL_FLOAT = G.GL_FLOAT; const val GL_FRAGMENT_SHADER = G.GL_FRAGMENT_SHADER; const val GL_LINES = G.GL_LINES; const val GL_LINE_STRIP = G.GL_LINE_STRIP
    const val GL_LINK_STATUS = G.GL_LINK_STATUS; const val GL_NO_ERROR = G.GL_NO_ERROR; const val GL_STATIC_DRAW = G.GL_STATIC_DRAW; const val GL_TRIANGLES = G.GL_TRIANGLES; const val GL_TRIANGLE_STRIP = G.GL_TRIANGLE_STRIP
    const val GL_BLEND = G.GL_BLEND; const val GL_ONE = G.GL_ONE; const val GL_ONE_MINUS_SRC_ALPHA = G.GL_ONE_MINUS_SRC_ALPHA; const val GL_LEQUAL = G.GL_LEQUAL; const val GL_POLYGON_OFFSET_FILL = G.GL_POLYGON_OFFSET_FILL
    const val GL_UNSIGNED_BYTE = G.GL_UNSIGNED_BYTE; const val GL_UNSIGNED_SHORT = G.GL_UNSIGNED_SHORT; const val GL_VERTEX_SHADER = G.GL_VERTEX_SHADER
    fun glAttachShader(p: Int, s: Int) = G.glAttachShader(p, s)
    fun glBindBuffer(t: Int, b: Int) = G.glBindBuffer(t, b)
    fun glBufferData(t: Int, bytes: Int, b: Buffer, use: Int) {
        val at = when (b) { is FloatBuffer -> MemoryUtil.memAddress(b); is ByteBuffer -> MemoryUtil.memAddress(b); else -> error("buffer") }
        G.nglBufferData(t, bytes.toLong(), at, use)
    }
    fun glClear(m: Int) = G.glClear(m)
    fun glClearColor(r: Float, g: Float, b: Float, a: Float) = G.glClearColor(r, g, b, a)
    fun glBlendFunc(a: Int, b: Int) = G.glBlendFunc(a, b)
    fun glColorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean) = G.glColorMask(r, g, b, a)
    fun glDepthFunc(f: Int) = G.glDepthFunc(f)
    fun glDisable(c: Int) = G.glDisable(c)
    fun glCompileShader(s: Int) = G.glCompileShader(s)
    fun glCreateProgram() = G.glCreateProgram()
    fun glCreateShader(k: Int) = G.glCreateShader(k)
    fun glDeleteBuffers(n: Int, a: IntArray, o: Int) = G.glDeleteBuffers(a)
    fun glDeleteShader(s: Int) = G.glDeleteShader(s)
    fun glDisableVertexAttribArray(i: Int) = G.glDisableVertexAttribArray(i)
    fun glDrawArrays(m: Int, from: Int, n: Int) = G.glDrawArrays(m, from, n)
    fun glDrawArraysInstanced(m: Int, from: Int, n: Int, times: Int) = G.glDrawArraysInstanced(m, from, n, times)
    fun glEnable(c: Int) = G.glEnable(c)
    fun glEnableVertexAttribArray(i: Int) = G.glEnableVertexAttribArray(i)
    fun glGenBuffers(n: Int, a: IntArray, o: Int) = G.glGenBuffers(a)
    fun glGetError() = G.glGetError()
    fun glGetProgramInfoLog(p: Int): String = G.glGetProgramInfoLog(p)
    fun glGetProgramiv(p: Int, k: Int, a: IntArray, o: Int) = G.glGetProgramiv(p, k, a)
    fun glGetShaderInfoLog(s: Int): String = G.glGetShaderInfoLog(s)
    fun glGetShaderiv(s: Int, k: Int, a: IntArray, o: Int) = G.glGetShaderiv(s, k, a)
    fun glGetUniformLocation(p: Int, n: String) = G.glGetUniformLocation(p, n)
    fun glLinkProgram(p: Int) = G.glLinkProgram(p)
    fun glShaderSource(s: Int, t: String) = G.glShaderSource(s, t)
    fun glPolygonOffset(a: Float, b: Float) = G.glPolygonOffset(a, b)
    fun glUniform1f(l: Int, v: Float) = G.glUniform1f(l, v)
    fun glUniform1i(l: Int, v: Int) = G.glUniform1i(l, v)
    fun glUniform1iv(l: Int, n: Int, a: IntArray, o: Int) = G.glUniform1iv(l, a.copyOf(n))
    fun glUniform3fv(l: Int, n: Int, a: FloatArray, o: Int) = G.glUniform3fv(l, a.copyOf(n * 3))
    fun glUniformMatrix4fv(l: Int, n: Int, t: Boolean, a: FloatArray, o: Int) = G.glUniformMatrix4fv(l, t, a)
    fun glUseProgram(p: Int) = G.glUseProgram(p)
    fun glVertexAttrib1f(i: Int, v: Float) = G.glVertexAttrib1f(i, v)
    fun glVertexAttribDivisor(i: Int, d: Int) = G.glVertexAttribDivisor(i, d)
    fun glVertexAttribPointer(i: Int, n: Int, t: Int, norm: Boolean, each: Int, at: Int) = G.glVertexAttribPointer(i, n, t, norm, each, at.toLong())
    fun glViewport(x: Int, y: Int, w: Int, h: Int) = G.glViewport(x, y, w, h)
}
