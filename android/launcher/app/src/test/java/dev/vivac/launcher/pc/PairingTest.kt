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

    @Test
    fun `the home network address is kept, and a pairing saved before it existed still loads`() {
        store.save(Pairing("t", "arch", "100.1.2.3", 8223, lan = "192.168.1.5"))
        assertEquals("192.168.1.5", store.load()?.lan)
        val old = context.getSharedPreferences("pc-old", Context.MODE_PRIVATE)
        old.edit().putString("token", "t").commit()
        assertEquals(Pairing("t", "ordenador", null, Pairing.PORT), PrefsPairing(old).load())
        PairReceiver().onReceive(context, Intent(PairReceiver.ACTION).putExtra("token", "k").putExtra("lan", "192.168.1.9"))
        assertEquals("192.168.1.9", PairReceiver.store(context).load()?.lan)
        PairReceiver().onReceive(context, Intent(PairReceiver.ACTION).putExtra("token", "k").putExtra("lan", " "))
        assertNull(PairReceiver.store(context).load()?.lan)
    }
}
