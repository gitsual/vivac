package dev.vivac.launcher.core

import dev.vivac.launcher.petate.AppShortcut
import dev.vivac.launcher.widgets.WidgetOption

/** Port: where vivac keeps its layout between runs (SharedPreferences in production). */
interface Store {
    fun get(key: String): String?
    fun put(changes: Map<String, String>)
}

/** Port: everything vivac asks Android to do on your behalf. */
interface Actions {
    fun open(packageName: String)
    fun info(packageName: String)
    fun uninstall(packageName: String)
    fun shortcuts(packageName: String): List<AppShortcut>
    /** Every app's shortcuts, by package, for the Petate's search (empty unless vivac is the home app). */
    fun allShortcuts(): List<Pair<String, AppShortcut>>
    /** Android only shares app shortcuts with the default launcher. */
    fun canReadShortcuts(): Boolean
    fun openShortcut(packageName: String, id: String)
    /** Starts an app in another profile ([Profile.id]). */
    fun openInProfile(packageName: String, profile: Long)
    /** Pauses or resumes a work profile, locks or unlocks the private space (Android asks for the credential). */
    fun lockProfile(profile: Long, locked: Boolean)
    /** Tells Android which of [packageName]'s shortcuts vivac keeps on the home screen (all of them, each time). */
    fun pinShortcuts(packageName: String, ids: List<String>)
    fun showNotifications()
    fun notificationAccess()
    fun dotsAllowed(): Boolean
    fun systemSettings()
    /** One of Android's settings pages, or one of its small panels (internet, volume). */
    fun systemPage(page: SystemPage)
    /** Switches the torch; false when the phone will not (no flash, or the camera is in use). */
    fun torch(on: Boolean): Boolean
    /** Whether the torch is lit now, whoever lit it. */
    fun torchOn(): Boolean = false
    /** Whether Wi-Fi is on, or turning on. */
    fun wifiOn(): Boolean = false
    /** Whether Bluetooth is on, or turning on. */
    fun bluetoothOn(): Boolean = false
    /** Turns Wi-Fi on or off; false when Android will not let vivac (Shizuku not running or not allowed). */
    fun setWifi(on: Boolean): Boolean = false
    /** Turns Bluetooth on or off; false when Android will not let vivac (Shizuku not running or not allowed). */
    fun setBluetooth(on: Boolean): Boolean = false
    /** Whether the screen turns with the phone. */
    fun autoRotate(): Boolean
    /** Turns auto-rotation on or off; false when you have not let vivac change system settings. */
    fun setAutoRotate(on: Boolean): Boolean
    /** The screen's brightness, 0 (darkest) to 1, as the eye sees it. */
    fun brightness(): Float
    /** Sets the brightness (and turns automatic brightness off); false when you have not let vivac change system settings. */
    fun setBrightness(level: Float): Boolean
    /** Android's page for one app's notifications. */
    fun notificationSettings(packageName: String)
    fun securityUpdates()
    /** A short message on screen (a toast in production). */
    fun say(text: String)
    /** Puts [text] on the clipboard (Android shows its own confirmation). */
    fun copy(text: String)
    /** Turns the screen off through vivac's accessibility service; false when that service is not on. */
    fun lockScreen(): Boolean
    /** Android's accessibility page, where vivac's lock service is switched on. */
    fun accessibilitySettings()
    fun lockScreenReady(): Boolean
    /** Whether vivac's accessibility service is switched on. */
    fun accessibilityOn(): Boolean
    /** One of Android's global actions through the same accessibility service; false while it is off. */
    fun global(action: GlobalAction): Boolean
    /** Android's dialog to make vivac a device admin that can only turn the screen off. */
    fun askLockAdmin()
    /** Milliseconds [packageName] was on screen today; null without usage access. */
    fun usageToday(packageName: String): Long?
    /** Android's usage-access page, where you let vivac read how long apps were used. */
    fun askUsageAccess()
    /** When the next alarm rings (Android's next alarm clock), or null. */
    fun nextAlarm(): Long?
    /** Android's fingerprint-or-PIN dialog; [onOk] runs only when you pass it. */
    fun authenticate(reason: String, onOk: () -> Unit)
    /** Whether vivac is the phone's home app (Android's home role). */
    fun isHome(): Boolean
    /** Android's own dialog to make vivac the home app. */
    fun askToBeHome()
    /** Android's "save as" screen for a copy of the camp; the activity writes it when you choose the place. */
    fun backUp()
    /** Android's wallpaper picker. */
    fun pickWallpaper()
    /** Vivac's night as the lock screen's own wallpaper, or (off) the lock screen back on the home wallpaper. False when Android refuses. */
    fun setLockNight(on: Boolean): Boolean
    /** Icon packs installed on the phone. */
    fun iconPacks(): List<IconPackInfo>
    /** Android's file picker for a copy to restore. */
    fun pickBackup()
    /** Android's file picker for another launcher's backup (Nova, Lawnchair) to import. */
    fun pickImport()
    /** The web search app you use (or the browser), for [query]. */
    fun webSearch(query: String)
    /** The app store you use (any that answers market:// links), for [query]. */
    fun storeSearch(query: String)
}

/** Port: the phone's notifications, for vivac's own shade, and what you do with them. */
/** What a media app is playing now, from its media notification. */
data class NowPlaying(val title: String, val artist: String, val packageName: String, val playing: Boolean)

/** The buttons of what is playing. */
enum class Media { PREVIOUS, TOGGLE, NEXT }

interface Notices {
    /** What is on the phone now; empty while notification access is off. */
    val live: kotlinx.coroutines.flow.StateFlow<List<dev.vivac.launcher.avisos.Aviso>>
    /** Runs the notice's own action (opens the chat, the mail...). */
    fun open(key: String)
    fun dismiss(key: String)
    /** Presses one of the notice's own buttons, by its place in [dev.vivac.launcher.avisos.Aviso.actions]. */
    fun act(key: String, index: Int)
    /** Answers a notice that takes a written reply; false when it could not. */
    fun reply(key: String, text: String): Boolean
    /** Whether Do Not Disturb is on. */
    fun quiet(): Boolean
    /** Turns Do Not Disturb on (priority only) or off; false without notification access. */
    fun setQuiet(on: Boolean): Boolean
    /** The media app playing now (its media notification), or null. */
    val playing: kotlinx.coroutines.flow.StateFlow<NowPlaying?>
    fun media(command: Media)
}

/** What the accessibility service can do for a gesture, besides turning the screen off. */
enum class GlobalAction { RECENTS, QUICK_SETTINGS, POWER, SCREENSHOT }

/** Android's settings pages vivac's settings hub opens, with how the hub names them. */
enum class SystemPage(val title: String, val detail: String) {
    INTERNET("Internet", "Wi-Fi y datos móviles"),
    BLUETOOTH("Bluetooth", "Auriculares, reloj, coche"),
    PANTALLA("Pantalla", "Brillo, tema oscuro, tamaño del texto"),
    SONIDO("Sonido y vibración", "Volumen, no molestar, tonos"),
    BATERIA("Batería", "Uso y ahorro de batería"),
    NOTIFICACIONES("Notificaciones", "Qué apps te avisan y cómo"),
    APPS("Aplicaciones", "Permisos, apps por defecto"),
    ALMACENAMIENTO("Almacenamiento", "Qué ocupa espacio"),
    SEGURIDAD("Seguridad y privacidad", "Bloqueo, huella, permisos"),
    UBICACION("Ubicación", "Qué apps saben dónde estás"),
    SISTEMA("Idioma y región", "Idioma, formatos de fecha y números"),
    TELEFONO("Información del teléfono", "Modelo, versión, actualizaciones"),
    TODO("Todos los ajustes de Android", "La app de Ajustes, entera"),
    VOLUMEN("Volumen", "El panel de volumen de Android"),
    WIFI("Wi-Fi", "El panel de Wi-Fi de Android"),
    DATOS("Datos móviles", "La red móvil"),
    AVION("Modo avión", "Redes e internet"),
    ALARMAS("Alarmas", "Las alarmas del reloj"),
    AHORRO("Ahorro de batería", "Cuándo se activa"),
    PRIVACIDAD("Micrófono y cámara", "Los controles de privacidad"),
    ENVIAR("Enviar pantalla", "A una tele o un altavoz"),
    COMPARTIR("Compartir internet", "Punto de acceso y anclaje"),
    NFC("NFC", "El panel de NFC de Android"),
    TEMA("Tema oscuro", "Cuándo se oscurece el teléfono"),
    LUZ("Luz nocturna", "Menos azul por la noche"),
    PERMISO_AJUSTES("Cambiar ajustes del sistema", "El permiso que vivac necesita para girar la pantalla"),
    ;

    companion object {
        /** The hub's list, in order; the rest are pages the shade's switches open. */
        val hub: List<SystemPage> = listOf(INTERNET, BLUETOOTH, PANTALLA, SONIDO, BATERIA, NOTIFICACIONES, APPS, ALMACENAMIENTO, SEGURIDAD, UBICACION, SISTEMA, TELEFONO, TODO)
    }
}

/** Port: the app-widget host. Ids are Android's; [WidgetOption.key] names the provider. */
interface WidgetHost {
    fun options(): List<WidgetOption>
    fun allocate(): Int
    /** True when Android lets vivac place it without asking (a past "always allow"). */
    fun bindIfAllowed(id: Int, option: WidgetOption): Boolean
    /** Shows the system dialog; the answer comes back through [Launcher.onWidgetResult]. */
    fun requestBind(id: Int, option: WidgetOption)
    fun needsConfiguring(id: Int): Boolean
    /** Starts the widget's own setup screen; the answer comes back through [Launcher.onWidgetResult]. */
    fun requestConfigure(id: Int)
    fun delete(id: Int)
    fun exists(id: Int): Boolean
    fun label(id: Int): String
    /** The rows a widget fills at its own size, before you choose one. */
    fun defaultRows(id: Int): Int
}

/** A person from your contacts, as the Petate's search finds them. */
data class Contact(val id: Long, val name: String, val lookup: String)

/** An event from your calendars: when it starts (epoch millis) and its title. */
data class CalendarEvent(val id: Long, val title: String, val startMillis: Long)

/** Port: your contacts and calendars, read only when you allowed it (Android's own permissions). */
/** A photo, video or song on the phone, as MediaStore lists it. */
data class FoundFile(val id: Long, val name: String, val kind: Kind) {
    enum class Kind(val title: String) { FOTO("Foto"), VIDEO("Vídeo"), AUDIO("Música") }
}

interface Directory {
    fun canReadContacts(): Boolean
    fun canReadCalendar(): Boolean
    fun contacts(query: String): List<Contact>
    /** Events whose title matches, from now on. */
    fun events(query: String): List<CalendarEvent>
    fun openContact(contact: Contact)
    fun openEvent(event: CalendarEvent)
    /** Android's permission dialog, for contacts or for calendars. */
    fun askContacts()
    fun askCalendar()
    /** Photos, videos and music: Android's media permissions (documents are out of an app's reach). */
    fun canReadFiles(): Boolean
    /** The newest first, by name. */
    fun files(query: String): List<FoundFile>
    fun openFile(file: FoundFile)
    fun askFiles()
}

