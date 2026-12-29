package app.printdeck.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.printdeck.LiveDrawer
import app.printdeck.LiveScene
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** A picture that OpenGL draws. [run] gets what draws a scene, which says no while it is still busy with the last one. */
@Composable
fun GlPicture(modifier: Modifier, broken: () -> Unit, run: suspend (draw: (LiveScene) -> Boolean) -> Unit) {
    val context = LocalContext.current; val onBroken by rememberUpdatedState(broken); val doing by rememberUpdatedState(run)
    val view = remember { GlTexture(context) { Handler(Looper.getMainLooper()).post { onBroken() } } }
    AndroidView({ view }, modifier, onRelease = { it.close() })
    LaunchedEffect(view) { doing(view::draw) }
}

/** Unlike a GLSurfaceView this lies in the page like anything else, so it scrolls along and can have round corners. */
@SuppressLint("ViewConstructor")
private class GlTexture(context: Context, private val broken: () -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("live").apply { start() }; private val work = Handler(thread.looper)
    private val drawer = LiveDrawer { dead = true; broken() }; private val busy = AtomicBoolean(); @Volatile private var dead = false
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var context: EGLContext = EGL14.EGL_NO_CONTEXT; private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

    init { isOpaque = true; surfaceTextureListener = this }

    fun draw(s: LiveScene): Boolean { if (dead || !busy.compareAndSet(false, true)) return false; if (!work.post { try { drawer.scene = s; frame() } finally { busy.set(false) } }) busy.set(false); return true }
    fun close() { work.post { end() }; thread.quitSafely() }

    private fun frame() {
        if (dead || surface == EGL14.EGL_NO_SURFACE) return
        drawer.onDrawFrame(null); if (!EGL14.eglSwapBuffers(display, surface)) Log.w("PrintDeck", "live view: ${EGL14.eglGetError()}")
    }

    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { work.post { try { start(t); drawer.onSurfaceCreated(null, null); drawer.onSurfaceChanged(null, w, h); frame() } catch (e: Exception) { Log.e("PrintDeck", "live view", e); dead = true; end(); broken() } } }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { work.post { if (surface != EGL14.EGL_NO_SURFACE) { drawer.onSurfaceChanged(null, w, h); frame() } } }
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
    /** Android takes the surface away after this, so nothing may still be drawing on it. */
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { val done = CountDownLatch(1); if (work.post { end(); done.countDown() }) done.await(800, TimeUnit.MILLISECONDS); return true }

    private fun start(t: SurfaceTexture) {
        end(); display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "no display" }
        val config = config() ?: error("no OpenGL ES 3 here")
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0); check(context != EGL14.EGL_NO_CONTEXT) { "no context" }
        surface = EGL14.eglCreateWindowSurface(display, config, t, intArrayOf(EGL14.EGL_NONE), 0); check(surface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, surface, surface, context)) { "no surface" }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }
    /** Four samples for each point on the screen, so edges aren't jagged, or one where the graphics chip can't. */
    private fun config(): EGLConfig? {
        for (samples in listOf(4, 0)) {
            val all = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
            val want = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_RENDERABLE_TYPE, 0x40 /* OpenGL ES 3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_SAMPLES, samples, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_NONE)
            if (EGL14.eglChooseConfig(display, want, 0, all, 0, 1, n, 0) && n[0] > 0) all[0]?.let { return it }
        }
        return null
    }
    private fun end() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface); if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        surface = EGL14.EGL_NO_SURFACE; context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY // the display itself is shared with the rest of the app
    }
}

/** Only a mouse has a wheel. */
fun Modifier.wheel3d(always: Boolean, zoom: (Double) -> Unit): Modifier = this
