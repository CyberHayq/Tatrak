package im.conversations.android.xmpp.model.disco.external;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: XEP-0215 1.0.0, a service without a port is used with the default port. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = android.app.Application.class, sdk = 35)
public class ServicesTest {

    private static Service service(final String type, final String host, final String port) {
        final var service = new Service();
        service.setAttribute("type", type);
        service.setAttribute("host", host);
        service.setAttribute("port", port);
        service.setAttribute("transport", "udp");
        service.setAttribute("username", "u");
        service.setAttribute("password", "p");
        return service;
    }

    @Test
    public void aServiceWithoutAPortKeepsTheDefaultPort() {
        final var services = new Services();
        services.addExtension(service("stun", "stun.example", null));
        services.addExtension(service("turn", "turn.example", "3479"));
        services.addExtension(service("turn", "::1", null));
        services.addExtension(service("turn", "bad.example", "x"));
        services.addExtension(service("turn", "big.example", "70000"));
        final List<String> uris =
                services.getIceServers().stream()
                        .flatMap(s -> s.urls.stream())
                        .collect(Collectors.toList());
        assertEquals(
                List.of(
                        "stun:stun.example",
                        "turn:turn.example:3479?transport=udp",
                        "turn:[::1]?transport=udp"),
                uris);
    }
}
