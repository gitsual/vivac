package dev.vivac.launcher.pc

/** What the phone is plugged into or connected to right now. [wifi] counts Ethernet too. */
data class NetSnapshot(val usb: Boolean = false, val wifi: Boolean = false, val cell: Boolean = false)

/** One address to try, and how it counts for the user. */
data class Target(val route: Route, val host: String)

/**
 * Which of the computer's addresses are worth dialling from where the phone is: the cable's loopback only while USB data
 * is connected, the home network's address only on Wi-Fi, and Tailscale's on Wi-Fi, or on mobile data only when the user
 * opted in (it costs data). Nothing allowed means nothing is dialled at all.
 */
object LinkPolicy {
    fun targets(net: NetSnapshot, pairing: Pairing, tsOnCell: Boolean): List<Target> = buildList {
        if (net.usb) add(Target(Route.USB, LOOPBACK))
        if (net.wifi) pairing.lan?.let { add(Target(Route.WIFI, it)) }
        if (net.wifi || (net.cell && tsOnCell)) pairing.wifi?.let { add(Target(Route.WIFI, it)) }
    }

    const val LOOPBACK = "127.0.0.1"
}
