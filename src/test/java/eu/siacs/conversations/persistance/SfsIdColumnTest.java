package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import java.util.ArrayList;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: Message.SFS_ID (XEP-0447 album files), added by database step 63. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class SfsIdColumnTest {

    private static final Conversation CONVERSATION = new Conversation("c1", "Alice", null, "a1", null, 0,
            Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));

    @Test
    public void step63KeepsOldRowsAndStoresTheId() {
        final var old = new Message(CONVERSATION, "hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        final var file = new Message(CONVERSATION, "", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        file.setSfsId("f1");
        try (var db = SQLiteDatabase.create(null)) {
            // a version 62 table: every column but the new one
            final var columns = new ArrayList<>(old.getContentValues().keySet());
            columns.remove(Message.SFS_ID);
            columns.remove(Message.SFS_SOURCE_ID);
            db.execSQL("create table messages (" + String.join(" , ", columns) + ", " + Message.SHARED_STORAGE + ")");
            final var oldValues = old.getContentValues();
            oldValues.remove(Message.SFS_ID);
            oldValues.remove(Message.SFS_SOURCE_ID);
            db.insert(Message.TABLENAME, null, oldValues);

            for (final String sql : DatabaseBackend.ADD_SFS_ID) db.execSQL(sql);
            db.execSQL(DatabaseBackend.ADD_SFS_SOURCE_ID);
            db.insert(Message.TABLENAME, null, file.getContentValues());

            final var loaded = new ArrayList<String>();
            try (var cursor = db.rawQuery("select * from messages order by rowid", null)) {
                while (cursor.moveToNext()) {
                    loaded.add(Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION)
                            .getSfsId());
                }
            }
            assertEquals(Arrays.asList(null, "f1"), loaded);
            // the pending file has no URL yet: it waits for its source
            assertTrue(file.isAwaitingSource());
        }
    }

    @Test
    public void step64PreservesTheAnnounceAndFileIds() {
        final var parent = new Message(CONVERSATION, "https://example.org/a.jpg",
                Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        parent.setRemoteMsgId("announce");
        parent.setServerMsgId("archive-announce");
        parent.setSfsId("photo.jpg");
        final var values = parent.getContentValues();
        values.remove(Message.SFS_SOURCE_ID);
        try (var db = SQLiteDatabase.create(null)) {
            db.execSQL("create table messages (" + String.join(" , ", values.keySet()) + ", "
                    + Message.SHARED_STORAGE + ")");
            db.insertOrThrow(Message.TABLENAME, null, values);
            db.execSQL(DatabaseBackend.ADD_SFS_SOURCE_ID);
            try (var cursor = db.rawQuery("select * from messages", null)) {
                assertTrue(cursor.moveToFirst());
                final var old = Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION);
                assertNull(old.getSfsSourceId());
                assertEquals("photo.jpg", old.getSfsSourceIdOrFileId());
            }

            parent.setSfsSourceId("source-stanza");
            db.update(Message.TABLENAME, parent.getContentValues(), "uuid=?", new String[] {parent.getUuid()});
            try (var cursor = db.rawQuery("select * from messages", null)) {
                assertTrue(cursor.moveToFirst());
                final var stored = Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION);
                assertEquals("announce", stored.getRemoteMsgId());
                assertEquals("archive-announce", stored.getServerMsgId());
                assertEquals("photo.jpg", stored.getSfsId());
                assertEquals("source-stanza", stored.getSfsSourceIdOrFileId());
            }
        }
    }
}
