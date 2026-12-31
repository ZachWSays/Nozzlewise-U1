package android.view

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import org.jetbrains.skia.Bitmap

/** Takes a decoder's pictures to the screen. The few it needs take turns, so that video doesn't fill the memory. */
class Surface(private val t: SurfaceTexture) {
    private var ring = emptyList<Bitmap>(); private var at = 0
    fun next(w: Int, h: Int): Bitmap {
        if (ring.firstOrNull()?.let { it.width == w && it.height == h } != true) ring = List(4) { android.graphics.Bitmap.room(w, h) }
        at = (at + 1) % ring.size; return ring[at]
    }
    fun show(b: Bitmap) { t.show?.invoke(b) }
}

open class View(val context: Context) { var width = 0; var height = 0; var redraw: () -> Unit = {}; fun invalidate() = redraw() }

/** Shows video. Whatever it is given is stretched over the whole view first, then changed by the matrix, as on Android. */
class TextureView(c: Context) : View(c) {
    interface SurfaceTextureListener {
        fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int)
        fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int)
        fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean
        fun onSurfaceTextureUpdated(t: SurfaceTexture)
    }
    var surfaceTextureListener: SurfaceTextureListener? = null
    var matrix = Matrix(); private set
    fun setTransform(m: Matrix) { matrix = m }
}
