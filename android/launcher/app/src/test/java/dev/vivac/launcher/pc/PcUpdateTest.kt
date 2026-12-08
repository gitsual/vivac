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

    @Test
    fun `a build already tried is remembered, so a restart or a declined confirmation never asks again`() = runBlocking {
        val remembered = mutableListOf<Long>()
        val installer = FakeInstaller(ok = false)
        val first = PcUpdate(10, { Fetch.Apk(12, apk) }, installer, { }, Dispatchers.Default, version = { Fetch.Version(12) }, tried = 10, onTried = { remembered += it })
        first.check()
        assertEquals(listOf(12L), remembered)
        assertEquals(1, installer.installed.size)
        // A new process: what was remembered comes back in.
        val second = PcUpdate(10, { Fetch.Apk(12, apk) }, installer, { }, Dispatchers.Default, version = { Fetch.Version(12) }, tried = remembered.last(), onTried = { remembered += it })
        second.check()
        assertEquals("no second prompt for the same build", 1, installer.installed.size)
        val newer = PcUpdate(10, { Fetch.Apk(13, apk) }, installer, { }, Dispatchers.Default, version = { Fetch.Version(13) }, tried = remembered.last(), onTried = { remembered += it })
        newer.check()
        assertEquals("a newer build is a new offer", 2, installer.installed.size)
        assertEquals(listOf(12L, 13L), remembered)
    }

    @Test
    fun `the button always works, and what it installs is remembered too`() = runBlocking {
        val remembered = mutableListOf<Long>()
        val installer = FakeInstaller(ok = false)
        val update = PcUpdate(10, { Fetch.Apk(12, apk) }, installer, { }, Dispatchers.Default, version = { Fetch.Version(12) }, tried = 10, onTried = { remembered += it })
        update.run()
        update.run()
        assertEquals("the button ignores what was tried", 2, installer.installed.size)
        assertEquals(listOf(12L), remembered)
    }

    @Test
    fun `the automatic check never downloads over mobile data and tries again later, the button warns and goes on`() = runBlocking {
        val said = mutableListOf<String>()
        val installer = FakeInstaller()
        var cell = true
        var fetched = 0
        val update = PcUpdate(10, { fetched++; Fetch.Apk(12, apk) }, installer, { said += it }, Dispatchers.Default,
            version = { Fetch.Version(12) }, unmetered = { !cell })
        update.check()
        assertEquals("no download on mobile data", 0, fetched)
        assertTrue(said.isEmpty())
        cell = false
        update.check()
        assertEquals("the same build is offered once it is back on Wi-Fi", 1, fetched)
        assertEquals(1, installer.installed.size)
        said.clear()
        cell = true
        update.run()
        assertEquals("the button still asks, with a warning first", 2, fetched)
        assertEquals(PcUpdate.CELL_WARNING, said.first())
    }

    @Test
    fun `the automatic look is at most once in half an hour`() {
        assertEquals(30 * 60_000L, dev.vivac.launcher.core.PC_UPDATE_CHECK_MS)
    }
}
