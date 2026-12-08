package dev.vivac.launcher.core

/** What one of the home pager's pages draws. */
sealed interface PageView {
    data object Pad : PageView
    data object Camp : PageView
    data object Screen : PageView
    data class Ladera(val page: Int) : PageView
}

/**
 * The home pager's pages, left to right: the computer's touchpad (while it answers), the camp, the computer's
 * screen (while its session is online), then the laderas and the empty one past the last. [shown] counts the camp,
 * the laderas and that empty one, as the camp always has. Maps the launcher's page to the pager's index and back.
 */
data class PagerPages(val pad: Boolean, val screen: Boolean, val shown: Int) {
    private val lead = if (pad) 1 else 0
    private val afterCamp = if (screen) 1 else 0
    val count: Int = shown + lead + afterCamp

    /** The pager index for the launcher's [page]; a page not shown falls on the camp, one past the end on the last. */
    fun indexOf(page: Int): Int = when {
        page == Launcher.SCREEN_PAGE -> if (screen) lead + 1 else lead
        page < 0 -> if (pad) 0 else lead
        page == 0 -> lead
        else -> (lead + afterCamp + page).coerceAtMost(count - 1)
    }

    fun pageAt(index: Int): Int = when (val v = viewAt(index)) {
        PageView.Pad -> -1
        PageView.Camp -> 0
        PageView.Screen -> Launcher.SCREEN_PAGE
        is PageView.Ladera -> v.page
    }

    fun viewAt(index: Int): PageView = when {
        index < lead -> PageView.Pad
        index == lead -> PageView.Camp
        screen && index == lead + 1 -> PageView.Screen
        else -> PageView.Ladera(index - lead - afterCamp)
    }
}
