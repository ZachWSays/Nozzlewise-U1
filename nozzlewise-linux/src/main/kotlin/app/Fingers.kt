package app.printdeck

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeScenePointer
import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.MouseEvent
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.Channels
import java.nio.channels.SocketChannel

/** One moment on the touch screen: every finger that is down, and the one that just left. */
class Touches(val kind: Int, val down: List<Finger>, val gone: Finger?, val time: Long) {
    data class Finger(val id: Int, val x: Float, val y: Float)
    companion object { const val BEGIN = 18; const val MOVE = 19; const val END = 20; const val STOP = 0 }
}

/** What the fingers on one window do. More than two are the desktop's own gesture: then nothing in the window may act, not even when they leave. */
class Hand {
    private val on = LinkedHashMap<Int, Touches.Finger>(); private var over = false
    fun got(kind: Int, f: Touches.Finger, time: Long): Touches? {
        when (kind) {
            Touches.BEGIN -> { on[f.id] = f; if (on.size > 2 && !over) { over = true; return Touches(Touches.STOP, emptyList(), null, time) } }
            Touches.MOVE -> { if (f.id !in on) return null; on[f.id] = f }
            Touches.END -> { on.remove(f.id) ?: return null; if (on.isEmpty() && over) { over = false; return null } }
        }
        return if (over) null else Touches(kind, on.values.toList(), f.takeIf { kind == Touches.END }, time)
    }
}

/**
 * Java only knows a mouse: a finger comes to it as one, so dragging it selects text instead of moving the page, and two fingers are one. The desktop does tell
 * whoever asks about the fingers themselves, so this asks, over a connection of its own to the display, and hands them to the windows as what they are. From then
 * on they no longer come as a mouse. Should this fail, or the connection end, they do so again, and tapping still works.
 */
object Fingers {
    private var wire: Wire? = null; private var failed = false
    private class Pending(val window: ComposeWindow, var what: Touches)
    private val queue = ArrayDeque<Pending>()

    // The display's own pointer goes along with the finger, and Java tells of it as a mouse. One such word in the middle of a touch makes Compose lose the finger: the button
    // stays pressed and the page stands still. So the mouse leaves before the finger lands, and is silent until shortly after it has gone.
    private val ECHO = setOf(MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_EXITED)
    @Volatile private var touching = false; private var last = 0L; private var under: MouseEvent? = null
    private val silence by lazy { Toolkit.getDefaultToolkit().systemEventQueue.push(object : EventQueue() {
        override fun dispatchEvent(e: AWTEvent) {
            if (e is MouseEvent) { if (touching || e.id in ECHO && System.currentTimeMillis() - last < 300) return; under = e.takeIf { it.id != MouseEvent.MOUSE_EXITED } }
            super.dispatchEvent(e)
        }
    }) }
    private fun leave() { val e = under ?: return; under = null; e.component.dispatchEvent(MouseEvent(e.component, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, -1, -1, 0, false)) }

    fun on(w: ComposeWindow) {
        if (failed) return
        val id = runCatching { shell(w) }.getOrNull() ?: return
        synchronized(this) {
            val x = wire ?: runCatching { Wire(::came) { t -> wire = null; touching = false; android.util.Log.w("PrintDeck", "Fingers come as a mouse from now on", t) } }.onFailure { failed = true; android.util.Log.w("PrintDeck", "Fingers come as a mouse", it) }.getOrNull() ?: return
            wire = x; silence; runCatching { x.add(id, w) }
        }
    }
    fun off(w: ComposeWindow) { touching = false; synchronized(this) { wire?.forget(w) } }

    /** The window as the display knows it. */
    private fun shell(w: ComposeWindow): Int? {
        val a = Class.forName("sun.awt.AWTAccessor"); val c = a.getMethod("getComponentAccessor").invoke(null)
        val peer = Class.forName("sun.awt.AWTAccessor\$ComponentAccessor").getMethod("getPeer", java.awt.Component::class.java).invoke(c, w) ?: return null
        return (Class.forName("sun.awt.X11.XBaseWindow").getDeclaredMethod("getWindow").apply { isAccessible = true }.invoke(peer) as Long).toInt().takeIf { it != 0 }
    }

    private fun came(w: ComposeWindow, t: Touches) {
        synchronized(queue) {
            // Moves that the window hasn't looked at yet are worth one. Otherwise a slow page trails behind the finger.
            queue.lastOrNull()?.takeIf { it.window === w && it.what.kind == Touches.MOVE && t.kind == Touches.MOVE }?.let { it.what = t; return }
            queue.addLast(Pending(w, t)); if (queue.size > 1) return
        }
        EventQueue.invokeLater { while (true) { val p = synchronized(queue) { queue.removeFirstOrNull() } ?: break; runCatching { give(p.window, p.what) }.onFailure { android.util.Log.w("PrintDeck", "A touch was lost", it) } } }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun give(w: ComposeWindow, t: Touches) {
        val s = scene(w) ?: return
        if (t.kind == Touches.STOP) { touching = false; s.cancelPointerInput(); return }
        if (!touching) { leave(); touching = true }
        // Before it is told: what the finger pressed may open a window that waits for an answer.
        if (t.down.isEmpty()) { touching = false; last = System.currentTimeMillis() }
        fun one(f: Touches.Finger, down: Boolean) = ComposeScenePointer(PointerId(f.id.toLong() and 0xffffffffL), Offset(f.x, f.y), down, PointerType.Touch)
        s.sendPointerEvent(when (t.kind) { Touches.BEGIN -> PointerEventType.Press; Touches.END -> PointerEventType.Release; else -> PointerEventType.Move }, t.down.map { one(it, true) } + listOfNotNull(t.gone?.let { one(it, false) }), timeMillis = t.time,
            // Without a button Compose takes it that someone is at the keyboard, and marks whatever was touched last.
            button = if (t.kind == Touches.BEGIN) PointerButton.Primary else null)
    }
    /** Compose keeps this to itself. A test looks whether it is still there. */
    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    fun scene(w: ComposeWindow): ComposeScene? {
        fun Any.held(name: String) = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)
        val m = w.held("composePanel")?.held("_composeContainer")?.held("mediator") ?: return null
        return m.javaClass.getDeclaredMethod("getScene").apply { isAccessible = true }.invoke(m) as ComposeScene
    }
}

/** As much of the display's own language (X11 and its XInput) as it takes to hear about fingers. */
private class Wire(val came: (ComposeWindow, Touches) -> Unit, val lost: (Throwable) -> Unit) {
    private val line: SocketChannel; private val from: DataInputStream; private val input: Int; private var count = 0
    private val asked = HashMap<Int, ComposeWindow>(); private val owner = HashMap<Int, ComposeWindow>(); private val hands = HashMap<ComposeWindow, Hand>()

    init {
        val d = System.getenv("DISPLAY") ?: error("no display"); check(d.startsWith(":") || d.startsWith("unix:")) { "a display elsewhere" }
        val n = d.substringAfter(':').substringBefore('.')
        line = SocketChannel.open(StandardProtocolFamily.UNIX); line.connect(UnixDomainSocketAddress.of("/tmp/.X11-unix/X$n")); from = DataInputStream(Channels.newInputStream(line).buffered())
        try {
            val key = cookie(n); val name = if (key == null) ByteArray(0) else COOKIE.toByteArray(); val k = key ?: ByteArray(0)
            write(buffer(12 + pad(name.size) + pad(k.size)).put('l'.code.toByte()).put(0).putShort(11).putShort(0).putShort(name.size.toShort()).putShort(k.size.toShort()).putShort(0).put(name).position(12 + pad(name.size)).put(k))
            val head = read(8); val rest = read((head.getShort(6).toInt() and 0xffff) * 4); check(head.get(0).toInt() == 1) { "refused: ${String(rest.array(), Charsets.ISO_8859_1).trim('\u0000').take(80)}" }
            val x = "XInputExtension".toByteArray(); ask(98, 0, 4 + pad(x.size)) { putShort(x.size.toShort()).putShort(0).put(x) }
            val e = reply(); check(e.get(8).toInt() != 0) { "no XInput" }; input = e.get(9).toInt() and 0xff
            ask(input, 47, 4) { putShort(2).putShort(2) }; val v = reply(); check(v.getShort(8) > 2 || v.getShort(8).toInt() == 2 && v.getShort(10) >= 2) { "an old XInput" }
        } catch (t: Throwable) { line.close(); throw t }
        Thread({ runCatching { while (true) hear(next()) }.exceptionOrNull()?.let { runCatching { line.close() }; lost(it) } }, "fingers").apply { isDaemon = true; start() }
    }

    /** Asks for the fingers on this window and everything in it, now and later: Java draws in a window within its window. */
    @Synchronized fun add(id: Int, w: ComposeWindow) {
        if (owner.put(id, w) === w) return
        // 1 is every pointer there is. Beginning, moving and leaving can only be asked for together.
        ask(input, 46, 16) { putInt(id).putShort(1).putShort(0).putShort(1).putShort(1).putInt((1 shl Touches.BEGIN) or (1 shl Touches.MOVE) or (1 shl Touches.END)) }
        ask(2, 0, 12) { putInt(id).putInt(1 shl 11).putInt(1 shl 19) }
        asked[ask(15, 0, 4) { putInt(id) }] = w
    }
    @Synchronized fun forget(w: ComposeWindow) { owner.values.removeAll { it === w }; hands.remove(w) }

    @Synchronized private fun hear(p: ByteBuffer) {
        when (p.get(0).toInt() and 0x7f) {
            1 -> asked.remove(p.getShort(2).toInt() and 0xffff)?.let { w -> for (i in 0 until (p.getShort(16).toInt() and 0xffff)) add(p.getInt(32 + 4 * i), w) }
            16 -> owner[p.getInt(4)]?.let { add(p.getInt(8), it) }
            17 -> owner.remove(p.getInt(8))
            35 -> if (p.get(1).toInt() and 0xff == input) { val kind = p.getShort(8).toInt(); if (kind in Touches.BEGIN..Touches.END) owner[p.getInt(24)]?.let { w ->
                hands.getOrPut(w) { Hand() }.got(kind, Touches.Finger(p.getInt(16), p.getInt(40) / 65536f, p.getInt(44) / 65536f), System.currentTimeMillis())?.let { came(w, it) } } }
        }
    }

    private fun next(): ByteBuffer { val a = read(32); val k = a.get(0).toInt() and 0x7f; if (k != 1 && k != 35) return a; val more = a.getInt(4); check(more in 0..1_000_000); return if (more == 0) a else buffer(32 + more * 4).put(a.array()).put(read(more * 4).array()).also { it.clear() } }
    private fun reply(): ByteBuffer { while (true) { val p = next(); if (p.get(0).toInt() == 0) error("X error ${p.get(1)}"); if (p.get(0).toInt() == 1) return p } }
    private fun ask(op: Int, minor: Int, size: Int, fill: ByteBuffer.() -> Unit): Int { val b = buffer(4 + size).put(op.toByte()).put(minor.toByte()).putShort(((4 + size) / 4).toShort()); b.fill(); write(b); count = (count + 1) and 0xffff; return count }
    private fun write(b: ByteBuffer) { b.clear(); while (b.hasRemaining()) line.write(b) }
    private fun read(n: Int) = buffer(n).also { from.readFully(it.array()) }
    private fun buffer(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    companion object { const val COOKIE = "MIT-MAGIC-COOKIE-1"; fun pad(n: Int) = (n + 3) / 4 * 4
        private fun cookie(n: String): ByteArray? { val f = File(System.getenv("XAUTHORITY") ?: "${System.getProperty("user.home")}/.Xauthority"); return if (f.canRead()) f.inputStream().buffered().use { cookieIn(it, n) } else null } }
}

/** The key to display [n] in a file of keys. A key without a number is for any. */
internal fun cookieIn(s: InputStream, n: String): ByteArray? { val d = DataInputStream(s); fun part() = ByteArray(d.readUnsignedShort()).also { d.readFully(it) }
    try { while (true) { d.readUnsignedShort(); part(); val number = String(part()); val name = String(part()); val key = part(); if (name == "MIT-MAGIC-COOKIE-1" && (number == n || number.isEmpty())) return key } } catch (e: java.io.EOFException) { return null } }
