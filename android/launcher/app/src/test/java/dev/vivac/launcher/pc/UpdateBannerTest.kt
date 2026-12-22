package dev.vivac.launcher.pc

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateBannerTest {
    @get:Rule val compose = createComposeRule()

    private fun update(newest: Long, unmetered: Boolean, installs: MutableList<Int> = mutableListOf()) =
        PcUpdate(10, { Fetch.None }, { installs += 1; true }, {}, Dispatchers.Default, version = { Fetch.Version(newest) }, unmetered = { unmetered })

    @Test
    fun `a newer build is known on mobile data too, without downloading it`() = runBlocking {
        val installs = mutableListOf<Int>()
        val u = update(12, unmetered = false, installs)
        u.check()
        assertEquals(12L, u.available)
        assertEquals(emptyList<Int>(), installs)
        val same = update(10, unmetered = false)
        same.check()
        assertNull(same.available)
    }

    @Test
    fun `the banner offers the update and says nothing when there is none`() {
        val u = update(12, unmetered = false)
        runBlocking { u.check() }
        var taps = 0
        compose.setContent { UpdateBanner(u) { taps++ } }
        compose.onNodeWithText("Versión nueva en el ordenador", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Actualizar desde el ordenador").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `no banner without a newer build`() {
        val u = update(10, unmetered = true)
        runBlocking { u.check() }
        compose.setContent { UpdateBanner(u) {} }
        compose.onAllNodesWithText("Versión nueva en el ordenador", substring = true).assertCountEquals(0)
    }
}
