package eu.siacs.conversations.parser;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import eu.siacs.conversations.xml.Namespace;
import im.conversations.android.xmpp.model.stanza.Message;
import org.junit.Test;

/** Tatrak: XEP-0393 {@code <unstyled xmlns='urn:xmpp:styling:0'/>}. */
public class UnstyledTest {

    @Test
    public void onlyTheStylingNamespaceCounts() {
        final var packet = new Message(Message.Type.CHAT);
        assertFalse(MessageParser.isUnstyled(packet));
        packet.addChild("unstyled", "urn:example:other");
        assertFalse(MessageParser.isUnstyled(packet));
        packet.addChild("unstyled", Namespace.STYLING);
        assertTrue(MessageParser.isUnstyled(packet));
    }
}
