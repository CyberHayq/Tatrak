package eu.siacs.conversations.entities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tatrak: a reply drops its copy of a message that was deleted. */
public class ForgetQuoteTest {
    private static final Conversation CONVERSATION = new Conversation("c1", "Alice", null, "a1", null, 0,
            Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
    private static final String QUOTE = "> secret\n> more 😀\n";

    private static final java.util.Set<String> PARENT = java.util.Set.of("parent");

    private static Message reply(final String body, final int encryption, final int end) {
        final var message = new Message(CONVERSATION, body, encryption, Message.STATUS_RECEIVED);
        message.setReplyTo(new ReplyTo("parent", "alice@example.com", end < 0 ? -1 : 0, end));
        return message;
    }

    private static int length(final String text) {
        return text.codePointCount(0, text.length());
    }

    @Test
    public void theQuoteGoesAndTheLinkStays() {
        final var message = reply(QUOTE + "> my own quote\nyes", Message.ENCRYPTION_AXOLOTL, length(QUOTE));
        assertTrue(message.forgetQuote(PARENT));
        assertEquals("> my own quote\nyes", message.getBody());
        assertEquals("> my own quote\nyes", message.getBodyWithoutReplyFallback());
        final var stored = ReplyTo.fromString(ReplyTo.toString(message.getReplyTo()));
        assertEquals("parent", stored.id);
        assertEquals("alice@example.com", stored.to);
        assertTrue(stored.parentDeleted);
        assertFalse(stored.hasFallback());
        assertFalse("nothing left to do", message.forgetQuote(PARENT));
    }

    @Test
    public void earlierVersionsLoseTheQuoteToo() {
        final var message = reply(QUOTE + "first", Message.ENCRYPTION_NONE, length(QUOTE));
        message.setRemoteMsgId("original");
        message.putEdited(new Message.BodyVersion(QUOTE + "second", Message.ENCRYPTION_NONE, null));
        assertTrue(message.forgetQuote(PARENT));
        assertEquals(java.util.List.of("first", "second"),
                message.getVersionsAsMessages().stream().map(Message::getBody).toList());
    }

    @Test
    public void aReplyWithoutAQuoteIsOnlyMarked() {
        final var message = reply("yes", Message.ENCRYPTION_NONE, -1);
        assertTrue(message.forgetQuote(PARENT));
        assertEquals("yes", message.getBody());
        assertTrue(message.getReplyTo().parentDeleted);
    }

    @Test
    public void ciphertextAndOtherMessagesStay() {
        final var pgp = reply("-----BEGIN PGP MESSAGE-----", Message.ENCRYPTION_PGP, 5);
        assertFalse(pgp.forgetQuote(PARENT));
        assertEquals("-----BEGIN PGP MESSAGE-----", pgp.getBody());
        assertFalse(new Message(CONVERSATION, "> hi", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED).forgetQuote(PARENT));
    }

    @Test
    public void aReplyNamesItsParentByTheIdOfThatKindOfChat() {
        final var parent = new Message(CONVERSATION, "secret", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        parent.setRemoteMsgId("remote");
        parent.setServerMsgId("stanza");
        assertEquals(java.util.Set.of(parent.getUuid(), "remote"), parent.getReplyIds());
        final var room = new Message(new Conversation("r1", "Room", null, "a1", null, 0,
                Conversation.STATUS_AVAILABLE, Conversational.MODE_MULTI, Conversation.Attributes.parse(null)),
                "secret", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        room.setRemoteMsgId("remote");
        assertEquals(java.util.Set.of(), room.getReplyIds());
        room.setServerMsgId("stanza");
        assertEquals(java.util.Set.of("stanza"), room.getReplyIds());
    }

    /** A correction received from the other side, as MessageParser applies it. */
    private static void correct(final Message message, final String body, final String id, final ReplyTo replyTo) {
        final var correction = new Message(CONVERSATION, body, Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        correction.setRemoteMsgId(id);
        assertTrue(message.putEdited(correction));
        message.setReplyTo(replyTo);
    }

    private static java.util.List<String> versions(final Message message) {
        // through the stored form
        return Edit.ofString(im.conversations.android.json.Services.GSON.toJson(message.edits)).stream()
                .map(Edit::body).toList();
    }

    @Test
    public void aQuoteTheAuthorTypedStaysInEarlierVersions() {
        final var message = new Message(CONVERSATION, "> my own line\nfirst", Message.ENCRYPTION_NONE, Message.STATUS_RECEIVED);
        message.setRemoteMsgId("original");
        correct(message, QUOTE + "second", "c1", new ReplyTo("parent", null, 0, length(QUOTE)));
        assertTrue(message.forgetQuote(PARENT));
        assertEquals("second", message.getBody());
        assertEquals("> my own line\nfirst", versions(message).get(0));
    }

    @Test
    public void aReplayFromTheArchiveIsStillFound() {
        final var replayed = reply(QUOTE + "yes", Message.ENCRYPTION_NONE, length(QUOTE));
        replayed.setRemoteMsgId("0f0d8c3e-8c6a-4f0e-9d0b-3f1f0b5f2a11");
        replayed.setCounterpart(eu.siacs.conversations.xmpp.Jid.of("alice@example.com/phone"));
        final var stored = reply(QUOTE + "yes", Message.ENCRYPTION_NONE, length(QUOTE));
        stored.setRemoteMsgId(replayed.getRemoteMsgId());
        stored.setCounterpart(replayed.getCounterpart());
        assertTrue(stored.similar(replayed));
        assertTrue(stored.forgetQuote(PARENT));
        assertTrue("its quote was cut", stored.similar(replayed));
        stored.eraseContent();
        assertTrue("it was deleted", stored.similar(replayed));
        final var other = reply("other", Message.ENCRYPTION_NONE, -1);
        other.setCounterpart(replayed.getCounterpart());
        other.setRemoteMsgId("1f0d8c3e-8c6a-4f0e-9d0b-3f1f0b5f2a11");
        assertFalse(stored.similar(other));
    }

    @Test
    public void anEarlierVersionThatAnsweredAnotherMessageLosesItsOwnQuoteOnly() {
        final var message = reply(QUOTE + "first", Message.ENCRYPTION_NONE, length(QUOTE));
        message.setRemoteMsgId("original");
        correct(message, "> other\nsecond", "c1", new ReplyTo("b", null, 0, 8));
        assertTrue(message.forgetQuote(PARENT));
        assertEquals("> other\nsecond", message.getBody());
        assertFalse(message.getReplyTo().parentDeleted);
        assertEquals("first", versions(message).get(0));
        assertFalse("nothing left to do", message.forgetQuote(PARENT));
        assertTrue(message.forgetQuote(java.util.Set.of("b")));
        assertEquals("second", message.getBody());
    }

    @Test
    public void aVersionStoredWithoutItsReferenceLosesOnlyTheSameQuote() {
        final var message = reply(QUOTE + "now", Message.ENCRYPTION_NONE, length(QUOTE));
        message.edits = java.util.List.of(
                new Edit("a", null, java.time.Instant.EPOCH, QUOTE + "first", Message.ENCRYPTION_NONE, null),
                new Edit("b", null, java.time.Instant.EPOCH, "> mine\nsecond", Message.ENCRYPTION_NONE, null),
                new Edit("c", null, java.time.Instant.EPOCH, null, null, null));
        assertTrue(message.forgetQuote(PARENT));
        assertEquals("first", versions(message).get(0));
        assertEquals("> mine\nsecond", versions(message).get(1));
    }
}
