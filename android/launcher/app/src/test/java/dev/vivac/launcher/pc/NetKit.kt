package dev.vivac.launcher.pc

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** A network a test moves by hand: [change] is what Android would report when the phone goes from one network to another. */
class FakeNetwork(initial: NetSnapshot = NetSnapshot()) : NetworkWatch {
    // A state flow, never a shared one: a slow collector must not make a change vanish.
    private val flow = MutableStateFlow(initial)

    override fun current() = flow.value
    override val changes: Flow<NetSnapshot> = flow

    fun change(next: NetSnapshot) { flow.value = next }
}
