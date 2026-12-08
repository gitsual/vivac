package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class BackoffTest {
    @Test
    fun `one second five times, then 3 6 12 24 48 and never past 60`() {
        val b = Backoff()
        assertEquals(List(5) { 1000L }, List(5) { b.next() })
        assertEquals(listOf(3000L, 6000L, 12_000L, 24_000L, 48_000L, 60_000L, 60_000L, 60_000L), List(8) { b.next() })
    }

    @Test
    fun `a reset starts the fast tries again`() {
        val b = Backoff()
        repeat(9) { b.next() }
        b.reset()
        assertEquals(List(5) { 1000L }, List(5) { b.next() })
        assertEquals(3000L, b.next())
    }

    @Test
    fun `a unit scales every wait, so tests need no real seconds`() {
        val b = Backoff(unitMs = 1)
        assertEquals(List(5) { 1L } + listOf(3L, 6L, 12L, 24L, 48L, 60L, 60L), List(12) { b.next() })
    }
}
