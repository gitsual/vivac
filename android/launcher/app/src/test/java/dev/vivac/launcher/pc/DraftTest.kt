package dev.vivac.launcher.pc

import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** The unsent text of each window's composer. */
@RunWith(AndroidJUnit4::class)
class DraftTest {
    @Test
    fun `a new draft is empty on both sides`() {
        val draft = Draft()
        assertEquals("", draft.field.text)
        assertEquals("", draft.sync.text)
    }

    @Test
    fun `each window has its own draft, the same one every time`() {
        val drafts = Drafts()
        val a = drafts.of("0xabc:7")
        assertSame(a, drafts.of("0xabc:7"))
        assertNotSame(a, drafts.of("0xabc:8"))
    }

    @Test
    fun `the speech host keeps the drafts across the activity being recreated`() {
        val activity = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val before = ViewModelProvider(activity.get())[SpeechHost::class.java].drafts.of("0xabc:7")
        activity.recreate()
        assertSame(before, ViewModelProvider(activity.get())[SpeechHost::class.java].drafts.of("0xabc:7"))
    }
}
