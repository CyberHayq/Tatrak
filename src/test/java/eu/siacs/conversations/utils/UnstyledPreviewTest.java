package eu.siacs.conversations.utils;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.xmpp.Jid;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: XEP-0393 <unstyled/>, a preview keeps lines that only look like quotes or fences. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class UnstyledPreviewTest {

    private static final Jid PEER = Jid.of("friend@example.com");

    private static Message message(final boolean unstyled) {
        final var account = new Account(Jid.of("tester@example.com"), "secret");
        final var conversation =
                new Conversation(PEER.toString(), account, PEER, Conversation.MODE_SINGLE);
        final var message =
                new Message(
                        conversation,
                        "> total: 10\n```\nnext",
                        Message.ENCRYPTION_NONE,
                        Message.STATUS_RECEIVED);
        message.setUnstyled(unstyled);
        return message;
    }

    @Test
    public void unstyledPreviewKeepsEveryLine() {
        final Context context = ApplicationProvider.getApplicationContext();
        assertEquals(
                "> total: 10 ``` next",
                UIHelper.getMessagePreview(context, message(true)).first.toString());
        assertEquals(
                "> total: 10\n```\nnext",
                UIHelper.getMessagePreview(context, message(true), '\n').first.toString());
    }

    @Test
    public void styledPreviewOmitsQuotesAndFences() {
        final Context context = ApplicationProvider.getApplicationContext();
        assertEquals("next", UIHelper.getMessagePreview(context, message(false)).first.toString());
        assertEquals(
                "next", UIHelper.getMessagePreview(context, message(false), '\n').first.toString());
    }

    @Test
    public void ownCorrectionDropsTheFlag() {
        final var message = message(true);
        message.putEdited(new Message.BodyVersion("fixed", Message.ENCRYPTION_NONE, null));
        assertEquals(false, message.isUnstyled());
    }
}
