package eu.siacs.conversations.worker

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.preference.PreferenceManager
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker.Result
import androidx.work.ProgressUpdater
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.util.concurrent.Futures
import eu.siacs.conversations.persistance.DatabaseBackend
import eu.siacs.conversations.persistance.FileBackend
import eu.siacs.conversations.ui.ImportBackupActivity
import eu.siacs.conversations.utils.BackupFileHeader
import eu.siacs.conversations.xmpp.Jid
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.TimeZone
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.util.ReflectionHelpers

/** Tatrak: what is left of a backup that did not finish, and what the user sees of it. */
@android.annotation.SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi",
    shadows = [BackupFailureTest.ClosedDatabase::class],
)
class BackupFailureTest {

    /** Every export fails here, before it creates a file. */
    @Implements(value = DatabaseBackend::class, isInAndroidSdk = false)
    class ClosedDatabase {
        companion object {
            @JvmStatic @Implementation
            fun getInstance(context: Context): DatabaseBackend = throw IllegalStateException("closed")
        }
    }

    private val context: Application = RuntimeEnvironment.getApplication()
    private val preferences = PreferenceManager.getDefaultSharedPreferences(context)
    private val id = UUID.randomUUID()
    private val file = File(context.filesDir, "tester@example.org.ceb").apply { writeText("cut short") }

    private val zone = TimeZone.getDefault()

    @Before fun start() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        WorkManager.initialize(context, Configuration.Builder().build())
    }

    @After fun stop() {
        TimeZone.setDefault(zone)
        WorkManagerImpl.setDelegate(null)
    }

    private object NoFactory : WorkerFactory() {
        override fun createWorker(context: Context, name: String, parameters: WorkerParameters) = null
    }

    private inline fun <reified T> unused(): T = ReflectionHelpers.createNullProxy(T::class.java)

    private fun worker(id: UUID) = ExportBackupWorker(
        context,
        WorkerParameters(
            id, Data.EMPTY, listOf(), WorkerParameters.RuntimeExtras(), 0, 0, Runnable::run,
            kotlin.coroutines.EmptyCoroutineContext, unused<TaskExecutor>(), NoFactory,
            unused<ProgressUpdater>(), ForegroundUpdater { _, _, _ -> Futures.immediateFuture(null) },
        ),
    )

    private fun run(id: UUID): Result = worker(id).doWork()

    private fun killedWhileWriting(id: UUID) =
        preferences.edit().putString("tatrak_unfinished_backup_$id", Uri.fromFile(file).toString()).commit()

    @Test fun theSameWorkStartedAgainDeletesWhatItLeft() {
        killedWhileWriting(id)
        run(id)
        assertFalse(file.exists())
        assertNull(preferences.getString("tatrak_unfinished_backup_$id", null))
    }

    @Test fun aBackupAnotherWorkIsWritingStays() {
        killedWhileWriting(UUID.randomUUID())
        run(id)
        assertTrue(file.exists())
    }

    @Test fun aFinishedBackupStaysWhenTheWorkRunsAgain() {
        val worker = worker(id)
        worker.setUnfinished(Uri.fromFile(file))
        worker.setUnfinished(null)
        run(id)
        assertTrue(file.exists())
    }

    @Test fun aFailedBackupIsReported() {
        assertEquals(Result.failure(), run(id))
        val shown = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        assertEquals(listOf("Backup failed"), shown.map { it.extras.getString(Notification.EXTRA_TITLE) })
    }

    @Test fun theListShowsTimeAndSize() {
        val directory = FileBackend.getBackupDirectory(context).apply { mkdirs() }
        listOf(MORNING to 466L * 1024 * 1024, MORNING + 7_200_000 to 0L).forEachIndexed { n, (time, size) ->
            val backup = File(directory, "$n.ceb")
            DataOutputStream(backup.outputStream()).use {
                BackupFileHeader("Tatrak", Jid.of("tester@example.org"), time, ByteArray(12), ByteArray(16)).write(it)
            }
            if (size > backup.length()) RandomAccessFile(backup, "rw").use { it.setLength(size) }
        }
        val screen = Robolectric.buildActivity(ImportBackupActivity::class.java).setup().get()
        ReflectionHelpers.callInstanceMethod<Unit>(screen, "loadBackupFiles")
        var rows = listOf<String>()
        for (i in 0 until 100) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
            rows = texts(screen.window.decorView).filter { "Tatrak · " in it }.map { it.replace('\u202f', ' ') }
            if (rows.size == 2) break
        }
        screen.window.decorView.captureRoboImage("build/outputs/roborazzi/restore_list_time_size.png")
        assertEquals(2, rows.size)
        assertTrue("$rows", rows.any { "11:26 AM" in it && it.endsWith(" · 466 MiB") })
        assertTrue("$rows", rows.any { "1:26 PM" in it && it.endsWith(" B") })
    }

    private fun texts(view: View): List<String> = when {
        !view.isShown -> listOf()
        view is TextView -> listOf(view.text.toString())
        view is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> listOf()
    }

    private companion object {
        const val MORNING = 1_798_716_360_000L // 2026-12-31 11:26 UTC
    }
}
