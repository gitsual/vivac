package dev.vivac.launcher.pc

import android.app.Application
import androidx.lifecycle.AndroidViewModel

/** What the composers keep for as long as vivac lives, activity recreations included: the drafts, by window. */
class SpeechHost(application: Application) : AndroidViewModel(application) {
    val drafts = Drafts()
}
