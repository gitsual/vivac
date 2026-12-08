package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PairingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = PrefsPairing(context.getSharedPreferences("pc-test", Context.MODE_PRIVATE))

    @Test
    fun `nothing kept means not paired, and what is saved comes back`() {
        assertNull(store.load())
        val p = Pairing("t0k", "arch", "100.1.2.3", 8223)
        store.save(p)
        assertEquals(p, store.load())
        store.save(p.copy(wifi = null))
        assertEquals(p.copy(wifi = null), store.load())
    }

    @Test
    fun `the computer pairs over adb, and a pairing without a key is ignored`() {
        val receiver = PairReceiver()
        receiver.onReceive(context, Intent(PairReceiver.ACTION).putExtra("host", "arch"))
        assertNull(PairReceiver.store(context).load())
        receiver.onReceive(context, Intent(PairReceiver.ACTION).putExtra("token", "t0k").putExtra("host", "arch").putExtra("wifi", "100.1.2.3"))
        assertEquals(Pairing("t0k", "arch", "100.1.2.3", Pairing.PORT), PairReceiver.store(context).load())
        receiver.onReceive(context, Intent(PairReceiver.ACTION).putExtra("token", "new").putExtra("port", 9000))
        assertEquals(Pairing("new", "ordenador", null, 9000), PairReceiver.store(context).load())
    }
}
