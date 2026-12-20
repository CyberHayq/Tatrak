package eu.siacs.conversations.ui.fragment.settings

import android.app.Dialog
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog

/** Choosing the Conversations backup format asks first: its backups have a much weaker password key (MASWE-0006). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "en-rUS", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class BackupFormatWarningTest {

    /** Opens the backup page, picks the Conversations format as the list dialog does, and returns the warning shown. */
    private fun pickConversations(): Pair<SettingsActivity, AlertDialog> {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        activity.supportFragmentManager.beginTransaction().replace(R.id.fragment_container, BackupSettingsFragment()).commitNow()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as BackupSettingsFragment
        val format = fragment.findPreference<ListPreference>(AppSettings.BACKUP_FORMAT)!!
        if (format.callChangeListener(AppSettings.BACKUP_FORMAT_CONVERSATIONS)) format.value = AppSettings.BACKUP_FORMAT_CONVERSATIONS
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog: Dialog? = ShadowDialog.getLatestDialog()
        assertNotNull("no warning shown", dialog)
        return activity to dialog as AlertDialog
    }

    private fun stored(activity: SettingsActivity) = AppSettings(activity).backupFormat

    @Test
    fun cancelKeepsTheTatrakFormat() {
        val (activity, dialog) = pickConversations()
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(AppSettings.BACKUP_FORMAT_TATRAK, stored(activity))
    }

    @Test
    fun confirmStoresTheConversationsFormat() {
        val (activity, dialog) = pickConversations()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(AppSettings.BACKUP_FORMAT_CONVERSATIONS, stored(activity))
        assertEquals(AppSettings.BACKUP_FORMAT_CONVERSATIONS,
            PreferenceManager.getDefaultSharedPreferences(activity).getString(AppSettings.BACKUP_FORMAT, null))
    }
}
