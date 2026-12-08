package dev.vivac.launcher.pc

/**
 * The phone as the computer's touchpad and keyboard: the orders vivac-pc-pad (on the computer) reads, one text line
 * each. The computer turns them into its own mouse and key events.
 */
object Pad {
    const val PING = "p"
    const val PONG = "pong"

    fun hello(token: String) = "VIVAC-PAD 1 $token"
    fun move(dx: Int, dy: Int) = "m $dx $dy"
    /** In the wheel's fine units, 120 to a notch: dy < 0 scrolls the page down, dx > 0 to the right. */
    fun scroll(dx: Int, dy: Int) = "w $dx $dy"
    fun click(button: Button) = "c ${button.wire}"
    fun press(button: Button, down: Boolean) = "b ${button.wire} ${if (down) 1 else 0}"
    fun key(combo: String) = "k $combo"
    /** Text to type as it is, accents and all; one line, so a new line becomes a space. Nothing for nothing. */
    /** Turns the computer's screen sharing (vivac-pc-pad starts or stops wayvnc) on or off. */
    fun screen(on: Boolean) = if (on) "s on" else "s off"
    /** Tells the computer whether the switch is on: `L on` right after it let us in, `L off` as the switch goes off. */
    fun link(on: Boolean) = if (on) "L on" else "L off"
    /** Announces a voice note: exactly [bytes] bytes of WAV follow the line. */
    fun voice(bytes: Int) = "v $bytes"
    fun type(text: String): String? = text.replace('\n', ' ').takeIf { it.isNotEmpty() }?.let { "t $it" }

    /** The computer's name when it took the key, null when it did not answer or refused. */
    fun accepted(reply: String?): String? =
        reply?.takeIf { it.startsWith("OK") }?.removePrefix("OK")?.trim()?.ifEmpty { "ordenador" }

    /** Asks the computer for the launcher build it holds; it answers with an [offer] line (and the APK after it). */
    const val UPDATE = "u?"
    /** The biggest APK taken from the computer (the launcher is a few MB). */
    const val MAX_APK = 256 * 1024 * 1024

    /**
     * The computer's answer to [UPDATE]: `u none`, or `u <versionCode> <bytes>` with exactly that many bytes after the
     * line. Null for a line that is not an answer (a late `pong`); [Offer.Bad] for an answer that makes no sense.
     */
    fun offer(line: String?): Offer? {
        if (line == null || (line != "u" && !line.startsWith("u "))) return null
        val parts = line.split(' ')
        if (parts.size == 2 && parts[1] == "none") return Offer.None
        val code = parts.getOrNull(1)?.toLongOrNull()
        val size = parts.getOrNull(2)?.toIntOrNull()
        return if (parts.size == 3 && code != null && code >= 0 && size != null && size in 1..MAX_APK) Offer.Apk(code, size) else Offer.Bad
    }

    /** Asks only which launcher build the computer holds: one line back, no file. Cheap enough to ask every minute. */
    const val VERSION = "uv?"

    /**
     * The computer's answer to [VERSION]: `uv none` or `uv <versionCode>`. Null for a line that is not an answer (a
     * late `pong`); [Fetch.Failed] for an answer that makes no sense.
     */
    fun version(line: String?): Fetch? {
        if (line == null || !line.startsWith("uv ")) return null
        val rest = line.removePrefix("uv ")
        if (rest == "none") return Fetch.None
        return rest.toLongOrNull()?.takeIf { it >= 0 }?.let { Fetch.Version(it) } ?: Fetch.Failed
    }
}

/** What the computer says it has for [Pad.UPDATE]. */
sealed interface Offer {
    data object None : Offer
    data class Apk(val versionCode: Long, val size: Int) : Offer
    data object Bad : Offer
}

enum class Button(val wire: String) { LEFT("left"), RIGHT("right"), MIDDLE("middle") }

/** How the phone reaches the computer: the cable (adb reverse) or the network (home network or Tailscale). */
enum class Route(val label: String) { USB("USB"), WIFI("Wi‑Fi") }

sealed interface PcState {
    /** The computer never gave this phone its key (it does when the phone is plugged in). */
    data object Unpaired : PcState
    data object Offline : PcState
    /** Android refuses the phone any network (the Network permission is revoked): not the same as the computer being off. */
    data object Denied : PcState
    data class Online(val route: Route, val host: String) : PcState
}

/** What the computer gives the phone, over adb, to be let in: [wifi] is its Tailscale address, [lan] its home one. */
data class Pairing(val token: String, val host: String, val wifi: String?, val port: Int, val lan: String? = null) {
    companion object { const val PORT = 8223 }
}

interface PairingStore {
    fun load(): Pairing?
    fun save(p: Pairing)
}

/** The keys under the pad: what each says, and the combo it sends. */
object PadKeys {
    val ALL = listOf(
        "Esc" to "esc", "Tab" to "tab", "⌫" to "backspace", "Intro" to "enter", "Super" to "super",
        "Alt+Tab" to "alt+tab", "←" to "left", "↑" to "up", "↓" to "down", "→" to "right",
        "Vol −" to "volumedown", "Vol +" to "volumeup", "Silencio" to "mute",
    )
}
