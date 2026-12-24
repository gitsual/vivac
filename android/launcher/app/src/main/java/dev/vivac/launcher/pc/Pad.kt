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

    /** Subscribes to (or leaves) the news of the computer's workspaces. */
    fun native(on: Boolean) = if (on) "n on" else "n off"

    /** Says which desktop (1-20) the workspaces page looks at: the computer sends the text of that one's terminals. */
    fun nativeView(workspace: Int) = "n ws $workspace"

    /** Asks the computer to trade the two sets of desktops; the answer is a fresh snapshot of the new set. */
    fun swap() = "n swap"

    /** This phone now shows file [id] of the computer's viewers: the computer closes its own window. */
    fun viewTaken(id: String) = "n vt $id"

    /** Asks for the games the computer publishes for streaming. */
    fun gamesRequest() = "h games"

    /** Asks for the cover of game [id], one of that list; null for anything that is not a game's number. */
    fun cover(id: String): String? = if (GamesLink.known(id)) "h cover $id" else null

    /** Turns the computer's TV mode [on] or off, or (null) only asks whether it is on. */
    fun tele(on: Boolean?) = when (on) { null -> "h tele"; true -> "h tele on"; false -> "h tele off" }

    /** Does something to a window of the computer, by address; no answer comes, only the news that follows. */
    fun focus(addr: String) = "a f $addr"
    fun close(addr: String) = "a x $addr"
    fun move(addr: String, workspace: Int) = "a m $addr $workspace"

    /** The most a voice note to a window may weigh. */
    const val VOICE_CAP = 10 * 1024 * 1024
    /** The most one line of text to a window may weigh, in UTF-8 bytes. */
    const val MAX_TEXT_BYTES = 4000
    private const val MAX_ERASE = 4000
    private val WINDOW = Regex("^0x[0-9a-f]{1,16}:[0-9]{1,9}$")
    private val COMBO = Regex("^(esc|enter|tab|shift\\+tab|up|down|left|right|backspace|[0-9a-z]|ctrl\\+[cdl])$")
    private val ASK_ID = Regex("^[0-9a-f]{8}$")
    private val LAUNCH = setOf("claude", "codex", "term")

    /** Pins a window (`ADDR:KID`) so its text comes as `n term`; null unpins. Null back for a key that is not one. */
    fun pin(w: String?): String? = if (w == null) "n pin -" else w.takeIf { WINDOW.matches(it) }?.let { "n pin $it" }

    /** Asks for the folder list; the answer is one `n dirs` line. */
    fun dirsRequest() = "n dirs"

    /** The computer's saved sessions (and its power words, on the same answer). */
    fun snapsRequest() = "h snaps"
    fun snapSave() = "h save"
    /** Restores the [i]th saved session of the last list. */
    fun snapLoad(i: Int): String? = if (i in 0..99) "h load $i" else null
    /** Switches the computer off, restarts it or suspends it. */
    fun power(word: String): String? = if (word in POWER) "h power $word" else null
    val POWER = listOf("off", "reboot", "suspend")

    /** One key to that window only, never the focused one, with the id of the prompt it answers when it answers one. */
    fun key(w: String, combo: String, askId: String? = null): String? {
        if (!WINDOW.matches(w) || !COMBO.matches(combo)) return null
        if (askId != null && !ASK_ID.matches(askId)) return null
        return "s k $w $combo" + (askId?.let { " $it" } ?: "")
    }

    /** Claude's permission modes, in the order its Shift+Tab cycle walks them (bypass only when its launch allowed it). */
    val MODES = listOf("auto", "manual", "edits", "plan", "bypass")

    private val AGENT_ID = Regex("^[A-Za-z0-9_-]{1,80}$")

    fun isAgentId(id: String): Boolean = AGENT_ID.matches(id)

    /** Asks for the conversation of that agent of the pinned session in place of the session's own; null goes back to it. */
    fun agent(id: String?): String? = if (id == null) "n ag -" else id.takeIf(::isAgentId)?.let { "n ag $it" }

    /** Puts that window's Claude in [mode]: the computer presses Shift+Tab until its footer shows it. */
    fun mode(w: String, mode: String): String? = if (WINDOW.matches(w) && mode in MODES) "s m $w $mode" else null

    /** Sends the window of that agent session to desktop [desk] (1–20) of the computer, without following it. */
    fun sendTo(w: String, desk: Int): String? = if (WINDOW.matches(w) && desk in 1..20) "s mv $w $desk" else null

    /** Closes that agent session's terminal on the computer, whichever desktop it is on. Only with `caps.close`. */
    /** Stops that one agent of the pinned session [w]. */
    fun stopAgent(w: String, id: String): String? = if (WINDOW.matches(w) && isAgentId(id)) "s ax $w $id" else null

    fun closeSession(w: String): String? = if (WINDOW.matches(w)) "s x $w" else null

    /** A model name as Claude's picker prints it: one short line of letters, digits, spaces, dots and dashes. */
    fun isModelName(name: String): Boolean = name.length in 1..40 && name.all { it.isLetterOrDigit() || it in " .-_()" }

    /** Asks the computer which models that window's Claude offers (it answers `n models`). */
    fun models(w: String): String? = if (WINDOW.matches(w)) "s models $w" else null

    /** Switches that window's Claude to [name] for its session only (a name the computer offered). */
    fun model(w: String, name: String): String? = if (WINDOW.matches(w) && isModelName(name)) "s model $w $name" else null

    /** Text typed into that window only: one line, control characters gone, at most 4000 bytes; null for nothing. */
    fun text(w: String, text: String): String? {
        if (!WINDOW.matches(w)) return null
        val clean = text.map { if (it == '\n' || it == '\r' || it == '\t') ' ' else it }.filter { it >= ' ' && it != '\u007f' }.joinToString("")
        if (clean.isEmpty()) return null
        var out = clean
        while (out.toByteArray().size > MAX_TEXT_BYTES) out = out.dropLast(1)
        return "s t $w $out"
    }

    /**
     * Asks the shell of terminal [w] to complete [text], the line the phone holds (`tab`), or for the earlier or later
     * command of its history (`up`, `down`, which take no text). The line goes as it is, so one that is empty, too long
     * or not a single line of plain characters is refused: cleaned up, the shell would complete something else.
     */
    fun complete(w: String, key: String, text: String? = null): String? {
        if (!WINDOW.matches(w)) return null
        if (key == "up" || key == "down") return "s c $w $key"
        if (key != "tab" || text.isNullOrEmpty() || text.any { it < ' ' || it == '\u007f' } || text.toByteArray().size > MAX_TEXT_BYTES) return null
        return "s c $w tab $text"
    }

    /** An edit of that window's prompt: erase [erase] characters, then type [text] as typed (one line); null for nothing. */
    fun edit(w: String, erase: Int, text: String): String? {
        if (!WINDOW.matches(w) || erase !in 0..MAX_ERASE) return null
        var out = text.map { if (it == '\n' || it == '\r' || it == '\t') ' ' else it }.filter { it >= ' ' && it != '\u007f' }.joinToString("")
        while (out.toByteArray().size > MAX_TEXT_BYTES) out = out.dropLast(1)
        if (erase == 0 && out.isEmpty()) return null
        return "s e $w $erase $out"
    }

    /** Announces [bytes] bytes of WAV for that window; only valid sizes and keys. */
    fun voiceTo(w: String, bytes: Int): String? = if (WINDOW.matches(w) && bytes in 1..VOICE_CAP) "s v $w $bytes" else null

    /** The most one photo, video or audio for an agent may weigh. */
    const val MEDIA_CAP = 256 * 1024 * 1024
    /** How many stored files one message may carry. */
    const val MEDIA_MAX = 8
    /** The photos, videos and audio the computer stores, by the extension they travel with. */
    val MEDIA_EXT = setOf("jpg", "png", "gif", "webp", "mp4", "mov", "3gp", "m4a", "webm", "mkv", "ogg", "opus", "mp3", "aac", "wav", "flac", "amr")
    /** What Android calls each kind of video and audio, to the extension the computer knows it by. */
    val MEDIA_TYPES = mapOf(
        "video/mp4" to "mp4", "video/quicktime" to "mov", "video/webm" to "webm", "video/x-matroska" to "mkv", "video/3gpp" to "3gp",
        "audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/aac" to "aac", "audio/ogg" to "ogg", "audio/opus" to "opus",
        "audio/wav" to "wav", "audio/x-wav" to "wav", "audio/flac" to "flac", "audio/amr" to "amr", "audio/3gpp" to "3gp",
    )
    private val MEDIA_ID = Regex("^[0-9a-f]{16}$")
    private val UPLOAD_NO = setOf("type", "off", "space", "size")

    /** The extension a file of that MIME type travels with; null for a kind the computer does not store. */
    fun mediaExt(mime: String?): String? = MEDIA_TYPES[mime?.substringBefore(';')?.trim()?.lowercase()]

    /** Announces a file for an agent: exactly [bytes] bytes follow the line. Only to a computer that sent `caps.media`. */
    fun upload(ext: String, bytes: Long): String? = if (plainExt(ext) && bytes in 1..MEDIA_CAP) "s u $ext $bytes" else null

    private val PLAIN_EXT = Regex("^[a-z0-9]{1,10}$")

    /** Whether [ext] is an extension a file may travel with: any other file goes as it is, to a computer with `caps.files`. */
    fun plainExt(ext: String): Boolean = PLAIN_EXT.matches(ext) && ext != "part"

    /** The computer's answer to [upload]: the id it stored the file under, or why it did not. Null for any other line. */
    fun uploaded(line: String?): Upload? {
        val p = line?.split(' ') ?: return null
        if (p.size != 3 || p[0] != "up") return null
        return when {
            p[1] == "ok" && MEDIA_ID.matches(p[2]) -> Upload.Ok(p[2])
            p[1] == "no" && p[2] in UPLOAD_NO -> Upload.No(p[2])
            else -> null
        }
    }

    /** Pastes those stored files into that window's prompt, after what is typed there, and sends it. */
    fun attach(w: String, ids: List<String>): String? =
        if (WINDOW.matches(w) && ids.size in 1..MEDIA_MAX && ids.all(MEDIA_ID::matches)) "s a $w ${ids.joinToString(",")}" else null

    /** Starts an agent in the [index]th folder the computer last listed. */
    fun launch(agent: String, index: Int, ws: Int? = null): String? =
        if (agent in LAUNCH && index in 0..11 && (ws == null || ws in 1..20)) "s new $agent $index" + (ws?.let { " $it" } ?: "") else null

    /** Opens a new window of the computer's browser, on desktop [ws] when one is named. */
    fun launchWeb(ws: Int? = null): String? = if (ws == null || ws in 1..20) "s new web" + (ws?.let { " $it" } ?: "") else null

    /** The biggest picture of a window taken from the computer. */
    const val MAX_IMAGE = 2 * 1024 * 1024

    /** Asks for a picture of one window; it answers `i ADDR <bytes>` and the JPEG, or `i ADDR none`. */
    fun imageRequest(addr: String) = "i? $addr"

    private val ADDRESS = Regex("0x[0-9a-f]{1,16}")
    private val NATIVE_KINDS = setOf("snap", "ws", "meta", "text", "caps", "sess", "term", "dirs", "snaps", "hist", "models", "queue", "att", "new", "agx", "ags", "rest", "tty", "comp", "view", "games", "cover", "tele")

    /** Tells a line from the computer apart. Anything it does not know is [Inbound.Unknown], never an error. */
    fun inbound(line: String): Inbound = when {
        line == PONG -> Inbound.Pong
        line.startsWith("uv ") -> Inbound.Version(version(line) ?: Fetch.Failed)
        line == "u" || line.startsWith("u ") -> Inbound.Update(offer(line) ?: Offer.Bad)
        line == "i" || line.startsWith("i ") -> image(line)
        line.startsWith("n ") -> line.split(' ', limit = 3).let { p ->
            if (p.size == 3 && p[1] in NATIVE_KINDS && p[2].isNotEmpty()) Inbound.Native(p[1], p[2]) else Inbound.Unknown
        }
        else -> Inbound.Unknown
    }

    private fun image(line: String): Inbound {
        val p = line.split(' ')
        if (p.size != 3 || !ADDRESS.matches(p[1])) return Inbound.Bad
        if (p[2] == "none") return Inbound.Image(p[1], null)
        val n = p[2].toIntOrNull()
        return if (n != null && n in 1..MAX_IMAGE) Inbound.Image(p[1], n) else Inbound.Bad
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

/** What a line from the computer is, by its first word. [Bad] promised bytes it cannot honour; [Unknown] is ignored. */
sealed interface Inbound {
    data object Pong : Inbound
    /** An answer to [Pad.UPDATE]; an [Offer.Apk] has its bytes straight after the line. */
    data class Update(val offer: Offer) : Inbound
    /** An answer to [Pad.VERSION]. */
    data class Version(val fetch: Fetch) : Inbound
    /** A window's picture: [size] bytes of JPEG follow, or none (null) when it could not be taken. */
    data class Image(val addr: String, val size: Int?) : Inbound
    /** A workspaces message: [kind] is `snap`, `ws` or `meta`, [json] the rest of the line. */
    data class Native(val kind: String, val json: String) : Inbound
    data object Bad : Inbound
    data object Unknown : Inbound
}

/** How an upload for an agent ended: stored under [Ok.id], refused ([No.why]), or the line failed. */
sealed interface Upload {
    data class Ok(val id: String) : Upload
    data class No(val why: String) : Upload
    data object Failed : Upload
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
