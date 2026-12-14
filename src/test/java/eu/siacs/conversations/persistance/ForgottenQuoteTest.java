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
import eu.siacs.conversations.entities.ReplyTo;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: the text of a deleted message stays neither in stored replies nor in the search index. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class ForgottenQuoteTest {
    private static final String QUOTE = "> zebrasecret\n";

    private static final String IDS = "[\"parent\",\"edit\"]";

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private static Conversation conversation(final String uuid, final int mode) {
        return new Conversation(uuid, "Alice", null, "a1", null, 0,
                Conversation.STATUS_AVAILABLE, mode, Conversation.Attributes.parse(null));
    }

    private static Message message(final Conversation conversation, final String body, final String repliesTo) {
        final var message = new Message(conversation, body, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        if (repliesTo != null) message.setReplyTo(new ReplyTo(repliesTo, null, 0, QUOTE.length()));
        return message;
    }

    private static SQLiteDatabase database(final Message... messages) {
        final var db = SQLiteDatabase.create(null);
        db.execSQL("create table messages (" + String.join(",", messages[0].getContentValues().keySet()) + ","
                + Message.SHARED_STORAGE + ")");
        for (final var message : messages) db.insertOrThrow(Message.TABLENAME, null, message.getContentValues());
        return db;
    }

    @Test
    public void findsTheStoredRepliesOfThisChatOnly() {
        final var chat = conversation("c1", Conversational.MODE_SINGLE);
        final var reply = message(chat, QUOTE + "yes", "parent");
        final var toEdit = message(chat, QUOTE + "no", "edit");
        // answers another message since it was corrected; the earlier version still has the quote
        final var corrected = message(chat, QUOTE + "maybe", "parent");
        corrected.setRemoteMsgId("original");
        corrected.putEdited(new Message.BodyVersion("maybe", Message.ENCRYPTION_NONE, null));
        corrected.setReplyTo(new ReplyTo("b", null, -1, -1));
        try (var db = database(reply, toEdit, corrected, message(chat, "plain", null),
                message(chat, QUOTE + "other", "someone else's"),
                message(conversation("c2", Conversational.MODE_SINGLE), QUOTE + "elsewhere", "parent"))) {
            // a row with a broken reply must not fail the whole query
            db.execSQL("insert into messages(uuid, conversationUuid, replyTo) values('broken', 'c1', '{')");
            try (var cursor = db.rawQuery(DatabaseBackend.REPLIES, new String[] {"c1", IDS, IDS})) {
                assertEquals(3, cursor.getCount());
                cursor.moveToFirst();
                final var stored = Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, chat);
                assertEquals(reply.getUuid(), stored.getUuid());
                assertTrue(stored.forgetQuote(java.util.Set.of("parent", "edit")));
                db.update(Message.TABLENAME, DatabaseBackend.quoteValues(stored), "uuid=?",
                        new String[] {stored.getUuid()});
            }
            try (var cursor = db.rawQuery("select * from messages where uuid=?", new String[] {reply.getUuid()})) {
                cursor.moveToFirst();
                final var stored = Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, chat);
                assertEquals("yes", stored.getBody());
                assertTrue(stored.getReplyTo().parentDeleted);
            }
        }
    }

    private static boolean erasedParent(final SQLiteDatabase db, final Message reply) {
        try (var cursor = db.rawQuery(DatabaseBackend.erasedParentSql(reply), DatabaseBackend.erasedParentArgs(reply))) {
            return cursor.moveToFirst();
        }
    }

    @Test
    public void aLateReplyFindsItsErasedParent() {
        final var chat = conversation("c1", Conversational.MODE_SINGLE);
        final var room = conversation("r1", Conversational.MODE_MULTI);
        final var gone = message(chat, "zebrasecret", null);
        gone.setRemoteMsgId("gone");
        gone.eraseContent();
        final var hidden = message(chat, "zebrasecret", null);
        hidden.eraseContent();
        hidden.setType(Message.TYPE_HIDDEN);
        final var kept = message(chat, "hello", null);
        kept.setRemoteMsgId("kept");
        final var inRoom = message(room, "zebrasecret", null);
        inRoom.setRemoteMsgId("sender-id");
        inRoom.setServerMsgId("stanza-id");
        final var correction = message(room, "zebrasecret 2", null);
        correction.setRemoteMsgId("correction");
        correction.setServerMsgId("correction-stanza-id");
        assertTrue(inRoom.putEdited(correction));
        inRoom.eraseContent();
        try (var db = database(gone, hidden, kept, inRoom)) {
            assertTrue(erasedParent(db, message(chat, QUOTE, "gone")));
            assertTrue(erasedParent(db, message(chat, QUOTE, hidden.getUuid())));
            assertFalse(erasedParent(db, message(chat, QUOTE, "kept")));
            assertFalse(erasedParent(db, message(room, QUOTE, "gone")));
            assertTrue(erasedParent(db, message(room, QUOTE, "stanza-id")));
            assertTrue(erasedParent(db, message(room, QUOTE, "correction-stanza-id")));
            // in a room any participant can choose a sender id; only the room's id counts
            assertFalse(erasedParent(db, message(room, QUOTE, "sender-id")));
        }
    }

    private static boolean contains(final File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1).contains("zebrasecret");
    }

    private static String statement(final String name) throws Exception {
        final var field = DatabaseBackend.class.getDeclaredField(name);
        field.setAccessible(true);
        return (String) field.get(null);
    }

    @Test
    public void optimizingTheIndexRemovesTheWordsFromTheFile() throws Exception {
        final var file = folder.newFile("index.db");
        try (var db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            db.rawQuery("PRAGMA secure_delete=ON", null).close();
            db.execSQL("CREATE TABLE messages(uuid TEXT PRIMARY KEY, body TEXT)");
            for (final var name : List.of("CREATE_MESSAGE_INDEX_TABLE", "CREATE_MESSAGE_INSERT_TRIGGER",
                    "CREATE_MESSAGE_UPDATE_TRIGGER", "CREATE_MESSAGE_DELETE_TRIGGER")) {
                db.execSQL(statement(name));
            }
            db.execSQL("INSERT INTO messages VALUES('m1','zebrasecret')");
            db.execSQL("INSERT INTO messages VALUES('m2','something else')");
            db.execSQL("DELETE FROM messages WHERE uuid='m1'");
        }
        assertTrue("the index alone keeps the word", contains(file));
        try (var db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            db.rawQuery("PRAGMA secure_delete=ON", null).close();
            db.execSQL(DatabaseBackend.OPTIMIZE_MESSAGE_INDEX);
            try (var cursor = db.rawQuery("SELECT uuid FROM messages_index WHERE body MATCH 'something'", null)) {
                assertEquals(1, cursor.getCount());
            }
        }
        assertFalse(contains(file));
    }
}
