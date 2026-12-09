package de.gultsch.minidns;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.DataInputStream;
import java.io.EOFException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.minidns.dnsmessage.DnsMessage;
import org.minidns.dnsmessage.Question;
import org.minidns.record.Record;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: a resolver that closes the stream inside a frame fails the query with an EOF. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DNSSocketTest {

    @Test
    public void truncatedFrameFailsTheQueryWithEof() throws Exception {
        try (final var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            final var resolver =
                    new Thread(
                            () -> {
                                try (final var peer = server.accept()) {
                                    final var in = new DataInputStream(peer.getInputStream());
                                    in.readFully(new byte[in.readUnsignedShort()]);
                                    // announce 32 bytes, send 10, close
                                    peer.getOutputStream().write(new byte[] {0, 32});
                                    peer.getOutputStream().write(new byte[10]);
                                } catch (final Exception ignored) {
                                }
                            });
            resolver.start();
            final var socket =
                    DNSSocket.connect(
                            new DNSServer(
                                    server.getInetAddress(), server.getLocalPort(), Transport.TCP));
            final var query =
                    DnsMessage.builder()
                            .setId(7)
                            .addQuestion(new Question("example.com", Record.TYPE.A))
                            .build();
            final var failure =
                    assertThrows(
                            ExecutionException.class,
                            () -> socket.queryAsync(query).get(5, TimeUnit.SECONDS));
            assertTrue(String.valueOf(failure.getCause()), failure.getCause() instanceof EOFException);
            resolver.join(5000);
        }
    }
}
