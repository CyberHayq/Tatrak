package eu.siacs.conversations.ui.fragment.settings

import android.app.Dialog
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.preference.ListPreference
import androidx.preference.PreferenceManager
import com.github.takahirom.roborazzi.captureRoboImage
import eu.siacs.conversations.AppSettings
import eu.siacs.conversations.R
import eu.siacs.conversations.ui.ReviewFlowsTest
import eu.siacs.conversations.ui.activity.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Choosing the Conversations backup format asks first: its backups have a much weaker password key (MASWE-0006). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = ReviewFlowsTest.TestApp::class, sdk = [35], qualifiers = "en-rUS", shadows = [ReviewFlowsTest.NoAxolotlStore::class])
class BackupFormatWarningTest {

    @get:Rule val compose = createEmptyComposeRule()

    private fun open(): SettingsActivity {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        activity.supportFragmentManager.beginTransaction().replace(R.id.fragment_container, BackupSettingsFragment()).commitNow()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return activity
    }

    /** What a backup leaves out is read in full between the format choice and the next setting, whichever format is chosen. */
    private fun assertLeftOut(text: String, name: String) {
        val activity = open()
        compose.waitForIdle()
        activity.window.decorView.captureRoboImage("build/outputs/roborazzi/$name.png")
        fun bounds(shown: String) = compose.onNodeWithText(shown, substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row = bounds(text)
        assertTrue("under the format", row.top >= bounds(activity.getString(R.string.tatrak_backup_format)).bottom)
        assertTrue("above the next setting", row.bottom <= bounds(activity.getString(R.string.tatrak_backup_media)).top)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xxhdpi")
    fun thePageSaysWhatABackupLeavesOut() = assertLeftOut(
        "Not included in a backup: scheduled messages, chat folders, sticker packs, own wallpapers, followed blogs, blog drafts and app settings. " +
            "The old device may still send its scheduled messages", "backup_settings")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "ru-rRU-w411dp-h891dp-xxhdpi")
    fun thePageSaysItInRussian() = assertLeftOut(
        "В бэкап не входят: отложенные сообщения, папки чатов, наборы стикеров, свои обои, подписки на блоги, черновики блогов и настройки приложения. " +
            "Старое устройство ещё может отправить свои отложенные сообщения", "backup_settings_ru")

    /** Opens the backup page, picks the Conversations format as the list dialog does, and returns the warning shown. */
    private fun pickConversations(): Pair<SettingsActivity, AlertDialog> {
        val activity = open()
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
