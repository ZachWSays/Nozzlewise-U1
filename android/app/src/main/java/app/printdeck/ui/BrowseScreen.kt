package app.printdeck.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.webkit.WebResourceResponse
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveModerator
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.printdeck.AdList
import app.printdeck.Ads
import app.printdeck.Fetcher
import app.printdeck.Links
import app.printdeck.PageFiles
import app.printdeck.fetcher
import app.printdeck.haul
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.SoftReference
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Where the owner was, for when they come back from another tab. */
private var kept: Bundle? = null

/** Takes files that a page makes itself. Any site can call this, so the fetcher only listens after a download began, and only to whoever knows its word. */
private class Hatch(val to: Fetcher, val ads: Blocker) {
    @JavascriptInterface fun hides(host: String) = ads.hides(host)
    @JavascriptInterface fun piece(word: String, data: String, name: String, size: Double) = to.piece(word, data, name)
    @JavascriptInterface fun end(word: String) = to.end(word)
    @JavascriptInterface fun lost(word: String) = to.lost(word)
}

/** The lists of adverts. They take a moment to read and some 10 MB, so they are read when the tab opens, and let go when the phone runs short of memory. */
private class Blocker(ctx: Context) {
    private val files = File(ctx.filesDir, "ads"); private val prefs = ctx.getSharedPreferences("browser", 0)
    var on by mutableStateOf(prefs.getBoolean("block", true)); private set
    /** The page in sight: what may load depends on it. */
    @Volatile var page = Links.HOME
    private val lists = (soft?.get() ?: CompletableFuture<Ads>().also { f -> soft = SoftReference(f); thread(name = "ads") { runCatching { Ads.load(files) }.onSuccess { f.complete(it) }.onFailure { Log.w("PrintDeck", "ads: $it"); f.completeExceptionally(it) }; AdList.renew(files) } })
    private val ads get() = if (on) runCatching { lists.get(5, TimeUnit.SECONDS) }.getOrNull() else null
    fun turn(to: Boolean) { on = to; prefs.edit().putBoolean("block", to).apply() }
    fun hides(host: String) = ads?.hides(host).orEmpty()
    /** Nothing, when it may load. An advert gets an empty answer, which upsets a page less than an error. */
    fun answer(q: WebResourceRequest): WebResourceResponse? { if (q.isForMainFrame) { page = q.url.toString(); return null }; val u = q.url.toString(); val accept = q.requestHeaders.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty()
        val k = Ads.kinds(accept, u); if (ads?.blocks(u, page, *k) != true) return null
        return if (k[0] == Ads.Kind.Image) WebResourceResponse("image/gif", null, DOT.inputStream()) else WebResourceResponse(if (k[0] == Ads.Kind.Frame) "text/html" else "text/plain", "utf-8", (if (k[0] == Ads.Kind.Frame) GONE else "").byteInputStream()) }
    companion object {
        private var soft: SoftReference<CompletableFuture<Ads>>? = null
        /** One see-through dot. */
        private val DOT = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7", 0)
        /** In place of a frame with an advert: see-through, so that it isn't a white block on a dark page. */
        private const val GONE = "<!doctype html><meta name=color-scheme content='light dark'><style>html{background:transparent}</style>"
    }
}

/** 3Drop, and the sites it leads to. Models that are downloaded here gather in a list, until the owner puts them on a plate in the Slice tab. */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(snack: SnackbarHostState, offline: Boolean, tabs: @Composable () -> Unit, slice: () -> Unit) {
    val ctx = LocalContext.current; val fetcher = ctx.fetcher
    val going by fetcher.going.collectAsStateWithLifecycle()
    val trouble by fetcher.trouble.collectAsStateWithLifecycle()
    val waiting by fetcher.waiting.collectAsStateWithLifecycle(); val parts by ctx.haul.parts.collectAsStateWithLifecycle(); var choosing by remember { mutableStateOf(false) }
    val page by fetcher.page.collectAsStateWithLifecycle()
    var web by remember { mutableStateOf<WebView?>(null) }
    var place by remember { mutableStateOf("3Drop") }
    var loading by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val ads = remember { Blocker(ctx.applicationContext) }; val scope = rememberCoroutineScope()
    var again by remember { mutableIntStateOf(0) } // a new web view after its engine crashed

    if (choosing) HaulDialog({ choosing = false }) { choosing = false; slice() }
    LaunchedEffect(trouble) { trouble?.let { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long); fetcher.trouble.value = null } }
    LaunchedEffect(page, web) { val w = web; page?.let { if (w != null) { failed = false; w.loadUrl(it); fetcher.page.value = null } } }
    // Some sites load things through a worker of their own, which the web view itself doesn't see. There is one for the whole app, so only while this tab is open.
    DisposableEffect(ads) {
        val workers = runCatching { ServiceWorkerController.getInstance() }.getOrNull(); workers?.setServiceWorkerClient(object : ServiceWorkerClient() { override fun shouldInterceptRequest(q: WebResourceRequest) = ads.answer(q) })
        onDispose { workers?.setServiceWorkerClient(null) }
    }
    BackHandler(canGoBack) { failed = false; web?.goBack() }
    WebRest(web) { fetcher.going.value != null || fetcher.waiting.value > 0 }

    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, bottomBar = tabs,
        topBar = {
            // The site's own name, always in sight, as this is where people sign in.
            TopAppBar({ Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (canGoBack) IconButton({ failed = false; web?.goBack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                actions = {
                    IconButton({ ads.turn(!ads.on); failed = false; web?.reload(); scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(if (ads.on) "Ads are blocked." else "Ads are shown, in case a page needs them to work.") } }) {
                        if (ads.on) Icon(Icons.Outlined.Shield, "Ads are blocked. Tap to show them", tint = MaterialTheme.colorScheme.primary) else Icon(Icons.Outlined.RemoveModerator, "Ads are shown. Tap to block them") }
                    IconButton({ failed = false; if (web == null) again++ else web?.reload() }) { Icon(Icons.Outlined.Refresh, "Load again") }
                    IconButton({ failed = false; web?.loadUrl(Links.HOME) }) { Icon(Icons.Outlined.Home, "3Drop") }
                }, colors = barColors())
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (loading < 100) LinearProgressIndicator({ loading / 100f }, Modifier.fillMaxWidth())
            Box(Modifier.weight(1f).fillMaxWidth()) {
                key(again) {
                    AndroidView({ c ->
                        WebView(c).apply {
                            fillsScreen()
                            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                            settings.useWideViewPort = true; settings.loadWithOverviewMode = true // as phone browsers do: a page that is too wide, such as 3Drop's, is shrunk to fit
                            settings.allowFileAccess = false; settings.allowContentAccess = false
                            settings.builtInZoomControls = true; settings.displayZoomControls = false
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // sign-ins on model sites often need it
                            val v = this
                            addJavascriptInterface(Hatch(fetcher, ads), PageFiles.NAME)
                            val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT); val hide = Ads.wear("window.${PageFiles.NAME}.hides(location.hostname)"); if (early) WebViewCompat.addDocumentStartJavaScript(this, PageFiles.EARLY + ";" + hide, setOf("*"))
                            fun told() { place = url?.let { u -> android.net.Uri.parse(u).host?.removePrefix("www.") }?.let { if (it == "three-drop.com") "3Drop" else it } ?: "3Drop"; canGoBack = canGoBack() }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(w: WebView, q: WebResourceRequest): Boolean {
                                    val u = q.url.toString(); if (q.url.scheme == "https" || q.url.scheme == "http" || q.url.scheme == "about" || q.url.scheme == "blob") return false
                                    val file = Links.slicer(u)
                                    if (file != null) { if (q.hasGesture() || q.isForMainFrame) fetcher.fetch(file, settings.userAgentString, w.url) }
                                    else if (q.hasGesture()) fetcher.trouble.value = "This button opens another app. Look for a download button instead."
                                    return true
                                }
                                override fun doUpdateVisitedHistory(w: WebView, u: String?, r: Boolean) = told()
                                override fun onPageStarted(w: WebView, u: String?, i: android.graphics.Bitmap?) { failed = false; told(); if (u != null) ads.page = u; if (!early) w.evaluateJavascript(PageFiles.EARLY + ";" + hide, null) }
                                override fun shouldInterceptRequest(w: WebView, q: WebResourceRequest) = ads.answer(q)
                                override fun onReceivedError(w: WebView, q: WebResourceRequest, e: WebResourceError) { if (q.isForMainFrame) failed = true }
                                // Without this, a crash inside the web engine would take the whole app down.
                                override fun onRenderProcessGone(w: WebView, d: RenderProcessGoneDetail): Boolean { failed = true; web = null; kept = null; canGoBack = false; return true }
                            }
                            webChromeClient = object : WebChromeClient() { override fun onProgressChanged(w: WebView, p: Int) { loading = p } }
                            setDownloadListener { u, agent, disposition, type, _ ->
                                if (u.startsWith("blob:") || u.startsWith("data:")) {
                                    val word = UUID.randomUUID().toString(); fetcher.expect(word)
                                    v.evaluateJavascript(PageFiles.take(u, word, v.title.orEmpty().take(80).ifBlank { "Model" }), null)
                                } else fetcher.fetch(u, agent, v.url, disposition?.takeIf { it.isNotBlank() }?.let { android.webkit.URLUtil.guessFileName(u, it, type) })
                            }
                            val was = kept
                            if (was == null || restoreState(was) == null) { if (fetcher.page.value == null) loadUrl(Links.HOME) }
                            web = this
                        }
                    }, Modifier.fillMaxSize(), onRelease = { w -> if (web === w) kept = Bundle().also { w.saveState(it) }; w.destroy(); web = null })
                }
                if (failed) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
                        Quiet(if (offline) "You're offline. Connect to the internet to look for models." else "This page didn't load.")
                        Primary("Try again") { failed = false; if (web == null) again++ else web?.reload() }
                    }
                }
            }
            going?.let { g ->
                Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                    if (g.percent != null) LinearProgressIndicator({ g.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("Getting ${g.name}" + if (waiting > 0) ", $waiting more after this" else "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Secondary("Stop") { fetcher.stop() } }
                }
            }
            if (parts.isNotEmpty()) HaulBar(parts.size, Modifier.padding(16.dp, 8.dp)) { choosing = true }
        }
    }
}
