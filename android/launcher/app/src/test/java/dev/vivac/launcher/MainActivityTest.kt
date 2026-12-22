package dev.vivac.launcher

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Process
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.apps.Robo
import dev.vivac.launcher.widgets.Widgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val prefs get() = app.getSharedPreferences("home", 0)
    private lateinit var clock: AppWidgetProviderInfo

    private val pcDials = java.util.concurrent.atomic.AtomicInteger()

    // The tests must never reach the live desktop (vivac-pc-pad): every dial is a fake.
    @Before
    fun noRealComputer() {
        // The phone is on Wi-Fi, so the computer's network address is one worth dialling.
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        val wifi = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, wifi)
        MainActivity.pcDialer = dev.vivac.launcher.pc.Dialer { _, _, _ -> pcDials.incrementAndGet(); null }
    }

    @After
    fun realComputerBack() {
        MainActivity.pcDialer = MainActivity.REAL_PC_DIALER
    }

    @Test
    fun `on screen it looks for the computer only through the dialer it is given`() {
        start()
        // The touchpad link only dials once paired: pair it, and it asks the fake.
        dev.vivac.launcher.pc.PairReceiver.store(app).save(dev.vivac.launcher.pc.Pairing("t0k", "arch", "100.1.2.3", 8223))
        compose.waitUntil(10_000) { pcDials.get() > 0 }
    }

    @Before
    fun installApps() {
        val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
        launcherApps.addActivity(Process.myUserHandle(), Robo.activity(app, "Termux", "com.termux"))
        launcherApps.addActivity(Process.myUserHandle(), Robo.activity(app, "Organic Maps", "app.organicmaps"))
        clock = AppWidgetProviderInfo().apply {
            provider = ComponentName("a.clock", "a.clock.Widget")
            ReflectionHelpers.setField(this, "providerInfo", ActivityInfo().apply {
                packageName = "a.clock"; name = "a.clock.Widget"; nonLocalizedLabel = "Reloj"
                applicationInfo = ApplicationInfo().apply { packageName = "a.clock" }
            })
        }
        shadowOf(AppWidgetManager.getInstance(app)).apply {
            addInstalledProvidersForProfile(Process.myUserHandle(), clock)
            setAllowedToBindAppWidgets(false)
        }
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @After
    fun finish() {
        if (::scenario.isInitialized) scenario.close()
    }

    /**
     * Launched through ActivityScenario, as the Compose rule expects: an activity built by hand
     * outlives the rule's bookkeeping and the next test in the class never gets idle.
     */
    private fun start(): MainActivity {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        return current()
    }

    private fun current(): MainActivity {
        lateinit var activity: MainActivity
        scenario.onActivity { activity = it }
        return activity
    }

    private fun deliver(intent: Intent) = scenario.onActivity {
        ReflectionHelpers.callInstanceMethod<Unit>(it, "onNewIntent", ClassParameter.from(Intent::class.java, intent))
    }

    private fun result(requestCode: Int, resultCode: Int, data: Intent? = null) = scenario.onActivity {
        ReflectionHelpers.callInstanceMethod<Unit>(
            it, "onActivityResult",
            ClassParameter.from(Int::class.javaPrimitiveType, requestCode),
            ClassParameter.from(Int::class.javaPrimitiveType, resultCode),
            ClassParameter.from(Intent::class.java, data),
        )
    }

    /** What Android's swipe-home handler puts in the home intent; [answers] gets what vivac replies. */
    private fun swipeHome(pkg: String, answers: MutableList<android.os.Bundle>, enabled: Boolean = true): Intent {
        val handler = android.os.Handler(android.os.Looper.getMainLooper()) { answers += it.data; true }
        val callback = android.os.Message.obtain().apply { replyTo = android.os.Messenger(handler) }
        val contract = android.os.Bundle().apply {
            putBoolean("gesture_nav_contract_enable", enabled)
            putParcelable(Intent.EXTRA_COMPONENT_NAME, ComponentName(pkg, "$pkg.Main"))
            putParcelable(Intent.EXTRA_USER, Process.myUserHandle())
            putParcelable("android.intent.extra.REMOTE_CALLBACK", callback)
        }
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).putExtra("gesture_nav_contract_v1", contract)
    }

    @Test
    fun `swiping home from an app answers android with where that app's icon is`() {
        start()
        compose.waitForIdle()
        val answers = mutableListOf<android.os.Bundle>()
        deliver(swipeHome("com.termux", answers))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        @Suppress("DEPRECATION")
        val dock = answers.single().getParcelable<android.graphics.RectF>("gesture_nav_contract_icon_position")!!
        assertTrue(!dock.isEmpty)
        deliver(swipeHome("not.on.camp", answers))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        @Suppress("DEPRECATION")
        assertTrue(answers.last().getParcelable<android.graphics.RectF>("gesture_nav_contract_icon_position")!!.isEmpty)
        deliver(swipeHome("com.termux", answers, enabled = false))
        deliver(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).putExtra("gesture_nav_contract_v1", android.os.Bundle()))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(2, answers.size)
    }

    @Test
    fun `a profile locked or unlocked refreshes the apps`() {
        start()
        app.sendBroadcast(Intent("android.intent.action.PROFILE_UNAVAILABLE"))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test
    fun `a copy of the camp is written to the file you choose and read back from one`() {
        prefs.edit().putString("pinned", "app.organicmaps").commit()
        start()
        val resolver = shadowOf(app.contentResolver)
        val file = android.net.Uri.parse("content://docs/copia.txt")
        val written = java.io.ByteArrayOutputStream()
        resolver.registerOutputStream(file, written)
        result(dev.vivac.launcher.apps.AppActions.REQ_BACKUP, android.app.Activity.RESULT_OK, Intent().setData(file))
        val copy = written.toString()
        assertTrue(copy.contains("pinned=app.organicmaps"))
        assertEquals("Copia del campamento guardada.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        resolver.registerInputStream(file, copy.replace("pinned=app.organicmaps", "pinned=com.termux").byteInputStream())
        result(dev.vivac.launcher.apps.AppActions.REQ_RESTORE, android.app.Activity.RESULT_OK, Intent().setData(file))
        assertEquals("com.termux", prefs.getString("pinned", null))
        val broken = android.net.Uri.parse("content://docs/rota.txt")
        resolver.registerInputStreamSupplier(broken) { throw java.io.IOException("gone") }
        result(dev.vivac.launcher.apps.AppActions.REQ_RESTORE, android.app.Activity.RESULT_OK, Intent().setData(broken))
        assertEquals("No se pudo leer ese archivo.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        resolver.registerOutputStream(broken, object : java.io.OutputStream() { override fun write(b: Int) = throw java.io.IOException("full") })
        result(dev.vivac.launcher.apps.AppActions.REQ_BACKUP, android.app.Activity.RESULT_OK, Intent().setData(broken))
        assertEquals("No se pudo guardar la copia.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        result(dev.vivac.launcher.apps.AppActions.REQ_BACKUP, android.app.Activity.RESULT_CANCELED, null)
    }

    @Test
    fun `an imported file that is not a launcher's copy is refused`() {
        start()
        val file = android.net.Uri.parse("content://docs/nota.txt")
        shadowOf(app.contentResolver).registerInputStream(file, "hola".byteInputStream())
        result(dev.vivac.launcher.apps.AppActions.REQ_IMPORT, android.app.Activity.RESULT_OK, Intent().setData(file))
        assertEquals("Ese archivo no es una copia de Nova ni de Lawnchair.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        val broken = android.net.Uri.parse("content://docs/rota.db")
        shadowOf(app.contentResolver).registerInputStreamSupplier(broken) { throw java.io.IOException("gone") }
        result(dev.vivac.launcher.apps.AppActions.REQ_IMPORT, android.app.Activity.RESULT_OK, Intent().setData(broken))
        assertEquals("No se pudo leer ese archivo.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `it opens on the camp with the installed apps in the dock`() {
        start()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Campamento, página 3", substring = true)).assertExists()
        compose.onNodeWithText("Termux").assertExists()
    }

    @Test
    fun `pressing home from the petate goes back to the camp`() {
        start()
        compose.onRoot().performTouchInput { swipeUp() }
        compose.onNodeWithContentDescription("Buscar en el petate").assertExists()
        deliver(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        compose.onNodeWithContentDescription("Buscar en el petate").assertDoesNotExist()
        // Any other intent leaves the screen alone.
        compose.onRoot().performTouchInput { swipeUp() }
        deliver(Intent(Intent.ACTION_VIEW))
        compose.onNodeWithContentDescription("Buscar en el petate").assertExists()
    }

    @Test
    fun `the chosen speech model is still chosen when vivac is created again`() {
        start()
        compose.onNodeWithContentDescription("Ajustes del sistema").performClick()
        compose.onNodeWithText("Ajustes de vivac").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Rápido (base)").performSemanticsAction(SemanticsActions.OnClick)

        scenario.recreate()

        assertEquals("BASE", prefs.getString("speechModel", null))
        compose.onNodeWithContentDescription("Ajustes del sistema").performClick()
        compose.onNodeWithText("Ajustes de vivac").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Rápido (base)").assertIsSelected()
    }

    @Test
    fun `a widget waits for the bind dialog and is placed when it is accepted`() {
        val activity = start()
        compose.onNodeWithText("LIBRE").performTouchInput { longClick() }
        compose.onNodeWithText("Añadir widget").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Reloj").performSemanticsAction(SemanticsActions.OnClick)
        val asked = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Widgets.REQ_BIND, asked.requestCode)
        // The id survives the activity being recreated while the dialog is open.
        scenario.recreate()
        result(Widgets.REQ_BIND, Activity.RESULT_OK)
        assertEquals("${asked.intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -2)}:0:0", prefs.getString("widgets", null))
    }

    @Test
    fun `a widget with a settings screen is placed once it is configured, then drawn on the camp`() {
        clock.configure = ComponentName("a.clock", "a.clock.Setup")
        clock.minHeight = 110
        shadowOf(AppWidgetManager.getInstance(app)).apply {
            // The shadow looks a bound widget's info up in this list, not in the per-profile one.
            addInstalledProvider(clock)
            setAllowedToBindAppWidgets(true)
        }
        start()
        compose.onNodeWithText("LIBRE").performTouchInput { longClick() }
        compose.onNodeWithText("Añadir widget").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Reloj").performSemanticsAction(SemanticsActions.OnClick)
        // Robolectric does not record the settings screen (Android opens it through an IntentSender),
        // so the check is the effect: nothing is placed until that screen answers OK.
        assertEquals(null, prefs.getString("widgets", null))
        result(Widgets.REQ_CONFIGURE, Activity.RESULT_OK)
        assertEquals(1, prefs.getString("widgets", null).orEmpty().split(",").filter { it.isNotBlank() }.size)
        compose.onNodeWithText("LIBRE").assertExists()
    }

    @Test
    fun `results for anything else are ignored`() {
        start()
        result(42, Activity.RESULT_OK)
        assertEquals(null, prefs.getString("widgets", null))
    }

    @Test
    fun `the stamp follows Android's minute tick`() {
        start()
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Campamento, página 3", substring = true)).assertExists()
    }

    @Test
    fun `it goes through its whole life without leaking the app watcher`() {
        start()
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
    }

    @Test
    fun `locked half way through the recents gesture, unlocking brings back the app you were in`() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName("com.termux", "com.termux.Main"))
        shadowOf(app.packageManager).addIntentFilterForActivity(
            ComponentName("com.termux", "com.termux.Main"),
            android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
        shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        val usage = shadowOf(app.getSystemService(android.app.usage.UsageStatsManager::class.java))
        val power = shadowOf(app.getSystemService(android.os.PowerManager::class.java))
        val keyguard = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        start()
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        val now = System.currentTimeMillis()
        usage.addEvent("com.termux", now - 3_000, android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)
        usage.addEvent(
            org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder.buildEvent().setPackage("com.android.launcher3")
                .setClass(dev.vivac.launcher.core.LockReturn.RECENTS).setTimeStamp(now - 1_500).setEventType(android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED).build(),
        )
        // The power button, mid gesture: Android closes recents towards vivac as the screen goes off.
        power.setIsInteractive(false)
        keyguard.setKeyguardLocked(true)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        shadowOf(app).clearNextStartedActivities()
        power.setIsInteractive(true)
        keyguard.setKeyguardLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(ComponentName("com.termux", "com.termux.Main"), shadowOf(app).nextStartedActivity?.component)
        // Once: leaving vivac and coming back opens nothing.
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    private fun allowNotices(on: Boolean) {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val me = android.content.ComponentName(app, dev.vivac.launcher.apps.DotsListener::class.java).flattenToString()
        android.provider.Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", if (on) me else "")
    }

    @Test
    fun `the system's pull-down on the home screen opens vivac's shade, or Android's without notification access`() {
        allowNotices(false)
        start()
        deliver(Intent(MainActivity.ACTION_OPEN_AVISOS))
        compose.onNodeWithTag("avisos:list").assertDoesNotExist()
        allowNotices(true)
        deliver(Intent(MainActivity.ACTION_OPEN_AVISOS))
        compose.onNodeWithTag("avisos:list").assertExists()
    }

    @Test
    fun `started cold by the system's pull-down, vivac opens straight on its shade`() {
        allowNotices(true)
        val intent = Intent(androidx.test.core.app.ApplicationProvider.getApplicationContext(), MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_AVISOS)
        scenario = ActivityScenario.launch(intent)
        compose.onNodeWithTag("avisos:list").assertExists()
    }

    @Test
    fun `only the system can open vivac's shade from outside, through its entry`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val entry = app.packageManager.getActivityInfo(android.content.ComponentName(app, "dev.vivac.launcher.AvisosEntry"), 0)
        assertEquals("android.permission.STATUS_BAR_SERVICE", entry.permission)
        assertEquals(MainActivity::class.java.name, entry.targetActivity)
    }

    @Test
    fun `turning the phone does not start vivac over, so the petate or the shade stays open`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val changes = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0).configChanges
        // Android leaves these to the activity instead of recreating it; the screens lay themselves out again.
        listOf(ActivityInfo.CONFIG_ORIENTATION, ActivityInfo.CONFIG_SCREEN_SIZE, ActivityInfo.CONFIG_SCREEN_LAYOUT, ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE)
            .forEach { assertTrue("configChanges $changes lacks $it", changes and it != 0) }
    }
}
