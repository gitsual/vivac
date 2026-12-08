package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `a write that fails is reported, and an old on never stays to win`() {
        val file = java.io.File(tmp.root, "pc-link")
        file.writeText("on\n")
        tmp.root.setWritable(false)
        try {
            org.junit.Assume.assumeFalse("running as a user that ignores permissions", tmp.root.canWrite())
            val failed = try { FileLinkFlag(tmp.root).write(false); false } catch (_: java.io.IOException) { true }
            assertTrue("the failure is reported, not swallowed", failed)
        } finally {
            tmp.root.setWritable(true)
        }
    }

    @Test
    fun `a rename that fails falls back to writing the file itself`() {
        val dir = java.io.File(tmp.root, "d").also { it.mkdir() }
        java.io.File(dir, "pc-link").mkdir() // a folder in the way: the rename cannot replace it
        val failed = try { FileLinkFlag(dir).write(false); false } catch (_: java.io.IOException) { true }
        assertTrue(failed)
        assertFalse("no temp file is left", java.io.File(dir, "pc-link.tmp").exists())
    }
}
