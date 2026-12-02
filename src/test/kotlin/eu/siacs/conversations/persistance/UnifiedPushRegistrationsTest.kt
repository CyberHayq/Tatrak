package eu.siacs.conversations.persistance

import am.cyberhayq.chat.storage.media.supportDatabase
import android.app.Application
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Issue #15: the per-registration message count and the list the UnifiedPush settings show. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class UnifiedPushRegistrationsTest {

    @Test
    fun countAddedToAnExistingTableAndListed() {
        SQLiteDatabase.create(null).use { platform ->
            val db = supportDatabase(platform)
            // a database created before the column existed, with its rows
            db.execSQL(UnifiedPushDatabase.CREATE_PUSH_TABLE)
            db.execSQL(
                "INSERT INTO push (account, transport, application, instance, endpoint, expiration) VALUES " +
                    "('acc', 'up.example', 'org.b', 'i2', 'https://up/2', 2000), " +
                    "('acc', 'up.example', 'org.a', 'i1', NULL, 0), " +
                    "('acc', 'old.example', 'org.c', 'i3', 'https://old/3', 2000), " +
                    "('acc', 'up.example', 'org.d', 'i4', 'https://up/4', 1000)",
            )
            UnifiedPushDatabase.addMessageCount(db)
            UnifiedPushDatabase.addMessageCount(db) // every open runs it: the second is a no-op
            UnifiedPushDatabase.countMessage(db, "i2")
            UnifiedPushDatabase.countMessage(db, "i2")
            UnifiedPushDatabase.countMessage(db, "unknown")
            // connected: an unexpired endpoint from the current push server only
            assertEquals(
                listOf(
                    UnifiedPushDatabase.Registration("org.a", "i1", false, 0),
                    UnifiedPushDatabase.Registration("org.b", "i2", true, 2),
                    UnifiedPushDatabase.Registration("org.c", "i3", false, 0),
                    UnifiedPushDatabase.Registration("org.d", "i4", false, 0),
                ),
                UnifiedPushDatabase.registrations(db, "acc", "up.example", 1500),
            )
        }
    }

    @Test
    fun deleteListsEveryTarget() {
        SQLiteDatabase.create(null).use { platform ->
            val db = supportDatabase(platform)
            db.execSQL(UnifiedPushDatabase.CREATE_PUSH_TABLE)
            db.execSQL("INSERT INTO push (application, instance) VALUES ('org.a', 'i1'), ('org.b', 'i2')")
            assertEquals(
                setOf(UnifiedPushDatabase.PushTarget("org.a", "i1"), UnifiedPushDatabase.PushTarget("org.b", "i2")),
                UnifiedPushDatabase.deletePushTargets(db).toSet(),
            )
            assertEquals(emptyList<Any>(), UnifiedPushDatabase.deletePushTargets(db))
        }
    }
}
