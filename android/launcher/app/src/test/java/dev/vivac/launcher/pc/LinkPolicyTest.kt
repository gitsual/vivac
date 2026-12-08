package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkPolicyTest {
    private val all = Pairing(token = "t", host = "arch", wifi = "100.1.2.3", port = 8223, lan = "192.168.1.5")
    private val usb = Target(Route.USB, "127.0.0.1")
    private val lan = Target(Route.WIFI, "192.168.1.5")
    private val ts = Target(Route.WIFI, "100.1.2.3")

    private fun hosts(net: NetSnapshot, p: Pairing = all, tsOnCell: Boolean = false) = LinkPolicy.targets(net, p, tsOnCell)

    @Test
    fun `every combination of cable, network and opt-in`() {
        // usb, wifi, cell, optIn -> what is dialled, in order
        val table = listOf(
            listOf(false, false, false, false) to emptyList(),
            listOf(true, false, false, false) to listOf(usb),
            listOf(false, true, false, false) to listOf(lan, ts),
            listOf(true, true, false, false) to listOf(usb, lan, ts),
            listOf(false, false, true, false) to emptyList(),
            listOf(false, false, true, true) to listOf(ts),
            listOf(true, false, true, false) to listOf(usb),
            listOf(true, false, true, true) to listOf(usb, ts),
            listOf(false, true, false, true) to listOf(lan, ts),
        )
        for ((flags, want) in table) {
            val (u, w, c, opt) = flags
            assertEquals("usb=$u wifi=$w cell=$c optIn=$opt", want, hosts(NetSnapshot(usb = u, wifi = w, cell = c), tsOnCell = opt))
        }
    }

    @Test
    fun `an address the computer never gave is not dialled`() {
        val net = NetSnapshot(usb = true, wifi = true)
        assertEquals(listOf(usb, ts), hosts(net, all.copy(lan = null)))
        assertEquals(listOf(usb, lan), hosts(net, all.copy(wifi = null)))
        assertEquals(listOf(usb), hosts(net, all.copy(lan = null, wifi = null)))
    }

    private operator fun <T> List<T>.component4() = this[3]
}
