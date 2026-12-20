package eu.siacs.conversations.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import eu.siacs.conversations.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Text copied from a chat is marked sensitive, so Android 13+ hides it in the clipboard preview. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [33], qualifiers = "en-rUS", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class CopyToClipboardTest {

    @Test
    fun copiedTextIsMarkedSensitive() {
        val activity = Robolectric.buildActivity(ConversationsActivity::class.java).get()
        assertTrue(activity.copyTextToClipboard("meet at the old station", R.string.message))
        val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals("meet at the old station", clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
    }
}
