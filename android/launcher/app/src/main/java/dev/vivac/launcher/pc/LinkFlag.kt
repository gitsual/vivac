package dev.vivac.launcher.pc

import java.io.File
import java.io.IOException

/** Where the switch's state is left for the computer to read over adb, even when the phone has no network at all. */
fun interface LinkFlag {
    fun write(on: Boolean)
}

/**
 * `pc-link` in the app's external files folder (readable by `adb shell cat`, no provider needed): `on` or `off`. Written
 * whole to a temporary name and renamed, so the computer never reads half of it. No folder, or one that cannot be
 * written to, is skipped: the switch still works, only the cable-only turn-on needs a replug.
 */
class FileLinkFlag(private val dir: File?) : LinkFlag {
    override fun write(on: Boolean) {
        val folder = dir?.takeIf { it.isDirectory } ?: return
        try {
            val tmp = File(folder, "$NAME.tmp")
            tmp.writeText(if (on) "on\n" else "off\n")
            if (!tmp.renameTo(File(folder, NAME))) tmp.delete()
        } catch (_: IOException) {
        }
    }

    private companion object { const val NAME = "pc-link" }
}
