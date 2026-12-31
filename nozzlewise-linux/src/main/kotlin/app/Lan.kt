package app.printdeck

import android.net.Network
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** The networks this computer is on that a printer could be on too: no VPN, and nothing that lives inside the computer. The search itself is the phone's, see [Lan]. */
object Nets {
    private val INSIDE = listOf("docker", "br-", "veth", "virbr", "lxc", "podman", "tailscale", "wg", "tun", "tap", "ppp", "zt", "nordlynx", "proton")
    private const val EVERY = 4_000L

    /** Those with a router first, the way the computer itself prefers them. */
    fun now(): List<Lan.Here> {
        val out = routers(runCatching { File("/proc/net/route").readText() }.getOrDefault(""))
        return runCatching { NetworkInterface.networkInterfaces().toList() }.getOrDefault(emptyList())
            .filter { n -> runCatching { n.isUp && !n.isLoopback && !n.isPointToPoint }.getOrDefault(false) && INSIDE.none { n.name.startsWith(it) } }
            .flatMap { n -> n.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.takeIf { !it.isLinkLocalAddress }?.let { n.name to Lan.Here(Network(), "${out[n.name].orEmpty()}/${a.networkPrefixLength}", it, a.networkPrefixLength.toInt()) } } }
            .sortedBy { (name, _) -> out.keys.indexOf(name).let { if (it < 0) Int.MAX_VALUE else it } }.map { it.second }
    }
    /** From /proc/net/route: the router behind each connection, the preferred one first. */
    fun routers(text: String): Map<String, String> = text.lines().drop(1).map { it.trim().split(Regex("\\s+")) }.filter { it.size > 7 && it[1] == "00000000" && it[7] == "00000000" && it[2] != "00000000" }
        .sortedBy { it[6].toLongOrNull() ?: 0 }.distinctBy { it[0] }.associate { it[0] to it[2].chunked(2).reversed().joinToString(".") { x -> x.toInt(16).toString() } }

    fun follow(tell: (List<Lan.Here>) -> Unit) = Thread({ while (true) { Thread.sleep(EVERY); tell(now()) } }, "home network").apply { isDaemon = true; start() }
}
