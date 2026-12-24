package dev.vivac.launcher.pc

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the computer says it can do on this connection (`n caps`); everything is off until it says so. */
data class Caps(
    val v: Int = 0,
    /** It publishes agent sessions (`n sess`); without it the phone shows plain windows. */
    val sess: Boolean = false,
    /** It takes targeted keys, text and voice (`s k|t|v`). */
    val send: Boolean = false,
    /** It answers the request for a folder list. */
    val dirs: Boolean = false,
    /** The agents it can start (`s new`). */
    val launch: List<String> = emptyList(),
    /** It splits the typed prompt out of `n term` and takes `s e` edits of it: the message field mirrors the prompt. */
    val edit: Boolean = false,
    /** It sends a pinned Claude's conversation (`n hist`). */
    val hist: Boolean = false,
    /** It reads Claude's permission mode into `n term` and takes `s m` to change it. */
    val mode: Boolean = false,
    /** It reads Claude's model and context into `n term`, lists its models (`s models`) and switches them (`s model`). */
    val model: Boolean = false,
    /** It tells which prompts wait in Claude's queue (`n queue`); `s k W up` takes them back into the prompt. */
    val queue: Boolean = false,
    /** It sends an agent session's window to any desktop (`s mv`). */
    val move: Boolean = false,
    /** It stores photos, videos and audio (`s u`) and pastes them into an agent's prompt (`s a`). */
    val media: Boolean = false,
    /** It closes an agent session's terminal (`s x`). */
    val close: Boolean = false,
    /** It stores any other file too (`s u` with a plain extension). */
    val files: Boolean = false,
    /** It lists the agents a pinned Claude launched (`n ags`) and sends the conversation of the one picked (`n ag`). */
    val agents: Boolean = false,
    /** It stops one of those agents (`s ax`) and says whether it went (`n agx`). */
    val agstop: Boolean = false,
    /** Where this phone finds the viewer of the computer's browser: "ADDRESS:PORT", numbers only. */
    val webat: String? = null,
    /** It can open a new window of its browser when asked. */
    val webnew: Boolean = false,
    /** A launch may name the desktop its window goes to, and every launch is answered (`n new`). */
    val newws: Boolean = false,
    /** It tells of the ten desktops that are not the phone's too (`n rest`), and its window orders reach them. */
    val rest: Boolean = false,
    /** It sends a pinned terminal's scrollback in colour (`n tty`) and completes the line the phone holds (`s c`, `n comp`). */
    val tty: Boolean = false,
    /** It tells which files the viewers started from the pinned terminal show (`n view`) and hands them out at [webat]. */
    val view: Boolean = false,
    /** It lists the games it publishes for streaming (`h games`) and sends their covers (`h cover`). */
    val games: Boolean = false,
    /** It turns its TV mode, which a stream needs, on and off when asked (`h tele`). */
    val tele: Boolean = false,
)

/** An agent a Claude session launched: [id] is what an order names, [name] and [desc] what the person reads. */
data class SubAgent(val id: String, val name: String, val desc: String)

/** A stretch of the computer's desktops as the list shows them: one that holds sessions, or a run of empty ones. */
sealed interface DeskSpan {
    data class Held(val ws: Int, val sessions: List<PcSession>) : DeskSpan
    data class Free(val ids: List<Int>) : DeskSpan
}

/** The computer's word on the attachments last sent to window [w]: whether they went, and [why] not. [n] tells one from the last. */
data class Att(val w: String, val ok: Boolean, val why: String, val n: Int)

/** The computer's answer to stopping agent [id] of window [w]; [n] counts the answers, so a repeated one is seen. */
/** How a launch went: a window of [agent] showed up or not, on desktop [ws] when one was named; [n] counts the answers. */
data class Launched(val agent: String, val ok: Boolean, val ws: Int?, val n: Int)

data class AgStop(val w: String, val id: String, val ok: Boolean, val why: String, val n: Int)

data class AskOption(val k: String, val label: String)

/** A permission prompt on a session's screen: [id] names this very prompt, so a late tap can not answer another. */
data class Ask(val id: String, val q: String, val cmd: String, val opts: List<AskOption>)

/** What asks for the person on a desktop, in rising priority: the highest of its sessions is what it shows. */
enum class Attention { NONE, ASK }

/**
 * One terminal window of the computer. [w] is its key `ADDR:KID` (Hyprland address plus kitty window id), the only way
 * to name it in an order. [agent] is claude, codex, hermes or none; [state] is needs, turn, working, listen or "" (unknown).
 */
data class PcSession(
    val w: String,
    val addr: String,
    val kid: Int,
    val ws: Int,
    val agent: String,
    val state: String,
    val title: String,
    val last: String,
    val dir: String,
    val ask: Ask?,
)

/**
 * The pinned window's text (`n term`): its output [lines]; for an agent whose prompt the computer reads, what is typed
 * in it ([input], as typed) and the status rows under it ([foot]); [input] is null when there is no such prompt.
 */
data class Term(val w: String, val lines: List<String>, val input: String? = null, val foot: List<String> = emptyList(), val mode: String? = null, val model: String? = null, val ctx: Int? = null)

/**
 * A pinned terminal as the computer shows it (`n tty`): its scrollback and then its screen, oldest first, each line with
 * its colour escapes, and the terminal's own colours ([pal]; null, the phone's).
 */
data class Tty(val w: String, val lines: List<String>, val pal: TtyPalette? = null)

/** The line the computer wants in the field of window [w] (`n comp`): a completion, or a command of the shell's history. [n] tells one from the last. */
data class Comp(val w: String, val t: String, val n: Int)

/** One turn of a Claude conversation: [r] is u (what the person typed), a (the reply) or t (a tool call). */
data class HistEntry(val id: String, val r: String, val t: String, val pending: Boolean = false)

/** The conversation of window [w], oldest first, at most [MAX] entries. */
data class Hist(
    val w: String,
    val entries: List<HistEntry>,
    /** The prompts waiting in Claude's queue, oldest first. */
    val queue: List<String> = emptyList(),
    /** The agent whose conversation this is; null, the session's own. */
    val ag: String? = null,
) {
    companion object {
        const val MAX = 300
        const val MAX_QUEUE = 8
    }
}

/** One folder the computer offers (`n dirs`): [i] is what an order names, [label] what the person reads. */
data class Dir(val i: Int, val label: String)

/** One saved session of the computer (a `sesiones` photo), named by its index in the list the computer last sent. */
data class Snap(val i: Int, val fecha: String, val auto: Boolean, val windows: Int, val default: Boolean) {
    /** "21 dic, 23:26 · 6 ventanas · la de siempre": what a person reads, never the file. */
    fun label(): String {
        val m = Regex("""^\d{4}-(\d{2})-(\d{2})T(\d{2}):(\d{2})""").find(fecha)
        val day = m?.let { val (mo, dd, hh, mi) = it.destructured; "${dd.toInt()} ${MONTHS.getOrElse(mo.toInt() - 1) { "?" }}, $hh:$mi" } ?: fecha
        val count = if (windows == 1) "1 ventana" else "$windows ventanas"
        val kind = if (default) "la de siempre" else if (auto) "automática" else "guardada a mano"
        return "$day · $count · $kind"
    }

    private companion object {
        val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    }
}

/** What the computer offers about itself: its saved sessions and the power words it allows now. */
data class PcHost(val snaps: List<Snap>, val power: List<String>)

/**
 * The wire's session messages, parsed with their limits: lengths and counts are cut, a key that does not look like one is
 * dropped, and anything that makes no sense gives null (the caller keeps what it had).
 */
/**
 * The symbols Claude and Codex print that neither JetBrains Mono nor the phone's fonts have (checked against the Pixel's
 * /system/fonts on 2026-12-21: they drew as boxes), each swapped for one of the same width that the mono face has.
 */
private val GLYPHS = mapOf('⏵' to '▶', '⏸' to '▌', '⎿' to '└', '✻' to '*', '✶' to '*', '✳' to '*', '✢' to '*', '✽' to '*', '◐' to '●', '⧉' to '□')

fun termGlyphs(text: String): String = if (text.none { it in GLYPHS }) text else String(CharArray(text.length) { GLYPHS[text[it]] ?: text[it] })

object SessionModel {
    private val WINDOW = Regex("^0x[0-9a-f]{1,16}:[0-9]{1,9}$")
    private val KEY = Regex("^([0-9a-z]|esc|enter)$")
    private val ASK_ID = Regex("^[0-9a-f]{8}$")
    private val AGENTS = setOf("claude", "codex", "hermes", "web", "term")
    private val WEBAT = Regex("""^\d{1,3}(\.\d{1,3}){3}:\d{2,5}$""")
    private val STATES = setOf("needs", "turn", "working", "listen")
    private val LAUNCHABLE = setOf("claude", "codex")
    private val ROLES = setOf("u", "a", "t")
    private const val MAX_SESSIONS = 24
    private const val MAX_LINE = 64 * 1024
    private const val MAX_TERM_LINES = 40
    private const val MAX_TERM_COLS = 320
    private const val MAX_TERM_CHARS = 16384
    private const val MAX_DIRS = 12
    private const val MAX_INPUT = 4000
    /** One conversation entry, apart from the composer's limit; the bridge caps to the same, its "…" included. */
    private const val MAX_HIST_TEXT = 12_000
    private const val MAX_FOOT = 6

    fun isWindow(w: String): Boolean = WINDOW.matches(w)

    fun caps(json: String): Caps? = guarded {
        val o = JSONObject(json)
        val launch = o.optJSONArray("launch")?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.takeIf { n -> n in LAUNCHABLE } } }.orEmpty() +
            // a computer that opens terminals says so apart (`caps.term`): one more thing it can launch
            if (o.optInt("term", 0) == 1) listOf("term") else emptyList()
        Caps(o.optInt("v", 0), o.optInt("sess", 0) == 1, o.optInt("send", 0) == 1, o.optInt("dirs", 0) == 1, launch, o.optInt("edit", 0) == 1, o.optInt("hist", 0) == 1, o.optInt("mode", 0) == 1, o.optInt("model", 0) == 1, o.optInt("queue", 0) == 1, o.optInt("move", 0) == 1, o.optInt("media", 0) == 1, o.optInt("close", 0) == 1, o.optInt("files", 0) == 1, o.optInt("agents", 0) == 1, o.optInt("agstop", 0) == 1, o.optString("webat", "").takeIf { WEBAT.matches(it) }, o.optInt("webnew", 0) == 1, o.optInt("newws", 0) == 1, o.optInt("rest", 0) == 1, o.optInt("tty", 0) == 1, o.optInt("view", 0) == 1, o.optInt("games", 0) == 1, o.optInt("tele", 0) == 1)
    }

    fun sessions(json: String): List<PcSession>? = guarded {
        if (json.length > MAX_LINE) return@guarded null
        val list = JSONObject(json).optJSONArray("s") ?: return@guarded null
        (0 until minOf(list.length(), MAX_SESSIONS)).mapNotNull { session(list.optJSONObject(it)) }
    }

    private fun session(o: JSONObject?): PcSession? {
        val w = o?.optString("w", "").orEmpty()
        if (o == null || !WINDOW.matches(w)) return null
        val agent = o.optString("agent", "").takeIf { it in AGENTS } ?: "none"
        val state = o.optString("state", "").takeIf { it in STATES } ?: ""
        return PcSession(
            w, w.substringBefore(':'), w.substringAfter(':').toInt(), o.optInt("ws", 0), agent, state,
            o.optString("title", "").take(80), termGlyphs(o.optString("last", "").take(120)), o.optString("dir", "").take(80), ask(o.optJSONObject("ask")),
        )
    }

    private fun ask(o: JSONObject?): Ask? {
        if (o == null) return null
        val id = o.optString("id", "")
        val list = o.optJSONArray("opts") ?: return null
        val opts = (0 until list.length()).mapNotNull { i ->
            val e = list.optJSONObject(i)
            e?.optString("k", "")?.takeIf { KEY.matches(it) }?.let { AskOption(it, termGlyphs(e.optString("label", "").take(60))) }
        }.take(4)
        return if (ASK_ID.matches(id) && opts.isNotEmpty()) Ask(id, termGlyphs(o.optString("q", "").take(120)), termGlyphs(o.optString("cmd", "").take(400)), opts) else null
    }

    fun term(json: String): Term? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val list = o.optJSONArray("l")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        val all = (0 until list.length()).map { termGlyphs(list.optString(it, "").take(MAX_TERM_COLS)) }.takeLast(MAX_TERM_LINES)
        var size = all.sumOf { it.length }
        var from = 0
        while (size > MAX_TERM_CHARS && from < all.size) size -= all[from++].length
        val input = if (o.has("in") && !o.isNull("in")) o.optString("in", "").take(MAX_INPUT) else null
        val foot = o.optJSONArray("foot")?.let { f -> (0 until minOf(f.length(), MAX_FOOT)).map { termGlyphs(f.optString(it, "").take(MAX_TERM_COLS)) } }.orEmpty()
        Term(
            w, all.drop(from), input, foot, o.optString("mode", "").takeIf { it in Pad.MODES },
            o.optString("model", "").takeIf { Pad.isModelName(it) }, o.optInt("ctx", -1).takeIf { it in 0..100 },
        )
    }

    private val COLOUR = Regex("^#[0-9a-fA-F]{6}$")
    private const val MAX_TTY_LINES = 300
    private const val MAX_TTY_COLS = 400
    private const val MAX_TTY_CHARS = 48 * 1024

    /** `n tty {"w","l":[lines],"pal":{"fg","bg","c":[16]}}`: the terminal of window w in colour; the oldest lines go first when it is too much. */
    fun tty(json: String): Tty? = guarded {
        if (json.length > MAX_LINE * 2) return@guarded null
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val list = o.optJSONArray("l")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        val all = (maxOf(0, list.length() - MAX_TTY_LINES) until list.length()).map { termGlyphs(list.optString(it, "").take(MAX_TTY_COLS)) }
        var size = all.sumOf { it.length }
        var from = 0
        while (size > MAX_TTY_CHARS) size -= all[from++].length
        Tty(w, all.drop(from), palette(o.optJSONObject("pal")))
    }

    /** The computer's colours, all of them or none: a table with a hole would paint some text in the wrong one. */
    private fun palette(o: JSONObject?): TtyPalette? {
        fun colour(s: String): Int? = s.takeIf { COLOUR.matches(it) }?.let { 0xFF000000.toInt() or it.substring(1).toInt(16) }
        val list = o?.optJSONArray("c")?.takeIf { it.length() == 16 } ?: return null
        val c = (0 until 16).mapNotNull { colour(list.optString(it, "")) }
        val fg = colour(o.optString("fg", ""))
        val bg = colour(o.optString("bg", ""))
        return if (fg == null || bg == null || c.size != 16) null else TtyPalette(fg, bg, c)
    }

    /** `n comp {"w","t"}`: the line the field of window w must hold now, as one line. */
    fun comp(json: String): Comp? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val t = o.opt("t") as? String
        if (!WINDOW.matches(w) || t == null) null
        else Comp(w, t.take(MAX_INPUT).map { if (it == '\n' || it == '\r' || it == '\t') ' ' else it }.filter { it >= ' ' && it != '\u007f' }.joinToString(""), 0)
    }

    /** `n models {"w","m":[names]}`: the models Claude's picker offers for window w; odd names are dropped. */
    /** `n att {"w","ok","why"}`: the window and whether its attachments were sent. */
    /** `n new {"agent","ok"[,"ws"]}`: whether the window of a launch showed up. */
    fun launched(json: String): Launched? = guarded {
        val o = JSONObject(json)
        val agent = o.optString("agent", "")
        val ws = if (o.has("ws")) o.optInt("ws", 0) else null
        if (agent !in AGENTS || (ws != null && ws !in 1..20)) null else Launched(agent, o.optInt("ok", 0) == 1, ws, 0)
    }

    /** `n agx {"w","i","ok"[,"why"]}`: whether that agent was stopped. */
    fun agx(json: String): AgStop? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val id = o.optString("i", "")
        if (!WINDOW.matches(w) || !Pad.isAgentId(id)) null else AgStop(w, id, o.optInt("ok", 0) == 1, o.optString("why", "").take(16), 0)
    }

    fun att(json: String): Triple<String, Boolean, String>? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        if (!WINDOW.matches(w)) null else Triple(w, o.optInt("ok", 0) == 1, o.optString("why", "").take(16))
    }

    private val ATTACHED = Regex("""\[Image #\d+]|\S*/vivac/media/m-[0-9a-f]{16}\.\w+""")

    /** A prompt without what attaching adds to it (image chips, stored files' paths), to tell it is the one just sent. */
    fun bare(text: String): String = text.replace(ATTACHED, " ").trim().replace(Regex("\\s+"), " ")

    fun models(json: String): Pair<String, List<String>>? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val list = o.optJSONArray("m")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        w to (0 until minOf(list.length(), 20)).mapNotNull { (list.opt(it) as? String)?.takeIf(Pad::isModelName) }
    }

    /** `n hist {"w","all"|"add":[{"id","r","t"}]}`: the entries of window w and whether they replace the list. */
    fun hist(json: String): Pair<Hist, Boolean>? = guarded {
        if (json.length > MAX_LINE * 2) return@guarded null
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val replace = o.has("all")
        val list = o.optJSONArray(if (replace) "all" else "add")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        val entries = (0 until minOf(list.length(), Hist.MAX)).mapNotNull { i ->
            val e = list.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optString("id", "").take(16)
            val r = e.optString("r", "")
            val t = termGlyphs(e.optString("t", "").take(MAX_HIST_TEXT))
            if (id.isEmpty() || r !in ROLES || t.isBlank()) null else HistEntry(id, r, t)
        }
        Hist(w, entries, ag = o.optString("ag", "").takeIf(Pad::isAgentId)) to replace
    }

    /** `n ags {"w","a":[{"i","name","desc"}]}`: the agents the Claude of window w launched. */
    fun agents(json: String): Pair<String, List<SubAgent>>? = guarded {
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val list = o.optJSONArray("a")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        w to (0 until minOf(list.length(), MAX_AGENTS)).mapNotNull { i ->
            val a = list.optJSONObject(i) ?: return@mapNotNull null
            val id = a.optString("i", "")
            if (!Pad.isAgentId(id)) null else SubAgent(id, termGlyphs(a.optString("name", "").take(MAX_AGENT_TEXT)).ifBlank { id }, termGlyphs(a.optString("desc", "").take(MAX_AGENT_TEXT)).trim())
        }
    }

    private const val MAX_AGENTS = 16
    private const val MAX_AGENT_TEXT = 80

    /** `n queue {"w","q":[...]}`: the prompts waiting in the queue of window w's Claude, oldest first. */
    fun queue(json: String): Pair<String, List<String>>? = guarded {
        if (json.length > MAX_LINE * 2) return@guarded null
        val o = JSONObject(json)
        val w = o.optString("w", "")
        val list = o.optJSONArray("q")
        if (!WINDOW.matches(w) || list == null) return@guarded null
        w to (0 until minOf(list.length(), Hist.MAX_QUEUE)).mapNotNull { i -> (list.opt(i) as? String)?.let { termGlyphs(it.take(MAX_HIST_TEXT)) }?.takeIf { it.isNotBlank() } }
    }

    /** `n snaps {"s":[...],"power":[...]}`; power words the phone does not know are dropped. */
    fun host(json: String): PcHost? = guarded {
        if (json.length > MAX_LINE) return@guarded null
        val o = JSONObject(json)
        val list = o.optJSONArray("s") ?: return@guarded null
        val snaps = (0 until minOf(list.length(), 20)).mapNotNull { n ->
            val e = list.optJSONObject(n) ?: return@mapNotNull null
            val i = e.optInt("i", -1).takeIf { it in 0..99 } ?: return@mapNotNull null
            Snap(i, e.optString("fecha", "").take(19), e.optString("kind") == "auto", e.optInt("windows", 0).coerceIn(0, 999), e.optBoolean("default", false))
        }
        val power = o.optJSONArray("power")?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.takeIf { w -> w in Pad.POWER } } }.orEmpty()
        PcHost(snaps, power)
    }

    fun dirs(json: String): List<Dir>? = guarded {
        val list = JSONObject(json).optJSONArray("d") ?: return@guarded null
        (0 until list.length()).mapNotNull { i ->
            val e = list.optJSONObject(i)
            if (e == null || !e.has("i")) null else Dir(e.optInt("i", -1), e.optString("label", "").take(80))
        }.take(MAX_DIRS)
    }

    /** How urgent a state is for the person: needs first, then their turn, then what is busy, then what is unknown. */
    fun urgency(state: String): Int = when (state) {
        "needs" -> 0
        "turn" -> 1
        "working", "listen" -> 2
        else -> 3
    }

    /** What one session asks of the person: `needs` is a prompt waiting on screen. */
    fun attention(s: PcSession): Attention = if (s.state == "needs") Attention.ASK else Attention.NONE

    /** What a desktop holding [sessions] shows: the highest of theirs, none when empty. */
    fun attention(sessions: List<PcSession>): Attention = sessions.maxOfOrNull(::attention) ?: Attention.NONE

    /**
     * The sessions by desktop, the desktops in their own order (1 to 20) so each is always found in the same place;
     * inside one: needs, turn, working or listening, unknown; ties by title.
     */
    fun group(sessions: List<PcSession>): List<Pair<Int, List<PcSession>>> =
        sessions.groupBy { it.ws }
            .map { (ws, list) -> ws to list.sortedWith(compareBy({ urgency(it.state) }, { it.title })) }
            .sortedBy { it.first }

    /**
     * The desktops [all] in order as the list lays them out: each one of [groups] in its place, the empty ones between
     * them gathered in runs. A group off [all] keeps its place by number.
     */
    fun spans(groups: List<Pair<Int, List<PcSession>>>, all: IntRange = 1..20): List<DeskSpan> {
        val held = groups.toMap()
        val out = mutableListOf<DeskSpan>()
        var free = mutableListOf<Int>()
        for (id in minOf(all.first, held.keys.minOrNull() ?: all.first)..maxOf(all.last, held.keys.maxOrNull() ?: all.last)) {
            val here = held[id]
            if (here == null) { if (id in all) free += id; continue }
            if (free.isNotEmpty()) { out += DeskSpan.Free(free); free = mutableListOf() }
            out += DeskSpan.Held(id, here)
        }
        if (free.isNotEmpty()) out += DeskSpan.Free(free)
        return out
    }

    private inline fun <T> guarded(block: () -> T?): T? = try { block() } catch (_: JSONException) { null }
}
