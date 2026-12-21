package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PuestoModelTest {
    private val paired = Pairing(token = "t", host = "arch", wifi = "100.1.2.3", port = 8223, lan = "192.168.1.5")
    private val cell = NetSnapshot(cell = true)
    private val wifi = NetSnapshot(wifi = true)
    private val online = PcState.Online(Route.WIFI, "arch")

    private fun model(
        net: NetSnapshot = wifi,
        tailscale: Boolean = true,
        pairing: Pairing? = paired,
        link: Boolean = true,
        tsOnCell: Boolean = true,
        state: PcState? = online,
    ) = PuestoModel.of(net, tailscale, pairing, link, tsOnCell, state)

    @Test
    fun `the route reads phone, Tailscale, computer, top to bottom`() {
        assertEquals(listOf("Móvil", "Tailscale", "Ordenador"), model().hops.map { it.name })
    }

    @Test
    fun `the phone's hop says how it is connected`() {
        assertEquals("Wi‑Fi", model(net = wifi).hops[0].detail)
        assertEquals("Datos móviles", model(net = cell).hops[0].detail)
        assertEquals("Cable USB", model(net = NetSnapshot(usb = true)).hops[0].detail)
        assertEquals("Sin red", model(net = NetSnapshot(), state = PcState.Offline).hops[0].detail)
        assertFalse(model(net = NetSnapshot(), state = PcState.Offline).hops[0].lit)
    }

    @Test
    fun `Tailscale's hop is lit only while it is up`() {
        assertTrue(model(tailscale = true).hops[1].lit)
        assertFalse(model(tailscale = false).hops[1].lit)
        assertEquals("Apagado en el móvil", model(tailscale = false).hops[1].detail)
    }

    @Test
    fun `the computer's hop says the way it answers, Tailscale over mobile data included`() {
        assertEquals("Conectado por Wi‑Fi", model(net = wifi).hops[2].detail)
        assertEquals("Conectado por Tailscale con datos", model(net = cell).hops[2].detail)
        assertEquals("Conectado por cable", model(net = NetSnapshot(usb = true), state = PcState.Online(Route.USB, "arch")).hops[2].detail)
        assertTrue(model().hops[2].lit)
        assertEquals("Sin respuesta", model(state = PcState.Offline).hops[2].detail)
        assertFalse(model(state = PcState.Offline).hops[2].lit)
        assertEquals("Sin emparejar", model(state = PcState.Unpaired, pairing = null).hops[2].detail)
        assertEquals("Apagado", model(link = false, state = PcState.Offline).hops[2].detail)
    }

    @Test
    fun `all well, no warning`() {
        assertNull(model().warning)
        assertNull(model(net = cell).warning)
    }

    @Test
    fun `on mobile data with the opt-in off, it says what to switch on`() {
        val w = model(net = cell, tsOnCell = false, state = PcState.Offline).warning
        assertEquals("Con datos móviles no se busca el ordenador: enciende «Tailscale con datos móviles».", w)
        assertNull("Wi-Fi does not need it", model(net = wifi, tsOnCell = false).warning)
    }

    @Test
    fun `warnings go from the root cause down`() {
        assertEquals("El enlace con el ordenador está apagado.", model(link = false, pairing = null, net = cell, tsOnCell = false).warning)
        assertEquals("Conecta el móvil al ordenador por cable para emparejarlo.", model(pairing = null, state = PcState.Unpaired).warning)
        assertEquals(
            "El ordenador no dio su dirección de Tailscale: vuelve a conectarlo por cable.",
            model(pairing = paired.copy(wifi = null), net = cell, state = PcState.Offline).warning,
        )
        assertEquals(
            "Tailscale está apagado en el móvil: sin él no se llega al ordenador por datos.",
            model(net = cell, tailscale = false, state = PcState.Offline).warning,
        )
        assertEquals("Android no deja usar la red a vivac.", model(state = PcState.Denied).warning)
    }

    @Test
    fun `the pairing line names the computer and whether it can be reached away from home`() {
        assertEquals("Emparejado con arch · también fuera de casa", model().paired)
        assertEquals("Emparejado con arch · solo en casa", model(pairing = paired.copy(wifi = null)).paired)
        assertEquals("Sin emparejar", model(pairing = null, state = PcState.Unpaired).paired)
    }
}
