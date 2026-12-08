package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinkFlagTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `the file says on or off, and nothing else is left beside it`() {
        val flag = FileLinkFlag(tmp.root)
        flag.write(true)
        assertEquals("on\n", java.io.File(tmp.root, "pc-link").readText())
        flag.write(false)
        assertEquals("off\n", java.io.File(tmp.root, "pc-link").readText())
        assertEquals(listOf("pc-link"), tmp.root.list()!!.toList())
    }

    @Test
    fun `no directory, nothing is written and nothing fails`() {
        FileLinkFlag(null).write(true)
    }

    @Test
    fun `a directory that cannot be written to is skipped quietly`() {
        val gone = java.io.File(tmp.root, "absent")
        FileLinkFlag(gone).write(false)
        assertFalse(gone.exists())
    }
}
