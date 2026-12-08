package dev.vivac.launcher.pc

import java.io.File
import java.io.IOException

/** Where the switch's state is left for the computer to read over adb, even when the phone has no network at all. */
fun interface LinkFlag {
    /** Throws [IOException] when the state could not be left: the computer may then still read an older one. */
    fun write(on: Boolean)
}

/**
 * `pc-link` in the app's external files folder (readable by `adb shell cat`, no provider needed): `on` or `off`. Written
 * whole to a temporary name and renamed, so the computer never reads half of it. No folder at all is skipped (there is
 * no file for the computer to read). A write that fails is thrown, after trying to write the file in place and, for
 * `off`, to delete an older file that may still say `on`: the switch still works, but the caller should say so.
 */
class FileLinkFlag(private val dir: File?) : LinkFlag {
    override fun write(on: Boolean) {
        val folder = dir?.takeIf { it.isDirectory } ?: return
        val text = if (on) "on\n" else "off\n"
        val target = File(folder, NAME)
        val tmp = File(folder, "$NAME.tmp")
        try {
            tmp.writeText(text)
            if (tmp.renameTo(target)) return
            tmp.delete()
            target.writeText(text)
        } catch (e: IOException) {
            tmp.delete()
            if (!on) target.delete() // an old `on` must not be left to win
            throw e
        }
    }

    private companion object { const val NAME = "pc-link" }
}
