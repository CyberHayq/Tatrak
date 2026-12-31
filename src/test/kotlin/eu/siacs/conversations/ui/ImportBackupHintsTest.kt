package eu.siacs.conversations.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.drawToBitmap
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import eu.siacs.conversations.utils.BackupFile
import eu.siacs.conversations.utils.BackupFileHeader
import eu.siacs.conversations.worker.ImportBackupWorker
import eu.siacs.conversations.xmpp.Jid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** What the restore screen tells a user who has just cleared or installed the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [ImportBackupHintsTest.Files::class, ImportBackupHintsTest.Preview::class],
)
class ImportBackupHintsTest {

    /** The backups found on the device. */
    @Implements(value = BackupFile::class, isInAndroidSdk = false)
    class Files {
        companion object {
            var found = listOf<BackupFile>()

            @JvmStatic @Implementation
            fun listAsync(context: Context): ListenableFuture<List<BackupFile>> = Futures.immediateFuture(found)
        }
    }

    /** The verified import's omissions, without its encrypted stage (no Android keystore on the JVM). */
    @Implements(value = ImportBackupWorker::class, isInAndroidSdk = false)
    class Preview {
        companion object {
            var omissions = ""

            @JvmStatic @Implementation
            fun previewDetails(context: Context, id: String): String = omissions
        }
    }

    @Before fun reset() {
        Files.found = listOf()
        Preview.omissions = ""
        WorkManager.initialize(RuntimeEnvironment.getApplication(), Configuration.Builder().build())
    }

    /** WorkManager outlives a test: the next one needs its own. */
    @android.annotation.SuppressLint("RestrictedApi")
    @After fun dropWorkManager() = WorkManagerImpl.setDelegate(null)

    @Test fun anEmptyListSaysWhereToChooseAFile() {
        val screen = open()
        assertTrue("before the list is read, or without the permission to", HINT in texts(screen.window.decorView))
        load(screen)
        assertTrue(HINT in texts(screen.window.decorView))
        screen.window.decorView.captureRoboImage("build/outputs/roborazzi/restore_empty.png")
    }

    @Test @Config(qualifiers = "+ru") fun anEmptyListInRussian() {
        val screen = open()
        assertTrue("Нажмите значок сверху, чтобы выбрать файл бэкапа" in texts(screen.window.decorView))
        screen.window.decorView.captureRoboImage("build/outputs/roborazzi/restore_empty_ru.png")
    }

    private fun backup(): BackupFile {
        val header = BackupFileHeader("Tatrak", Jid.of("tester@example.org"), 1L, ByteArray(12), ByteArray(16))
        return ReflectionHelpers.callConstructor(BackupFile::class.java,
            ClassParameter.from(Uri::class.java, Uri.parse("content://files/test.ceb")),
            ClassParameter.from(BackupFileHeader::class.java, header),
            ClassParameter.from(Long::class.javaPrimitiveType!!, 0L))
    }

    @Test fun anEmptyRefreshBringsTheHintBack() {
        Files.found = listOf(backup())
        val screen = open()
        load(screen)
        assertFalse(HINT in texts(screen.window.decorView))

        Files.found = listOf()
        load(screen)

        val texts = texts(screen.window.decorView)
        assertTrue("$texts", HINT in texts)
        assertFalse("$texts", "tester@example.org" in texts)
    }

    @Test fun foundBackupsReplaceTheHint() {
        Files.found = listOf(backup())
        val screen = open()
        load(screen)
        val texts = texts(screen.window.decorView)
        assertTrue("$texts", "tester@example.org" in texts)
        assertFalse(HINT in texts)
    }

    @Test fun aCleanPreviewSaysTheAccountWillBeOffAndWhatIsMissing() =
        assertEquals("$OFF\n\n$LEFT_OUT\n\nBackup verified. Import this account and its history?", preview("restore_preview"))

    @Test fun aPreviewWithOmissionsSaysItBeforeThem() {
        Preview.omissions = "- a test omission"
        val message = preview("restore_preview_omissions")
        assertTrue(message, message.startsWith("$OFF\n\n$LEFT_OUT\n\n"))
        assertTrue(message, message.endsWith("- a test omission"))
    }

    @Test @Config(qualifiers = "+ru") fun aPreviewInRussian() {
        val message = preview("restore_preview_ru")
        assertTrue(message, "$LEFT_OUT_RU\n\n" in message)
    }

    private fun preview(name: String): String {
        ReflectionHelpers.callInstanceMethod<Unit>(open(), "showImportPreview", ClassParameter.from(String::class.java, "id"))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.window!!.decorView.drawToBitmap().captureRoboImage("build/outputs/roborazzi/$name.png")
        return dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
    }

    private fun open(): ImportBackupActivity =
        Robolectric.buildActivity(ImportBackupActivity::class.java).setup().get().also {
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }

    private fun load(screen: ImportBackupActivity) {
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "loadBackupFiles")
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun texts(view: View): List<String> = when {
        !view.isShown -> listOf()
        view is TextView -> listOf(view.text.toString())
        view is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> listOf()
    }

    private companion object {
        const val LEFT_OUT_RU = "В бэкап не входят: отложенные сообщения, папки чатов, наборы стикеров, свои обои, подписки на блоги, " +
            "черновики блогов и настройки приложения. Старое устройство ещё может отправить свои отложенные сообщения"
        const val HINT = "Tap the icon at the top to choose a backup file"
        const val OFF = "The account will be switched off. Switch it on when the old device is no longer in use"
        const val LEFT_OUT = "Not included in a backup: scheduled messages, chat folders, sticker packs, own wallpapers, followed blogs, " +
            "blog drafts and app settings. The old device may still send its scheduled messages"
    }
}
