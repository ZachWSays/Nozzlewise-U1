package app.printdeck

import android.net.Network
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** The networks this computer is on that a printer could be on too: no VPN, and nothing that lives inside the computer. The search itself is the phone's, see [Lan]. */
object Nets {
    private val INSIDE = listOf("docker", "br-", "veth", "virbr", "lxc", "podman", "tailscale", "wg", "tun", "tap", "ppp", "zt", "nordlynx", "proton")
    /** Windows describes its connections in words instead. */
    private val VPN = listOf("tap-", "wintun", "wireguard", "tailscale", "vpn", "zerotier", "nordlynx", "pseudo", "teredo"); private val WITHIN = listOf("virtual", "vmware", "hyper-v", "wsl", "bluetooth")
    private var known = emptySet<String>() to emptyMap<String, String>()
    private const val EVERY = 4_000L

    /** Those with a router first, the way the computer itself prefers them. */
    fun now(): List<Lan.Here> {
        if (WINDOWS) return windows()
        val out = routers(runCatching { File("/proc/net/route").readText() }.getOrDefault(""))
        return runCatching { NetworkInterface.networkInterfaces().toList() }.getOrDefault(emptyList())
            .filter { n -> runCatching { n.isUp && !n.isLoopback && !n.isPointToPoint }.getOrDefault(false) && INSIDE.none { n.name.startsWith(it) } }
            .flatMap { n -> n.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.takeIf { !it.isLinkLocalAddress }?.let { n.name to Lan.Here(Network(), "${out[n.name].orEmpty()}/${a.networkPrefixLength}", it, a.networkPrefixLength.toInt()) } } }
            .sortedBy { (name, _) -> out.keys.indexOf(name).let { if (it < 0) Int.MAX_VALUE else it } }.map { it.second }
    }
    /** Those with a router, whatever they are called: a computer with Hyper-V can reach its real network through a virtual connection. Without any, those that aren't virtual. */
    private fun windows(): List<Lan.Here> {
        val all = runCatching { NetworkInterface.networkInterfaces().toList() }.getOrDefault(emptyList()).filter { n -> runCatching { n.isUp && !n.isLoopback && !n.isPointToPoint }.getOrDefault(false) }.map { it to it.displayName.orEmpty().lowercase() }.filter { (_, name) -> VPN.none { it in name } }
            .flatMap { (n, name) -> n.interfaceAddresses.filter { (it.address as? Inet4Address)?.isLinkLocalAddress == false }.map { it to name } }
        val now = all.map { it.first.address.hostAddress }.toSet(); val out = synchronized(this) { if (known.first != now) known = now to Win.routers(); known.second }; val order = out.keys.toList()
        val real = all.filter { it.first.address.hostAddress in out }.sortedBy { order.indexOf(it.first.address.hostAddress) }.ifEmpty { all.filter { (_, name) -> WITHIN.none { it in name } } }
        return real.map { (a, _) -> Lan.Here(Network(), "${out[a.address.hostAddress].orEmpty()}/${a.networkPrefixLength}", a.address as Inet4Address, a.networkPrefixLength.toInt()) }
    }
    /** From /proc/net/route: the router behind each connection, the preferred one first. */
    fun routers(text: String): Map<String, String> = text.lines().drop(1).map { it.trim().split(Regex("\\s+")) }.filter { it.size > 7 && it[1] == "00000000" && it[7] == "00000000" && it[2] != "00000000" }
        .sortedBy { it[6].toLongOrNull() ?: 0 }.distinctBy { it[0] }.associate { it[0] to it[2].chunked(2).reversed().joinToString(".") { x -> x.toInt(16).toString() } }

    fun follow(tell: (List<Lan.Here>) -> Unit) = Thread({ while (true) { Thread.sleep(EVERY); tell(now()) } }, "home network").apply { isDaemon = true; start() }
}
