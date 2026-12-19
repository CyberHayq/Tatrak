package am.cyberhayq.chat.scheduled

import am.cyberhayq.chat.storage.media.supportDatabase
import android.app.AlarmManager
import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(
    application = TestApp::class,
    sdk = [35],
    shadows = [NoAxolotlStore::class, NoPushRenewal::class, OpenPlatformDatabase::class, PlatformDatabase::class],
)
class ScheduledAlarmTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sqlite = SQLiteDatabase.create(null).also { ScheduledStore.createTable(supportDatabase(it)) }
    private val service = TestService(app, sqlite).also { it.restoredFromDatabaseLatch.countDown() }
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val chat = service.chat("bob@example.com")

    @After fun close() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        sqlite.close()
    }

    private fun dispatcher() = service.dispatcher().also { it.clock = { 1_000 } }

    private fun alarm() = alarms.peekNextScheduledAlarm()

    @Test fun theAlarmFollowsTheEarliestPendingRow() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val dispatcher = dispatcher()
        assertNull(alarm())

        val late = dispatcher.schedule(chat, "late", 90_000).get()
        assertEquals(90_000L, alarm()!!.triggerAtMs)
        assertNotNull(alarm()!!.alarmClockInfo)

        val early = dispatcher.schedule(chat, "early", 50_000).get()
        assertEquals(50_000L, alarm()!!.triggerAtMs)
        assertEquals(1, alarms.scheduledAlarms.size)

        dispatcher.reschedule(early, 120_000, ScheduledStore.PENDING, 0).get()
        assertEquals(90_000L, alarm()!!.triggerAtMs)

        dispatcher.delete(late, ScheduledStore.PENDING, 0).get()
        dispatcher.delete(early, ScheduledStore.PENDING, 0).get()
        assertNull(alarm())
    }

    @Test fun withoutTheExactPermissionTheAlarmIsInexact() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        dispatcher().schedule(chat, "later", 90_000).get()
        val alarm = alarm()!!
        assertEquals(90_000L, alarm.triggerAtMs)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertNull(alarm.alarmClockInfo)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test fun aDueRowArmsNoAlarm() {
        // Due rows are run by service starts; an alarm in the past would fire at once, again and again.
        service.account.online = false
        val room = service.chat("room@conference.example.com", eu.siacs.conversations.entities.Conversation.MODE_MULTI)
        ScheduledStore { supportDatabase(sqlite) }.insert(room.uuid, room.mode, "room@conference.example.com", "x", 0, 500, 100)
        dispatcher().runReady().get()
        assertNull(alarm())
        assertFalse(service.sent.isNotEmpty())
    }
}
