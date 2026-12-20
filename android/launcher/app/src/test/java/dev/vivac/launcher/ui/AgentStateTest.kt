package dev.vivac.launcher.ui

import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentStateTest {
    @Test
    fun `each state has its word, colours and glyph`() {
        assertEquals("Te necesita", AgentState.NEEDS.word)
        assertEquals(Brand.frontal400, AgentState.NEEDS.block)
        assertEquals(Brand.noche900, AgentState.NEEDS.glyphColor)
        assertEquals(Brand.frontal400, AgentState.NEEDS.border)
        assertEquals(Glyph.NEEDS, AgentState.NEEDS.glyph)
        assertEquals("Tu turno", AgentState.TURN.word)
        assertEquals(Brand.papel100, AgentState.TURN.block)
        assertEquals(Glyph.TURN, AgentState.TURN.glyph)
        assertEquals("Trabajando", AgentState.WORKING.word)
        assertEquals(Brand.noche800, AgentState.WORKING.block)
        assertEquals(Brand.papel300, AgentState.WORKING.glyphColor)
        assertEquals(Glyph.WORKING, AgentState.WORKING.glyph)
        assertEquals("Escuchando", AgentState.LISTEN.word)
        assertEquals(Brand.noche800, AgentState.LISTEN.border)
        assertEquals(Glyph.LISTEN, AgentState.LISTEN.glyph)
    }

    @Test
    fun `the PC's words map to states and an unknown one to none`() {
        assertEquals(AgentState.NEEDS, AgentState.of("needs"))
        assertEquals(AgentState.TURN, AgentState.of("turn"))
        assertEquals(AgentState.WORKING, AgentState.of("working"))
        assertEquals(AgentState.LISTEN, AgentState.of("listen"))
        assertNull(AgentState.of(""))
        assertNull(AgentState.of("bogus"))
    }

    @Test
    fun `each agent has a glyph, an unknown one the prompt`() {
        assertEquals(Glyph.CLAUDE, agentGlyph("claude"))
        assertEquals(Glyph.CODEX, agentGlyph("codex"))
        assertEquals(Glyph.HERMES, agentGlyph("hermes"))
        assertEquals(Glyph.PROMPT, agentGlyph("none"))
    }
}
