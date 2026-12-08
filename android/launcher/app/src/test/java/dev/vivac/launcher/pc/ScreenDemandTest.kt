package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDemandTest {
    @Test
    fun `on the camp nothing is wanted until a computer page has been in view`() {
        val d = ScreenDemand()
        assertFalse(d.wanted(0, 0))
        assertFalse(d.wanted(1, 5_000))
        assertEquals(0, d.lingerLeft(5_000))
    }

    @Test
    fun `each computer page wants the line, and it lingers thirty seconds after leaving`() {
        for (page in listOf(-1, -2, -3)) {
            val d = ScreenDemand()
            assertTrue("page $page", d.wanted(page, 1_000))
            assertTrue("just left", d.wanted(0, 1_000))
            assertEquals(30_000, d.lingerLeft(1_000))
            assertTrue(d.wanted(0, 30_999))
            assertFalse("thirty seconds on", d.wanted(0, 31_000))
            assertEquals(0, d.lingerLeft(31_000))
        }
    }

    @Test
    fun `coming back during the linger keeps it, and leaving again starts it over`() {
        val d = ScreenDemand(lingerMs = 100)
        d.wanted(-2, 0)
        assertTrue(d.wanted(0, 90))
        assertTrue(d.wanted(-2, 95))
        assertTrue(d.wanted(0, 190))
        assertFalse(d.wanted(0, 195))
    }
}
