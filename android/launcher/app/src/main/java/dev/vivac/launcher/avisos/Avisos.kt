package dev.vivac.launcher.avisos

/**
 * A notification as vivac's own shade shows it. Its title, text and pictures live only in memory while the shade
 * can show them; vivac never stores them.
 */
data class Aviso(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    /** When the app posted it, in milliseconds since the epoch. */
    val postedAt: Long,
    val ongoing: Boolean,
    val clearable: Boolean,
    /** A group's summary, which repeats what the notices in the group already say. */
    val summary: Boolean,
    /** Whether it takes a written reply (a chat's "Reply"). */
    val canReply: Boolean,
    /** The app's name as Android gives it, for apps (the system's) that are not on the home screen. */
    val appLabel: String = "",
    /** The line apps put beside the title: an account, a group, a count. */
    val detail: String = "",
    /** Who it is from, or what it is about: the notification's large icon. */
    val avatar: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** The picture a notification shows when opened out (a photo, a screenshot). */
    val picture: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** The app's own buttons, by name, in its order; the written reply is not one of them. */
    val actions: List<String> = emptyList(),
    /** The notification's channel: with the app, what a hidden fixed notice is known by. */
    val channel: String = "",
    /** The notification's own small icon, for apps (the system's) that have no face on the home screen. */
    val icon: androidx.compose.ui.graphics.ImageBitmap? = null,
)

/** The shade's two parts: what you can clear, and what stays (USB, a service running), less those you hid. */
data class AvisoSplit(val clearable: List<AvisoGroup>, val fixed: List<AvisoGroup>, val hidden: Int)

/** One app's notices in the shade, newest first. */
data class AvisoGroup(val packageName: String, val avisos: List<Aviso>)

object Avisos {
    /**
     * The shade's contents: notices grouped by app, newest first, apps with only ongoing notices (music, a
     * download) after the rest. Group summaries and notices with nothing to read are left out.
     */
    fun shelf(all: List<Aviso>): List<AvisoGroup> =
        all.filter { !it.summary && (it.title.isNotBlank() || it.text.isNotBlank()) }
            .groupBy { it.packageName }
            .map { (pkg, avisos) -> AvisoGroup(pkg, avisos.sortedByDescending { it.postedAt }) }
            .sortedWith(compareBy<AvisoGroup> { g -> g.avisos.all { it.ongoing } }.thenByDescending { it.avisos.first().postedAt })

    /** Splits the shade: notices that can be cleared, and fixed ones, each grouped as [shelf] does; [hidden] are left out. */
    fun split(all: List<Aviso>, hidden: Set<String>): AvisoSplit {
        val (clearable, fixed) = all.partition { it.clearable }
        val (gone, kept) = fixed.partition { hideId(it) in hidden }
        return AvisoSplit(shelf(clearable), shelf(kept), shelf(gone).sumOf { it.avisos.size })
    }

    /** What a fixed notice is hidden by: its app and channel, which stay when it is posted again under a new id. */
    fun hideId(aviso: Aviso): String = "${aviso.packageName}|${aviso.channel}"

    /** Android's "charging over USB" notice, whose screen chooses what the cable is for (files, MIDI, …). */
    fun choosesUsb(aviso: Aviso): Boolean = aviso.packageName == "android" && aviso.channel == "USB"

    /** How long ago, as people say it: ahora, hace 5 min, hace 2 h, ayer, hace 3 d. */
    fun ago(postedAt: Long, now: Long): String {
        val minutes = (now - postedAt).coerceAtLeast(0) / 60_000
        return when {
            minutes < 1 -> "ahora"
            minutes < 60 -> "hace $minutes min"
            minutes < 24 * 60 -> "hace ${minutes / 60} h"
            minutes < 48 * 60 -> "ayer"
            else -> "hace ${minutes / (24 * 60)} d"
        }
    }
}
