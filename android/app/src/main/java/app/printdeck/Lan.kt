package app.printdeck

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** A Snapmaker U1 that answered. [serial] tells it from any other, wherever it is and whatever address it has. */
data class FoundU1(val host: String, val port: Int, val name: String, val serial: String)

/** Something answered, but it isn't a U1. */
class NotU1(message: String) : IOException(message)

/** The home network, for the edition that talks to its printer without Tailscale. Its connections stay on Wi-Fi even where the phone prefers mobile data or has a VPN on. */
class Lan(ctx: Context, private val changed: () -> Unit) {
    /** The Wi-Fi or cable the phone is on. [place] tells one network from another: its router's address and the phone's range. */
    data class Here(val network: Network, val place: String, val address: Inet4Address?, val prefix: Int)
    val here = MutableStateFlow<Here?>(null)
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    @Volatile var http: OkHttpClient = base(null); private set

    init {
        val want = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        cm.registerNetworkCallback(want, object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(n: Network, l: LinkProperties) {
                val own = l.linkAddresses.firstOrNull { it.address is Inet4Address }; val router = l.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress.orEmpty()
                val now = Here(n, "$router/${own?.prefixLength ?: 0}", own?.address as Inet4Address?, own?.prefixLength ?: 24); if (now == here.value) return
                http = base(n); here.value = now; changed()
            }
            override fun onLost(n: Network) { if (here.value?.network == n) { here.value = null; changed() } }
        })
    }
    private fun base(n: Network?) = client(n?.socketFactory) { host -> n?.getAllByName(host)?.toList() ?: Dns.SYSTEM.lookup(host) }

    /** Looks for U1s: those that announce themselves, and every address of an ordinary home network, since many routers keep announcements from getting through. */
    suspend fun find(): List<FoundU1> = coroutineScope {
        val h = here.value ?: return@coroutineScope emptyList()
        val c = http.newBuilder().connectTimeout(1_200, TimeUnit.MILLISECONDS).build()
        val told = async { runCatching { announced() }.getOrDefault(emptyList()).mapNotNull { runCatching { ask(c, it, PORT) }.getOrNull() } }
        val all = async { h.address?.let { scan(c, neighbours(it.address, h.prefix), h.network.socketFactory) }.orEmpty() }
        (told.await() + all.await()).distinctBy { it.serial.ifEmpty { it.host } }.sortedBy { it.host }
    }

    /** The addresses of printers that say they are there. */
    @Suppress("DEPRECATION") private suspend fun announced(): List<String> {
        val out = LinkedHashSet<String>(); val heard = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listen = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(s: NsdServiceInfo) { heard.trySend(s) }
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { heard.close() }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        nsd.discoverServices("_snapmaker._tcp", NsdManager.PROTOCOL_DNS_SD, listen)
        try {
            withTimeoutOrNull(5_000) { for (s in heard) {
                val got = Channel<String?>(1)
                nsd.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, e: Int) { got.trySend(null) }
                    override fun onServiceResolved(i: NsdServiceInfo) { got.trySend(i.host?.hostAddress) }
                })
                withTimeoutOrNull(2_000) { got.receive() }?.takeIf { ':' !in it }?.let(out::add)
            } }
        } finally { runCatching { nsd.stopServiceDiscovery(listen) } }
        return out.toList()
    }

    companion object {
        const val PORT = 7125; const val MODEL = "Snapmaker U1"

        fun client(sockets: SocketFactory?, dns: (String) -> List<InetAddress>): OkHttpClient = OkHttpClient.Builder().apply { if (sockets != null) socketFactory(sockets) }.dns(object : Dns { override fun lookup(hostname: String) = dns(hostname) })
            .proxy(java.net.Proxy.NO_PROXY).connectTimeout(4, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

        /** Every other address in the phone's range. In a very large network only those near the phone's own. */
        fun neighbours(own: ByteArray, prefix: Int): List<String> {
            val me = own.fold(0) { a, b -> a shl 8 or (b.toInt() and 255) }; val bits = 32 - prefix.coerceIn(22, 30); val low = me ushr bits shl bits
            return (1 until (1 shl bits) - 1).map { low + it }.filter { it != me }.map { a -> listOf(24, 16, 8, 0).joinToString(".") { "${a ushr it and 255}" } }
        }

        /** First only knocks, at many doors at once, and asks where someone opens. */
        suspend fun scan(c: OkHttpClient, hosts: List<String>, sockets: SocketFactory, port: Int = PORT): List<FoundU1> = coroutineScope {
            val gate = Semaphore(64)
            hosts.map { h -> async(Dispatchers.IO) { gate.withPermit {
                val open = runCatching { sockets.createSocket().use { it.connect(InetSocketAddress(h, port), 900) } }.isSuccess
                if (open) runCatching { ask(c, h, port) }.getOrNull() else null
            } } }.awaitAll().filterNotNull()
        }

        /** Who is there? Throws [NotU1] when it is something else, or [Unauthorized]. */
        suspend fun ask(c: OkHttpClient, host: String, port: Int, key: String = ""): FoundU1 = withContext(Dispatchers.IO) {
            c.newCall(question("http://$host:$port", key)).execute().use { r ->
                if (r.code == 401) throw Unauthorized()
                read(r.body?.string().orEmpty())?.copy(host = host, port = port) ?: throw NotU1("Something answers at this address, but it isn't a Snapmaker U1.")
            }
        }
        private fun question(base: String, key: String) = Request.Builder().url("$base/machine/system_info").apply { if (key.isNotEmpty()) header("X-Api-Key", key) }.build()

        /** What a U1's Moonraker says about the machine. */
        fun read(text: String): FoundU1? {
            val p = runCatching { JSONObject(text).getJSONObject("result").getJSONObject("system_info").optJSONObject("product_info") }.getOrNull() ?: return null
            if (!p.str("machine_type").startsWith(MODEL, true)) return null
            return FoundU1("", PORT, p.str("device_name").trim().takeIf { it.isNotEmpty() && !it.equals("lava", true) } ?: MODEL, p.str("serial_number").trim())
        }

        /** On a network it hasn't used yet, another U1 may have this one's address. Before anything else is said, this makes sure who answers. */
        fun sure(p: Printer) = object : Interceptor {
            @Volatile private var known = p.serial.isEmpty()
            override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
                if (!known && chain.request().header("Upgrade") == null) {
                    val who = chain.proceed(question(p.base, p.apiKey)).use { r -> if (r.code == 401) null else read(r.body?.string().orEmpty()) }
                    if (who != null && who.serial.isNotEmpty() && who.serial != p.serial) throw IOException("Another printer has this one's address here")
                    if (who != null) known = true
                }
                return chain.proceed(chain.request())
            }
        }
    }
}
