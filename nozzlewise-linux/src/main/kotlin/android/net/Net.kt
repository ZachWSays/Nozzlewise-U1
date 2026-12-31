package android.net

import java.io.File
import java.net.NetworkInterface

/** A file the person picked. */
class Uri private constructor(private val s: String) {
    val file get() = if (s.startsWith("file:")) File(java.net.URI(s)) else File(s)
    override fun toString() = s
    override fun equals(other: Any?) = other is Uri && other.s == s
    override fun hashCode() = s.hashCode()
    companion object { fun host(s: String): String? = runCatching { java.net.URI(s).host }.getOrNull(); fun parse(s: String) = Uri(s); fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); fun fromFile(f: File) = Uri(f.toURI().toString()) }
}

/** Every one is alike here: the computer itself chooses the way out. */
class Network { val socketFactory: javax.net.SocketFactory get() = javax.net.SocketFactory.getDefault()
    override fun equals(other: Any?) = other is Network; override fun hashCode() = 0 }
class NetworkCapabilities { fun hasCapability(c: Int) = true; fun hasTransport(t: Int) = false
    companion object { const val NET_CAPABILITY_NOT_METERED = 11; const val TRANSPORT_CELLULAR = 0 } }

/** Notices when the computer gets, loses or changes its network, and when it wakes from sleep. */
class ConnectivityManager private constructor() {
    open class NetworkCallback {
        open fun onAvailable(network: Network) {}
        open fun onLost(network: Network) {}
        open fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {}
    }
    /** The addresses this computer has now, leaving out those that only lead back to itself. */
    private fun now(): Set<String> = runCatching { NetworkInterface.networkInterfaces().filter { n -> runCatching { n.isUp && !n.isLoopback }.getOrDefault(false) && INSIDE.none { n.name.startsWith(it) } }.toList()
        .flatMap { n -> n.inetAddresses.toList().filter { !it.isLinkLocalAddress }.map { "${n.name} ${it.hostAddress}" } }.toSet() }.getOrDefault(emptySet())
    val activeNetwork: Network? get() = if (now().isEmpty()) null else Network()
    val isActiveNetworkMetered get() = false

    fun registerDefaultNetworkCallback(c: NetworkCallback) {
        Thread({
            var was = now(); var clock = System.currentTimeMillis()
            while (true) {
                Thread.sleep(EVERY); val at = System.currentTimeMillis(); val slept = at - clock > EVERY + 20_000; clock = at; val n = now()
                if (n != was || slept) { val before = was; was = n; if (n.isNotEmpty()) c.onAvailable(Network()) else if (before.isNotEmpty()) c.onLost(Network()) }
            }
        }, "network").apply { isDaemon = true; start() }
    }
    companion object { val one = ConnectivityManager(); private const val EVERY = 4_000L; private val INSIDE = listOf("docker", "br-", "veth", "virbr", "lxc", "podman") }
}
