package dev.vivac.launcher.core

/** What one of the home pager's pages draws. */
sealed interface PageView {
    data object Pad : PageView
    data object Camp : PageView
    data object Screen : PageView
    data object Native : PageView
    data class Ladera(val page: Int) : PageView
}

/**
 * The home pager's pages, left to right: the computer's touchpad, its workspaces 11-20 (native), its screen, then the
 * camp, the laderas and the empty one past the last; each of the first three only while it is there. Nothing comes
 * between the camp and the first ladera. [shown] counts the camp, the laderas and that empty one, as the camp always
 * has. Maps the launcher's page to the pager's index and back.
 */
data class PagerPages(val pad: Boolean, val screen: Boolean, val shown: Int, val native: Boolean = false) {
    private val before = listOfNotNull(
        PageView.Pad.takeIf { pad },
        PageView.Native.takeIf { native },
        PageView.Screen.takeIf { screen },
    )
    private val camp = before.size
    val count: Int = shown + camp

    /** The pager index for the launcher's [page]; a page not shown falls on the camp, one past the end on the last. */
    fun indexOf(page: Int): Int = when {
        page == Launcher.SCREEN_PAGE -> before.indexOf(PageView.Screen).takeIf { it >= 0 } ?: camp
        page == Launcher.NATIVE_PAGE -> before.indexOf(PageView.Native).takeIf { it >= 0 } ?: camp
        page < 0 -> before.indexOf(PageView.Pad).takeIf { it >= 0 } ?: camp
        else -> (camp + page).coerceAtMost(count - 1)
    }

    fun pageAt(index: Int): Int = when (val v = viewAt(index)) {
        PageView.Pad -> -1
        PageView.Camp -> 0
        PageView.Screen -> Launcher.SCREEN_PAGE
        PageView.Native -> Launcher.NATIVE_PAGE
        is PageView.Ladera -> v.page
    }

    fun viewAt(index: Int): PageView = when {
        index < camp -> before[index]
        index == camp -> PageView.Camp
        else -> PageView.Ladera(index - camp)
    }
}
