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
class NativeSession(private val send: (String) -> Unit) {
    private val live = MutableStateFlow(Workspaces())
    val model: StateFlow<Workspaces> = live.asStateFlow()

    private var visible = false
    private var online = false
    private var subscribed = false
    private var epoch = 0

    @Synchronized fun setVisible(on: Boolean) { visible = on; settle() }

    /**
     * [epoch] says which connection this is: a new one means the computer forgot the subscription, even when the
     * state never showed an offline moment in between (a fast reconnect), so it is made again.
     */
    @Synchronized fun setOnline(on: Boolean, epoch: Int = this.epoch) {
        if (epoch != this.epoch) { this.epoch = epoch; subscribed = false }
        online = on
        settle()
    }

    /** Follows the link until cancelled: its online state and each new connection. */
    suspend fun follow(link: PcLink) =
        combine(link.state, link.epoch) { state, epoch -> (state is PcState.Online) to epoch }.collect { (on, e) -> setOnline(on, e) }

    private fun settle() {
        val want = visible && online
        if (want == subscribed) return
        subscribed = want
        send(Pad.native(want))
    }

    /** Asks the computer to swap its sets; [model] changes only when its snapshot of the other set arrives. */
    fun swap() = send(Pad.swap())

    /** One `n` message from the computer, without its `n`: `snap {json}`, `ws {json}` or `meta {json}`. */
    fun hear(line: String) {
        val at = line.indexOf(' ')
        if (at < 0) return
        live.value = live.value.after(line.substring(0, at), line.substring(at + 1))
    }
}
