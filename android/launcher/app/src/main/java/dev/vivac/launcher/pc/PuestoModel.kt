package dev.vivac.launcher.pc

/** One step of the way from the phone to the computer: [lit] while it works. */
data class Hop(val name: String, val detail: String, val lit: Boolean)

/**
 * What the puesto shows: the way from the phone to the computer ([hops], top to bottom), the pairing in one line, and
 * the first thing in the way, if any ([warning]), from the root cause down.
 */
data class PuestoModel(val hops: List<Hop>, val paired: String, val warning: String?) {
    companion object {
        fun of(net: NetSnapshot, tailscale: Boolean, pairing: Pairing?, link: Boolean, tsOnCell: Boolean, state: PcState?): PuestoModel {
            val onlyCell = net.cell && !net.wifi && !net.usb
            val phone = when {
                net.usb -> "Cable USB"
                net.wifi -> "Wi‑Fi"
                net.cell -> "Datos móviles"
                else -> "Sin red"
            }
            val pc = when {
                !link -> "Apagado"
                state is PcState.Online -> "Conectado por " + when {
                    state.route == Route.USB -> "cable"
                    net.wifi -> "Wi‑Fi"
                    else -> "Tailscale con datos"
                }
                state is PcState.Unpaired || pairing == null -> "Sin emparejar"
                state is PcState.Denied -> "Sin permiso de red"
                else -> "Sin respuesta"
            }
            val hops = listOf(
                Hop("Móvil", phone, net.usb || net.wifi || net.cell),
                Hop("Tailscale", if (tailscale) "Conectado" else "Apagado en el móvil", tailscale),
                Hop("Ordenador", pc, link && state is PcState.Online),
            )
            val warning = when {
                !link -> "El enlace con el ordenador está apagado."
                state is PcState.Denied -> "Android no deja usar la red a vivac."
                pairing == null -> "Conecta el móvil al ordenador por cable para emparejarlo."
                state is PcState.Online -> null
                onlyCell && pairing.wifi == null -> "El ordenador no dio su dirección de Tailscale: vuelve a conectarlo por cable."
                onlyCell && !tsOnCell -> "Con datos móviles no se busca el ordenador: enciende «Tailscale con datos móviles»."
                onlyCell && !tailscale -> "Tailscale está apagado en el móvil: sin él no se llega al ordenador por datos."
                else -> null
            }
            val paired = pairing?.let { "Emparejado con ${it.host} · " + if (it.wifi != null) "también fuera de casa" else "solo en casa" } ?: "Sin emparejar"
            return PuestoModel(hops, paired, warning)
        }
    }
}
