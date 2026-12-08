package dev.vivac.launcher.pc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences

/** The computer's key and addresses, kept in vivac's private preferences. */
class PrefsPairing(private val prefs: SharedPreferences) : PairingStore {
    override fun load(): Pairing? {
        val token = prefs.getString("token", null) ?: return null
        return Pairing(token, prefs.getString("host", null) ?: "ordenador", prefs.getString("wifi", null), prefs.getInt("port", Pairing.PORT), prefs.getString("lan", null))
    }

    override fun save(p: Pairing) {
        prefs.edit().putString("token", p.token).putString("host", p.host).putString("wifi", p.wifi).putInt("port", p.port).putString("lan", p.lan).apply()
    }
}

/**
 * The computer pairs with the phone over adb when it is plugged in (vivac-pc-pad): `am broadcast` with the key, its
 * name and its network address. Only the shell may send it (the manifest asks the sender for DUMP), so no app on
 * the phone can slip in a computer of its own.
 */
class PairReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra("token") ?: return
        store(context).save(
            Pairing(
                token,
                intent.getStringExtra("host") ?: "ordenador",
                intent.getStringExtra("wifi")?.takeIf { it.isNotBlank() },
                intent.getIntExtra("port", Pairing.PORT),
                intent.getStringExtra("lan")?.takeIf { it.isNotBlank() },
            ),
        )
    }

    companion object {
        const val ACTION = "dev.vivac.launcher.PC_PAIR"
        fun store(context: Context) = PrefsPairing(context.getSharedPreferences("pc", Context.MODE_PRIVATE))
    }
}
