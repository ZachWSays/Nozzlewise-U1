package app.printdeck.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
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
import app.printdeck.Links
import app.printdeck.fetcher
import org.json.JSONObject
import java.util.UUID

/** Where the owner was, for when they come back from another tab. */
private var kept: Bundle? = null

/** Takes files that a page makes itself. Any site can call this, so it only listens after a tap on a download, and only to whoever knows its [word]. */
private class Hatch(val got: (String, String) -> Unit, val lost: () -> Unit) {
    @Volatile var word: String? = null
    @JavascriptInterface fun take(word: String, data: String, name: String) { if (word == this.word) { this.word = null; if (data.isEmpty()) lost() else got(data, name) } }
}

/** 3Drop, and the sites it leads to. A model that is downloaded here opens in the Slice tab. */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(snack: SnackbarHostState, offline: Boolean, tabs: @Composable () -> Unit, slice: () -> Unit) {
    val ctx = LocalContext.current; val fetcher = ctx.fetcher
    val going by fetcher.going.collectAsStateWithLifecycle()
    val trouble by fetcher.trouble.collectAsStateWithLifecycle()
    val done by fetcher.done.collectAsStateWithLifecycle()
    val page by fetcher.page.collectAsStateWithLifecycle()
    var web by remember { mutableStateOf<WebView?>(null) }
    var place by remember { mutableStateOf("3Drop") }
    var loading by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) } // a new web view after its engine crashed

    LaunchedEffect(done) { if (done) { fetcher.done.value = false; slice() } }
    LaunchedEffect(trouble) { trouble?.let { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long); fetcher.trouble.value = null } }
    LaunchedEffect(page, web) { val w = web; page?.let { if (w != null) { failed = false; w.loadUrl(it); fetcher.page.value = null } } }
    BackHandler(canGoBack) { failed = false; web?.goBack() }

    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, bottomBar = tabs,
        topBar = {
            // The site's own name, always in sight, as this is where people sign in.
            TopAppBar({ Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (canGoBack) IconButton({ failed = false; web?.goBack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                actions = {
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
                            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                            settings.useWideViewPort = true; settings.loadWithOverviewMode = true // as phone browsers do: a page that is too wide, such as 3Drop's, is shrunk to fit
                            settings.allowFileAccess = false; settings.allowContentAccess = false
                            settings.builtInZoomControls = true; settings.displayZoomControls = false
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // sign-ins on model sites often need it
                            val v = this
                            val hatch = Hatch({ d, n -> post { fetcher.keep(d, n) } }, { fetcher.trouble.value = "Nozzlewise couldn't get this file from the page. Try the site's other download button, or its app." })
                            addJavascriptInterface(hatch, "printdeckFiles")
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
                                override fun onPageStarted(w: WebView, u: String?, i: android.graphics.Bitmap?) { failed = false; told() }
                                override fun onReceivedError(w: WebView, q: WebResourceRequest, e: WebResourceError) { if (q.isForMainFrame) failed = true }
                                // Without this, a crash inside the web engine would take the whole app down.
                                override fun onRenderProcessGone(w: WebView, d: RenderProcessGoneDetail): Boolean { failed = true; web = null; kept = null; canGoBack = false; return true }
                            }
                            webChromeClient = object : WebChromeClient() { override fun onProgressChanged(w: WebView, p: Int) { loading = p } }
                            setDownloadListener { u, agent, disposition, type, _ ->
                                if (u.startsWith("blob:") || u.startsWith("data:")) {
                                    val word = UUID.randomUUID().toString(); hatch.word = word; val q = JSONObject.quote(u); val title = JSONObject.quote(v.title.orEmpty().take(80).ifBlank { "Model" })
                                    v.evaluateJavascript("(async()=>{const k='$word',h=window.printdeckFiles;try{const u=$q;let n='';for(const a of document.querySelectorAll('a[download]'))if(a.href===u)n=a.download;const b=await(await fetch(u)).blob();if(b.size>100000000)throw 0;const r=new FileReader();r.onerror=()=>h.take(k,'','');r.onload=()=>h.take(k,String(r.result).split(',')[1]||'',n||$title);r.readAsDataURL(b)}catch(e){h.take(k,'','')}})()", null)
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
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("Getting ${g.name}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Secondary("Stop") { fetcher.stop() } }
                }
            }
        }
    }
}
