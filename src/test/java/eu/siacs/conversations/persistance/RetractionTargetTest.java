package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import java.util.function.Predicate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: XEP-0424 0.6.0, a retraction naming a correction's id retracts the whole message. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class RetractionTargetTest {

    private static Conversation conversation(final String uuid) {
        return new Conversation(uuid, "Alice", null, "a1", null, 0, Conversation.STATUS_AVAILABLE,
                Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
    }

    private static Message message(final Conversation c, final String body, final int status,
            final String remoteId, final String serverId) {
        final var message = new Message(c, body, Message.ENCRYPTION_NONE, status);
        message.setRemoteMsgId(remoteId);
        message.setServerMsgId(serverId);
        return message;
    }

    /** "hi" from the contact, corrected once by c-1 (stanza id s-c1). */
    private static Message corrected(final Conversation c, final int status) {
        final var original = message(c, "hi", status, "origin-1", "s-origin");
        original.putEdited(message(c, "hello", status, "c-1", "s-c1"));
        return original;
    }

    private static final Predicate<Message> ANY = m -> true;
    private static final Predicate<Message> FROM_CONTACT = m -> m.getStatus() == Message.STATUS_RECEIVED;

    @Test
    public void inMemoryAMessageIsFoundByTheIdOfItsCorrection() {
        final var c = conversation("c1");
        final var original = corrected(c, Message.STATUS_RECEIVED);
        c.add(original);
        assertSame(original, c.findMessageWithEditId("c-1", false, FROM_CONTACT));
        assertSame(original, c.findMessageWithEditId("s-c1", true, ANY));
        // a sender's id is not a stanza id, nor the other way round
        assertNull(c.findMessageWithEditId("c-1", true, ANY));
        assertNull(c.findMessageWithEditId("s-c1", false, ANY));
        // putEdited keeps the original as the first version, so its own id matches too
        assertSame(original, c.findMessageWithEditId("origin-1", false, ANY));
        // a message the retracting side may not delete is skipped, so a later one can match
        assertNull(c.findMessageWithEditId("c-1", false, m -> m.getStatus() != Message.STATUS_RECEIVED));
        final var own = corrected(c, Message.STATUS_SEND);
        c.add(own);
        assertSame(own, c.findMessageWithEditId("c-1", false, m -> m.getStatus() == Message.STATUS_SEND));
    }

    @Test
    public void inTheDatabaseOnlyTheCorrectionFieldOfThisChatMatches() {
        final var c1 = conversation("c1");
        final var c2 = conversation("c2");
        // its earlier body is the id itself: "c-1" is in the stored JSON, but not as a correction id
        final var quoting = message(c1, "c-1", Message.STATUS_RECEIVED, "q-1", "s-q1");
        quoting.putEdited(message(c1, "never mind", Message.STATUS_RECEIVED, "q-2", "s-q2"));
        try (var db = SQLiteDatabase.create(null)) {
            final var values = quoting.getContentValues();
            db.execSQL("create table messages (" + String.join(" , ", values.keySet()) + ", "
                    + Message.SHARED_STORAGE + ")");
            db.insert(Message.TABLENAME, null, values);
            assertNull(find(db, c1, "c-1", false, ANY));
            // a row whose edits are not JSON must not fail the query
            final var broken = message(c1, "x", Message.STATUS_RECEIVED, "b-1", "s-b1").getContentValues();
            broken.put(Message.EDITED, "not json");
            db.insert(Message.TABLENAME, null, broken);
            db.insert(Message.TABLENAME, null, corrected(c2, Message.STATUS_RECEIVED).getContentValues());
            db.insert(Message.TABLENAME, null, corrected(c1, Message.STATUS_RECEIVED).getContentValues());
            assertEquals("origin-1", find(db, c1, "c-1", false, FROM_CONTACT).getRemoteMsgId());
            assertEquals("s-origin", find(db, c1, "s-c1", true, ANY).getServerMsgId());
            assertNull(find(db, c1, "s-c1", false, ANY));
            assertNull(find(db, c1, "c-1", false, m -> false));
            assertNull(find(db, conversation("c3"), "c-1", false, ANY));
            // an id with characters Gson escapes (a<b is written a\u003cb), and one written
            // literally, as a restored monocles backup (org.json) stores it
            final var escaped = message(c1, "hi", Message.STATUS_RECEIVED, "e-1", null);
            escaped.putEdited(message(c1, "hello", Message.STATUS_RECEIVED, "a<b", null));
            db.insert(Message.TABLENAME, null, escaped.getContentValues());
            assertEquals("e-1", find(db, c1, "a<b", false, ANY).getRemoteMsgId());
            final var literal = message(c1, "hi", Message.STATUS_RECEIVED, "l-1", null).getContentValues();
            literal.put(Message.EDITED, "[{\"id\":\"x<y\",\"body\":\"hi\"}]");
            db.insert(Message.TABLENAME, null, literal);
            assertEquals("l-1", find(db, c1, "x<y", false, ANY).getRemoteMsgId());
        }
    }

    private static Message find(final SQLiteDatabase db, final Conversation c, final String id,
            final boolean byServerId, final Predicate<Message> eligible) {
        final String[] args = {c.getUuid(), id};
        try (var cursor = db.rawQuery(DatabaseBackend.editIdSql(byServerId), args)) {
            return DatabaseBackend.withEditId(ApplicationProvider.getApplicationContext(), cursor, c,
                    id, byServerId, eligible);
        }
    }
}
