package dev.vivac.launcher.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the computer gave for [PcLink.fetchUpdate]. */
sealed interface Fetch {
    /** The launcher build the computer holds: its versionCode and the whole APK. */
    class Apk(val versionCode: Long, val apk: ByteArray) : Fetch
    /** The versionCode of the build the computer holds, asked for without the file ([PcLink.fetchVersion]). */
    data class Version(val versionCode: Long) : Fetch
    /** The computer answered, but holds no build. */
    data object None : Fetch
    /** No answer: offline, a dropped line, a garbled answer or a timeout. */
    data object Failed : Fetch
}

/** Installs an APK over vivac. True when Android took it (its verdict comes later, asynchronously). */
fun interface ApkInstaller {
    fun install(apk: ByteArray): Boolean
}

sealed interface UpdateStep {
    data class Say(val text: String) : UpdateStep
    class Install(val versionCode: Long, val apk: ByteArray) : UpdateStep
}

/** Pure: the phone's own versionCode [own] against what the computer gave. Only a newer build is installed. */
fun decideUpdate(own: Long, fetched: Fetch): UpdateStep = when (fetched) {
    Fetch.Failed, is Fetch.Version -> UpdateStep.Say("Sin conexión con el ordenador")
    Fetch.None -> UpdateStep.Say("El ordenador no tiene ninguna versión")
    is Fetch.Apk -> if (fetched.versionCode > own) UpdateStep.Install(fetched.versionCode, fetched.apk) else UpdateStep.Say("Ya está al día")
}

/**
 * Updates from the computer: [run] fetches its build and installs it when newer, one at a time, [busy] meanwhile.
 * [check] is the automatic side: it asks only for the [version] (one line) and runs the update when that is newer.
 */
class PcUpdate(
    private val own: Long,
    private val fetch: suspend () -> Fetch,
    private val installer: ApkInstaller,
    private val say: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val version: suspend () -> Fetch = { Fetch.Failed },
    /** The newest build ever offered to the user, kept across restarts: a declined confirmation is not asked again. */
    tried: Long = own,
    /** Keeps [tried] where a restart finds it. */
    private val onTried: (Long) -> Unit = {},
    /** Whether a whole APK may be downloaded now: on the cable or Wi-Fi, not on mobile data alone. */
    private val unmetered: () -> Boolean = { true },
) {
    var busy by mutableStateOf(false)
        private set

    companion object { const val CELL_WARNING = "Usando datos móviles: la descarga puede gastar datos" }

    /** The last build offered: a refused or declined install is not offered again until the computer has a newer one. */
    private var tried = maxOf(own, tried)

    private fun note(code: Long) {
        if (code <= tried) return
        tried = code
        onTried(code)
    }

    /** Silent unless there is something newer: no answer, no build or the same build say nothing. */
    suspend fun check() {
        val newest = (version() as? Fetch.Version)?.versionCode ?: return
        if (newest <= tried || busy) return
        if (!unmetered()) return // not noted: it is offered again once the phone is back on the cable or Wi-Fi
        note(newest)
        run()
    }

    /** [check] every [everyMs] until cancelled: while the computer answers, its new builds arrive by themselves. */
    suspend fun watch(everyMs: Long) {
        while (true) {
            check()
            kotlinx.coroutines.delay(everyMs)
        }
    }

    suspend fun run() {
        if (busy) return
        busy = true
        try {
            if (!unmetered()) say(CELL_WARNING)
            when (val step = decideUpdate(own, fetch())) {
                is UpdateStep.Say -> say(step.text)
                is UpdateStep.Install -> {
                    note(step.versionCode)
                    say("Instalando la versión ${step.versionCode}…")
                    if (!withContext(io) { installer.install(step.apk) }) say("No se pudo instalar la versión del ordenador")
                }
            }
        } finally {
            busy = false
        }
    }
}

/** The update button, the same on the settings screen and the computer's page: "Descargando…" while it works. */
@Composable
fun UpdateButton(busy: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    PcButton(if (busy) "Descargando…" else "Actualizar desde el ordenador", modifier, enabled = enabled && !busy, onClick = onClick)
