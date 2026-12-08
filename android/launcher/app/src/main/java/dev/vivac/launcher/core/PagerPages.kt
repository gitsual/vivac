package dev.vivac.launcher.core

/** What one of the home pager's pages draws. */
sealed interface PageView {
    data object Pad : PageView
    data object Camp : PageView
    data object Screen : PageView
    data class Ladera(val page: Int) : PageView
}

/**
 * The home pager's pages, left to right: the computer's screen (while its session is online), the computer's
 * touchpad (while it answers), the camp, then the laderas and the empty one past the last. Whichever of the screen
 * and the pad shows sits directly left of the camp; nothing comes between the camp and the first ladera. [shown]
 * counts the camp, the laderas and that empty one, as the camp always has. Maps the launcher's page to the pager's
 * index and back.
 */
data class PagerPages(val pad: Boolean, val screen: Boolean, val shown: Int) {
    private val screenAt = if (screen) 0 else -1
    private val padAt = if (pad) (if (screen) 1 else 0) else -1
    private val camp = (if (screen) 1 else 0) + (if (pad) 1 else 0)
    val count: Int = shown + camp

    /** The pager index for the launcher's [page]; a page not shown falls on the camp, one past the end on the last. */
    fun indexOf(page: Int): Int = when {
        page == Launcher.SCREEN_PAGE -> if (screen) screenAt else camp
        page < 0 -> if (pad) padAt else camp
        else -> (camp + page).coerceAtMost(count - 1)
    }

    fun pageAt(index: Int): Int = when (val v = viewAt(index)) {
        PageView.Pad -> -1
        PageView.Camp -> 0
        PageView.Screen -> Launcher.SCREEN_PAGE
        is PageView.Ladera -> v.page
    }

    fun viewAt(index: Int): PageView = when {
        index == screenAt -> PageView.Screen
        index == padAt -> PageView.Pad
        index == camp -> PageView.Camp
        else -> PageView.Ladera(index - camp)
    }
}
