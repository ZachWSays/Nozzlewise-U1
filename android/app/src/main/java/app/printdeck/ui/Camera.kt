package app.printdeck.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.printdeck.BuildConfig
import app.printdeck.LiveVideo
import app.printdeck.MjpegReader
import app.printdeck.PrinterState
import app.printdeck.Repo
import app.printdeck.Webcam
import app.printdeck.repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

private enum class Feed(val label: String) { Video("live video (H.264)"), Mjpeg("live video (MJPEG)"), Stills("still pictures, about one a second") }

/** Shows the best feed the camera offers: hardware video, then MJPEG, then repeated stills. Runs only while on screen, and keeps the screen on unless it is not to stay [awake]. */
@Composable
fun Camera(s: PrinterState, cam: Webcam, modifier: Modifier = Modifier, fill: Boolean = true, awake: Boolean = true, zoom: Zoom? = null) {
    val repo = LocalContext.current.repo
    val feeds = remember(cam) { listOfNotNull(Feed.Video.takeIf { cam.h264 != null }, Feed.Mjpeg.takeIf { cam.mjpeg != null }, Feed.Stills) }
    var at by remember(cam) { mutableStateOf(0) }
    var showing by remember(cam) { mutableStateOf(false) }
    var broken by remember(cam) { mutableStateOf(false) }
    val pictures = remember(cam) { AtomicInteger() }
    var fps by remember(cam) { mutableStateOf<Int?>(null) }
    var quiet by remember(cam) { mutableStateOf(30) } // seconds without a new picture
    LaunchedEffect(cam) {
        // Averaged over two seconds so the number doesn't flicker.
        while (true) { pictures.set(0); val from = System.nanoTime(); delay(2000); quiet = if (pictures.get() > 0) 0 else quiet + 2; fps = (pictures.get() * 1e9 / (System.nanoTime() - from)).roundToInt() }
    }
    val feed = feeds[at.coerceAtMost(feeds.lastIndex)]

    /** Large pictures are read at half their size or less, but not while someone looks closely. */
    fun detail() = if (zoom?.near == true) 4_000 else 700

    /** Keeps one feed running. One that fails twice from the start hands over to the next; one that was working gets a third try. */
    suspend fun keep(run: suspend (onPicture: () -> Unit) -> Unit) {
        var misses = 0
        while (true) {
            var worked = false
            try {
                run {
                    pictures.incrementAndGet()
                    if (!worked) { worked = true; misses = 0; showing = true; broken = false; repo.videoMode.update { it + (s.printer.id to feed.label) } }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                currentCoroutineContext().ensureActive() // closing the stream ourselves also looks like an error
                Log.i("PrintDeck", "${feed.label} stopped: $e")
                misses++
            }
            if (feed != Feed.Stills && misses >= (if (showing) 3 else 2)) { showing = false; at++; return }
            if (misses >= 3) broken = true
            delay(if (feed == Feed.Stills && worked) (if (cam.screen || BuildConfig.U1 && cam.stock) 250 else 700) else 1000)
        }
    }

    // The phone stays awake while pictures are arriving. Half a minute of patience, because Android counts the screen
    // timeout from the last touch: letting go for even a moment of slow video could switch the screen off at once.
    val watching = awake && quiet < 30
    Box(modifier.then(if (watching) Modifier.keepScreenOn() else Modifier).clipToBounds().background(Color(0xFF120B19)).semantics { contentDescription = "Camera on ${s.printer.name}" }, Alignment.Center) {
        Box(Modifier.fillMaxSize().then(if (zoom != null) Modifier.zoomed(zoom) else Modifier)) { when (feed) {
            Feed.Video -> VideoSurface(cam, fill) { surface, onSize -> keep { onPicture -> LiveVideo.playH264(repo.client(s.printer.id)!!.open(cam.h264!!), surface, onSize, onPicture) } }
            Feed.Mjpeg -> Pictures(cam, feed, fill) { show ->
                keep { onPicture ->
                    LiveVideo.stream(repo.client(s.printer.id)!!.open(cam.mjpeg!!)) { r ->
                        coroutineScope {
                            // Decoding keeps only the newest picture, so a slow phone skips frames instead of lagging behind.
                            val newest = Channel<ByteArray>(Channel.CONFLATED)
                            val decoder = launch(Dispatchers.Default) { for (j in newest) (Repo.decode(j, detail()) ?: continue).let { show(Repo.orient(it, cam)); withContext(Dispatchers.Main) { onPicture() } } }
                            try { val m = MjpegReader(r.body!!.source()); while (true) newest.send(m.next()) } finally { decoder.cancel() }
                        }
                    }
                }
            }
            Feed.Stills -> Pictures(cam, feed, fill) { show ->
                keep { onPicture ->
                    val j = repo.client(s.printer.id)!!.bytes(cam.snapshot)
                    withContext(Dispatchers.Default) { Repo.decode(j, detail()) }?.let { show(Repo.orient(it, cam)); onPicture() } ?: throw IllegalStateException("Not a picture")
                }
            }
        } }
        if (showing && !broken) fps?.let {
            Text("$it fps", Modifier.align(Alignment.BottomEnd).padding(10.dp, 6.dp), color = Color.White, fontSize = 12.sp, style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black, blurRadius = 4f)))
        }
        if (broken || !showing) Text(
            if (broken) "The camera isn't answering" else "Connecting to the camera",
            Modifier.background(Color(0xCC120B19), RoundedCornerShape(8.dp)).padding(10.dp, 6.dp), color = Color(0xFFDCCFE4), style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** One picture a minute, for a printer with nothing going on while the phone is on mobile data. */
@Composable
fun StillCamera(s: PrinterState, cam: Webcam, modifier: Modifier = Modifier) {
    val repo = LocalContext.current.repo; val owner = LocalLifecycleOwner.current; val id = s.printer.id
    val asked by repo.refreshing.collectAsState(); val again = id in asked // the refresh button
    var wanted by remember { mutableStateOf(0) }; LaunchedEffect(again) { if (again) wanted++ }
    // A light that goes on or off deserves a new picture, once the camera has got used to it.
    val lit = s.snap?.lights.orEmpty().any { it.on }; var was by remember { mutableStateOf(lit) }; LaunchedEffect(lit) { if (lit != was) { was = lit; delay(1500); wanted++ } }
    var frame by remember(cam) { mutableStateOf(Stills.last[id]?.takeIf { it.cam == cam }?.picture) }; var broken by remember(cam) { mutableStateOf(false) }
    LaunchedEffect(cam, wanted) {
        var now = wanted > 0
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) {
            val age = Stills.last[id]?.takeIf { it.cam == cam }?.let { SystemClock.elapsedRealtime() - it.at } ?: Stills.EVERY
            if (!now && age < Stills.EVERY) { delay(Stills.EVERY - age); continue }
            now = false
            val p = try { repo.client(id)?.bytes(cam.snapshot)?.let { j -> withContext(Dispatchers.Default) { Repo.decode(j, 700)?.let { Repo.orient(it, cam) } } } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (p != null) { Stills.last[id] = Stills.Still(cam, p, SystemClock.elapsedRealtime()); frame = p; broken = false } else { broken = true; delay(15_000); now = true }
        } }
    }
    Box(modifier.clipToBounds().background(Color(0xFF120B19)).semantics { contentDescription = "Camera on ${s.printer.name}" }, Alignment.Center) {
        frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (frame == null) Text(if (broken) "The camera isn't answering" else "Connecting to the camera", Modifier.background(Color(0xCC120B19), RoundedCornerShape(8.dp)).padding(10.dp, 6.dp), color = Color(0xFFDCCFE4), style = MaterialTheme.typography.bodyMedium)
        else Text("Picture every minute", Modifier.align(Alignment.BottomEnd).padding(10.dp, 6.dp), color = Color.White, fontSize = 12.sp, style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black, blurRadius = 4f)))
    }
}

/** The last picture of each printer, so coming back to the list within the minute costs nothing. */
private object Stills {
    const val EVERY = 60_000L
    class Still(val cam: Webcam, val picture: Bitmap, val at: Long)
    val last = HashMap<String, Still>()
}

@Composable
private fun Pictures(cam: Webcam, feed: Feed, fill: Boolean, run: suspend (show: (Bitmap) -> Unit) -> Unit) {
    val owner = LocalLifecycleOwner.current
    var frame by remember(cam, feed) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(cam, feed) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { run { frame = it } } }
    frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (fill) ContentScale.Crop else ContentScale.Fit) }
}

@Composable
private fun VideoSurface(cam: Webcam, fill: Boolean, run: suspend (Surface, onSize: (Int, Int) -> Unit) -> Unit) {
    val owner = LocalLifecycleOwner.current
    var surface by remember { mutableStateOf<Surface?>(null) }
    var size by remember(cam) { mutableStateOf(16 to 9) }
    AndroidView({ c ->
        TextureView(c).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { surface = Surface(t); fit(size, cam, fill) }
                override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { fit(size, cam, fill) }
                override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { surface = null; return true }
                override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
            }
        }
    }, Modifier.fillMaxSize(), update = { it.fit(size, cam, fill) })
    LaunchedEffect(surface, cam) {
        val s = surface ?: return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { run(s) { w, h -> size = w to h } }
    }
}

/** A texture stretches video to its own shape, so undo that, then turn, mirror and scale it to fit. */
private fun TextureView.fit(size: Pair<Int, Int>, cam: Webcam, fill: Boolean) {
    if (width == 0 || height == 0) return
    val turned = cam.rotation % 180 != 0
    val vw = size.first.toFloat(); val vh = size.second.toFloat()
    val sx = width / (if (turned) vh else vw); val sy = height / (if (turned) vw else vh)
    val k = if (fill) maxOf(sx, sy) else minOf(sx, sy)
    setTransform(Matrix().apply {
        val cx = width / 2f; val cy = height / 2f
        postScale(vw * k / width * (if (cam.flipH) -1 else 1), vh * k / height * (if (cam.flipV) -1 else 1), cx, cy)
        postRotate(cam.rotation.toFloat(), cx, cy)
    })
    invalidate()
}

/** A drop-down on the picture for printers with more than one camera. */
@Composable
fun CameraPicker(s: PrinterState, now: Webcam, modifier: Modifier) {
    if (s.webcams.size < 2) return
    val repo = LocalContext.current.repo
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(corner(0.6f)).background(Color(0xCC120B19)).clickable(onClickLabel = "Switch camera") { open = true }.heightIn(min = 40.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(now.label, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Icon(Icons.Outlined.ArrowDropDown, "Switch camera", tint = Color.White)
        }
        DropdownMenu(open, { open = false }) {
            s.webcams.forEach { c ->
                DropdownMenuItem({ Text(c.label) }, { open = false; repo.viewing.update { it + (s.printer.id to c.name) } }, trailingIcon = { if (c.name == now.name) Icon(Icons.Outlined.Check, "Showing now") })
            }
        }
    }
}
