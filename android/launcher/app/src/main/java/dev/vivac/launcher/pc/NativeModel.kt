package dev.vivac.launcher.pc

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One window of the computer: Hyprland's address, its class and its title. */
data class NativeWindow(val addr: String, val cls: String, val title: String)

data class NativeWorkspace(val id: Int, val windows: List<NativeWindow>)

/**
 * The computer's ten workspaces as the phone knows them: which set ([set] is 11, or 1 while the sets are swapped),
 * which one is [shown] on the phone's screen and which window has [focus]. Immutable: each message from the computer
 * gives a new one, and a message that makes no sense gives the same one back.
 */
data class Workspaces(
    val set: Int = 11,
    val shown: Int = 0,
    val focus: String = "",
    val ws: List<NativeWorkspace> = emptyList(),
    /** The ten desktops that are not the phone's, when the computer tells of them (`caps.rest`); else none. */
    val rest: List<NativeWorkspace> = emptyList(),
    /** The files that viewers started from the pinned terminal show on the computer (`caps.view`). */
    val views: List<PcView> = emptyList(),
    /** The games the computer publishes for streaming (`caps.games`); null until it says. */
    val games: PcGames? = null,
    /** Their covers as they came, small pictures in base64, by the game's number. */
    val covers: Map<String, String> = emptyMap(),
    /** Whether the computer's TV mode is on; null until it says. [teleN] counts its answers, so one is told from the last. */
    val tele: Boolean? = null,
    val teleN: Int = 0,
    /** What each terminal window shows, its last lines by address; a window the computer sent none for is not here. */
    val text: Map<String, List<String>> = emptyMap(),
    /** What the computer says it can do on this connection; null until it says (an old computer never does). */
    val caps: Caps? = null,
    /** The agent sessions the computer published, on every desktop. */
    val sessions: List<PcSession> = emptyList(),
    /** The text of the pinned window. */
    val term: Term? = null,
    /** The folders the computer offered, after being asked; null before. */
    val dirs: List<Dir>? = null,
    /** The computer's saved sessions and power words, after being asked; null before. */
    val host: PcHost? = null,
    /** The conversation of the pinned Claude window, when the computer sends it. */
    val hist: Hist? = null,
    /** The models Claude offers in one window, after being asked: (window, names). */
    val models: Pair<String, List<String>>? = null,
    /** The agents the pinned window's Claude launched, with that window. */
    val agents: Pair<String, List<SubAgent>>? = null,
    /** What the computer last said about attachments sent to a window. */
    val att: Att? = null,
    /** The last answer to stopping an agent. */
    val agx: AgStop? = null,
    val launched: Launched? = null,
    /** The pinned terminal in colour, with its scrollback, when the computer sends it (`caps.tty`). */
    val tty: Tty? = null,
    /** The last line the computer wanted in a window's field. */
    val comp: Comp? = null,
) {
    /** Whether the phone runs without the computer's session feed: no `caps`, or caps that do not say `sess`. */
    val fallback: Boolean get() = caps?.sess != true

    /** The kitty windows of the phone's set as plain sessions: no agent and no state, whatever their titles say. */
    private fun fallbackSessions(): List<PcSession> = ws.flatMap { w ->
        w.windows.filter { it.cls.lowercase().contains("kitty") }.map { PcSession(it.addr, it.addr, 0, w.id, "none", "", it.title.ifEmpty { it.cls }, "", "", null) }
    }

    /** The sessions the page lists: the computer's own with `caps.sess`, else the kitty windows. */
    fun shownSessions(): List<PcSession> = if (fallback) fallbackSessions() else sessions

    /** Every desktop the computer told of: the phone's ten, then the others. A desktop in both is the snapshot's. */
    private fun desks(): List<NativeWorkspace> = ws + rest.filter { r -> ws.none { it.id == r.id } }

    /** The windows that are not kitty, on every desktop the computer told of: listed by name only. */
    fun otherWindows(): List<NativeWindow> = desks().flatMap { w -> w.windows.filterNot { it.cls.lowercase().contains("kitty") } }

    fun windows(id: Int): List<NativeWindow> = desks().firstOrNull { it.id == id }?.windows.orEmpty()

    /** The workspaces with something in them. */
    fun occupied(): List<Int> = desks().filter { it.windows.isNotEmpty() }.map { it.id }

    /** The desktop a window is on, when the computer told of it. */
    fun deskOf(addr: String): Int? = desks().firstOrNull { d -> d.windows.any { it.addr == addr } }?.id

    /** The desktops that are taken: a window on them, or a session. */
    fun busy(): Set<Int> = occupied().toSet() + shownSessions().map { it.ws }

    /** Applies one `n` message: `snap` (everything), `ws` (one workspace replaced), `meta` (shown and focus) or `text`. */
    fun after(kind: String, json: String): Workspaces = try {
        when (kind) {
            "snap" -> snapshot(JSONObject(json)) ?: this
            "ws" -> replaced(JSONObject(json)) ?: this
            "meta" -> JSONObject(json).let { copy(shown = it.getInt("shown"), focus = it.optString("focus", "")) }
            "text" -> heard(JSONObject(json))
            "caps" -> SessionModel.caps(json)?.let { copy(caps = it) } ?: this
            "sess" -> SessionModel.sessions(json)?.let { copy(sessions = it) } ?: this
            "term" -> SessionModel.term(json)?.let { copy(term = it) } ?: this
            "tty" -> SessionModel.tty(json)?.let { copy(tty = it) } ?: this
            "comp" -> SessionModel.comp(json)?.let { copy(comp = it.copy(n = (comp?.n ?: 0) + 1)) } ?: this
            "dirs" -> SessionModel.dirs(json)?.let { copy(dirs = it) } ?: this
            "snaps" -> SessionModel.host(json)?.let { copy(host = it) } ?: this
            "models" -> SessionModel.models(json)?.let { copy(models = it) } ?: this
            "hist" -> SessionModel.hist(json)?.let { (got, replace) -> merged(got, replace) } ?: this
            "att" -> SessionModel.att(json)?.let { (w, ok, why) -> copy(att = Att(w, ok, why, (att?.n ?: 0) + 1)) } ?: this
            "new" -> SessionModel.launched(json)?.let { copy(launched = it.copy(n = (launched?.n ?: 0) + 1)) } ?: this
            "agx" -> SessionModel.agx(json)?.let { copy(agx = it.copy(n = (agx?.n ?: 0) + 1)) } ?: this
            "ags" -> SessionModel.agents(json)?.let { copy(agents = it) } ?: this
            "rest" -> others(JSONObject(json)) ?: this
            "view" -> ViewerLink.parse(json)?.let { copy(views = it) } ?: this
            "games" -> GamesLink.parse(json)?.let { copy(games = it) } ?: this
            "cover" -> GamesLink.cover(json)?.let { copy(covers = covers + it) } ?: this
            "tele" -> GamesLink.tele(json)?.let { copy(tele = it, teleN = teleN + 1) } ?: this
            "queue" -> SessionModel.queue(json)?.let { (w, waiting) -> queued(w, waiting) } ?: this
            else -> this
        }
    } catch (_: JSONException) {
        this
    }

    /** `all` replaces the conversation; `add` appends the entries not had yet, only to the same window's. */
    private fun merged(got: Hist, replace: Boolean): Workspaces {
        if (replace) return copy(hist = got)
        val now = hist?.takeIf { it.w == got.w && it.ag == got.ag } ?: return this
        val had = now.entries.mapTo(HashSet()) { it.id }
        val add = got.entries.filter { it.id !in had }
        if (add.isEmpty()) return this
        // The computer's copy of a prompt the phone already shows (sent a moment ago) takes its place.
        val typed = add.filter { it.r == "u" }.mapTo(HashSet()) { SessionModel.bare(it.t) }
        val kept = now.entries.filterNot { it.pending && SessionModel.bare(it.t) in typed }
        return copy(hist = now.copy(entries = (kept + add).takeLast(Hist.MAX)))
    }

    /**
     * What waits in Claude's queue, as the computer reads it. A prompt the phone still shows as just sent is one of
     * them now, so its own copy goes: it waits, it was not taken.
     */
    private fun queued(w: String, waiting: List<String>): Workspaces {
        val now = hist?.takeIf { it.w == w } ?: return this
        val there = waiting.mapTo(HashSet()) { it.trim() }
        return copy(hist = now.copy(entries = now.entries.filterNot { it.pending && it.t.trim() in there }, queue = waiting))
    }

    /** A prompt just sent from the phone, shown at once until the computer's transcript has it. */
    fun echoed(w: String, text: String): Workspaces {
        val now = hist?.takeIf { it.w == w && it.ag == null } ?: return this
        if (text.isBlank()) return this
        return copy(hist = now.copy(entries = (now.entries + HistEntry("local-${now.entries.size}-${text.hashCode()}", "u", text, pending = true)).takeLast(Hist.MAX)))
    }

    private fun snapshot(o: JSONObject): Workspaces? {
        val list = o.optJSONArray("ws") ?: return null
        val spaces = (0 until list.length()).map { workspace(list.optJSONObject(it) ?: return null) ?: return null }
        return copy(set = o.getInt("set"), shown = o.optInt("shown", 0), focus = o.optString("focus", ""), ws = spaces).keepingText(text)
    }

    /** `{"ws":[{"id","windows":[…]}]}`: the other ten desktops, all replaced. */
    private fun others(o: JSONObject): Workspaces? {
        val list = o.optJSONArray("ws") ?: return null
        return copy(rest = (0 until list.length()).map { workspace(list.optJSONObject(it) ?: return null) ?: return null })
    }

    /** The text of the windows that are still here: a closed window's text goes with it. */
    private fun keepingText(old: Map<String, List<String>>): Workspaces {
        val here = ws.flatMap { w -> w.windows.map { it.addr } }.toSet()
        return copy(text = old.filterKeys { it in here })
    }

    /** `{"t":[{"a":ADDR,"l":[lines]}]}`: those windows' text replaced (an empty list clears it); windows not known are ignored. */
    private fun heard(o: JSONObject): Workspaces {
        val list = o.optJSONArray("t") ?: return this
        val here = ws.flatMap { w -> w.windows.map { it.addr } }.toSet()
        var next = text
        for (i in 0 until minOf(list.length(), MAX_TEXTS)) {
            val e = list.optJSONObject(i) ?: continue
            val addr = e.optString("a", "")
            val lines = e.optJSONArray("l") ?: continue
            if (addr !in here) continue
            val got = (0 until minOf(lines.length(), MAX_LINES)).map { lines.optString(it, "").take(MAX_COLS) }
            next = if (got.isEmpty()) next - addr else next + (addr to got)
        }
        return if (next == text) this else copy(text = next)
    }

    private fun replaced(o: JSONObject): Workspaces? {
        val next = workspace(o) ?: return null
        if (ws.none { it.id == next.id }) return null
        return copy(ws = ws.map { if (it.id == next.id) next else it }).keepingText(text)
    }

    private fun workspace(o: JSONObject): NativeWorkspace? {
        val id = o.getInt("id")
        val list = o.optJSONArray("windows") ?: return null
        return NativeWorkspace(id, (0 until list.length()).mapNotNull { window(list, it) })
    }

    private fun window(list: JSONArray, at: Int): NativeWindow? {
        val w = list.optJSONObject(at) ?: return null
        val addr = w.optString("a", "")
        if (!ADDRESS.matches(addr)) return null
        return NativeWindow(addr, w.optString("c", ""), w.optString("t", ""))
    }

    private companion object {
        val ADDRESS = Regex("0x[0-9a-f]{1,16}")
        const val MAX_TEXTS = 8
        const val MAX_LINES = 20
        const val MAX_COLS = 120
    }
}

private val PROMPT = Regex("""^(.{0,60}?[$#%>❯»] )(.*)$""")

/** A terminal line apart into its prompt (`lorty@arch ~ $ `, `> `) and what follows; no prompt: all of it is the rest. */
fun promptSplit(line: String): Pair<String, String> =
    PROMPT.find(line)?.let { it.groupValues[1] to it.groupValues[2] } ?: ("" to line)

/**
 * The rows a card of [cols] by [rows] shows for a terminal's [lines]: each line soft-wrapped to [cols] (trailing spaces dropped,
 * a blank line kept as one row, a separator cut to one row), then the LAST [rows] of them, so the newest output and the prompt with what is typed stay in view.
 */
fun tailRows(lines: List<String>, cols: Int, rows: Int): List<String> {
    if (rows <= 0) return emptyList()
    val width = cols.coerceAtLeast(1)
    val wrapped = lines.flatMap { line ->
        val text = line.trimEnd()
        when {
            text.isEmpty() -> listOf("")
            RULE.matches(text) -> listOf(text.take(width))
            else -> wrapWords(text, width)
        }
    }
    return wrapped.takeLast(rows)
}

/** A separator row of a TUI (Claude's prompt box): drawn once at the card's width, never wrapped into several rows. */
private val RULE = Regex("[─━═]{3,}")

/** [text] in rows of at most [width]: a row ends at its last space (dropped) when it has one past its indentation, else it is cut. */
private fun wrapWords(text: String, width: Int): List<String> {
    val rows = mutableListOf<String>()
    var rest = text
    while (rest.length > width) {
        val indent = rest.length - rest.trimStart().length
        val cut = rest.lastIndexOf(' ', width).takeIf { it > indent }
        if (cut == null) {
            rows += rest.substring(0, width)
            rest = rest.substring(width)
        } else {
            rows += rest.substring(0, cut).trimEnd()
            rest = rest.substring(cut).trimStart()
        }
    }
    if (rest.isNotEmpty() || rows.isEmpty()) rows += rest
    return rows
}
