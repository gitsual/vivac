package dev.vivac.launcher.airpods

/** How the AirPods listen. [code] is the byte they use for it; [title] is what the screen shows. */
enum class ListeningMode(val code: Int, val title: String) {
    OFF(0x01, "Desactivado"),
    NOISE(0x02, "Cancelación de ruido"),
    TRANSPARENCY(0x03, "Transparencia"),
    ADAPTIVE(0x04, "Adaptativo"),
}

/** A part with a battery of its own. [code] is the byte the AirPods name it with. */
enum class Part(val code: Int) {
    LEFT(0x04),
    RIGHT(0x02),
    CASE(0x08),
}

/** One part's battery: 0 to 100, and whether it is charging. */
data class Charge(val level: Int, val charging: Boolean)

/** Something the AirPods told vivac that vivac shows. */
sealed interface Said {
    data class Battery(val parts: Map<Part, Charge>) : Said
    data class Mode(val mode: ListeningMode) : Said
}

/**
 * The AirPods' own channel (AAP, over classic L2CAP): the few packets vivac sends and the two it reads.
 * Written from the protocol's public description and vivac's own captures.
 */
object Aacp {
    /** The L2CAP channel the AirPods answer on. */
    const val PSM = 0x1001

    private val HEADER = byteArrayOf(0x04, 0x00, 0x04, 0x00)
    private const val BATTERY = 0x04
    private const val SETTING = 0x09
    private const val LISTENING = 0x0D
    private const val CHARGING = 0x01
    private const val AWAY = 0x04
    // Part, spacer, level, status, end.
    private const val BATTERY_ENTRY = 5

    /** The greeting; until it arrives the AirPods answer nothing. */
    fun hello(): ByteArray = byteArrayOf(0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00, 0, 0, 0, 0, 0, 0, 0, 0)

    /** Asks the AirPods to tell vivac their battery and listening mode, now and as they change. */
    fun tellMe(): ByteArray = HEADER + byteArrayOf(0x0F, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())

    /** Asks for a listening mode; the AirPods answer with the mode they took. */
    fun setMode(mode: ListeningMode): ByteArray = HEADER + byteArrayOf(SETTING.toByte(), 0x00, LISTENING.toByte(), mode.code.toByte(), 0x00, 0x00, 0x00)

    /** What a packet from the AirPods says, or null when it is nothing vivac shows (or it came cut short). */
    fun read(packet: ByteArray): Said? {
        if (packet.size < HEADER.size + 2 || !packet.copyOf(HEADER.size).contentEquals(HEADER)) return null
        return when (packet.at(4)) {
            BATTERY -> battery(packet)
            SETTING -> mode(packet)
            else -> null
        }
    }

    private fun battery(packet: ByteArray): Said? {
        if (packet.size < 7) return null
        val count = packet.at(6)
        if (packet.size < 7 + count * BATTERY_ENTRY) return null
        val parts = (0 until count).mapNotNull { i ->
            val at = 7 + i * BATTERY_ENTRY
            val part = Part.entries.firstOrNull { it.code == packet.at(at) } ?: return@mapNotNull null
            val status = packet.at(at + 3)
            if (status == AWAY) null else part to Charge(packet.at(at + 2).coerceAtMost(100), charging = status == CHARGING)
        }
        return Said.Battery(parts.toMap())
    }

    private fun mode(packet: ByteArray): Said? {
        if (packet.size < 8 || packet.at(6) != LISTENING) return null
        return ListeningMode.entries.firstOrNull { it.code == packet.at(7) }?.let { Said.Mode(it) }
    }

    private fun ByteArray.at(index: Int): Int = this[index].toInt() and 0xFF
}
