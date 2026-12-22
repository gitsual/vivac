package dev.vivac.launcher.pc

/**
 * The session screen's message field and the agent's prompt on the computer, kept the same both ways. What the person
 * types goes out as the difference from what the computer has (erase back to where they differ, then type the rest);
 * what the computer shows fills the field, but not while the person is typing ([holdMs] after the last key), nor
 * just after a message was sent ([settleMs]), when the screen is only lagging behind. Lengths are in characters as the prompt counts them (code points).
 */
class InputSync(private val clock: () -> Long = System::currentTimeMillis, private val holdMs: Long = 1500, private val settleMs: Long = 5000) {
    /** What the field shows. */
    var text: String = ""
        private set

    /** What the computer's prompt holds, as far as the phone knows. */
    private var base = ""
    private var typedAt: Long? = null
    private var sentAt: Long? = null

    /**
     * The text came from the computer's screen, where Claude's grey suggestion reads the same as typed text. It is not in
     * the prompt until accepted: Enter alone submits nothing, and typing over it drops it.
     */
    var borrowed = false
        private set

    /** The computer was told to accept the text it showed: it is in the prompt now. */
    fun accepted() { borrowed = false }

    /** The field holds text the computer has not taken yet. */
    val pending: Boolean get() = text != base

    /**
     * The field now reads [now]: the edit to send, erase count and text, or null when the computer already has it.
     * [accept] sends it; refused, it stays pending and the next call sends the whole difference again. Over the line's
     * byte limit nothing is offered, so the text stays pending instead of arriving cut.
     */
    fun typed(now: String, accept: (erase: Int, add: String) -> Boolean = { _, _ -> true }): Pair<Int, String>? {
        text = now
        typedAt = clock()
        if (now == base || now.toByteArray().size > Pad.MAX_TEXT_BYTES) return null
        val same = commonPrefix(base, now)
        val edit = base.codePointCount(same, base.length) to now.substring(same)
        if (accept(edit.first, edit.second)) base = now
        return edit
    }

    /** The computer's prompt reads [remote] (null: no prompt seen): the text the field takes, or null to leave it. */
    fun heard(remote: String?): String? {
        // What the computer has not taken would be lost under its older view.
        if (remote == null || pending || remote == base || remote == base.trimEnd()) return null
        // The message just sent is still being typed there, or not yet gone: showing it again would look unsent.
        val gone = sentAt
        if (gone != null && clock() - gone < settleMs) return null
        val at = typedAt
        if (at != null && clock() - at < holdMs) return null
        base = remote
        text = remote
        borrowed = remote.isNotEmpty()
        return remote
    }

    /** The prompt was sent with Enter: it is empty on both sides. */
    fun sent() {
        text = ""
        base = ""
        typedAt = null
        sentAt = clock()
        borrowed = false
    }

    /** The length of the common start of [a] and [b], never splitting a surrogate pair. */
    private fun commonPrefix(a: String, b: String): Int {
        var i = 0
        val n = minOf(a.length, b.length)
        while (i < n && a[i] == b[i]) i++
        if (i > 0 && i < a.length.coerceAtLeast(b.length) && Character.isHighSurrogate(a.getOrElse(i - 1) { ' ' })) i--
        return i
    }
}
