package androidx.compose.ui.viewinterop

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

/** The one view the phone app brings that isn't Compose's own: the camera's video. */
@Composable
fun AndroidView(factory: (Context) -> TextureView, modifier: Modifier = Modifier, update: (TextureView) -> Unit = {}) {
    val c = LocalContext.current; val view = remember { factory(c) }; val t = remember { SurfaceTexture() }
    var frame by remember { mutableStateOf<Bitmap?>(null, neverEqualPolicy()) }; var turn by remember { mutableIntStateOf(0) }; var there by remember { mutableStateOf(false) }
    DisposableEffect(view) {
        view.redraw = { turn++ }; t.show = { frame = it }
        onDispose { t.show = null; if (there) view.surfaceTextureListener?.onSurfaceTextureDestroyed(t) }
    }
    SideEffect { if (there) update(view) }
    Canvas(modifier.clipToBounds().onSizeChanged {
        view.width = it.width; view.height = it.height; if (it.width == 0 || it.height == 0) return@onSizeChanged
        if (!there) { there = true; view.surfaceTextureListener?.onSurfaceTextureAvailable(t, it.width, it.height) } else view.surfaceTextureListener?.onSurfaceTextureSizeChanged(t, it.width, it.height)
    }) {
        turn; val f = frame ?: return@Canvas
        drawIntoCanvas { cv -> val n = cv.nativeCanvas; n.save(); n.concat(view.matrix.skia)
            Image.makeFromBitmap(f).use { n.drawImageRect(it, Rect.makeWH(f.width.toFloat(), f.height.toFloat()), Rect.makeWH(size.width, size.height), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true) }
            n.restore() }
    }
}
