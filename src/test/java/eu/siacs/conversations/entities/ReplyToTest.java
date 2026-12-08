package eu.siacs.conversations.entities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReplyToTest {

    @Test
    public void stripsTheFallbackCountingCodePoints() {
        // "> 👍\n" is 4 code points but 5 UTF-16 chars
        final var reply = new ReplyTo("id1", "a@example.com", 0, 4);
        assertEquals("Thanks", reply.stripFallback("> 👍\nThanks"));
    }

    @Test
    public void leavesTheBodyWhenTheRangeDoesNotFit() {
        final var reply = new ReplyTo("id1", null, 0, 50);
        assertEquals("short", reply.stripFallback("short"));
        assertEquals("text", new ReplyTo("id1", null, -1, -1).stripFallback("text"));
    }

    @Test
    public void acceptsOnlyARangeOfQuotedLines() {
        final String body = "> line one\n> 👍\n\nreply text";
        assertTrue(new ReplyTo("id1", null, 0, 16).coversQuote(body));
        // a range reaching into the reply text would hide what the sender wrote
        assertFalse(new ReplyTo("id1", null, 0, 18).coversQuote(body));
        assertFalse(new ReplyTo("id1", null, 0, 5).coversQuote("hello world"));
        // only whole lines at the start: not "> 3, decline" inside the author's text
        assertFalse(new ReplyTo("id1", null, 2, 14).coversQuote("5 > 3, decline"));
        assertFalse(new ReplyTo("id1", null, 0, 8).coversQuote("> a\n> bc text"));
        assertFalse(new ReplyTo("id1", null, 0, 50).coversQuote(body));
        assertFalse(new ReplyTo("id1", null, -1, -1).coversQuote(body));
    }

    @Test
    public void requiresQuotedContentAndAnActualLfAtTheEnd() {
        assertFalse(new ReplyTo("id1", null, 0, 2).coversQuote("\n\nreply"));
        assertFalse(new ReplyTo("id1", null, 0, 5).coversQuote("> a\n\u2028reply"));
        assertTrue(new ReplyTo("id1", null, 0, 5).coversQuote("> a\r\nreply"));
    }

    @Test
    public void survivesTheDatabaseRoundTrip() {
        final var reply = ReplyTo.fromString(ReplyTo.toString(new ReplyTo("id1", "r@c/nick", 0, 7)));
        assertEquals("id1", reply.id);
        assertEquals("r@c/nick", reply.to);
        assertEquals(7, reply.fallbackEnd);
        assertNull(ReplyTo.fromString(null));
        assertNull(ReplyTo.fromString("not json"));
    }
}
