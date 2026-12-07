package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Edit;
import eu.siacs.conversations.entities.Message;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: Message.UNSTYLED (XEP-0393), added by database step 62. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class UnstyledColumnTest {

    private static final Conversation CONVERSATION = new Conversation("c1", "Alice", null, "a1", null, 0,
            Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));

    @Test
    public void step62KeepsOldRowsStyledAndStoresTheFlag() {
        final var old = new Message(CONVERSATION, "*old*", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        final var unstyled = new Message(CONVERSATION, "*plain*", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        unstyled.setUnstyled(true);
        try (var db = SQLiteDatabase.create(null)) {
            // a version 61 table: every column but the new one
            final var columns = new ArrayList<>(old.getContentValues().keySet());
            columns.remove(Message.UNSTYLED);
            db.execSQL("create table messages (" + String.join(" , ", columns) + ", " + Message.SHARED_STORAGE + ")");
            final var oldValues = old.getContentValues();
            oldValues.remove(Message.UNSTYLED);
            db.insert(Message.TABLENAME, null, oldValues);

            db.execSQL(DatabaseBackend.ADD_UNSTYLED);
            db.insert(Message.TABLENAME, null, unstyled.getContentValues());

            final var loaded = new ArrayList<Boolean>();
            try (var cursor = db.rawQuery("select * from messages order by rowid", null)) {
                while (cursor.moveToNext()) {
                    loaded.add(Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION)
                            .isUnstyled());
                }
            }
            assertEquals(List.of(false, true), loaded);
        }
    }

    @Test
    public void eachEditKeepsItsFlagAfterReload() {
        final var message = new Message(CONVERSATION, "> original", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setRemoteMsgId("original");
        message.setUnstyled(true);
        final var styled = new Message(CONVERSATION, "*second*", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        styled.setRemoteMsgId("styled");
        assertTrue(message.putEdited(styled));
        assertFalse(message.isUnstyled());
        final var unstyled = new Message(CONVERSATION, "> latest", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        unstyled.setRemoteMsgId("unstyled");
        unstyled.setUnstyled(true);
        assertTrue(message.putEdited(unstyled));
        assertTrue(message.isUnstyled());

        final var values = message.getContentValues();
        values.putNull(Message.SHARED_STORAGE);
        final var columns = values.keySet().toArray(String[]::new);
        try (var cursor = new MatrixCursor(columns)) {
            final var row = cursor.newRow();
            for (final var column : columns) {
                row.add(values.get(column));
            }
            assertTrue(cursor.moveToFirst());
            final var loaded = Message.fromCursor(ApplicationProvider.getApplicationContext(), cursor, CONVERSATION);
            assertEquals(List.of("> original", "*second*", "> latest"),
                    loaded.getVersionsAsMessages().stream().map(Message::getBody).toList());
            assertEquals(List.of(true, false, true),
                    loaded.getVersionsAsMessages().stream().map(Message::isUnstyled).toList());
        }
    }

    @Test
    public void olderEditJsonDefaultsToStyled() {
        final var edits = Edit.ofString("""
                [{"id":"old","body":"*text*","encryption":0}]
                """);
        assertFalse(edits.get(0).asBodyVersion().unstyled());
    }
}
