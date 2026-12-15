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

/** Where an AirPod is, as they tell it. [code] is their byte for it. */
enum class Ear(val code: Int, val title: String) {
    IN(0x00, "en la oreja"),
    OUT(0x01, "fuera"),
    CASE(0x02, "en el estuche"),
}

/** How a setting is changed: on or off, a level from 0 to 100, or one of three speeds. */
enum class Kind { TOGGLE, LEVEL, SPEED }

/**
 * A setting the AirPods keep and vivac can change. [id] is their byte for it. Only the ones a pair reports are
 * shown: not every model has every one.
 */
enum class Setting(val id: Int, val title: String, val kind: Kind) {
    CONVERSATION(0x28, "Detección de conversación", Kind.TOGGLE),
    ADAPTIVE_VOLUME(0x26, "Volumen personalizado", Kind.TOGGLE),
    ONE_BUD_NOISE(0x1B, "Cancelación de ruido con un solo auricular", Kind.TOGGLE),
    VOLUME_SWIPE(0x25, "Deslizar para cambiar el volumen", Kind.TOGGLE),
    EAR_DETECTION(0x0A, "Detección automática de oído", Kind.TOGGLE),
    ALLOW_OFF(0x34, "Ofrecer el modo «Desactivado»", Kind.TOGGLE),
    CASE_TONE(0x31, "Sonidos del estuche", Kind.TOGGLE),
    SLEEP(0x35, "Pausar al dormirte", Kind.TOGGLE),
    ADAPTIVE_STRENGTH(0x2E, "Ruido que filtra el modo Adaptativo", Kind.LEVEL),
    CHIME(0x1F, "Volumen de los tonos", Kind.LEVEL),
    HOLD_SPEED(0x18, "Duración de pulsar y mantener", Kind.SPEED),
    DOUBLE_SPEED(0x17, "Velocidad de la doble pulsación", Kind.SPEED),
    ;

    companion object {
        /** Their byte for a switch that is on, and for one that is off. */
        const val ON = 0x01
        const val OFF = 0x02

        /** The three speeds, by their byte. */
        val SPEEDS = listOf("Normal", "Más lenta", "La más lenta")
    }
}

/** One part's battery: 0 to 100, and whether it is charging. */
data class Charge(val level: Int, val charging: Boolean)

/** Something the AirPods told vivac that vivac shows. */
sealed interface Said {
    data class Battery(val parts: Map<Part, Charge>) : Said
    data class Mode(val mode: ListeningMode) : Said

    /** A setting as the AirPods have it. */
    data class Has(val setting: Setting, val value: Int) : Said

    /** What they are called, and their model number. */
    data class Named(val name: String, val model: String) : Said

    /** Where each of the two is, the one with the microphone first; one vivac cannot place is left out. */
    data class Ears(val places: List<Ear>) : Said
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
    private const val EARS = 0x06
    private const val ABOUT = 0x1D
    private const val RENAME = 0x1A
    // Where the first of the name-and-model packet's strings begins.
    private const val ABOUT_TEXT = 11
    /** The longest name vivac sends, in bytes. */
    const val NAME_BYTES = 32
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

    /** Changes a setting. The tones' volume travels twice, as the AirPods themselves report it. */
    fun set(setting: Setting, value: Int): ByteArray =
        HEADER + byteArrayOf(SETTING.toByte(), 0x00, setting.id.toByte(), value.toByte(), if (setting == Setting.CHIME) value.toByte() else 0x00, 0x00, 0x00)

    /** Gives the AirPods a new name; longer than [NAME_BYTES], it is cut at a whole character. */
    fun rename(name: String): ByteArray {
        var text = name
        while (text.toByteArray().size > NAME_BYTES) text = text.dropLast(1)
        val bytes = text.toByteArray()
        return HEADER + byteArrayOf(RENAME.toByte(), 0x00, 0x01, bytes.size.toByte(), 0x00) + bytes
    }

    /** What a packet from the AirPods says, or null when it is nothing vivac shows (or it came cut short). */
    fun read(packet: ByteArray): Said? {
        if (packet.size < HEADER.size + 2 || !packet.copyOf(HEADER.size).contentEquals(HEADER)) return null
        return when (packet.at(4)) {
            BATTERY -> battery(packet)
            SETTING -> setting(packet)
            EARS -> ears(packet)
            ABOUT -> about(packet)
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

    private fun setting(packet: ByteArray): Said? {
        if (packet.size < 8) return null
        if (packet.at(6) == LISTENING) return ListeningMode.entries.firstOrNull { it.code == packet.at(7) }?.let { Said.Mode(it) }
        return Setting.entries.firstOrNull { it.id == packet.at(6) }?.let { Said.Has(it, packet.at(7)) }
    }

    private fun ears(packet: ByteArray): Said? {
        if (packet.size < 8) return null
        return Said.Ears(listOf(packet.at(6), packet.at(7)).mapNotNull { code -> Ear.entries.firstOrNull { it.code == code } })
    }

    /** The first two of the packet's zero-ended strings: the name, then the model number. */
    private fun about(packet: ByteArray): Said? {
        if (packet.size <= ABOUT_TEXT) return null
        val texts = String(packet, ABOUT_TEXT, packet.size - ABOUT_TEXT, Charsets.UTF_8).split('\u0000')
        if (texts.size < 2 || texts[0].isBlank()) return null
        return Said.Named(texts[0], texts[1])
    }

    private fun ByteArray.at(index: Int): Int = this[index].toInt() and 0xFF
}
