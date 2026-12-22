package dev.vivac.launcher.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue

/** The unsent text of one window's composer: what its field shows, and what the computer's prompt holds of it. */
class Draft(val sync: InputSync = InputSync()) {
    var field by mutableStateOf(TextFieldValue(""))
}

/** A [Draft] for each window, so leaving a composer and coming back finds the text where it was. */
class Drafts {
    private val byWindow = HashMap<String, Draft>()
    fun of(w: String): Draft = byWindow.getOrPut(w) { Draft() }
}
