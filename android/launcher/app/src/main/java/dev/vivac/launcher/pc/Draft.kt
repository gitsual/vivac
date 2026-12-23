package dev.vivac.launcher.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** The unsent text of one window's composer: what its field shows, and what the computer's prompt holds of it. */
class Draft(val sync: InputSync = InputSync()) {
    var field by mutableStateOf(TextFieldValue(""))

    /** The photos, videos and audio that go with the message. */
    val attachments = Attachments()

    /** What the link dropped with, not yet back in the field: a message each, or "" for an edit. */
    val lost: StateFlow<List<String>> get() = losses
    private val losses = MutableStateFlow(emptyList<String>()) // the link reports from its own thread

    /** [message] (empty for a mere edit) may not have reached the computer. From any thread. */
    fun lose(message: String) { losses.update { it + message } }

    /** Puts the lost messages back in the field, before what was written since, for the person to send again. */
    fun recover() {
        val messages = losses.getAndUpdate { emptyList() }
        messages.forEach(sync::lost)
        val now = (messages + field.text).filter { it.isNotEmpty() }.joinToString(" ")
        if (now != field.text) field = TextFieldValue(now, TextRange(now.length))
        sync.typed(now) { _, _ -> false }
    }
}

/** A [Draft] for each window, so leaving a composer and coming back finds the text where it was. */
class Drafts {
    private val byWindow = HashMap<String, Draft>()
    fun of(w: String): Draft = byWindow.getOrPut(w) { Draft() }
}
