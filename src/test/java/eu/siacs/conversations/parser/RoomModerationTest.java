package eu.siacs.conversations.parser;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import eu.siacs.conversations.xmpp.Jid;
import im.conversations.android.xmpp.model.retraction.Retract;
import im.conversations.android.xmpp.model.stanza.Message;
import org.junit.Test;

/** Tatrak: only the room itself may moderate (XEP-0425), live or from its archive. */
public class RoomModerationTest {

    private static Message retraction(final String from) {
        final var packet = new Message(Message.Type.GROUPCHAT);
        packet.setFrom(Jid.of(from));
        packet.addExtension(new Retract("s-1"));
        return packet;
    }

    @Test
    public void onlyTheRoomsBareJidModerates() {
        final var room = Jid.of("room@muc.example");
        assertTrue(MessageParser.isRoomModeration(retraction("room@muc.example"), room));
        // an occupant, or a packet relayed by someone else than the room
        assertFalse(MessageParser.isRoomModeration(retraction("room@muc.example/mallory"), room));
        assertFalse(MessageParser.isRoomModeration(retraction("room@muc.example"), Jid.of("room@muc.example/mallory")));
        assertFalse(MessageParser.isRoomModeration(retraction("room@muc.example"), null));
        // a 1:1 chat stanza from a bare JID is not a moderation
        final var chat = new Message(Message.Type.CHAT);
        chat.setFrom(room);
        chat.addExtension(new Retract("s-1"));
        assertFalse(MessageParser.isRoomModeration(chat, room));
        final var plain = new Message(Message.Type.GROUPCHAT);
        plain.setFrom(room);
        assertFalse(MessageParser.isRoomModeration(plain, room));
    }
}
