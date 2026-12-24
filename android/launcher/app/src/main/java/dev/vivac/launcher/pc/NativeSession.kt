package dev.vivac.launcher.pc

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's side of the workspaces feed: asks the computer for news (`n on`) only while the page is in view and the
 * computer is online, says `n off` the moment it is not, and keeps [model] up to date from what comes back. After a
 * reconnect the subscription is made again, since the computer forgot it with the line.
 */
class NativeSession(
    /** Sends a voice note for one window: its line and its bytes together (the link's `voiceTo`). */
    private val sendVoice: (String, ByteArray) -> Unit = { _, _ -> },
    /** Like [send], for the lines that carry a message: the second argument runs if the link drops with the line unread. */
    private val sure: ((String, () -> Unit) -> Boolean)? = null,
    /** Writes one line to the computer; false when it was not taken. */
    private val send: (String) -> Boolean,
) {
    private val live = MutableStateFlow(Workspaces())
    val model: StateFlow<Workspaces> = live.asStateFlow()

    private var visible = false
    private var online = false
    private var subscribed = false
    private var epoch = 0
    private var viewing: Int? = null
    private var told: Int? = null
    private var pinned: String? = null
    /** The window the computer was last told to pin on this subscription; null when it holds none. */
    private var toldPin: String? = null

    @Synchronized fun setVisible(on: Boolean) { visible = on; settle() }

    /**
     * [epoch] says which connection this is: a new one means the computer forgot the subscription, even when the
     * state never showed an offline moment in between (a fast reconnect), so it is made again.
     */
    @Synchronized fun setOnline(on: Boolean, epoch: Int = this.epoch) {
        if (epoch != this.epoch) { this.epoch = epoch; subscribed = false; forgetComputer() }
        if (!on && online) forgetComputer()
        online = on
        settle()
    }

    /** Follows the link until cancelled: its online state and each new connection. */
    suspend fun follow(link: PcLink) =
        combine(link.state, link.epoch) { state, epoch -> (state is PcState.Online) to epoch }.collect { (on, e) -> setOnline(on, e) }

    /** The desktop the page looks at; the computer is told while subscribed, whose terminals' text it then sends. */
    @Synchronized fun view(workspace: Int) { viewing = workspace; tell() }

    /** What the computer said on a line that is gone (its capabilities, its pinned text, its folders) is no longer true; the sessions stay as the last list. */
    private fun forgetComputer() {
        toldPin = null
        live.value = live.value.copy(caps = null, term = null, dirs = null, host = null, hist = null, models = null, tty = null, comp = null)
    }

    private fun tell() {
        val at = viewing ?: return
        if (!subscribed || told == at) return
        told = at
        send(Pad.nativeView(at))
    }

    private fun settle() {
        val want = visible && online
        if (want == subscribed) return
        subscribed = want
        told = null
        toldPin = null
        send(Pad.native(want))
        tell()
    }

    /** The window the session screen looks at (`ADDR:KID`), null for none. The computer is told once it has said it can pin. */
    @Synchronized fun pin(w: String?) {
        if (w != null && !SessionModel.isWindow(w)) return
        pinned = w
        tellPin()
    }

    private fun tellPin() {
        if (!subscribed || live.value.caps?.sess != true || toldPin == pinned) return
        val line = Pad.pin(pinned) ?: return
        toldPin = pinned
        send(line)
    }

    private fun can(allowed: (Caps) -> Boolean): Boolean = online && live.value.caps?.let(allowed) == true

    /** Asks for the saved sessions and power words: needs no subscription (the puesto is not the workspaces page). */
    @Synchronized fun requestHost() { if (online) send(Pad.snapsRequest()) }

    @Synchronized fun saveSnap() { if (online && live.value.host != null) send(Pad.snapSave()) }

    @Synchronized fun loadSnap(i: Int) {
        if (online && live.value.host?.snaps?.any { it.i == i } == true) Pad.snapLoad(i)?.let(send)
    }

    @Synchronized fun power(word: String) {
        if (online && live.value.host?.power?.contains(word) == true) Pad.power(word)?.let(send)
    }

    /** Asks for the folder list, if the computer says it keeps one. */
    @Synchronized fun requestDirs() { if (can { it.dirs }) send(Pad.dirsRequest()) }

    /**
     * One key to one window; with [askId] it answers that very prompt. Nothing unless the computer takes targeted keys.
     * False when it was not taken; [lost] as in [sure].
     */
    @Synchronized fun key(w: String, combo: String, askId: String? = null, lost: (() -> Unit)? = null): Boolean =
        can { it.send } && Pad.key(w, combo, askId)?.let { post(it, lost) } == true

    private fun post(line: String, lost: (() -> Unit)?): Boolean = if (lost != null && sure != null) sure.invoke(line, lost) else send(line)

    /**
     * Asks the shell of terminal [w] for a completion of [text] (`tab`), or for its earlier or later command (`up`,
     * `down`); the answer is an `n comp`. False when it was not asked: a computer that does not complete, or nothing to complete.
     */
    @Synchronized fun complete(w: String, key: String, text: String? = null): Boolean =
        can { it.send && it.tty } && Pad.complete(w, key, text)?.let(send) == true

    /** Asks the computer to put that window's Claude in [mode], if it reads modes. */
    @Synchronized fun mode(w: String, mode: String) {
        if (can { it.send && it.mode }) Pad.mode(w, mode)?.let(send)
    }

    /** Sends that session's window to desktop [desk] of the computer, if it moves sessions. */
    @Synchronized fun sendTo(w: String, desk: Int) {
        if (can { it.send && it.move }) Pad.sendTo(w, desk)?.let(send)
    }

    /** Closes that session's terminal on the computer, if it closes sessions. */
    @Synchronized fun close(w: String) {
        if (can { it.send && it.close }) Pad.closeSession(w)?.let(send)
    }

    /** Shows a prompt the person just sent in that window's conversation, before the computer's transcript has it. */
    @Synchronized fun echo(w: String, text: String) {
        live.value = live.value.echoed(w, text)
    }

    /** Asks for the conversation of agent [id] of window [w], the pinned one, in place of its own; null goes back to it. */
    @Synchronized fun agent(w: String, id: String?) {
        if (SessionModel.isWindow(w) && can { it.agents }) Pad.agent(id)?.let(send)
    }

    /** Stops agent [id] of window [w], the pinned one, if the computer can. */
    @Synchronized fun stopAgent(w: String, id: String) {
        if (can { it.agents && it.agstop }) Pad.stopAgent(w, id)?.let(send)
    }

    /** Asks which models that window's Claude offers, if the computer reads them. */
    @Synchronized fun requestModels(w: String) {
        if (can { it.send && it.model }) Pad.models(w)?.let(send)
    }

    /** Switches that window's Claude to [name] for its session. */
    @Synchronized fun setModel(w: String, name: String) {
        if (can { it.send && it.model }) Pad.model(w, name)?.let(send)
    }

    /** Text typed into one window, on the computer's say-so; false when it was not taken. */
    @Synchronized fun text(w: String, text: String): Boolean = can { it.send } && Pad.text(w, text)?.let(send) == true

    /**
     * An edit of one window's prompt (erase, then type), so the message field and the prompt stay the same. False when
     * it was not taken; an edit with nothing to write leaves nothing pending. [lost] as in [sure].
     */
    @Synchronized fun edit(w: String, erase: Int, text: String, lost: (() -> Unit)? = null): Boolean =
        can { it.send && it.edit } && (Pad.edit(w, erase, text)?.let { post(it, lost) } ?: true)

    /**
     * Sends that window's prompt with those stored files pasted after it, on a computer that takes media. False when
     * it was not taken; [lost] as in [sure].
     */
    @Synchronized fun attach(w: String, ids: List<String>, lost: () -> Unit): Boolean =
        can { it.send && it.media } && Pad.attach(w, ids)?.let { post(it, lost) } == true

    /** A voice note for one window: only to a computer that said it takes them (an old one would read the bytes as lines). */
    @Synchronized fun voice(w: String, wav: ByteArray) {
        if (can { it.send } && Pad.voiceTo(w, wav.size) != null) sendVoice(w, wav)
    }

    /** Starts an agent in the [index]th folder of the last list, if the computer offers that agent. */
    @Synchronized fun launch(agent: String, index: Int, ws: Int? = null) {
        if (can { agent in it.launch }) Pad.launch(agent, index, ws?.takeIf { can { c -> c.newws } })?.let(send)
    }

    /** Opens a new window of the computer's browser, if the computer offers that. */
    @Synchronized fun launchWeb(ws: Int? = null) {
        if (can { it.webnew }) Pad.launchWeb(ws?.takeIf { can { c -> c.newws } })?.let(send)
    }

    /** Asks the computer to swap its sets; [model] changes only when its snapshot of the other set arrives. */
    fun swap() = send(Pad.swap())

    /** One `n` message from the computer, without its `n`: `snap {json}`, `ws {json}` or `meta {json}`. */
    fun hear(line: String) {
        val at = line.indexOf(' ')
        if (at < 0) return
        val kind = line.substring(0, at)
        live.value = live.value.after(kind, line.substring(at + 1))
        if (kind == "caps") tellPin()
    }
}
