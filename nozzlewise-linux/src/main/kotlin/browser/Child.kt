package org.cef.browser

import org.cef.CefApp
import org.cef.CefBrowserSettings
import org.cef.CefClient
import org.cef.CefSettings
import org.cef.SystemBootstrap
import org.cef.callback.*
import org.cef.handler.*
import org.cef.misc.BoolRef
import org.cef.network.CefRequest
import app.printdeck.Ads
import app.printdeck.WINDOWS
import org.json.JSONObject
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * The browser behind the 3Drop tab and a printer's own page. It runs as a process of its own, started with --browser, so that nothing a web page does
 * can stop print watching. Pictures go to the app through a file both can see, everything else as lines: orders come in, news goes out after [MARK].
 */
object Frames { const val WIDE = 5120; const val HIGH = 2880; const val EACH = WIDE.toLong() * HIGH * 4; const val TILE = 256; const val MARK = "@nw@ " }

private fun say(what: String, fill: JSONObject.() -> Unit = {}) = synchronized(Frames) { println(Frames.MARK + JSONObject().put("is", what).apply(fill)) }

/** Pictures a second. Windows computers are seldom short of power, and their screens show 60 and more; 24 looked slow there. */
private val QUICK = if (WINDOWS) 60 else 24; private val CALM = if (WINDOWS) 30 else 10

/** A browser that is drawn into memory. In CEF's own package because its base is only open there. */
private class Hidden(client: CefClient, private val url: String, file: File, private val panel: JPanel) : CefBrowser_N(client, url, null, null, null, CefBrowserSettings()), CefRenderHandler {
    @Volatile var wide = 900; @Volatile var high = 700; @Volatile var scale = 1.0
    private val out: MappedByteBuffer = RandomAccessFile(file, "rw").use { f -> if (f.length() != Frames.EACH) f.setLength(Frames.EACH); f.channel.map(FileChannel.MapMode.READ_WRITE, 0, Frames.EACH) }
    private var base = ByteBuffer.allocate(0); private var bw = 0; private var bh = 0; private var list: Rectangle? = null; private var listBits: ByteArray? = null; private var lw = 0
    /** The tiles that changed since the app last got some, and whether it is still busy with those. */
    private val due = java.util.BitSet(); private var busy = false; private var resting = false

    /** The client answers the focus by asking for it again, without end. */
    private var asking = false
    override fun setFocus(on: Boolean) { if (asking) return; asking = true; try { super.setFocus(on) } finally { asking = false } }
    override fun createImmediately() { createBrowser(client, 0, url, true, false, panel, null) }
    override fun getUIComponent() = panel
    override fun getRenderHandler() = this
    override fun createDevToolsBrowser(c: CefClient?, u: String?, x: CefRequestContext?, p: CefBrowser_N?, at: Point?): CefBrowser_N = throw UnsupportedOperationException()
    override fun createScreenshot(native: Boolean): java.util.concurrent.CompletableFuture<java.awt.image.BufferedImage> = throw UnsupportedOperationException()
    fun size(w: Int, h: Int, s: Double) { scale = s; wide = w.coerceIn(1, Frames.WIDE); high = h.coerceIn(1, Frames.HIGH); wasResized((wide / s).toInt().coerceAtLeast(1), (high / s).toInt().coerceAtLeast(1)) }
    fun mouse(e: MouseEvent) = sendMouseEvent(e); fun wheel(e: MouseWheelEvent) = sendMouseWheelEvent(e); fun key(e: KeyEvent) = sendKeyEvent(e)

    override fun getViewRect(b: CefBrowser?) = Rectangle(0, 0, (wide / scale).toInt().coerceAtLeast(1), (high / scale).toInt().coerceAtLeast(1))
    override fun getScreenInfo(b: CefBrowser?, i: CefScreenInfo): Boolean { i.Set(scale, 32, 8, false, getViewRect(b), getViewRect(b)); return true }
    override fun getScreenPoint(b: CefBrowser?, p: Point) = p
    override fun onPopupShow(b: CefBrowser?, show: Boolean) { if (!show) synchronized(due) { list?.let { r -> mark(Rectangle(r.x, r.y, lw, r.height.coerceAtLeast((listBits?.size ?: 0) / 4 / lw.coerceAtLeast(1)))) }; list = null; listBits = null; hand() } }
    override fun onPopupSize(b: CefBrowser?, r: Rectangle) { list = Rectangle((r.x * scale).toInt(), (r.y * scale).toInt(), r.width, r.height) }
    override fun onPaint(b: CefBrowser?, popup: Boolean, dirty: Array<Rectangle>?, bits: ByteBuffer, w: Int, h: Int) {
        if (w > Frames.WIDE || h > Frames.HIGH) return
        synchronized(due) {
            if (popup) { listBits = ByteArray(w * h * 4).also { bits.duplicate().apply { position(0) }.get(it) }; lw = w; list?.let { mark(Rectangle(it.x, it.y, w, h)) } }
            else {
                val all = w != bw || h != bh; if (base.capacity() < w * h * 4) base = ByteBuffer.allocateDirect(w * h * 4); bw = w; bh = h
                for (r in if (all || dirty == null) arrayOf(Rectangle(0, 0, w, h)) else dirty) { val c = r.intersection(Rectangle(0, 0, w, h)); if (c.isEmpty) continue
                    if (c.width == w) base.put(c.y * w * 4, bits, c.y * w * 4, c.height * w * 4) else for (y in c.y until c.y + c.height) { val at = (y * w + c.x) * 4; base.put(at, bits, at, c.width * 4) }; mark(c) }
            }
            hand()
        }
    }
    private fun mark(r: Rectangle) { if (bw == 0) return; val across = (bw + Frames.TILE - 1) / Frames.TILE; val c = r.intersection(Rectangle(0, 0, bw, bh)); if (c.isEmpty) return
        for (y in c.y / Frames.TILE..(c.y + c.height - 1) / Frames.TILE) due.set(y * across + c.x / Frames.TILE, y * across + (c.x + c.width - 1) / Frames.TILE + 1) }
    /** The app gets only what changed, and nothing more until it has shown that. So a slow computer sees fewer pictures instead of falling behind. */
    private fun hand() {
        if (bw == 0 || busy || resting || due.isEmpty) return; val across = (bw + Frames.TILE - 1) / Frames.TILE; val tiles = org.json.JSONArray()
        val r = list; val l = listBits // An opened choice list comes as a picture of its own.
        due.stream().forEach { t -> val x0 = t % across * Frames.TILE; val y0 = t / across * Frames.TILE; if (y0 >= bh) return@forEach; val x1 = minOf(x0 + Frames.TILE, bw)
            for (y in y0 until minOf(y0 + Frames.TILE, bh)) { val at = (y * bw + x0) * 4; out.put(at, base, at, (x1 - x0) * 4)
                if (r != null && l != null && lw > 0 && y - r.y in 0 until l.size / 4 / lw) { val a = maxOf(x0, r.x); val b = minOf(x1, r.x + lw); if (b > a) out.put((y * bw + a) * 4, l, ((y - r.y) * lw + a - r.x) * 4, (b - a) * 4) } }
            tiles.put(t) }
        due.clear(); busy = true; say("picture") { put("w", bw); put("h", bh); put("tiles", tiles) }
    }
    fun shown() = synchronized(due) { busy = false; hand() }

    /** How often a page is drawn: smoothly while the owner scrolls or types, less often when only the page itself moves. */
    private var rate = 0; private val calm = javax.swing.Timer(1500) { pace(CALM) }.apply { isRepeats = false }
    private fun pace(n: Int) { if (n != rate) { rate = n; setWindowlessFrameRate(n) } }
    fun awake() { if (resting) return; pace(QUICK); calm.restart() }
    /** Out of sight a page is drawn once a second, and not passed on. (Chromium can also freeze a page, but one that is drawn into memory never woke up from it.) */
    fun rest(on: Boolean) { synchronized(due) { resting = on }; if (on) { calm.stop(); pace(1) } else { awake(); synchronized(due) { mark(Rectangle(0, 0, bw, bh)); hand() } } }
    override fun addOnPaintListener(l: Consumer<CefPaintEvent>?) {}; override fun setOnPaintListener(l: Consumer<CefPaintEvent>?) {}; override fun removeOnPaintListener(l: Consumer<CefPaintEvent>?) {}
    override fun onCursorChange(b: CefBrowser?, c: Int): Boolean { say("cursor") { put("c", c) }; return true }
    override fun startDragging(b: CefBrowser?, d: CefDragData?, mask: Int, x: Int, y: Int) = false
    override fun updateDragCursor(b: CefBrowser?, o: Int) {}
}

/** The library looks up the character of a key among X11's names for keys, where "no character" happens to be Delete. So keys without one get the name they have there. */
private fun key(id: Int, code: Int, mods: Int, char: Int): Char? = when {
    // Java types a line feed for Enter. A page only searches, signs in or starts a new line for a return.
    id == KeyEvent.KEY_TYPED && char == '\n'.code -> '\r'
    id == KeyEvent.KEY_TYPED -> char.toChar().takeIf { mods and KeyEvent.CTRL_DOWN_MASK == 0 || it.code >= 32 || it == '\r' || it == '\n' }
    code in OWN -> char.toChar()
    code in NAMES -> NAMES.getValue(code).toChar()
    code in KeyEvent.VK_F1..KeyEvent.VK_F12 -> (0xffbe + code - KeyEvent.VK_F1).toChar()
    mods and KeyEvent.CTRL_DOWN_MASK != 0 && (code in KeyEvent.VK_A..KeyEvent.VK_Z || code in KeyEvent.VK_0..KeyEvent.VK_9) -> code.toChar().lowercaseChar()
    char == KeyEvent.CHAR_UNDEFINED.code -> null
    else -> char.toChar()
}
/** The library knows these by themselves. */
private val OWN = setOf(KeyEvent.VK_BACK_SPACE, KeyEvent.VK_DELETE, KeyEvent.VK_DOWN, KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_TAB, KeyEvent.VK_UP)
private val NAMES = mapOf(KeyEvent.VK_HOME to 0xff50, KeyEvent.VK_END to 0xff57, KeyEvent.VK_INSERT to 0xff63, KeyEvent.VK_PAGE_UP to 0xff55, KeyEvent.VK_PAGE_DOWN to 0xff56, KeyEvent.VK_SHIFT to 0xffe1, KeyEvent.VK_CONTROL to 0xffe3, KeyEvent.VK_ALT to 0xffe9, KeyEvent.VK_CAPS_LOCK to 0xffe5, KeyEvent.VK_ALT_GRAPH to 0xfe03)

private val SCAN by lazy { KeyEvent::class.java.getDeclaredField("scancode").apply { isAccessible = true } }

private const val OPENS = "@nw opens"; private const val ALIVE = "@nw alive"
/** There is one page here, so what wants a window of its own takes its place. The library would drop it without a word. */
private const val ONE = "(()=>{if(window.__one)return;window.__one=1;const go=u=>{if(u&&u!='about:blank'){console.debug('$OPENS');top.location.href=new URL(u,document.baseURI).href}};" +
    "window.open=(u,n)=>{if(n=='_self'){location.href=u;return window}go(u);const l={set href(v){go(v)},get href(){return''},assign:go,replace:go};return{closed:false,close(){},focus(){},blur(){},postMessage(){},document:{write(){},close(){}},get location(){return l},set location(v){go(v)}}};" +
    "const own=e=>{const t=e&&e.getAttribute&&e.getAttribute('target');if(t&&!['_self','_top','_parent'].includes(t.toLowerCase())&&![...document.querySelectorAll('iframe')].some(f=>f.name==t))e.target='_top'};" +
    "addEventListener('click',e=>{for(const n of e.composedPath())if(n.tagName=='A'||n.tagName=='AREA')own(n)},true);addEventListener('submit',e=>own(e.target),true)})()"

/** Creality's sign-in with Google and others uses a second window with a mouse, and this same one on a touch screen. So there it hears of a touch screen. */
private const val TOUCH = "(()=>{if(location.hostname!='id.creality.com'||window.__touch)return;window.__touch=1;const own=window.matchMedia.bind(window);window.matchMedia=q=>own(/^\\s*\\(pointer:\\s*coarse\\)\\s*$/.test(q)?'all':q)})()"

private const val TAKE = "(()=>{const a=document.activeElement;let t='';try{t=a.type!='password'&&a.value!==undefined&&a.selectionStart!=a.selectionEnd?a.value.substring(a.selectionStart,a.selectionEnd):''}catch(e){};t=t||getSelection().toString();if(t)console.debug('MARK'+t)})()"

/** What a page may take as a link: anything else belongs to another program. */
private val PLAIN = setOf("http", "https", "about", "blob", "data", "javascript", "devtools", "chrome-error")

fun browser() {
    Thread.setDefaultUncaughtExceptionHandler { t, e -> System.err.println("${t.name}: $e" + e.stackTrace.take(12).joinToString("") { "\n    $it" }) }
    val orders = System.`in`.bufferedReader(); val o = JSONObject(orders.readLine() ?: return) // the first line says how to start
    val kit = File(o.getString("kit")); val room = File(o.getString("room")).apply { mkdirs() }; val most = o.getLong("most"); val proxy = o.optString("proxy"); val key = o.optString("key")
    // Windows wakes a waiting program only every 16 ms, and Chromium's work is done by a timer here. While a thread sleeps for a time that isn't a multiple of ten, Java asks for 1 ms.
    if (WINDOWS) Thread { runCatching { Thread.sleep(Long.MAX_VALUE) } }.apply { isDaemon = true; name = "fine timer"; start() }
    SystemBootstrap.setLoader { }
    System.loadLibrary("jawt"); (if (WINDOWS) listOf("chrome_elf.dll", "libcef.dll", "jcef.dll") else listOf("libcef.so", "libjcef.so")).forEach { System.load(File(kit, it).path) }
    val args = listOfNotNull("--no-sandbox", if (WINDOWS) null else "--ozone-platform=headless" /* without a link to the desktop: it would take the clipboard and then not answer the other programs */, "--disable-features=SpareRendererForSitePerProcess,Translate,MediaRouter,NetworkTimeServiceQuerying,OptimizationHints,AutofillServerCommunication,ChromeWhatsNewUI", "--allow-browser-signin=false", "--gaia-url=http://127.0.0.1:9", "--google-base-url=http://127.0.0.1:9" /* it says hello to Google at every start; pages can still use Google */, "--force-dark-mode=0", "--disable-spell-checking", "--no-first-run", "--disable-chrome-login-prompt" /* the question for a password comes here */, "--disable-background-networking", "--disable-component-update", "--disable-sync", "--disable-domain-reliability", "--disable-default-apps", "--no-pings", "--metrics-recording-only", "--password-store=basic") + if (proxy.isEmpty()) emptyList() else listOf("--proxy-server=$proxy", "--proxy-bypass-list=<-loopback>")
    if (!CefApp.startup(args.toTypedArray())) { say("lost"); return }
    CefApp.addAppHandler(object : CefAppHandlerAdapter(args.toTypedArray()) { override fun stateHasChanged(s: CefApp.CefAppState) { if (s == CefApp.CefAppState.TERMINATED) Runtime.getRuntime().halt(0) } })
    val app = CefApp.getInstance(CefSettings().apply {
        windowless_rendering_enabled = true; browser_subprocess_path = File(kit, if (WINDOWS) "jcef_helper.exe" else "jcef_helper").path; resources_dir_path = kit.path; locales_dir_path = File(kit, "locales").path
        root_cache_path = o.getString("keep"); cache_path = o.getString("keep"); persist_session_cookies = true; log_severity = CefSettings.LogSeverity.LOGSEVERITY_DISABLE
    })
    // Adverts. The list takes a moment to read, so that starts right away; a printer's own page has none.
    val ads = o.optString("ads").takeIf { it.isNotEmpty() }?.let { java.util.concurrent.CompletableFuture.supplyAsync { runCatching { Ads.load(File(it)) }.onFailure { e -> System.err.println("ads: $e") }.getOrNull() } }
    val blocking = java.util.concurrent.atomic.AtomicBoolean(o.optBoolean("block")); val page = java.util.concurrent.atomic.AtomicReference(o.getString("url"))
    val watch = object : CefResourceRequestHandlerAdapter() {
        override fun onBeforeResourceLoad(b: CefBrowser?, f: CefFrame?, q: CefRequest): Boolean {
            val kind = when (q.resourceType) {
                CefRequest.ResourceType.RT_MAIN_FRAME -> return false
                CefRequest.ResourceType.RT_SUB_FRAME -> Ads.Kind.Frame; CefRequest.ResourceType.RT_STYLESHEET -> Ads.Kind.Style; CefRequest.ResourceType.RT_SCRIPT, CefRequest.ResourceType.RT_WORKER, CefRequest.ResourceType.RT_SHARED_WORKER, CefRequest.ResourceType.RT_SERVICE_WORKER -> Ads.Kind.Script
                CefRequest.ResourceType.RT_IMAGE, CefRequest.ResourceType.RT_FAVICON -> Ads.Kind.Image; CefRequest.ResourceType.RT_FONT_RESOURCE -> Ads.Kind.Font; CefRequest.ResourceType.RT_OBJECT, CefRequest.ResourceType.RT_PLUGIN_RESOURCE -> Ads.Kind.Object; CefRequest.ResourceType.RT_MEDIA -> Ads.Kind.Media
                CefRequest.ResourceType.RT_XHR -> Ads.Kind.Xhr; CefRequest.ResourceType.RT_PING, CefRequest.ResourceType.RT_CSP_REPORT -> Ads.Kind.Ping; else -> Ads.Kind.Other }
            if (!blocking.get() || ads?.get()?.blocks(q.url, page.get(), kind) != true) return false
            // The empty frame would say that it was blocked.
            if (kind == Ads.Kind.Frame) f?.parent?.executeJavaScript("for(const f of document.querySelectorAll('iframe'))if(f.src==${JSONObject.quote(q.url)})f.style.setProperty('display','none','important')", "", 0)
            return true
        }
    }
    val client = app.createClient(); val stopping = ConcurrentHashMap.newKeySet<Int>(); val names = ConcurrentHashMap<Int, String>()
    lateinit var it: Hidden; val mark = java.util.UUID.randomUUID().toString(); var asked = 0L
    /** The page that asked for a window of its own, and whether the app itself is ending this. */
    val opener = java.util.concurrent.atomic.AtomicReference<String?>(null); val ending = java.util.concurrent.atomic.AtomicBoolean(false)
    client.addLoadHandler(object : CefLoadHandlerAdapter() {
        override fun onLoadStart(b: CefBrowser, f: CefFrame, how: CefRequest.TransitionType?) { f.executeJavaScript(ONE, "", 0); f.executeJavaScript(TOUCH, "", 0); val host = runCatching { java.net.URI(f.url).host }.getOrNull()
            if (host != null && blocking.get()) ads?.thenAccept { a -> val css = a?.hides(host).orEmpty(); if (css.isNotEmpty()) f.executeJavaScript(Ads.wear(JSONObject.quote(css)), "", 0) } }
        override fun onLoadingStateChange(b: CefBrowser, loading: Boolean, back: Boolean, forward: Boolean) = say("loading") { put("on", loading); put("back", back) }
        override fun onLoadError(b: CefBrowser, f: CefFrame, c: CefLoadHandler.ErrorCode, t: String?, u: String?) { if (f.isMain && c != CefLoadHandler.ErrorCode.ERR_ABORTED) say("failed") { put("why", c.name) } }
        override fun onLoadEnd(b: CefBrowser, f: CefFrame, code: Int) { if (f.isMain && code == 502 && proxy.isNotEmpty()) say("failed") { put("why", "502") } else if (f.isMain && code in 200..599) say("fine") }
    })
    client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
        override fun onAddressChange(b: CefBrowser, f: CefFrame, u: String?) { if (f.isMain) { u?.let(page::set); say("at") { put("url", u.orEmpty()); put("back", b.canGoBack()) } } }
        override fun onCursorChange(b: CefBrowser?, c: Int): Boolean { say("cursor") { put("c", c) }; return true }
        // What was marked comes back this way, and only right after the owner asked for it.
        override fun onConsoleMessage(b: CefBrowser?, l: CefSettings.LogSeverity?, m: String?, from: String?, line: Int): Boolean { if (m == OPENS) opener.set(page.get()) else if (m == ALIVE) say("alive") else if (m != null && m.startsWith(mark) && System.nanoTime() - asked < 1_000_000_000) { asked = 0; say("copied") { put("text", m.substring(mark.length).take(1_000_000)) } }; return true }
    })
    client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
        /** A page may close its window, as sign-ins in a window of their own do when they are done. This is the only one, so what was here before comes back instead. */
        override fun doClose(b: CefBrowser): Boolean {
            if (ending.get()) return it.doClose()
            val from = opener.getAndSet(null); say("shut") { put("window", from != null) }
            SwingUtilities.invokeLater { if (from != null) it.loadURL(from) else if (it.canGoBack()) it.goBack() else it.reload() }; return true
        }
        override fun onAfterCreated(b: CefBrowser) { say("ready"); SwingUtilities.invokeLater { it.size(it.wide, it.high, it.scale); it.awake() } }
    })
    client.addRequestHandler(object : CefRequestHandlerAdapter() {
        override fun onBeforeBrowse(b: CefBrowser, f: CefFrame, q: CefRequest, gesture: Boolean, again: Boolean): Boolean { val u = q.url; if (u.substringBefore(':').lowercase() in PLAIN) { if (f.isMain) page.set(u); return false }; say("other") { put("url", u); put("gesture", gesture || f.isMain) }; return true }
        override fun getResourceRequestHandler(b: CefBrowser?, f: CefFrame?, q: CefRequest?, nav: Boolean, download: Boolean, from: String?, stop: BoolRef?): CefResourceRequestHandler? = if (ads != null && !download) watch else null
        override fun getAuthCredentials(b: CefBrowser, from: String?, isProxy: Boolean, host: String?, port: Int, realm: String?, scheme: String?, c: CefAuthCallback): Boolean { if (isProxy && key.isNotEmpty() && host == "127.0.0.1") { c.Continue("printdeck", key); return true }; return false }
        override fun onRenderProcessTerminated(b: CefBrowser, s: CefRequestHandler.TerminationStatus?, code: Int, t: String?) = say("lost")
    })
    client.addDownloadHandler(object : CefDownloadHandlerAdapter() {
        override fun onBeforeDownload(b: CefBrowser, d: CefDownloadItem, name: String?, c: CefBeforeDownloadCallback): Boolean { names[d.id] = name?.ifBlank { null } ?: "Model"; c.Continue(File(room, "fetched ${ProcessHandle.current().pid()} ${d.id}").path, false); return true }
        override fun onDownloadUpdated(b: CefBrowser, d: CefDownloadItem, c: CefDownloadItemCallback) {
            val name = names[d.id] ?: return
            if (d.isComplete) { names.remove(d.id); say("got") { put("id", d.id); put("name", name); put("file", d.fullPath) } }
            else if (d.isCanceled || !d.isInProgress) { names.remove(d.id); say("stopped") { put("id", d.id); put("name", name); put("asked", d.id in stopping) } }
            else if (d.totalBytes > most || d.receivedBytes > most) { names.remove(d.id); c.cancel(); say("big") { put("id", d.id) } }
            else if (stopping.contains(-1) || d.id in stopping) c.cancel()
            else say("getting") { put("id", d.id); put("name", name); put("percent", if (d.totalBytes > 0) (d.receivedBytes * 100 / d.totalBytes).toInt() else -1) }
        }
    })
    client.addJSDialogHandler(object : CefJSDialogHandlerAdapter() {
        override fun onJSDialog(b: CefBrowser, u: String?, kind: CefJSDialogHandler.JSDialogType, text: String?, d: String?, c: CefJSDialogCallback, hide: BoolRef): Boolean { if (kind == CefJSDialogHandler.JSDialogType.JSDIALOGTYPE_ALERT) { say("told") { put("text", text.orEmpty()) }; hide.set(true) } else c.Continue(kind == CefJSDialogHandler.JSDialogType.JSDIALOGTYPE_CONFIRM && o.optBoolean("trust"), ""); return kind != CefJSDialogHandler.JSDialogType.JSDIALOGTYPE_ALERT }
        override fun onBeforeUnloadDialog(b: CefBrowser, text: String?, again: Boolean, c: CefJSDialogCallback): Boolean { c.Continue(true, ""); return true }
    })
    client.addContextMenuHandler(object : CefContextMenuHandlerAdapter() { override fun onBeforeContextMenu(b: CefBrowser?, f: CefFrame?, p: CefContextMenuParams?, m: CefMenuModel) { m.clear() } })
    val panel = JPanel()
    SwingUtilities.invokeAndWait { it = Hidden(client, o.getString("url"), File(o.getString("frames")), panel); it.wide = o.getInt("w"); it.high = o.getInt("h"); it.scale = o.getDouble("scale"); it.createImmediately(); it.setFocus(true) }
    val b = it
    // When the app ends, so does this.
    orders.forEachLine { l -> val x = runCatching { JSONObject(l) }.getOrNull() ?: return@forEachLine; SwingUtilities.invokeLater { runCatching { if (x.getString("do") in setOf("wheel", "key", "edit", "go", "back", "again") || x.optInt("id") == MouseEvent.MOUSE_PRESSED || x.optInt("id") == MouseEvent.MOUSE_DRAGGED) b.awake(); when (x.getString("do")) {
        "shown" -> b.shown(); "rest" -> b.rest(x.getBoolean("on")); "ads" -> { blocking.set(x.getBoolean("on")); b.reload() }
        "size" -> b.size(x.getInt("w"), x.getInt("h"), x.getDouble("scale"))
        "mouse" -> b.mouse(MouseEvent(panel, x.getInt("id"), System.currentTimeMillis(), x.getInt("mods"), x.getInt("x"), x.getInt("y"), x.getInt("n"), false, x.getInt("b")))
        "wheel" -> b.wheel(MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), x.getInt("mods"), x.getInt("x"), x.getInt("y"), 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, x.getInt("by"), x.getInt("n")))
        "edit" -> { asked = System.nanoTime(); b.focusedFrame?.let { f -> when (x.getString("what")) { "c" -> f.executeJavaScript(TAKE.replace("MARK", mark), "", 0); "v" -> f.executeJavaScript("document.execCommand('insertText', false, ${JSONObject.quote(x.getString("text"))})", "", 0); "x" -> f.executeJavaScript(TAKE.replace("MARK", mark) + ";document.execCommand('delete')", "", 0); "a" -> f.selectAll(); "z" -> f.undo(); "y" -> f.redo() } } }
        "key" -> { val id = x.getInt("id"); val code = x.getInt("code"); val mods = x.getInt("mods"); if (WINDOWS) b.key(KeyEvent(panel, id, System.currentTimeMillis(), mods, code, x.getInt("char").toChar().let { if (it == '\n') '\r' else it }).also { runCatching { SCAN.setLong(it, x.optLong("scan")) } }) else key(id, code, mods, x.getInt("char"))?.let { b.key(KeyEvent(panel, id, System.currentTimeMillis(), mods, code, it)) } }
        "focus" -> b.setFocus(x.getBoolean("on"))
        "go" -> { opener.set(null); b.mainFrame?.executeJavaScript("console.debug('$ALIVE')", "", 0) ?: say("alive"); b.loadURL(x.getString("url")) }; "back" -> b.goBack(); "again" -> b.reload(); "fetch" -> b.startDownload(x.getString("url"))
        "stop" -> { names.keys.forEach { stopping += it } }
    } } } }
    // Cookies are written down a little later; a proper end sees to that.
    SwingUtilities.invokeLater { ending.set(true); b.close(true); app.dispose() }; Thread.sleep(2500); Runtime.getRuntime().halt(0)
}
