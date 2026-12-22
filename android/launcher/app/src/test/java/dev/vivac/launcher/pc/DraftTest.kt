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

    @Test
    fun `a lost message comes back before what was written since, and the prompt is written whole again`() {
        val draft = Draft()
        draft.sync.typed("first one")
        draft.sync.sent()
        // In a snapshot of their own: a global write with no main loop to hand it on would keep later compose tests from ever being idle.
        fun write(change: () -> Unit) = androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot(change)
        write { draft.field = androidx.compose.ui.text.input.TextFieldValue("next") }
        draft.sync.typed("next")
        draft.lose("")
        draft.lose("first one")
        write { draft.recover() }
        assertEquals("first one next", draft.field.text)
        assertEquals(emptyList<String>(), draft.lost.value)
        assertEquals(true, draft.sync.pending)
        assertEquals("whatever part of it arrived is erased first", 9 to "first one next", draft.sync.typed("first one next"))
        assertEquals(false, draft.sync.pending)
    }
}
