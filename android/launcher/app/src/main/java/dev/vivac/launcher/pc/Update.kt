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
    Fetch.Failed -> UpdateStep.Say("Sin conexión con el ordenador")
    Fetch.None -> UpdateStep.Say("El ordenador no tiene ninguna versión")
    is Fetch.Apk -> if (fetched.versionCode > own) UpdateStep.Install(fetched.versionCode, fetched.apk) else UpdateStep.Say("Ya está al día")
}

/** "Actualizar desde el ordenador": fetches the computer's build and installs it when newer. One at a time; [busy] meanwhile. */
class PcUpdate(
    private val own: Long,
    private val fetch: suspend () -> Fetch,
    private val installer: ApkInstaller,
    private val say: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var busy by mutableStateOf(false)
        private set

    suspend fun run() {
        if (busy) return
        busy = true
        try {
            when (val step = decideUpdate(own, fetch())) {
                is UpdateStep.Say -> say(step.text)
                is UpdateStep.Install -> {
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
