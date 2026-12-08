package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeInstaller(private val ok: Boolean = true) : ApkInstaller {
    val installed = mutableListOf<ByteArray>()
    override fun install(apk: ByteArray): Boolean { installed += apk; return ok }
}

class PcUpdateTest {
    private val apk = byteArrayOf(1, 2, 3)

    @Test
    fun `the decision compares the computer's version with the phone's own`() {
        assertEquals(UpdateStep.Say("Sin conexión con el ordenador"), decideUpdate(10, Fetch.Failed))
        assertEquals(UpdateStep.Say("El ordenador no tiene ninguna versión"), decideUpdate(10, Fetch.None))
        assertEquals(UpdateStep.Say("Ya está al día"), decideUpdate(10, Fetch.Apk(10, apk)))
        assertEquals(UpdateStep.Say("Ya está al día"), decideUpdate(10, Fetch.Apk(9, apk)))
        val step = decideUpdate(10, Fetch.Apk(11, apk))
        assertTrue(step is UpdateStep.Install); step as UpdateStep.Install
        assertEquals(11L, step.versionCode)
        assertArrayEquals(apk, step.apk)
    }

    @Test
    fun `a newer version is installed, busy while it comes, and a second tap meanwhile does nothing`() = runBlocking {
        val said = mutableListOf<String>()
        val installer = FakeInstaller()
        val reply = CompletableDeferred<Fetch>()
        var fetches = 0
        val update = PcUpdate(10, { fetches++; reply.await() }, installer, { said += it }, Dispatchers.Default)
        assertFalse(update.busy)
        val first = launch { update.run() }
        while (!update.busy) yield()
        update.run() // ignored: one download at a time
        reply.complete(Fetch.Apk(11, apk))
        first.join()
        assertFalse(update.busy)
        assertEquals(1, fetches)
        assertArrayEquals(apk, installer.installed.single())
        assertEquals(listOf("Instalando la versión 11…"), said)
    }

    @Test
    fun `nothing newer is only said, and a refused install says so`() = runBlocking {
        val said = mutableListOf<String>()
        val refused = FakeInstaller(ok = false)
        PcUpdate(10, { Fetch.Apk(10, apk) }, refused, { said += it }, Dispatchers.Default).run()
        PcUpdate(10, { Fetch.Apk(12, apk) }, refused, { said += it }, Dispatchers.Default).run()
        assertEquals(listOf("Ya está al día", "Instalando la versión 12…", "No se pudo instalar la versión del ordenador"), said)
        assertEquals(1, refused.installed.size)
    }

    @Test
    fun `while the computer answers, a newer build it announces is installed by itself, once, and silence stays quiet`() = runBlocking {
        val said = mutableListOf<String>()
        val installer = FakeInstaller(ok = false)
        val versions = ArrayDeque(listOf<Fetch>(Fetch.Version(10), Fetch.Failed, Fetch.None, Fetch.Version(12), Fetch.Version(12)))
        var fetched = 0
        val update = PcUpdate(10, { fetched++; Fetch.Apk(12, apk) }, installer, { said += it }, Dispatchers.Default, version = { versions.removeFirstOrNull() ?: Fetch.Failed })
        repeat(5) { update.check() }
        // Only 12 is newer; a refused install is not retried on every check.
        assertEquals(1, fetched)
        assertEquals(1, installer.installed.size)
        assertEquals(listOf("Instalando la versión 12…", "No se pudo instalar la versión del ordenador"), said)
    }
}
