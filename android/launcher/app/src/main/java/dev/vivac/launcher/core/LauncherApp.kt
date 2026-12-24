package dev.vivac.launcher.core

import kotlinx.coroutines.launch
import android.content.Context
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import dev.vivac.launcher.ajustes.SettingsActions
import dev.vivac.launcher.ajustes.SettingsScreen
import dev.vivac.launcher.ajustes.SettingsState
import dev.vivac.launcher.theme.LocalLabels
import dev.vivac.launcher.theme.LocalShowCounts
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import dev.vivac.launcher.campamento.DragBoard
import dev.vivac.launcher.campamento.Folder
import dev.vivac.launcher.campamento.FolderPickSheet
import dev.vivac.launcher.campamento.FolderSheet
import dev.vivac.launcher.campamento.CampamentoScreen
import dev.vivac.launcher.campamento.PhoneFacts
import dev.vivac.launcher.petate.AppMenuSheet
import dev.vivac.launcher.petate.PetateScreen
import dev.vivac.launcher.petate.RenameSheet
import dev.vivac.launcher.widgets.CampMenuSheet
import dev.vivac.launcher.widgets.Grip
import dev.vivac.launcher.widgets.PlacedWidget
import dev.vivac.launcher.widgets.WidgetPickerSheet

/** How placed widgets are drawn: their height and their live view (Android's AppWidgetHostView in production). */
interface WidgetViews {
    /** Drawn height for [rows] (0: the widget's own size). */
    fun heightDp(id: Int, rows: Int): Int
    /** The live view; a finger held on it goes to [grip]. */
    fun view(context: Context, id: Int, widthDp: Float, rows: Int, grip: Grip): View?
}

/** The whole launcher on screen, driven by [launcher]. */
@Composable
fun LauncherApp(
    launcher: Launcher,
    stamp: String,
    facts: PhoneFacts,
    actions: Actions,
    widgetViews: WidgetViews,
    /** Shared with the activity, which answers Android's swipe-home animation with a tile's place. */
    drag: DragBoard = remember { DragBoard() },
    /** The phone's connections, shown top right on the camp. */
    status: dev.vivac.launcher.campamento.PhoneStatus = dev.vivac.launcher.campamento.PhoneStatus(),
    /** The link to the computer, sought while vivac is on screen; its page shows left of the camp when it answers. */
    pc: dev.vivac.launcher.pc.PcLink? = null,
    /** One voice note for the computer, shared by its two pages (only one shows at a time). */
    voice: dev.vivac.launcher.pc.VoiceNote? = null,
    /** The microphone's permission; by default Android's, asked at runtime. */
    mic: dev.vivac.launcher.pc.MicPermission? = null,
    /** Installs the computer's newer build over vivac; absent, no update from the computer. */
    installer: dev.vivac.launcher.pc.ApkInstaller? = null,
    /** vivac's own versionCode, compared with the computer's build. */
    ownVersion: Long = 0,
    /** The computer's workspaces 11-20, drawn by whoever gives it; it shows between the touchpad and the camp while the computer answers. */
    native: (@Composable (Modifier) -> Unit)? = null,
    /** The composers' unsent text by window; the activity's outlives its recreation. */
    drafts: dev.vivac.launcher.pc.Drafts = remember { dev.vivac.launcher.pc.Drafts() },
    /** Android's choosers for media to attach; by default the real ones. */
    picker: dev.vivac.launcher.pc.MediaPicker? = null,
) {
    val micPort = mic ?: dev.vivac.launcher.pc.rememberMicPermission()
    val voicePort = voice?.let { remember(it, micPort) { dev.vivac.launcher.pc.VoicePort(it, micPort, actions::say) } }
    // Whether the computer has the phone as its extra screen: only what was last asked, since nothing reports it back.
    var screenAsked by remember { androidx.compose.runtime.mutableStateOf(false) }
    val setScreen: (Boolean) -> Unit = { on -> screenAsked = on; pc?.screen(on) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    if (pc != null) androidx.compose.runtime.LaunchedEffect(pc, lifecycle, launcher.pcLinkEnabled) {
        // Only while the link is switched on: switching it off cancels run(), which closes the socket.
        if (launcher.pcLinkEnabled) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { pc.run() }
    }
    val pcState = pc?.state?.collectAsState()?.value
    val pcOnline = pcState as? dev.vivac.launcher.pc.PcState.Online
    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
    val pcUpdate = if (pc != null && installer != null) remember(pc, installer, ownVersion) { dev.vivac.launcher.pc.PcUpdate(ownVersion, pc::fetchUpdateOnce, installer, actions::say, version = pc::fetchVersion, tried = launcher.updateTried, onTried = launcher::setUpdateTried, unmetered = pc::unmetered) } else null
    val updateFromPc: (() -> Unit)? = pcUpdate?.let { u -> { updateScope.launch { u.run() } } }
    // Always on: while the computer answers (cable, Wi-Fi or Tailscale), a newer build on it installs by itself.
    if (pcUpdate != null) androidx.compose.runtime.LaunchedEffect(pcUpdate, pcOnline != null) { if (pcOnline != null) pcUpdate.watch(PC_UPDATE_CHECK_MS) }
    androidx.compose.runtime.LaunchedEffect(pcOnline != null) { launcher.pcAvailable(pcOnline != null) }
    // The opt-in for Tailscale over mobile data changes where the link may look: look again now.
    if (pc != null) androidx.compose.runtime.LaunchedEffect(pc, launcher.tsOnCell) { pc.nudge() }
    // The computer's workspaces: asked for only while their page is in view and the computer answers.
    val started = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val appContext = androidx.compose.ui.platform.LocalContext.current
    // Media for an agent: picked with Android's choosers, copied to the cache, uploaded on a line of its own.
    val media = remember(appContext) { dev.vivac.launcher.pc.AndroidMedia(appContext.applicationContext).also { it.clear() } }
    val mediaPicker = picker ?: dev.vivac.launcher.pc.rememberMediaPicker(media::newShot, actions::say)
    val attachScope = androidx.compose.runtime.rememberCoroutineScope()
    val attachPort = pc?.let { link ->
        remember(link, mediaPicker, media) {
            dev.vivac.launcher.pc.AttachPort(mediaPicker, media::prepare, { file, pct -> link.upload(file.ext, file.file.length(), { file.file.inputStream() }, pct) }, attachScope)
        }
    }
    val lastSeenStore = remember(appContext) { dev.vivac.launcher.pc.LastSeenStore(appContext.getSharedPreferences("vivac.pc", android.content.Context.MODE_PRIVATE)) }
    var lastSeen by remember(lastSeenStore) { androidx.compose.runtime.mutableStateOf(lastSeenStore.read()) }
    val nativeSession = remember(pc) { pc?.let { link -> dev.vivac.launcher.pc.NativeSession(sendVoice = link::voiceTo, sure = { line, lost -> link.send(line, lost) }, send = { link.send(it) }) } }
    if (pc != null && nativeSession != null) {
        androidx.compose.runtime.LaunchedEffect(nativeSession) { pc.nativeLines.collect { nativeSession.hear(it) } }
        // Follows each connection, not only online/offline: a fast reconnect must subscribe again.
        androidx.compose.runtime.LaunchedEffect(nativeSession) { nativeSession.follow(pc) }
        val nativeInView = started && launcher.page == Launcher.NATIVE_PAGE && launcher.screen == Screen.CAMPAMENTO
        androidx.compose.runtime.LaunchedEffect(nativeSession, nativeInView) { nativeSession.setVisible(nativeInView) }
        // The sessions are kept (titles only) as they change and as the computer goes away, to show greyed while it is.
        androidx.compose.runtime.LaunchedEffect(nativeSession, lastSeenStore) {
            nativeSession.model.collect { m -> if (!m.fallback && lastSeenStore.save(m.sessions)) lastSeen = lastSeenStore.read() }
        }
        androidx.compose.runtime.LaunchedEffect(nativeSession, pcOnline != null) {
            if (pcOnline == null && lastSeenStore.save(nativeSession.model.value.sessions, force = true)) lastSeen = lastSeenStore.read()
        }
        // A note aimed at a window (the session screen's mic) goes through the session, which refuses it without `caps.send`.
        androidx.compose.runtime.LaunchedEffect(nativeSession, voice) { voice?.sendTo = nativeSession::voice }
    }
    // The screens pushed above page -3 (a session, the new-session form): held here so Back pops them before the page.
    val gameStart = remember(appContext) { dev.vivac.launcher.pc.GameStart(appContext.applicationContext) }
    val viewFiles = remember(appContext) { dev.vivac.launcher.pc.ViewFiles(appContext.applicationContext) }
    var ordenador by remember { androidx.compose.runtime.mutableStateOf(dev.vivac.launcher.pc.OrdenadorNav()) }
    androidx.compose.runtime.LaunchedEffect(launcher.page) { if (launcher.page != Launcher.NATIVE_PAGE) ordenador = ordenador.reset() }
    if (nativeSession != null) androidx.compose.runtime.LaunchedEffect(nativeSession, ordenador.pinned) { nativeSession.pin(ordenador.pinned) }
    // On the computer's pages a newer build is offered right there, and looked for each time one comes into view.
    val withUpdate: @Composable (Modifier, @Composable (Modifier) -> Unit) -> Unit = { m, page ->
        androidx.compose.foundation.layout.Column(m, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            if (pcUpdate != null && updateFromPc != null) dev.vivac.launcher.pc.UpdateBanner(pcUpdate, updateFromPc)
            page(Modifier.weight(1f))
        }
    }
    val pcPageInView = started && launcher.screen == Screen.CAMPAMENTO && (launcher.page == Launcher.NATIVE_PAGE || launcher.page == Launcher.PUESTO_PAGE)
    if (pcUpdate != null) androidx.compose.runtime.LaunchedEffect(pcUpdate, pcPageInView, pcOnline != null) { if (pcPageInView && pcOnline != null) pcUpdate.check() }
    val nativePage: (@Composable (Modifier) -> Unit)? = native ?: if (pc != null && nativeSession != null) ({ outer -> withUpdate(outer) { m ->
        val model by nativeSession.model.collectAsState()
        dev.vivac.launcher.pc.NativePage(
            model,
            views = PagerPages(pad = false, shown = 1, native = true).views,
            showPage = launcher::showPage,
            onSwap = nativeSession::swap,
            onOpen = { ordenador = ordenador.session(it.w, it.agent) },
            onFocus = { pc.send(dev.vivac.launcher.pc.Pad.focus(it)) },
            onNewSession = { ordenador = ordenador.newSession() },
            onOthers = { ordenador = ordenador.others() },
            onMove = { s, desk -> nativeSession.sendTo(s.w, desk) },
            onClose = { nativeSession.close(it.w) },
            onTouchpad = if (pcOnline != null) ({ ordenador = ordenador.touchpad() }) else null,
            onGames = if (model.caps?.games == true) ({ ordenador = ordenador.games() }) else null,
            modifier = m,
            route = pcOnline?.route?.label,
            screenOn = screenAsked,
            setScreen = setScreen,
            setLink = launcher::setPcLinkEnabled,
            online = pcOnline != null,
            link = launcher.pcLinkEnabled,
            lastSeen = lastSeen,
        )
    } }) else null
    // The computer's saved sessions and power words: asked each time the puesto comes into view with the computer there.
    val hostModel = nativeSession?.model?.collectAsState()?.value
    val puestoInView = started && launcher.page == Launcher.PUESTO_PAGE && launcher.screen == Screen.CAMPAMENTO
    if (nativeSession != null) androidx.compose.runtime.LaunchedEffect(nativeSession, puestoInView, pcOnline != null) {
        // Again every few seconds until it answers: the session may hear of the connection a moment after this runs.
        while (puestoInView && pcOnline != null && nativeSession.model.value.host == null) {
            nativeSession.requestHost()
            kotlinx.coroutines.delay(3_000)
        }
    }
    // The puesto, right of the workspaces: how the phone reaches the computer, there whenever vivac has a computer link.
    val puestoPage: (@Composable (Modifier) -> Unit)? = pc?.let { link -> { outer -> withUpdate(outer) { m ->
        val net by link.network.collectAsState(initial = dev.vivac.launcher.pc.NetSnapshot())
        // The pairing changes only when the computer pushes it over the cable; read again as the state moves.
        val pairing = remember(pcState) { link.pairing() }
        dev.vivac.launcher.pc.PuestoPage(
            dev.vivac.launcher.pc.PuestoModel.of(net, status.tailscale, pairing, launcher.pcLinkEnabled, launcher.tsOnCell, pcState),
            link = launcher.pcLinkEnabled,
            setLink = launcher::setPcLinkEnabled,
            tsOnCell = launcher.tsOnCell,
            setTsOnCell = launcher::setTsOnCell,
            modifier = m,
            host = hostModel?.host,
            onSave = { nativeSession?.saveSnap() },
            onLoad = { nativeSession?.loadSnap(it) },
            onPower = { nativeSession?.power(it) },
        )
    } } }
    BackHandler(enabled = launcher.canGoBack) { launcher.back() }
    // The phone's notices, for the shade and for vivac's chats widgets.
    val noNoticesHere = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<dev.vivac.launcher.avisos.Aviso>()) }
    val allAvisos by (launcher.notices?.live ?: noNoticesHere).collectAsState()
    // Every app with notices, the system's own included (named as Android names them).
    val noticeApps = allAvisos.filter { !it.ongoing && !it.summary }.sortedByDescending { it.postedAt }.distinctBy { it.packageName }
        .map { a -> launcher.apps.find { it.packageName == a.packageName } ?: dev.vivac.launcher.apps.InstalledApp(a.appLabel.ifBlank { "Sistema" }, a.packageName, isSystem = true) }
    // Notification access is granted in Android's settings: read it again each time vivac comes back to the front.
    // A count, not the lifecycle state: no frame is drawn while vivac is away, so the state would come back unchanged.
    var resumes by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resumes++ }
    val dotsAllowed = remember(resumes) { actions.dotsAllowed() }
    // On the camp the status bar hides, so a pull from the top edge reaches vivac (and opens its shade); a swipe
    // there brings Android's bar back for a moment. Everywhere else the bar shows as usual.
    val view = androidx.compose.ui.platform.LocalView.current
    val hideBar = launcher.hidesStatusBar
    androidx.compose.runtime.LaunchedEffect(hideBar) {
        val window = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val status = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        if (hideBar) bars.hide(status) else bars.show(status)
    }
    // Android draws the wallpaper behind a window that asks for it; vivac's camp then lets it show through.
    val window = (androidx.compose.ui.platform.LocalContext.current as? android.app.Activity)?.window
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.roundToPx() }
    androidx.compose.runtime.LaunchedEffect(launcher.showWallpaper, launcher.blurWallpaper) {
        if (launcher.showWallpaper) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            // Blurs what lies behind the window, the wallpaper; a no-op where Android has cross-window blur off.
            window?.setBackgroundBlurRadius(if (launcher.blurWallpaper) blurPx else 0)
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window?.setBackgroundDrawableResource(dev.vivac.launcher.R.color.noche_900)
        }
    }
    val claim = androidx.compose.runtime.remember { dev.vivac.launcher.campamento.TwoFingerState() }
    val campScreen: @Composable (dev.vivac.launcher.campamento.TwoFingerState) -> Unit = { claimed ->
        CampamentoScreen(
            stamp = stamp,
            facts = facts,
            apps = launcher.visibleApps(),
            home = launcher.home,
            onOpenApp = launcher::openApp,
            onAppMenu = launcher::openMenu,
            onOpenPetate = launcher::openPetate,
            onOpenSettings = launcher::openSystem,
            onOpenAbout = actions::securityUpdates,
            onShowNotifications = actions::showNotifications,
            board = launcher.board,
            page = launcher.page,
            onPage = launcher::showPage,
            widgetHeightDp = widgetViews::heightDp,
            widgetView = widgetViews::view,
            onEditWidget = launcher::editWidget,
            editing = launcher.editing,
            widgetRows = launcher::widgetRows,
            onResizeWidget = launcher::resizeWidget,
            onStopEditing = launcher::stopEditing,
            onDrop = launcher::drop,
            onCampMenu = launcher::openCampMenu,
            drag = drag,
            onWidgetDrop = launcher::dropWidget,
            widgetLabel = { id -> launcher.placedWidgets().firstOrNull { it.id == id }?.label ?: "widget" },
            onShortcut = { launcher.openPinned(it.packageName, it.id) },
            onShortcutMenu = { launcher.openShortcutMenu(it.packageName, it.id, it.label) },
            locked = launcher.locked,
            onDoubleTap = launcher::onDoubleTap,
            wallpaper = launcher.showWallpaper,
            veil = launcher.veil.alpha,
            onTwoFinger = launcher::onTwoFinger,
            stackOf = launcher::stackOf,
            // With the Ordenador page the touchpad opens from it; a page of its own only when that page is not there.
            pad = pcOnline?.takeIf { nativePage == null }?.let { online -> { m -> dev.vivac.launcher.pc.PadScreen(online, { line -> pc?.send(line) }, { launcher.showPage(0) }, m, voicePort, screenAsked, setScreen, launcher::setPcLinkEnabled) } },
            native = nativePage,
            puesto = puestoPage,
            onStack = launcher::stackOn,
            onUnstack = launcher::unstack,
            onRemoveWidget = launcher::removeWidget,
            twoFingerState = claimed,
            onOpenFolder = launcher::openFolder,
            onSwipeUp = launcher::onSwipeUp,
            onSwipeDown = launcher::onSwipeDown,
            onMoveItem = launcher::moveItem,
            onAddApps = launcher::openAdder,
            tintWidgets = launcher.tintWidgets,
            onOpenAvisos = launcher::openAvisos,
            status = status,
            noticeApps = noticeApps,
            vivacWidget = { id, _ ->
                when (val w = launcher.vivacWidget(id)) {
                    is dev.vivac.launcher.campamento.VivacWidget.Chats -> dev.vivac.launcher.widgets.ChatsWidget(
                        app = launcher.apps.find { it.packageName == w.packageName },
                        packageName = w.packageName,
                        avisos = allAvisos,
                        now = System.currentTimeMillis(),
                        onOpen = launcher::openAviso,
                        onOpenApp = { launcher.openApp(w.packageName) },
                    )
                    is dev.vivac.launcher.campamento.VivacWidget.Atajos -> {
                        val shortcuts = remember(w.packageName) { launcher.shortcutsOf(w.packageName) }
                        dev.vivac.launcher.widgets.AtajosWidget(
                            app = launcher.apps.find { it.packageName == w.packageName },
                            shortcuts = shortcuts,
                            onShortcut = { s -> launcher.openPinned(w.packageName, s) },
                            onOpenApp = { launcher.openApp(w.packageName) },
                        )
                    }
                    dev.vivac.launcher.campamento.VivacWidget.Glance -> {
                        val glance = remember(stamp, launcher.searchCalendar) { launcher.glance() }
                        val playing by (launcher.notices?.playing ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
                        dev.vivac.launcher.widgets.GlanceWidget(
                            glance = glance,
                            playing = playing,
                            playingApp = playing?.let { p -> launcher.apps.find { it.packageName == p.packageName } },
                            onAlarm = { launcher.openSystemPage(SystemPage.ALARMAS) },
                            onEvent = launcher::openEvent,
                            onPlaying = { playing?.let { launcher.openApp(it.packageName) } },
                            onMedia = { c -> launcher.notices?.media(c) },
                        )
                    }
                    null -> Unit
                }
            },
        )
    }
    val camp: @Composable () -> Unit = {
        androidx.compose.runtime.CompositionLocalProvider(
            dev.vivac.launcher.campamento.LocalFlicks provides dev.vivac.launcher.campamento.Flicks(launcher.flickApps, launcher::onFlick, claim),
        ) { campScreen(claim) }
    }
    CompositionLocalProvider(
        LocalLabels provides launcher.labels,
        LocalShowCounts provides launcher.showCounts,
        dev.vivac.launcher.apps.LocalIconChoice provides dev.vivac.launcher.apps.IconChoice(launcher.iconStyle, launcher.iconPack),
        dev.vivac.launcher.apps.LocalIconOverrides provides launcher.iconFor,
    ) {
    val soft by androidx.compose.animation.core.animateDpAsState(if (launcher.blurSheets && launcher.sheetOpen) 14.dp else 0.dp, label = "soft")
    AnimatedContent(launcher.screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen", modifier = Modifier.blur(soft)) { current ->
        when (current) {
            Screen.CAMPAMENTO -> Box {
                camp()
                if (launcher.page == Launcher.NATIVE_PAGE && nativeSession != null) {
                    val model by nativeSession.model.collectAsState()
                    dev.vivac.launcher.pc.ViewOpener(model, { pc?.send(it) }, viewFiles::open) { name, url -> ordenador = ordenador.view(name, url) }
                    dev.vivac.launcher.pc.OrdenadorLayer(ordenador, onBack = { ordenador = ordenador.back() }) { screen ->
                        when (screen) {
                            is dev.vivac.launcher.pc.OrdenadorScreen.Session -> dev.vivac.launcher.pc.PcSessionScreen(
                                model, screen.w, nativeSession, pcOnline != null,
                                onSelect = { ordenador = ordenador.session(it.w, it.agent) },
                                onBack = { ordenador = ordenador.back() },
                                voice = voicePort,
                                draft = drafts.of(screen.w),
                                attach = attachPort,
                                onCopy = actions::copy,
                                top = { dev.vivac.launcher.campamento.StatusLine(stamp.substringAfter(" · ", stamp), noticeApps, launcher::openAvisos, status, facts.batteryPercent, facts.charging) },
                            )
                            is dev.vivac.launcher.pc.OrdenadorScreen.Others -> dev.vivac.launcher.pc.OtherWindowsScreen(
                                model, pcOnline != null,
                                onFocus = { pc?.send(dev.vivac.launcher.pc.Pad.focus(it)) },
                                onClose = { pc?.send(dev.vivac.launcher.pc.Pad.close(it)) },
                                onMove = { addr, ws -> pc?.send(dev.vivac.launcher.pc.Pad.move(addr, ws)) },
                                onSwap = nativeSession::swap,
                                onBack = { ordenador = ordenador.back() },
                            )
                            is dev.vivac.launcher.pc.OrdenadorScreen.Touchpad -> pcOnline?.let { online ->
                                dev.vivac.launcher.pc.PadScreen(online, { line -> pc?.send(line) }, { ordenador = ordenador.back() }, Modifier, voicePort, screenAsked, setScreen, launcher::setPcLinkEnabled, leave = "Volver")
                            } ?: androidx.compose.runtime.LaunchedEffect(Unit) { ordenador = ordenador.back() }
                            is dev.vivac.launcher.pc.OrdenadorScreen.Web -> dev.vivac.launcher.pc.BrowserScreen(
                                model.sessions.firstOrNull { it.w == screen.w }?.title ?: "Navegador",
                                dev.vivac.launcher.pc.BrowserLink.url(model.caps?.webat, pc?.pairing()?.token),
                            ) { ordenador = ordenador.back() }
                            is dev.vivac.launcher.pc.OrdenadorScreen.Games -> dev.vivac.launcher.pc.GamesScreen(model, pcOnline != null, { pc?.send(it) }, gameStart::start) { ordenador = ordenador.back() }
                            is dev.vivac.launcher.pc.OrdenadorScreen.View -> dev.vivac.launcher.pc.ViewerScreen(screen.name, screen.url) { ordenador = ordenador.back() }
                            is dev.vivac.launcher.pc.OrdenadorScreen.Hermes -> dev.vivac.launcher.pc.HermesScreen(model, screen.w, nativeSession, pcOnline != null, voicePort, draft = drafts.of(screen.w), onCopy = actions::copy) { ordenador = ordenador.back() }
                            else -> dev.vivac.launcher.pc.NewSessionScreen(model, nativeSession, pcOnline != null) { ordenador = ordenador.back() }
                        }
                    }
                }
            }
            Screen.AJUSTES -> SettingsScreen(
                SettingsState(
                    locked = launcher.locked, wallpaper = launcher.showWallpaper, labels = launcher.labels, tintWidgets = launcher.tintWidgets, columns = launcher.columns,
                    dotsAllowed = dotsAllowed, counts = launcher.showCounts, swipeUp = launcher.swipeUp, swipeDown = launcher.swipeDown,
                    doubleTapLock = launcher.doubleTapLock, ownShade = launcher.ownShade, pcLink = launcher.pcLinkEnabled, tsOnCell = launcher.tsOnCell, pcDenied = pcState == dev.vivac.launcher.pc.PcState.Denied, pcOnline = (pcOnline != null || !launcher.pcLinkEnabled) && updateFromPc != null, updating = pcUpdate?.busy == true, isHome = actions.isHome(),
                    iconStyle = launcher.iconStyle, iconPack = launcher.iconPack, packs = actions.iconPacks(),
                    contacts = launcher.searchContacts, calendar = launcher.searchCalendar, files = launcher.searchFiles, protectHidden = launcher.protectHidden, veil = launcher.veil, blurSheets = launcher.blurSheets, blurWallpaper = launcher.blurWallpaper, twoFinger = launcher.twoFinger, camps = launcher.camps, currentCamp = launcher.currentCamp,
                    apps = launcher.visibleApps(), swipeUpApp = launcher.swipeUpApp, swipeDownApp = launcher.swipeDownApp,
                ),
                SettingsActions(
                    toggleLock = launcher::toggleLock, toggleWallpaper = launcher::toggleWallpaper, changeWallpaper = launcher::changeWallpaper,
                    paintLock = launcher::paintLockScreen, restoreLock = launcher::restoreLockScreen, toggleProtectHidden = launcher::toggleProtectHidden, toggleFiles = launcher::toggleFiles, chooseVeil = launcher::chooseVeil, useLockAdmin = launcher::useLockAdmin, toggleBlurSheets = launcher::toggleBlurSheets, toggleBlurWallpaper = launcher::toggleBlurWallpaper, saveCamp = launcher::saveCamp, importLayout = launcher::askImport, chooseTwoFinger = launcher::chooseTwoFinger, switchCamp = launcher::switchCamp, deleteCamp = launcher::deleteCamp,
                    toggleLabels = launcher::toggleLabels, toggleTintWidgets = launcher::toggleTintWidgets, setColumns = launcher::chooseColumns, allowDots = launcher::allowDots,
                    toggleCounts = launcher::toggleCounts, setSwipeUp = launcher::chooseSwipeUp, setSwipeDown = launcher::chooseSwipeDown,
                    toggleDoubleTap = launcher::toggleDoubleTapLock, toggleOwnShade = launcher::toggleOwnShade, togglePcLink = { launcher.setPcLinkEnabled(!launcher.pcLinkEnabled) }, toggleTsOnCell = { launcher.setTsOnCell(!launcher.tsOnCell) }, updateFromPc = { updateFromPc?.invoke() }, backUp = launcher::backUp, restore = launcher::askRestore,
                    becomeHome = launcher::becomeHome, close = { launcher.back() },
                    chooseIcons = launcher::chooseIcons, chooseIconPack = launcher::chooseIconPack,
                    toggleContacts = launcher::toggleContacts, toggleCalendar = launcher::toggleCalendar,
                ),
            )
            Screen.AVISOS -> {
                dev.vivac.launcher.avisos.AvisosScreen(
                    avisos = allAvisos,
                    apps = launcher.apps,
                    now = System.currentTimeMillis(),
                    quick = launcher.quick,
                    isOn = launcher::isOn,
                    isDim = launcher::isDim,
                    editing = launcher.editingQuick,
                    hidden = launcher.hiddenNotices,
                    folded = launcher.fixedFolded,
                    brightness = launcher.brightness,
                    hour = stamp.substringAfter(" · ", stamp),
                    status = status,
                    battery = facts.batteryPercent,
                    charging = facts.charging,
                    act = dev.vivac.launcher.avisos.AvisosActions(
                        open = launcher::openAviso, dismiss = launcher::dismissAviso, act = launcher::actAviso,
                        reply = launcher::replyAviso, run = launcher::runQuick, more = launcher::moreQuick, edit = launcher::toggleQuickEditing,
                        add = launcher::addQuick, remove = launcher::removeQuick, move = launcher::moveQuick, pickApps = launcher::openQuickApps, brightness = launcher::changeBrightness,
                        dismissApp = launcher::dismissApp, noticeSettings = launcher::noticeSettings, close = { launcher.back() },
                        hide = launcher::hideNotice, showHidden = launcher::showHiddenNotices, fold = launcher::toggleFixedFolded,
                    ),
                )
            }
            Screen.AIRPODS -> {
                // While a search is under way the reading is redrawn every second, so a signal gone silent shows as such.
                val searching = launcher.airPodsSearch != null
                val tick by androidx.compose.runtime.produceState(0, searching) { while (searching) { kotlinx.coroutines.delay(1_000); value++ } }
                dev.vivac.launcher.airpods.AirPodsScreen(
                state = launcher.airPods,
                act = dev.vivac.launcher.airpods.AirPodsActions(
                    mode = launcher::pickListeningMode, set = launcher::setAirPods, rename = launcher::renameAirPods,
                    retry = launcher::reachAirPods, close = { launcher.back() },
                    seek = launcher::seekAirPods, stopSeeking = launcher::stopSeekingAirPods, showPlace = launcher::showAirPodsPlace, ring = launcher::ringAirPods, quiet = launcher::quietAirPods, locate = launcher::locateAirPod, stopLocating = launcher::stopLocatingAirPod,
                ),
                remembered = launcher.airPodsRemembered,
                now = tick.let { launcher.now() },
                find = dev.vivac.launcher.airpods.Finding(launcher.canSeekAirPods, launcher.airPodsSearch, launcher.airPodsPlace, launcher.airPodsRinging, launcher.airPodsLocating),
            )
            }
            Screen.SISTEMA -> dev.vivac.launcher.ajustes.SystemScreen(
                facts = "BATERÍA ${facts.batteryPercent} %${if (facts.charging) " · CARGANDO" else ""} · LIBRE ${facts.freeGb} DE ${facts.totalGb} GB",
                onPage = launcher::openSystemPage,
                onVivac = launcher::openSettings,
                onClose = { launcher.back() },
            )
            Screen.PETATE -> Box {
                // An app lifted out of the petate is carried over the camp: the camp comes up underneath and the
                // petate goes see-through, staying in place so the finger keeps its hold on the tile.
                val lifted = drag.held?.from == Zone.Petate
                if (lifted) camp()
                PetateScreen(
                    apps = launcher.apps,
                    hidden = launcher.home.hidden.toSet(),
                    focusSearch = launcher.focusSearch,
                    onOpenApp = launcher::openFromPetate,
                    onAppMenu = launcher::openMenu,
                    drag = drag,
                    onDrop = { h, spot -> launcher.drop(h.app.packageName, h.from, spot.zone, spot.index) },
                    onLand = { launcher.back() },
                    onCopy = actions::copy,
                    onWebSearch = actions::webSearch,
                    onStoreSearch = actions::storeSearch,
                    shortcuts = launcher.petateShortcuts,
                    onOpenShortcut = launcher::openShortcutFromPetate,
                    onOpenSettingsPage = launcher::openSettingsPage,
                    askToSeeHidden = launcher::seeHidden,
                    searches = launcher.searches, onSearched = launcher::recordSearch, onClearSearches = launcher::clearSearches,
                    profiles = launcher.profiles,
                    columns = launcher.columns,
                    hour = stamp.substringAfter(" · ", stamp),
                    status = status,
                    battery = facts.batteryPercent,
                    charging = facts.charging,
                    findContacts = launcher::findContacts,
                    findEvents = launcher::findEvents,
                    onOpenContact = launcher::openContact,
                    onOpenEvent = launcher::openEvent,
                    findFiles = launcher::findFiles,
                    onOpenFile = launcher::openFile,
                    onOpenInProfile = launcher::openInProfile,
                    onLockProfile = launcher::lockProfile,
                    modifier = Modifier.graphicsLayer { alpha = if (lifted) 0f else 1f },
                )
            }
        }
    }
    }
    if (launcher.campMenu) {
        CampMenuSheet(
            placed = launcher.placedWidgets().map { PlacedWidget(it.id, it.label) },
            dotsAllowed = dotsAllowed,
            onAdd = launcher::showPicker,
            onRemove = launcher::removeWidget,
            onAllowDots = launcher::allowDots,
            locked = launcher.locked,
            onToggleLock = launcher::toggleLock,
            doubleTapLock = launcher.doubleTapLock,
            onToggleDoubleTap = launcher::toggleDoubleTapLock,
            isHome = actions.isHome(),
            onBecomeHome = launcher::becomeHome,
            onBackUp = launcher::backUp,
            onSettings = launcher::openSettings,
            onRestore = launcher::askRestore,
            showWallpaper = launcher.showWallpaper,
            onToggleWallpaper = launcher::toggleWallpaper,
            onChangeWallpaper = launcher::changeWallpaper,
            onDismiss = launcher::dismissCampMenu,
        )
    }
    launcher.picker?.let { options ->
        WidgetPickerSheet(options, onPick = launcher::addWidget, onDismiss = launcher::dismissPicker)
    }
    launcher.addingTo?.let { at ->
        dev.vivac.launcher.campamento.PickAppsSheet(
            heading = "AÑADIR A LA LADERA $at",
            title = "Toca las apps que quieres aquí",
            apps = launcher.visibleApps(),
            chosen = launcher.board.onPage(at).filterIsInstance<dev.vivac.launcher.campamento.Shelved>().map { it.packageName }.toSet(),
            chosenLabel = "en esta ladera",
            onToggle = launcher::toggleOnLadera,
            onDismiss = launcher::closeAdder,
        )
    }
    if (launcher.pickingQuickApps) {
        dev.vivac.launcher.campamento.PickAppsSheet(
            heading = "ATAJOS DE LA CORTINA",
            title = "Toca las apps que quieres como atajo",
            apps = launcher.visibleApps(),
            chosen = launcher.quick.filterIsInstance<dev.vivac.launcher.avisos.Quick.App>().map { it.packageName }.toSet(),
            chosenLabel = "en la cortina",
            onToggle = launcher::toggleQuickApp,
            onDismiss = launcher::closeQuickApps,
        )
    }
    launcher.folderPicker?.let { app ->
        FolderPickSheet(
            app = app,
            folders = launcher.board.items.filterIsInstance<Folder>(),
            onPick = { launcher.putInFolder(app.packageName, it) },
            onNew = { launcher.newFolder(app.packageName) },
            onDismiss = launcher::cancelFolderPicker,
        )
    }
    launcher.openFolder?.let { id ->
        val folder = launcher.board.folder(id) ?: return@let
        FolderSheet(
            folder = folder,
            apps = folder.apps.mapNotNull { pkg -> launcher.visibleApps().find { it.packageName == pkg } },
            onOpenApp = { launcher.closeFolder(); launcher.openApp(it) },
            onTakeOut = { launcher.takeOutOfFolder(id, it) },
            onRename = { launcher.renameFolder(id, it) },
            onDismiss = launcher::closeFolder,
        )
    }
    launcher.iconPicker?.let { app ->
        dev.vivac.launcher.apps.IconPickerSheet(
            app = app,
            current = launcher.iconFor[app.packageName],
            packs = actions.iconPacks(),
            onPick = { launcher.setIcon(app.packageName, it) },
            onDismiss = launcher::cancelIconPicker,
        )
    }
    launcher.flicking?.let { ask ->
        dev.vivac.launcher.petate.FlickSheet(
            ask = ask,
            apps = launcher.visibleApps().filter { it.packageName != ask.app.packageName },
            onChoose = { launcher.chooseFlick(ask.app.packageName, it) },
            onDismiss = launcher::cancelFlick,
        )
    }
    launcher.pausing?.let { ask ->
        dev.vivac.launcher.campamento.PauseSheet(ask, onOpen = launcher::confirmPause, onAskUsage = launcher::askUsageAccess, onDismiss = launcher::cancelPause)
    }
    launcher.categorizing?.let { app ->
        dev.vivac.launcher.petate.CategorySheet(
            app = app.label,
            current = app.category,
            known = dev.vivac.launcher.petate.Pack.categories(launcher.apps),
            onChoose = { launcher.chooseCategory(app.packageName, it) },
            onDismiss = launcher::cancelCategory,
        )
    }
    launcher.renaming?.let { app ->
        RenameSheet(
            current = app.label,
            original = launcher.originalLabel(app.packageName) ?: app.label,
            onSave = { launcher.rename(app.packageName, it) },
            onDismiss = launcher::cancelRename,
        )
    }
    launcher.menu?.let { m ->
        AppMenuSheet(
            app = m.app,
            entries = m.entries,
            canReadShortcuts = m.canReadShortcuts,
            onDismiss = launcher::dismissMenu,
            onPick = launcher::pick,
            widgets = m.widgets,
            onAddWidget = launcher::addWidgetFromMenu,
        )
    }
}

/** How often vivac asks the computer, while it answers, whether it holds a newer build: half an hour; a (re)connect asks at once. */
internal const val PC_UPDATE_CHECK_MS = 30 * 60_000L
