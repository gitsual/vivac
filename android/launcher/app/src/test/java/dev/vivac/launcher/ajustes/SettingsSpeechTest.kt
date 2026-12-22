package dev.vivac.launcher.ajustes

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.apps.PrefsStore
import dev.vivac.launcher.campamento.PhoneFacts
import dev.vivac.launcher.core.FakeActions
import dev.vivac.launcher.core.FakeSource
import dev.vivac.launcher.core.FakeStore
import dev.vivac.launcher.core.FakeWidgets
import dev.vivac.launcher.core.Launcher
import dev.vivac.launcher.core.LauncherApp
import dev.vivac.launcher.core.WidgetViews
import dev.vivac.launcher.pc.ModelCheck
import dev.vivac.launcher.pc.ModelFailure
import dev.vivac.launcher.pc.ModelGate
import dev.vivac.launcher.pc.ModelSource
import dev.vivac.launcher.pc.ModelState
import dev.vivac.launcher.pc.ModelStore
import dev.vivac.launcher.pc.Opened
import dev.vivac.launcher.pc.SpeechHost
import dev.vivac.launcher.pc.SpeechModel
import dev.vivac.launcher.pc.onMobileData
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

/** The speech models in settings. No test downloads anything: the states are given, or the source is a fake. */
@RunWith(AndroidJUnit4::class)
class SettingsSpeechTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val calls = mutableListOf<String>()

    private val actions = SettingsActions(
        chooseSpeechModel = { calls += "choose ${it.name}" },
        downloadModel = { calls += "download ${it.name}" },
        confirmDownload = { calls += "confirm" },
        declineDownload = { calls += "decline" },
        deleteModel = { calls += "delete ${it.name}" },
    )

    private fun show(
        small: ModelState = ModelState.Missing(0),
        base: ModelState = ModelState.Missing(0),
        selected: SpeechModel = SpeechModel.SMALL,
        asking: SpeechModel? = null,
    ) {
        val speech = SpeechChoice(selected, mapOf(SpeechModel.SMALL to small, SpeechModel.BASE to base), asking)
        compose.setContent {
            SettingsScreen(
                SettingsState(
                    locked = false, wallpaper = false, labels = true, columns = 4, dotsAllowed = true, counts = false,
                    swipeUp = dev.vivac.launcher.core.Gesture.PETATE, swipeDown = dev.vivac.launcher.core.Gesture.NOTIFICATIONS,
                    doubleTapLock = false, isHome = true, speech = speech,
                ),
                actions,
            )
        }
    }

    private val noWidgets = object : WidgetViews {
        override fun heightDp(id: Int, rows: Int) = 0
        override fun view(context: android.content.Context, id: Int, widthDp: Float, rows: Int, grip: dev.vivac.launcher.widgets.Grip): android.view.View? = null
    }

    /** A node inside one model's entry. */
    private fun of(model: SpeechModel, text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("model ${model.name}")))

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    @Test fun `both models show their size and state, with small chosen`() {
        show(base = ModelState.Ready)

        of(SpeechModel.SMALL, "Preciso (small)").assertIsSelected()
        of(SpeechModel.SMALL, "190 MB · Sin descargar").assertExists()
        of(SpeechModel.BASE, "Rápido (base)").assertIsNotSelected()
        of(SpeechModel.BASE, "60 MB · Descargado").assertExists()

        of(SpeechModel.BASE, "Rápido (base)").tap()
        of(SpeechModel.SMALL, "Descargar").tap()

        assertEquals(listOf("choose BASE", "download SMALL"), calls)
    }

    @Test fun `a download shows how far it is, then that it is being checked, with nothing to press`() {
        show(small = ModelState.Downloading(95_042_744, 190_085_487), base = ModelState.Verifying)

        of(SpeechModel.SMALL, "190 MB · Descargando 50 %").assertExists()
        of(SpeechModel.SMALL, "Descargar").assertDoesNotExist()
        of(SpeechModel.BASE, "60 MB · Comprobando…").assertExists()
        of(SpeechModel.BASE, "Descargar").assertDoesNotExist()
    }

    @Test fun `a download left halfway offers to resume`() {
        show(small = ModelState.Missing(19_008_549))

        of(SpeechModel.SMALL, "190 MB · A medias (10 %)").assertExists()
        of(SpeechModel.SMALL, "Reanudar").tap()

        assertEquals(listOf("download SMALL"), calls)
    }

    @Test fun `a failed download says why and offers to try again`() {
        show(small = ModelState.Failed(ModelFailure.Network), base = ModelState.Failed(ModelFailure.Corrupt))

        of(SpeechModel.SMALL, "190 MB · La descarga se ha cortado").assertExists()
        of(SpeechModel.BASE, "60 MB · El archivo llegó dañado").assertExists()
        of(SpeechModel.BASE, "Reintentar").tap()

        assertEquals(listOf("download BASE"), calls)
    }

    @Test fun `a lack of space is said`() {
        show(small = ModelState.Failed(ModelFailure.NoSpace))

        of(SpeechModel.SMALL, "190 MB · No hay espacio libre suficiente").assertExists()
        of(SpeechModel.SMALL, "Reintentar").assertExists()
    }

    @Test fun `on mobile data the entry asks first`() {
        show(asking = SpeechModel.SMALL)

        of(SpeechModel.SMALL, "Estás con datos móviles o en una red de uso limitado. ¿Descargar 190 MB?").assertExists()
        of(SpeechModel.SMALL, "Descargar").assertDoesNotExist()
        of(SpeechModel.SMALL, "Descargar ahora").tap()
        of(SpeechModel.SMALL, "Cancelar").tap()
        of(SpeechModel.BASE, "Descargar").assertExists()

        assertEquals(listOf("confirm", "decline"), calls)
    }

    @Test fun `only a downloaded model that is not chosen can be deleted`() {
        show(small = ModelState.Ready, base = ModelState.Ready)

        of(SpeechModel.SMALL, "Borrar").assertDoesNotExist()
        of(SpeechModel.BASE, "Borrar").tap()

        assertEquals(listOf("delete BASE"), calls)
    }

    @Test fun `in vivac, a model is asked for, downloaded, chosen and the other deleted`() {
        val content = ByteArray(1000) { it.toByte() }
        val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        var requests = 0
        val store = ModelStore(
            File(tmp.root, "models"),
            ModelSource { _, _ -> requests++; Opened(0, content.inputStream()) },
            expect = { ModelCheck(content.size.toLong(), hash) },
        )
        val prefs = FakeStore()
        val launcher = Launcher(FakeSource(emptyList()), prefs, FakeActions(), FakeWidgets()).also { it.refresh() }
        val models = ModelGate(store, metered = { true }, selected = { launcher.speechModel }, scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined)
        compose.setContent {
            LauncherApp(launcher, "mar 17 nov · 15:48", PhoneFacts("2026111301", "1 nov 2026", 25, 117, 99, true), FakeActions(), noWidgets, models = models)
        }
        compose.runOnUiThread { launcher.openSettings() }

        of(SpeechModel.SMALL, "Descargar").tap()
        of(SpeechModel.SMALL, "Cancelar").tap()
        compose.waitForIdle()
        assertEquals(0, requests)

        of(SpeechModel.SMALL, "Descargar").tap()
        of(SpeechModel.SMALL, "Descargar ahora").tap()
        of(SpeechModel.SMALL, "190 MB · Descargado").assertExists()

        of(SpeechModel.BASE, "Rápido (base)").tap()
        of(SpeechModel.BASE, "Rápido (base)").assertIsSelected()
        assertEquals(SpeechModel.BASE, models.chosen)

        of(SpeechModel.SMALL, "Borrar").tap()
        of(SpeechModel.SMALL, "190 MB · Sin descargar").assertExists()
        assertEquals(1, requests)
    }

    @Test fun `the host keeps the models in the app's files and reads the choice from the phone`() {
        File(app.filesDir, "models").mkdirs()
        File(app.filesDir, "models/${SpeechModel.BASE.file}").writeText("verified when it was downloaded")
        val host = SpeechHost(app)

        assertEquals(SpeechModel.SMALL, host.models.chosen)
        PrefsStore(app.getSharedPreferences("home", 0)).put(mapOf(Launcher.KEY_SPEECH_MODEL to "BASE"))

        assertEquals(SpeechModel.BASE, host.models.chosen)
        assertEquals(File(app.filesDir, "models/${SpeechModel.BASE.file}"), host.models.file())
    }

    @Test fun `the host asks before downloading on mobile data`() {
        network(NetworkCapabilities.TRANSPORT_CELLULAR, metered = false)
        val host = SpeechHost(app)

        host.models.request(SpeechModel.BASE)

        assertEquals(SpeechModel.BASE, host.models.asking)
    }

    @Test fun `mobile data means a cellular or a metered network`() {
        network(NetworkCapabilities.TRANSPORT_WIFI, metered = false)
        assertFalse(onMobileData(app))
        network(NetworkCapabilities.TRANSPORT_WIFI, metered = true)
        assertTrue(onMobileData(app))
        network(NetworkCapabilities.TRANSPORT_CELLULAR, metered = false)
        assertTrue(onMobileData(app))
    }

    /** Robolectric calls a network metered when its legacy type is mobile, so both are set apart here. */
    private fun network(transport: Int, metered: Boolean) {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        val type = if (metered) ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI
        shadowOf(connectivity).setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED),
        )
        val capabilities = ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addTransportType(transport) }
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
        assertEquals("the shadow took the setting", metered, connectivity.isActiveNetworkMetered)
    }
}
