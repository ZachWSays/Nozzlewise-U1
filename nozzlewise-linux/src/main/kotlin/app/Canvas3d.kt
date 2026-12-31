package app.printdeck

import android.util.Log
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.lwjgl.BufferUtils
import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL15.*
import org.lwjgl.egl.EGLCapabilities
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES30.*
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.NULL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/** Draws scenes on the graphics chip, out of sight, and hands back the picture. Only the newest scene counts: ones that come while it is busy are skipped. */
class Canvas3d<S>(private val broken: () -> Unit, make: (() -> Unit) -> Pair<Drawer, (S) -> Unit>, private val picture: (Bitmap) -> Unit) {
    private class Want<S>(val scene: S, val wide: Int, val high: Int)
    private val next = AtomicReference<Want<S>?>(null)
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "3d").apply { isDaemon = true } }
    private var display = NULL; private var context = NULL; private var surface = NULL; private var dead = false
    private val drawer: Drawer; private val give: (S) -> Unit
    init { val (d, g) = make { dead = true; broken() }; drawer = d; give = g }
    private var frame = 0; private var smooth = 0; private var depth = 0; private var out = 0; private var flat = 0; private var wide = 0; private var high = 0; private var bytes = BufferUtils.createByteBuffer(4); private var all = ByteArray(0)

    fun draw(s: S, w: Int, h: Int) { if (w < 1 || h < 1) return; if (next.getAndSet(Want(s, w, h)) == null) runCatching { work.execute(::go) } }
    fun close() { runCatching { work.execute { if (context != NULL) { eglMakeCurrent(display, NULL, NULL, NULL); eglDestroyContext(display, context); if (surface != NULL) eglDestroySurface(display, surface); context = NULL }; dead = true }; work.shutdown() } }

    private fun go() {
        val w = next.getAndSet(null) ?: return; if (dead) return
        try {
            if (context == NULL) { open(); drawer.onSurfaceCreated(null, null) }
            if (w.wide != wide || w.high != high) { room(w.wide, w.high); drawer.onSurfaceChanged(null, w.wide, w.high) }
            give(w.scene); glBindFramebuffer(GL_FRAMEBUFFER, frame); drawer.onDrawFrame(null); if (dead) return
            glBindFramebuffer(GL_READ_FRAMEBUFFER, frame); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, out); glBlitFramebuffer(0, 0, wide, high, 0, 0, wide, high, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glBindFramebuffer(GL_READ_FRAMEBUFFER, out); bytes.clear(); glReadPixels(0, 0, wide, high, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
            // OpenGL starts at the bottom.
            val row = wide * 4; if (all.size != row * high) all = ByteArray(row * high); for (y in 0 until high) { bytes.position((high - 1 - y) * row); bytes.get(all, y * row, row) }
            picture(Bitmap().apply { allocPixels(ImageInfo(wide, high, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)); installPixels(all); setImmutable() })
        } catch (e: Throwable) { Log.w("PrintDeck", "3D view", e); dead = true; broken() }
    }

    private fun room(w: Int, h: Int) {
        if (frame != 0) { glDeleteFramebuffers(intArrayOf(frame, out)); glDeleteRenderbuffers(intArrayOf(smooth, depth, flat)) }
        wide = w; high = h; bytes = BufferUtils.createByteBuffer(w * h * 4); val samples = glGetInteger(GL_MAX_SAMPLES).coerceAtMost(4)
        fun store(kind: Int, n: Int): Int { val b = glGenRenderbuffers(); glBindRenderbuffer(GL_RENDERBUFFER, b); glRenderbufferStorageMultisample(GL_RENDERBUFFER, n, kind, w, h); return b }
        smooth = store(GL_RGBA8, samples); depth = store(GL_DEPTH_COMPONENT24, samples); flat = store(GL_RGBA8, 0)
        frame = glGenFramebuffers(); glBindFramebuffer(GL_FRAMEBUFFER, frame); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, smooth); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "no picture of $w by $h" }
        out = glGenFramebuffers(); glBindFramebuffer(GL_FRAMEBUFFER, out); glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, flat)
    }

    /** Without a screen if it can, since nothing here is shown directly; that works the same under X11 and Wayland. */
    private fun open() {
        val tried = ArrayList<String>()
        for (way in listOf(0x31DD /* surfaceless, from Mesa */, 0x313F /* the first graphics card, from NVIDIA */, 0)) try { start(way); return } catch (e: Throwable) { tried += "${e.message}" }
        throw IllegalStateException("no OpenGL ES 3: ${tried.joinToString("; ")}")
    }
    private fun start(way: Int) = MemoryStack.stackPush().use { m ->
        val d = if (way == 0) eglGetDisplay(NULL) else eglGetPlatformDisplay(way, if (way == 0x313F) card(m) else NULL, null as org.lwjgl.PointerBuffer?)
        check(d != NULL) { "no display" }; val a = m.mallocInt(1); val b = m.mallocInt(1); check(eglInitialize(d, a, b)) { "not started" }
        val caps: EGLCapabilities = EGL.createDisplayCapabilities(d, a[0], b[0]); check(eglBindAPI(EGL_OPENGL_ES_API)) { "no ES" }
        val configs = m.mallocPointer(1); val n = m.mallocInt(1)
        eglChooseConfig(d, m.ints(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE), configs, n)
        if (n[0] == 0) eglChooseConfig(d, m.ints(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, 0, EGL_NONE), configs, n); check(n[0] > 0) { "no way to draw" }
        val c = eglCreateContext(d, configs[0], NULL, m.ints(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE)); check(c != NULL) { "no context" }
        var s = NULL; if (!caps.EGL_KHR_surfaceless_context) s = eglCreatePbufferSurface(d, configs[0], m.ints(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE))
        if (!eglMakeCurrent(d, s, s, c)) { eglDestroyContext(d, c); error("couldn't begin") }
        GLES.createCapabilities(); display = d; context = c; surface = s
    }
    private fun card(m: MemoryStack): Long { val p = m.mallocPointer(1); val n = m.mallocInt(1); check(org.lwjgl.egl.EXTDeviceEnumeration.eglQueryDevicesEXT(p, n) && n[0] > 0) { "no card" }; return p[0] }
}
