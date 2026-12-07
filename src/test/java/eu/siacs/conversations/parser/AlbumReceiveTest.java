package eu.siacs.conversations.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import am.cyberhayq.chat.xmpp.StatelessFileShare;
import android.app.Application;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import im.conversations.android.xml.XmlElementReader;
import java.io.IOException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: an album in the XEP-0447 example 7 shape, an announce and then one source per file. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class AlbumReceiveTest {

    private static Conversation conversation(final int mode) {
        return new Conversation("c1", "Alice", null, "a1", null, 0, Conversation.STATUS_AVAILABLE, mode,
                Conversation.Attributes.parse(null));
    }

    private static im.conversations.android.xmpp.model.stanza.Message stanza(final String inner) {
        try {
            return XmlElementReader.read(
                    "<message xmlns='jabber:client' type='chat'>" + inner + "</message>",
                    im.conversations.android.xmpp.model.stanza.Message.class);
        } catch (final IOException e) {
            throw new AssertionError(e);
        }
    }

    /** A received announce of two files, as the parser stores it. */
    private static Message announce(final Conversation conversation) {
        final var announced =
                StatelessFileShare.announced(stanza(
                        "<file-sharing xmlns='urn:xmpp:sfs:0' id='f1'><file xmlns='urn:xmpp:file:metadata:0'>"
                                + "<name>a.jpg</name></file></file-sharing>"
                                + "<file-sharing xmlns='urn:xmpp:sfs:0' id='f2'><file xmlns='urn:xmpp:file:metadata:0'>"
                                + "<name>b.pdf</name></file></file-sharing>"));
        final var message = new Message(conversation, "", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setRemoteMsgId("a1");
        MessageParser.setAnnouncedFiles(message, announced);
        conversation.add(message);
        return message;
    }

    private static StatelessFileShare.AttachedSource source(final String announce, final String file, final String url) {
        return StatelessFileShare.attachedSource(stanza(
                "<attach-to xmlns='urn:xmpp:message-attaching:1' id='" + announce + "'/>"
                        + "<sources xmlns='urn:xmpp:sfs:0' id='" + file + "'>"
                        + "<url-data xmlns='http://jabber.org/protocol/url-data' target='" + url + "'/></sources>"));
    }

    private static Message fileFor(final Conversation conversation, final StatelessFileShare.AttachedSource source,
            final boolean groupChat, final int status, final String occupantId) {
        final var announce =
                MessageParser.sourceAnnounce(conversation, source.getAnnounceId(), groupChat, status, occupantId);
        return announce == null ? null : MessageParser.sourceFile(announce, source);
    }

    @Test
    public void anAnnounceStoresFilesWaitingForTheirSources() {
        final var parent = announce(conversation(Conversational.MODE_SINGLE));
        assertEquals("f1", parent.getSfsId());
        assertEquals("a.jpg", parent.getFileName());
        assertTrue(parent.isAwaitingSource());
        final var child = parent.getChildren().get(0);
        assertEquals("f2", child.getSfsId());
        assertEquals("b.pdf", child.getFileName());
        assertEquals(parent.getUuid(), child.getParentUuid());
        assertTrue(child.isAwaitingSource());
    }

    @Test
    public void aMatchingSourceFindsItsFile() {
        final var conversation = conversation(Conversational.MODE_SINGLE);
        final var parent = announce(conversation);
        final var child = parent.getChildren().get(0);
        final var source = source("a1", "f2", "https://example.org/b.pdf");
        assertSame(child, fileFor(conversation, source, false, Message.STATUS_RECEIVED, null));
        // once filled, any source for it (a replay, a normalised URL, a second source) finds it
        // to be dropped, never a standalone file
        child.setBody("https://example.org/b.pdf");
        assertSame(child, fileFor(conversation, source, false, Message.STATUS_RECEIVED, null));
        assertSame(child, fileFor(conversation, source("a1", "f2", "https://EXAMPLE.org:443/b.pdf"), false,
                Message.STATUS_RECEIVED, null));
    }

    @Test
    public void unknownAnnounceFileOrSenderIsNoMatch() {
        final var conversation = conversation(Conversational.MODE_SINGLE);
        announce(conversation);
        assertNull(fileFor(conversation, source("zz", "f2", "https://example.org/b.pdf"), false,
                Message.STATUS_RECEIVED, null));
        assertNull(fileFor(conversation, source("a1", "f9", "https://example.org/b.pdf"), false,
                Message.STATUS_RECEIVED, null));
        // our own message (another device) never fills the peer's announce
        assertNull(fileFor(conversation, source("a1", "f2", "https://example.org/b.pdf"), false,
                Message.STATUS_SEND, null));
        // nor does the peer reach an album we sent
        final var sent = new Message(conversation, "https://example.org/mine.jpg", Message.ENCRYPTION_NONE,
                Message.STATUS_SEND);
        sent.setSfsId("s1");
        conversation.add(sent);
        assertNull(fileFor(conversation, source(sent.getUuid(), "s1", "https://example.org/x.jpg"), false,
                Message.STATUS_RECEIVED, null));
        // while still ours (a source of our album sent to ourselves, before the parser flips it to
        // received) it matches our album and is dropped
        assertSame(sent, fileFor(conversation, source(sent.getUuid(), "s1", "https://example.org/mine.jpg"),
                false, Message.STATUS_SEND, null));
        // an ordinary message with that id is no announce
        final var plain = new Message(conversation, "hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        plain.setRemoteMsgId("p1");
        conversation.add(plain);
        assertNull(fileFor(conversation, source("p1", "f2", "https://example.org/b.pdf"), false,
                Message.STATUS_RECEIVED, null));
    }

    @Test
    public void inARoomTheOccupantIdMakesTheSender() {
        final var room = conversation(Conversational.MODE_MULTI);
        final var parent = announce(room);
        parent.setServerMsgId("stanza-1");
        parent.setOccupantId("o1");
        final var source = source("stanza-1", "f1", "https://example.org/a.jpg");
        assertSame(parent, fileFor(room, source, true, Message.STATUS_RECEIVED, "o1"));
        assertNull(fileFor(room, source, true, Message.STATUS_RECEIVED, "o2"));
        assertNull(fileFor(room, source, true, Message.STATUS_RECEIVED, null));
        // a room names it by the stanza id it assigned, not the sender's id
        assertNull(fileFor(room, source("a1", "f1", "https://example.org/a.jpg"), true, Message.STATUS_RECEIVED, "o1"));
        parent.setOccupantId(null);
        assertNull(fileFor(room, source, true, Message.STATUS_RECEIVED, "o1"));
    }

    @Test
    public void sourceIdsUseTheMessageIdInChatAndTheRoomIdInGroupchat() {
        assertEquals("source", MessageParser.sourceStanzaId("source", "origin", "archive", false));
        assertEquals("room-source", MessageParser.sourceStanzaId("source", "origin", "room-source", true));
        assertNull(MessageParser.sourceStanzaId("source", "origin", null, true));
    }

    @Test
    public void aPrivateSourceOnlyMatchesItsOccupantsPrivateAnnounce() {
        final var room = conversation(Conversational.MODE_MULTI);
        final var parent = announce(room);
        parent.setOccupantId("o1");
        final var source = source("a1", "f1", "https://example.org/a.jpg");
        assertNull(fileFor(room, source, false, Message.STATUS_RECEIVED, "o1"));
        parent.setType(Message.TYPE_PRIVATE);
        assertSame(parent, fileFor(room, source, false, Message.STATUS_RECEIVED, "o1"));
        assertNull(fileFor(room, source, false, Message.STATUS_RECEIVED, "o2"));
        assertNull(fileFor(room, source, false, Message.STATUS_SEND, "o1"));
    }
}
