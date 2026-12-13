package eu.siacs.conversations.xmpp.manager;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import eu.siacs.conversations.xml.Namespace;
import im.conversations.android.xmpp.model.disco.info.Identity;
import im.conversations.android.xmpp.model.disco.info.InfoQuery;
import java.util.List;
import org.junit.Test;

public class ActivityInviteRoomTest {
    @Test
    public void publicNonAnonymousRoomRequiresConfirmation() {
        assertTrue(MultiUserChatManager.requiresActivityInviteConfirmation(room("muc_nonanonymous")));
        assertFalse(MultiUserChatManager.requiresActivityInviteConfirmation(
                room("muc_nonanonymous", "muc_membersonly")));
        assertFalse(MultiUserChatManager.requiresActivityInviteConfirmation(room("muc_semianonymous")));
    }

    @Test
    public void unknownAnonymityIsNotTreatedAsAnonymous() {
        assertThrows(IllegalStateException.class,
                () -> MultiUserChatManager.requiresActivityInviteConfirmation(room()));
    }

    private static InfoQuery room(final String... features) {
        final var identity = new Identity();
        identity.setCategory("conference");
        identity.setType("text");
        final var all = new java.util.ArrayList<>(List.of(features));
        all.add(Namespace.MUC);
        return new InfoQuery(List.of(identity), all);
    }
}
