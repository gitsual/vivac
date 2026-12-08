package dev.vivac.launcher.apps

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.petate.AppShortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.util.ReflectionHelpers
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class AdaptersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
    private val me = Process.myUserHandle()

    private fun nextIntent(): Intent? = shadowOf(app).nextStartedActivity

    @Test
    fun `installed apps come from LauncherApps, once per package, without vivac itself`() {
        launcherApps.addActivity(me, Robo.activity(app, "Termux", "com.termux"))
        launcherApps.addActivity(me, Robo.activity(app, "Termux", "com.termux"))
        launcherApps.addActivity(me, Robo.activity(app, "Organic Maps", "app.organicmaps", category = ApplicationInfo.CATEGORY_MAPS))
        launcherApps.addActivity(me, Robo.activity(app, "Ajustes", "com.android.settings", system = true))
        launcherApps.addActivity(me, Robo.activity(app, "vivac", app.packageName))
        // The shadow does not promise an order, and the Petate sorts on its own: compare as a set, sizes too.
        val installed = AndroidAppSource(app).installed()
        assertEquals(3, installed.size)
        assertEquals(
            setOf(InstalledApp("Termux", "com.termux", false), InstalledApp("Ajustes", "com.android.settings", true), InstalledApp("Organic Maps", "app.organicmaps", false, "Mapas")),
            installed.toSet(),
        )
    }

    @Test
    fun `watching reports added and removed packages until unwatched`() {
        val source = AndroidAppSource(app)
        val seen = mutableListOf<String>()
        val callback = source.watch { seen += it }
        launcherApps.notifyPackageAdded("a.b")
        launcherApps.notifyPackageRemoved("c.d")
        shadowOf(Looper.getMainLooper()).idle()
        callback.onPackageChanged("e.f", me)
        callback.onPackagesAvailable(arrayOf("g.h"), me, false)
        callback.onPackagesUnavailable(arrayOf("i.j"), me, false)
        source.unwatch(callback)
        launcherApps.notifyPackageAdded("late")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("a.b", "c.d", "e.f", "g.h", "i.j"), seen)
    }

    @Test
    fun `shortcuts are read only as the default home and started through LauncherApps`() {
        val actions = AppActions(app)
        launcherApps.setHasShortcutHostPermission(false)
        assertFalse(actions.canReadShortcuts())
        assertEquals(emptyList<AppShortcut>(), actions.shortcuts("com.termux"))
        assertEquals(emptyList<Pair<String, AppShortcut>>(), actions.allShortcuts())
        launcherApps.setHasShortcutHostPermission(true)
        assertEquals(emptyList<Pair<String, AppShortcut>>(), actions.allShortcuts())
        assertTrue(actions.canReadShortcuts())
        // Robolectric cannot answer manifest-shortcut queries; a failing query is an empty menu, not a crash.
        assertEquals(emptyList<AppShortcut>(), actions.shortcuts("com.termux"))
        actions.openShortcut(app.packageName, "a")
    }

    @Test
    fun `shortcuts are ordered by rank, blank labels kept for the menu to judge`() {
        fun shortcut(id: String, label: String?, rank: Int) = ShortcutInfo.Builder(app, id)
            .apply { if (label != null) setShortLabel(label) else setShortLabel(" ") }
            .setRank(rank).setIntent(Intent(Intent.ACTION_VIEW)).build()
        assertEquals(
            listOf(AppShortcut("a", "Primero"), AppShortcut("c", " "), AppShortcut("b", "Segundo")),
            AppActions.ordered(listOf(shortcut("b", "Segundo", 2), shortcut("a", "Primero", 0), shortcut("c", null, 1))),
        )
    }

    @Test
    fun `opening an app starts its launch intent, and an app without one is ignored`() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName("com.termux", "com.termux.Main"))
        shadowOf(app.packageManager).addIntentFilterForActivity(
            ComponentName("com.termux", "com.termux.Main"),
            android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
        val actions = AppActions(app)
        actions.open("com.termux")
        assertEquals(ComponentName("com.termux", "com.termux.Main"), nextIntent()?.component)
        actions.open("not.installed")
        assertNull(nextIntent())
    }

    @Test
    fun `system pages are opened as new tasks`() {
        val actions = AppActions(app)
        actions.info("com.termux")
        nextIntent()!!.let {
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, it.action)
            assertEquals("package:com.termux", it.dataString)
            assertTrue(it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
        actions.uninstall("com.termux")
        nextIntent()!!.let { assertEquals(Intent.ACTION_DELETE, it.action); assertEquals("package:com.termux", it.dataString) }
        actions.systemSettings()
        assertEquals(Settings.ACTION_SETTINGS, nextIntent()?.action)
        actions.securityUpdates()
        assertEquals(Settings.ACTION_DEVICE_INFO_SETTINGS, nextIntent()?.action)
        actions.notificationAccess()
        nextIntent()!!.let {
            assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, it.action)
            assertEquals(ComponentName(app, DotsListener::class.java).flattenToString(), it.getStringExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME))
        }
    }

    @Test
    fun `when the detail page is missing, notification access falls back to the list`() {
        shadowOf(app).checkActivities(true)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName("com.android.settings", "Listeners"))
        shadowOf(app.packageManager).addIntentFilterForActivity(
            ComponentName("com.android.settings", "Listeners"),
            android.content.IntentFilter(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
        AppActions(app).notificationAccess()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, nextIntent()?.action)
        // And nothing at all to open is not a crash.
        AppActions(app).uninstall("x")
        assertNull(nextIntent())
    }

    @Test
    fun `pulling the shade never crashes, saying shows a toast, dots follow the system list`() {
        val actions = AppActions(app)
        actions.showNotifications()
        actions.say("hola")
        assertEquals("hola", ShadowToast.getTextOfLatestToast())
        actions.copy("3,5 km")
        assertEquals("3,5 km", app.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text)
        actions.pinShortcuts("a.b", listOf("x"))
        assertFalse(actions.dotsAllowed())
        val me = ComponentName(app, DotsListener::class.java).flattenToString()
        Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", "other/x:$me")
        assertTrue(actions.dotsAllowed())
    }

    @Test
    fun `prefs store reads back what it wrote`() {
        val store = PrefsStore(app.getSharedPreferences("t", 0))
        assertNull(store.get("dock"))
        store.put(mapOf("dock" to "a,b", "pinned" to ""))
        assertEquals("a,b", store.get("dock"))
        assertEquals("", store.get("pinned"))
    }

    @Test
    fun `searching beyond the petate goes to a search app, else the browser, and to the app store`() {
        val actions = AppActions(app)
        actions.webSearch("mapas offline")
        assertEquals("https://duckduckgo.com/?q=mapas%20offline", nextIntent()?.data.toString())
        shadowOf(app.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_WEB_SEARCH),
            android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply { packageName = "a.search"; name = "a.search.S" } },
        )
        actions.webSearch("mapas")
        val search = nextIntent()
        assertEquals(Intent.ACTION_WEB_SEARCH, search?.action)
        assertEquals("mapas", search?.getStringExtra(android.app.SearchManager.QUERY))
        actions.pickWallpaper()
        assertEquals(Intent.ACTION_CHOOSER, nextIntent()?.action)
        actions.pickImport()
        actions.storeSearch("mapas")
        assertEquals("market://search?q=mapas", nextIntent()?.data.toString())
    }

    @Test
    fun `the lock screen gets vivac's night as its own wallpaper, and gives it back`() {
        val actions = AppActions(app)
        val wallpapers = shadowOf(android.app.WallpaperManager.getInstance(app))
        assertTrue(actions.setLockNight(true))
        val lock = wallpapers.getBitmap(android.app.WallpaperManager.FLAG_LOCK)
        assertTrue(lock != null && lock.width > 0)
        assertNull(wallpapers.getBitmap(android.app.WallpaperManager.FLAG_SYSTEM))
        assertTrue(actions.setLockNight(false))
    }

    @Test
    fun `once vivac is a device admin, the screen turns off without the accessibility service`() {
        val actions = AppActions(app)
        assertFalse(actions.lockScreenReady())
        actions.askLockAdmin()
        val ask = nextIntent()
        assertEquals(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, ask?.action)
        val admin = ComponentName(app, LockAdmin::class.java)
        assertEquals(admin, ask?.getParcelableExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName::class.java))
        shadowOf(app.getSystemService(android.app.admin.DevicePolicyManager::class.java)).setActiveAdmin(admin)
        assertTrue(actions.lockScreenReady())
        assertTrue(actions.lockScreen())
    }

    @Test
    fun `today's use of an app is read only once usage access is given`() {
        val actions = AppActions(app)
        val ops = shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
        ops.setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_IGNORED)
        assertEquals(null, actions.usageToday("com.termux"))
        actions.askUsageAccess()
        assertEquals(Settings.ACTION_USAGE_ACCESS_SETTINGS, nextIntent()?.action)
        shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        assertEquals(0L, actions.usageToday("com.termux"))
    }

    @Test
    fun `the lock service turns the screen off only while it is switched on`() {
        val actions = AppActions(app)
        assertFalse(actions.lockScreenReady())
        assertFalse(actions.lockScreen())
        dev.vivac.launcher.core.GlobalAction.entries.forEach { assertFalse(actions.global(it)) }
        // Robolectric has no biometric dialog: asking must not crash, and nothing is granted.
        var granted = false
        actions.authenticate("Ver las apps ocultas") { granted = true }
        assertFalse(granted)
        assertEquals(
            listOf(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT),
            dev.vivac.launcher.core.GlobalAction.entries.map(LockService::code),
        )
        actions.accessibilitySettings()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, nextIntent()?.action)
        val service = org.robolectric.Robolectric.setupService(LockService::class.java)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        assertTrue(actions.lockScreenReady())
        actions.lockScreen()
        assertEquals(listOf(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN), shadowOf(service).globalActionsPerformed)
        service.onAccessibilityEvent(null)
        service.onInterrupt()
        service.onUnbind(null)
        assertFalse(actions.lockScreenReady())
    }

    @Test
    fun `Android's shade gives way to Avisos once you choose that and the phone is unlocked`() {
        val service = org.robolectric.Robolectric.setupService(LockService::class.java)
        LockService.titles = { setOf("Notification shade.") }
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(3))
        val dismiss = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
        fun pull(title: String = "Notification shade.") = service.onAccessibilityEvent(
            android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = Shade.SYSTEM_UI; text.add(title) },
        )
        fun replaced(): Boolean {
            val went = nextIntent()
            val closed = shadowOf(service).globalActionsPerformed.toList() == listOf(dismiss)
            shadowOf(service).globalActionsPerformed.clear()
            if (went != null) {
                assertEquals(dev.vivac.launcher.MainActivity.ACTION_OPEN_AVISOS, went.action)
                assertEquals(dev.vivac.launcher.MainActivity::class.java.name, went.component?.className)
            }
            return went != null && closed
        }
        val prefs = app.getSharedPreferences("home", android.content.Context.MODE_PRIVATE)
        val keyguard = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        pull()
        assertFalse(replaced())
        prefs.edit().putString(dev.vivac.launcher.core.Launcher.KEY_OWN_SHADE, "1").commit()
        pull()
        assertFalse("without notification access Avisos has nothing to show", replaced())
        Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", ComponentName(app, DotsListener::class.java).flattenToString())
        pull()
        assertTrue(replaced())
        pull("Quick settings.")
        assertFalse(replaced())
        keyguard.setKeyguardLocked(true)
        pull()
        assertFalse(replaced())
        keyguard.setKeyguardLocked(false)
        AppActions(app).showNotifications()
        pull()
        assertFalse("the shade vivac itself asked for stays", replaced())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(3))
        pull()
        assertTrue(replaced())
        LockService.perform(dev.vivac.launcher.core.GlobalAction.QUICK_SETTINGS)
        pull()
        assertFalse(replaced())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(3))
        DotsListener.arrived = android.os.SystemClock.uptimeMillis()
        pull()
        assertFalse("a banner dropping in for a new notification is not you pulling the shade", replaced())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(2))
        pull()
        assertTrue(replaced())
        LockService.titles = Shade::titles
    }

    @Test
    fun `asking to be home uses the role dialog from an activity, else the default apps page`() {
        val actions = AppActions(app)
        assertFalse(actions.isHome())
        actions.askToBeHome()
        assertEquals(Settings.ACTION_HOME_SETTINGS, nextIntent()?.action)
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        shadowOf(app.getSystemService(android.app.role.RoleManager::class.java)).addAvailableRole(android.app.role.RoleManager.ROLE_HOME)
        AppActions(activity).askToBeHome()
        assertEquals(AppActions.REQ_HOME, shadowOf(activity).nextStartedActivityForResult.requestCode)
        AppActions(activity).backUp()
        val save = shadowOf(activity).nextStartedActivityForResult
        assertEquals(AppActions.REQ_BACKUP, save.requestCode)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.intent.action)
        AppActions(activity).pickBackup()
        assertEquals(AppActions.REQ_RESTORE, shadowOf(activity).nextStartedActivityForResult.requestCode)
    }

    @Test
    fun `other profiles are listed with their apps, opened and locked through android`() {
        val source = AndroidAppSource(app)
        assertEquals(emptyList<Profile>(), source.profiles())
        val users = shadowOf(app.getSystemService(android.os.UserManager::class.java))
        users.addProfile(0, 10, "Trabajo", 0)
        val workHandle = android.os.UserHandle.getUserHandleForUid(10 * 100_000)
        users.setSerialNumberForUser(workHandle, 42L)
        shadowOf(app.getSystemService(LauncherApps::class.java)).addActivity(workHandle, Robo.activity(app, "Slack", "com.slack", user = workHandle))
        val profiles = source.profiles()
        assertEquals(listOf(Profile(42L, Profile.Kind.WORK, false, listOf(InstalledApp("Slack", "com.slack", false)))), profiles)
        val actions = AppActions(app)
        actions.openInProfile("com.slack", 42L)
        actions.openInProfile("com.slack", 99L)
        actions.openInProfile("nope", 42L)
        actions.lockProfile(42L, true)
        actions.lockProfile(99L, true)
    }

    @Test
    fun `every page of vivac's settings hub opens its own Android page, or the whole Settings app when missing`() {
        val actions = AppActions(app)
        val opened = dev.vivac.launcher.core.SystemPage.entries.map { page -> actions.systemPage(page); nextIntent()!! }
        assertEquals(dev.vivac.launcher.core.SystemPage.entries.size, opened.map { it.action }.toSet().size)
        assertTrue(opened.all { it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 })
        assertEquals(Settings.Panel.ACTION_VOLUME, opened[dev.vivac.launcher.core.SystemPage.VOLUMEN.ordinal].action)
        shadowOf(app).checkActivities(true)
        actions.systemPage(dev.vivac.launcher.core.SystemPage.BATERIA)
        assertEquals(null, nextIntent())
    }

    @Test
    fun `the torch uses the camera with a flash, and says no when there is none`() {
        val actions = AppActions(app)
        assertEquals(false, actions.torch(true))
        val cameras = app.getSystemService(android.hardware.camera2.CameraManager::class.java)
        val flash = org.robolectric.shadows.ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(flash).set(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        shadowOf(cameras).addCamera("0", flash)
        assertEquals(true, actions.torch(true))
        assertEquals(true, shadowOf(cameras).getTorchMode("0"))
        assertEquals(true, actions.torchOn())
        assertEquals(true, actions.torch(false))
        assertEquals(false, actions.torchOn())
    }

    @Test
    fun `Wi-Fi and Bluetooth are read from Android, and switching them says no without Shizuku`() {
        val actions = AppActions(app)
        // Robolectric's Wi-Fi is on; its Bluetooth adapter is off.
        assertEquals(true, actions.wifiOn())
        assertEquals(false, actions.bluetoothOn())
        // No Shizuku service here: vivac cannot switch them, and the launcher falls back to Android's page.
        assertEquals(false, actions.setWifi(false))
        assertEquals(false, actions.setBluetooth(true))
    }

    @Test
    fun `rotation changes only with permission to change settings, and an app's notification page opens`() {
        val actions = AppActions(app)
        // Whatever Android answers about the permission, vivac follows it.
        val allowed = Settings.System.canWrite(app)
        assertEquals(allowed, actions.setAutoRotate(true))
        assertEquals(allowed, actions.autoRotate())
        assertEquals(allowed, actions.setBrightness(1f))
        if (allowed) assertEquals(1f, actions.brightness(), 0.01f)
        actions.notificationSettings("com.termux")
        nextIntent()!!.let {
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, it.action)
            assertEquals("com.termux", it.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        }
        actions.systemPage(dev.vivac.launcher.core.SystemPage.PERMISO_AJUSTES)
        assertEquals("package:${app.packageName}", nextIntent()?.dataString)
    }
}
