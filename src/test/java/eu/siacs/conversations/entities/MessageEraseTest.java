package eu.siacs.conversations.entities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import org.junit.Test;

/** Tatrak: a retracted message keeps only its ids and side. */
public class MessageEraseTest {

    @Test
    public void erasedMessageKeepsOnlyIds() {
        final var conversation =
                (Conversational)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Conversational.class},
                                (proxy, method, args) -> null);
        final var message =
                new Message(
                        conversation, "secret", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setServerMsgId("stanza-1");
        message.setRemoteMsgId("remote-1");
        message.setEncryptedBody("cipher");
        message.setCaption("secret caption");
        message.putEdited(new Message.BodyVersion("older secret", Message.ENCRYPTION_NONE, null));
        final boolean edited = message.hasEditHistory();
        final String remoteId = message.getRemoteMsgId();

        message.eraseContent();

        assertEquals(Message.TYPE_RETRACTED, message.getType());
        assertEquals("", message.getBody());
        assertNull(message.getEncryptedBody());
        assertNull(message.getCaption());
        assertNull(message.getRelativeFilePath());
        assertTrue(message.getReactions().isEmpty());
        assertEquals("stanza-1", message.getServerMsgId());
        assertEquals(Message.STATUS_RECEIVED, message.getStatus());
        // the edit ids stay, so a late correction still matches this message
        assertEquals(edited, message.hasEditHistory());
        assertEquals(remoteId, message.getRemoteMsgId());
        assertEquals("", message.getVersionsAsMessages().get(0).getBody());
    }

    /** The steps HttpDownloadConnection takes on a captioned attachment whose file is gone. */
    @Test
    public void captionedAttachmentRefusesCorrectionsThroughItsRedownload() {
        final var conversation =
                new Conversation(
                        "c1", "Alice", null, "a1", null, 0, Conversation.STATUS_AVAILABLE,
                        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
        final var message = new Message(conversation, "https://up.example.com/a.jpg|1000|640|480",
                Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setType(Message.TYPE_IMAGE);
        message.setCaption("look");
        message.setDeleted(true);
        // init(): a deleted attachment is downloaded again as text; cancel() leaves it so
        message.setType(Message.TYPE_TEXT);
        message.setOob(true);
        message.setDeleted(false);
        assertFalse(message.acceptMessageCorrection());
        // without a caption a file offer of known size refuses one too (XEP-0447 review); plain
        // text takes one
        final var plain = new Message(conversation, "https://up.example.com/a.jpg|1000|640|480",
                Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        plain.setOob(true);
        assertFalse(plain.acceptMessageCorrection());
        assertTrue(new Message(conversation, "hello", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED)
                .acceptMessageCorrection());
        // updateImageBounds() after a later download: a file again, the caption still its own
        message.setType(Message.TYPE_FILE);
        assertEquals("look", message.getCaption());
        assertFalse(message.acceptMessageCorrection());
    }

    @Test
    public void messageDeletedForMeIsSkippedInTheChatListPreview() {
        final var conversation =
                new Conversation(
                        "c1", "Alice", null, "a1", null, 0, Conversation.STATUS_AVAILABLE,
                        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
        final var visible =
                new Message(conversation, "hello", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        final var hidden =
                new Message(conversation, "gone", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        hidden.eraseContent();
        hidden.setType(Message.TYPE_HIDDEN);
        conversation.add(visible);
        conversation.add(hidden);

        assertEquals(visible, conversation.getLatestVisibleMessage());
        // catch-up and the history boundary still see the stored row
        assertEquals(hidden, conversation.getLatestMessage());

        visible.setTime(1_000);
        hidden.setTime(3_000);
        final var newer =
                new Conversation(
                        "c2", "Bob", null, "a1", null, 0, Conversation.STATUS_AVAILABLE,
                        Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
        final var later =
                new Message(newer, "hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        later.setTime(2_000);
        newer.add(later);
        assertTrue("sorted by the message the row shows", newer.compareTo(conversation) < 0);
    }
}
