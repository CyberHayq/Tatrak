package eu.siacs.conversations.crypto.sasl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.utils.SSLSockets;
import eu.siacs.conversations.xmpp.Jid;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: while channel binding is required, a stored HT-*-NONE token is not used. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class FastChannelBindingTest {

    private static final List<String> MECHANISMS =
            List.of(ScramSha256Plus.MECHANISM, ScramSha256.MECHANISM);
    private static final List<ChannelBinding> BINDINGS = List.of(ChannelBinding.TLS_EXPORTER);

    private static Account withToken(final String mechanism) {
        final var account = new Account(Jid.of("user@example.com"), "secret");
        account.setFastToken(HashedToken.Mechanism.of(mechanism), "token");
        return account;
    }

    private static SaslMechanism login(final Account account, final boolean require) {
        return new SaslMechanism.Factory(account)
                .of(
                        MECHANISMS,
                        BINDINGS,
                        SaslMechanism.Version.SASL_2,
                        SSLSockets.Version.TLS_1_3,
                        require);
    }

    private static SaslMechanism quickStart(final Account account, final boolean require) {
        return SaslMechanism.ensureAvailable(
                account.getQuickStartMechanism(), SSLSockets.Version.TLS_1_3, require);
    }

    @Test
    public void unboundTokenIsSkippedAndKeptWhileBindingIsRequired() {
        final var account = withToken("HT-SHA-256-NONE");
        assertTrue(login(account, true) instanceof ScramSha256Plus);
        assertNull(quickStart(account, true));
        assertEquals("token", account.getFastToken());
        // binding optional: the token is used as before
        assertTrue(login(account, false) instanceof HashedToken);
        assertNotNull(quickStart(account, false));
    }

    @Test
    public void boundTokenIsUsedWhileBindingIsRequired() {
        final var account = withToken("HT-SHA-256-EXPR");
        assertTrue(login(account, true) instanceof HashedToken);
        assertNotNull(quickStart(account, true));
    }
}
