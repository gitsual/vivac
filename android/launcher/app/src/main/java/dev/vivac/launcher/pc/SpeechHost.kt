package dev.vivac.launcher.pc

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.vivac.launcher.apps.PrefsStore
import dev.vivac.launcher.core.Launcher
import java.io.File

/**
 * What dictation keeps for as long as vivac lives, activity recreations included: the composers' drafts, by window,
 * and the speech models, whose downloads go on whatever screen is shown.
 */
class SpeechHost(application: Application) : AndroidViewModel(application) {
    val drafts = Drafts()

    // The choice is read from where the launcher writes it, so it is current however often the launcher is recreated.
    private val prefs = PrefsStore(application.getSharedPreferences("home", Context.MODE_PRIVATE))

    val models = ModelGate(
        ModelStore(File(application.filesDir, "models"), HttpModelSource()),
        metered = { onMobileData(application) },
        selected = { SpeechModel.of(prefs.get(Launcher.KEY_SPEECH_MODEL)) },
        scope = viewModelScope,
    )
}

/** On mobile data, which the user wants to be asked about even on an unlimited plan, or on any metered network. */
internal fun onMobileData(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    return connectivity.isActiveNetworkMetered ||
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
}
