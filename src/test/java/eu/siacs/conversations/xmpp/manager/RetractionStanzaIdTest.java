package eu.siacs.conversations.xmpp.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import com.google.common.base.Strings;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.xmpp.Jid;
import im.conversations.android.xmpp.model.retraction.Retract;
import org.junit.Test;

/** Tatrak: XEP-0424 0.6.0 wants a unique id on the retraction stanza itself. */
public class RetractionStanzaIdTest {

    @Test
    public void everyRetractionHasItsOwnStanzaId() {
        final var to = Jid.of("bob@example.com");
        final var first = ModerationManager.retractionPacket(false, to, "target-1");
        final var second = ModerationManager.retractionPacket(false, to, "target-1");
        assertFalse(Strings.isNullOrEmpty(first.getId()));
        assertNotEquals(first.getId(), second.getId());
        // the stanza id is not the retracted message's id
        assertEquals("target-1", first.getExtension(Retract.class).getId());
        assertNotEquals("target-1", first.getId());
    }

    @Test
    public void albumRetractionsUseTheSourceStanzaId() {
        final var conversation = new Conversation("c1", "Alice", null, "a1", null, 0,
                Conversation.STATUS_AVAILABLE, Conversation.MODE_SINGLE, Conversation.Attributes.parse(null));
        final var source = new Message(conversation, "", Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        source.setSfsId("photo.jpg");
        assertEquals("photo.jpg", ModerationManager.sourceRetractionId(source, false));
        assertNull(ModerationManager.sourceRetractionId(source, true));

        source.setSfsSourceId("adding-photo");
        final var to = Jid.of("bob@example.com");
        final var packet = ModerationManager.retractionPacket(
                false, to, ModerationManager.sourceRetractionId(source, false));
        assertEquals("adding-photo", packet.getExtension(Retract.class).getId());

        source.setSfsSourceId("room-id");
        final var roomPacket = ModerationManager.retractionPacket(
                true, to, ModerationManager.sourceRetractionId(source, true));
        assertEquals("room-id", roomPacket.getExtension(Retract.class).getId());
    }
}
