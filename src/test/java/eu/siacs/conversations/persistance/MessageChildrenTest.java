package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: further files of a message (XEP-0447) as rows naming it in Message.PARENT_UUID. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class MessageChildrenTest {

    private static final Conversation CONVERSATION = new Conversation("c1", "Alice", null, "a1", null, 0,
            Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));

    private static Message file(final String url, final Message parent) {
        final var message = new Message(CONVERSATION, url, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setOob(true);
        if (parent != null) message.setParentUuid(parent.getUuid());
        return message;
    }

    private static int count(final SQLiteDatabase db) {
        try (var cursor = db.rawQuery("select * from messages", null)) {
            return cursor.getCount();
        }
    }

    @Test
    public void childrenComeWithTheirMessageOnlyAndGoWithIt() {
        final var parent = file("https://example.org/a.jpg|10", null);
        final var other = file("https://example.org/z.jpg", null);
        final var first = file("https://example.org/b.jpg|20", parent);
        final var second = file("https://example.org/c.pdf", parent);
        try (var db = SQLiteDatabase.create(null)) {
            db.execSQL("create table messages (" + String.join(" , ", parent.getContentValues().keySet()) + ", "
                    + Message.SHARED_STORAGE + ")");
            for (final var message : List.of(parent, first, other, second)) {
                db.insert(Message.TABLENAME, null, message.getContentValues());
            }
            final var loaded = new ArrayList<Message>();
            try (var cursor = db.rawQuery("select * from messages where " + Message.CONVERSATION + "=?"
                    + DatabaseBackend.TOP_LEVEL + " order by rowid", new String[] {"c1"})) {
                while (cursor.moveToNext()) {
                    loaded.add(Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION));
                }
            }
            assertEquals(List.of(parent.getUuid(), other.getUuid()), loaded.stream().map(Message::getUuid).toList());

            final String[] uuids = {parent.getUuid(), other.getUuid()};
            try (var cursor = db.rawQuery(DatabaseBackend.childrenSql(uuids.length), uuids)) {
                DatabaseBackend.attachChildren(ApplicationProvider.getApplicationContext(), cursor, loaded);
            }
            final var children = loaded.get(0).getChildren();
            assertEquals(List.of(first.getUuid(), second.getUuid()), children.stream().map(Message::getUuid).toList());
            assertEquals("https://example.org/b.jpg|20", children.get(0).getBody());
            assertEquals(parent.getUuid(), children.get(0).getParentUuid());
            assertTrue(children.get(1).isOOb());
            assertTrue(loaded.get(1).getChildren().isEmpty());
            // a message with further files takes no correction: it would change the uuid they name
            assertEquals(false, loaded.get(0).acceptMessageCorrection());

            // a backup's further file whose message is erased, elsewhere or a file itself is dropped
            final var erased = file("https://example.org/e.jpg", null);
            erased.setType(Message.TYPE_HIDDEN);
            final var elsewhere = new Message(new Conversation("c2", "Bob", null, "a1", null, 0,
                    Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null)),
                    "https://example.org/x.jpg", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
            elsewhere.setParentUuid(parent.getUuid());
            for (final var message : List.of(erased, file("https://example.org/f.jpg", erased), elsewhere,
                    file("https://example.org/g.jpg", first), file("https://example.org/h.jpg", other))) {
                db.insert(Message.TABLENAME, null, message.getContentValues());
            }
            db.execSQL(eu.siacs.conversations.worker.ImportBackupWorker.DROP_UNLINKED_FILES);
            assertEquals(6, count(db)); // parent, its two files, other, its file, erased

            // deleteMessage's statement
            db.delete(Message.TABLENAME, DatabaseBackend.MESSAGE_AND_CHILDREN, new String[] {parent.getUuid(), parent.getUuid()});
            assertEquals(3, count(db)); // other, its file, erased
        }
    }

    @Test
    public void aDelayedSourceCanFindItsStoredAnnounceAndChild() {
        final var parent = file("", null);
        parent.setRemoteMsgId("announce");
        parent.setServerMsgId("room-announce");
        parent.setSfsId("f1");
        final var child = file("", parent);
        child.setSfsId("f2");
        child.setRemoteMsgId("child-id");
        try (var db = SQLiteDatabase.create(null)) {
            createMessages(db, parent);
            db.insertOrThrow(Message.TABLENAME, null, parent.getContentValues());
            db.insertOrThrow(Message.TABLENAME, null, child.getContentValues());
            final var context = ApplicationProvider.getApplicationContext();
            try (var cursor = db.rawQuery(DatabaseBackend.albumAnnounceSql(false),
                    new String[] {CONVERSATION.getUuid(), "announce", "announce"})) {
                assertTrue(cursor.moveToFirst());
                final var restored = Message.fromCursor(context, cursor, CONVERSATION);
                assertEquals(parent.getUuid(), restored.getUuid());
                try (var children = db.rawQuery(DatabaseBackend.childrenSql(1),
                        new String[] {restored.getUuid()})) {
                    DatabaseBackend.attachChildren(context, children, List.of(restored));
                }
                assertEquals("f2", restored.getChildren().get(0).getSfsId());
                assertTrue(restored.getChildren().get(0).isAwaitingSource());
            }
            try (var cursor = db.rawQuery(DatabaseBackend.albumAnnounceSql(false),
                    new String[] {"another-chat", "announce", "announce"})) {
                assertFalse(cursor.moveToFirst());
            }
            try (var cursor = db.rawQuery(DatabaseBackend.albumAnnounceSql(false),
                    new String[] {CONVERSATION.getUuid(), "child-id", "child-id"})) {
                assertFalse(cursor.moveToFirst());
            }
            try (var cursor = db.rawQuery(DatabaseBackend.albumAnnounceSql(true),
                    new String[] {CONVERSATION.getUuid(), "room-announce"})) {
                assertTrue(cursor.moveToFirst());
                assertEquals(parent.getUuid(), cursor.getString(cursor.getColumnIndexOrThrow(Message.UUID)));
            }
        }
    }

    @Test
    public void aStoredReceiptResolvesOnlyItsSentAlbumInTheSameChat() {
        final var sent = new Message(CONVERSATION, "", Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        sent.setSfsId("legacy-local-source");
        final var child = new Message(CONVERSATION, "", Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        child.setParentUuid(sent.getUuid());
        child.setSfsId("child-file-id");
        child.setSfsSourceId("child-source-stanza");
        final var received = file("", null);
        received.setSfsId("incoming-source");
        try (var db = SQLiteDatabase.create(null)) {
            createMessages(db, sent);
            for (final var message : List.of(sent, child, received)) {
                db.insertOrThrow(Message.TABLENAME, null, message.getContentValues());
            }
            for (final var id : List.of("child-source-stanza", "legacy-local-source")) {
                try (var cursor = db.rawQuery(DatabaseBackend.sentAlbumSql(),
                        new String[] {CONVERSATION.getUuid(), id})) {
                    assertTrue(cursor.moveToFirst());
                    assertEquals(sent.getUuid(), cursor.getString(cursor.getColumnIndexOrThrow(Message.UUID)));
                }
            }
            for (final var id : List.of("incoming-source", "child-file-id")) {
                try (var cursor = db.rawQuery(DatabaseBackend.sentAlbumSql(),
                        new String[] {CONVERSATION.getUuid(), id})) {
                    assertFalse(cursor.moveToFirst());
                }
            }
            try (var cursor = db.rawQuery(DatabaseBackend.sentAlbumSql(),
                    new String[] {"another-chat", "child-source-stanza"})) {
                assertFalse(cursor.moveToFirst());
            }
        }
    }

    private static void createMessages(final SQLiteDatabase db, final Message example) {
        db.execSQL("create table messages (" + String.join(" , ", example.getContentValues().keySet())
                + ", " + Message.SHARED_STORAGE + ")");
    }
}
