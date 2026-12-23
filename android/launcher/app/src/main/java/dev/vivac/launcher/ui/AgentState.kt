package dev.vivac.launcher.ui

import androidx.compose.ui.graphics.Color
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph

/**
 * What an agent session is doing, as the computer reports it. Each state differs in word, glyph shape and colour, so
 * none depends on colour alone. An unknown state is no state at all (null), never a guess.
 */
enum class AgentState(val word: String, val glyph: String, val block: Color, val glyphColor: Color, val border: Color) {
    NEEDS("Te necesita", Glyph.NEEDS, Brand.frontal400, Brand.noche900, Brand.frontal400),
    TURN("Tu turno", Glyph.TURN, Brand.papel100, Brand.noche900, Brand.noche800),
    WORKING("Trabajando", Glyph.WORKING, Brand.noche800, Brand.papel300, Brand.noche800),
    LISTEN("Escuchando", Glyph.LISTEN, Brand.noche800, Brand.papel300, Brand.noche800);

    companion object {
        /** The state for the computer's word (`needs|turn|working|listen`); anything else, including "", is null. */
        fun of(word: String): AgentState? = when (word) {
            "needs" -> NEEDS
            "turn" -> TURN
            "working" -> WORKING
            "listen" -> LISTEN
            else -> null
        }
    }
}

/** The glyph of an agent (`claude|codex|hermes`); a window with no known agent gets the prompt. */
fun agentGlyph(agent: String): String = when (agent) {
    "claude" -> Glyph.CLAUDE
    "codex" -> Glyph.CODEX
    "hermes" -> Glyph.HERMES
    "web" -> Glyph.WEB
    else -> Glyph.PROMPT
}
