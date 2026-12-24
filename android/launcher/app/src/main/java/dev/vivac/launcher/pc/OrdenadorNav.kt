package dev.vivac.launcher.pc

/** The screens pushed above the -3 page. [Home] is the page itself (the session list). */
sealed interface OrdenadorScreen {
    data object Home : OrdenadorScreen
    data class Session(val w: String) : OrdenadorScreen
    data object New : OrdenadorScreen
    /** The computer's other windows: desktop pills, window cards, move and close. */
    data object Others : OrdenadorScreen
    data class Hermes(val w: String) : OrdenadorScreen
    /** A browser window of the computer, in the viewer; nothing is pinned for it. */
    data class Web(val w: String) : OrdenadorScreen
    /** The computer's touchpad and keyboard, opened from the page instead of being a page of its own. */
    data object Touchpad : OrdenadorScreen
    /** A file of the computer ([name], fetched from [url]) shown on the phone, above whatever asked for it. */
    data class View(val name: String, val url: String) : OrdenadorScreen
    /** The games the computer publishes, to play on the phone. */
    data object Games : OrdenadorScreen
}

/**
 * Where the -3 page is: a pure stack, held by the launcher so Back can pop it before it leaves the page. Moving between
 * sessions (swiping the terminal) replaces the screen, so one Back always returns to the list.
 */
data class OrdenadorNav(val stack: List<OrdenadorScreen> = listOf(OrdenadorScreen.Home)) {
    val top: OrdenadorScreen get() = stack.last()
    val isHome: Boolean get() = stack.size == 1

    /** The window the computer should send text for: the open session's, none elsewhere. */
    val pinned: String? get() = when (val t = top) {
        is OrdenadorScreen.Session -> t.w
        is OrdenadorScreen.Hermes -> t.w
        else -> null
    }

    /** Opens window [w]; a Hermes session has its own screen. From another session it replaces it. */
    fun session(w: String, agent: String): OrdenadorNav {
        val screen = when (agent) {
            "hermes" -> OrdenadorScreen.Hermes(w)
            "web" -> OrdenadorScreen.Web(w)
            else -> OrdenadorScreen.Session(w)
        }
        return OrdenadorNav(stack.takeWhile { it === OrdenadorScreen.Home } + screen)
    }

    /** The new-session screen, from the list only. */
    fun newSession(): OrdenadorNav = if (isHome) OrdenadorNav(stack + OrdenadorScreen.New) else this

    /** The other-windows screen, from the list only. */
    fun others(): OrdenadorNav = if (isHome) OrdenadorNav(stack + OrdenadorScreen.Others) else this

    /** The touchpad, from the list only. */
    fun touchpad(): OrdenadorNav = if (isHome) OrdenadorNav(stack + OrdenadorScreen.Touchpad) else this

    /** A file to look at, above the screen it came from; another file takes the place of the one shown. */
    fun view(name: String, url: String): OrdenadorNav = OrdenadorNav(stack.filter { it !is OrdenadorScreen.View } + OrdenadorScreen.View(name, url))

    /** The games, from the list only. */
    fun games(): OrdenadorNav = if (isHome) OrdenadorNav(stack + OrdenadorScreen.Games) else this

    fun back(): OrdenadorNav = if (isHome) this else OrdenadorNav(stack.dropLast(1))

    fun reset(): OrdenadorNav = OrdenadorNav()
}
