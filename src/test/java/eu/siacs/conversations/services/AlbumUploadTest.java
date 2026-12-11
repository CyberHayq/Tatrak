package eu.siacs.conversations.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Application;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.Transferable;
import eu.siacs.conversations.http.HttpConnectionManager;
import eu.siacs.conversations.http.HttpUploadConnection;
import eu.siacs.conversations.xmpp.Jid;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: an album (XEP-0447) is sent once every upload succeeded, or failed once by the first failure. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class AlbumUploadTest {

    public static class TestService extends XmppConnectionService {
        final List<Message> uploads = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        private final HttpConnectionManager http = new HttpConnectionManager(this) {
            @Override
            public void createNewUploadConnection(final Message message, final boolean delay) {
                uploads.add(message);
            }
        };

        @Override
        public HttpConnectionManager getHttpConnectionManager() {
            return http;
        }

        @Override
        public void sendMessage(final Message message) {
            events.add("send " + message.getUuid());
        }

        @Override
        public void resendMessage(final Message message, final boolean delay) {
            events.add("send " + message.getUuid());
        }

        @Override
        public void markMessage(final Message message, final int status, final String error) {
            events.add("failed " + message.getUuid() + " " + error);
        }
    }

    private static final Conversation CONVERSATION = new Conversation("c1", "Alice", null, "a1", null, 0,
            Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));

    /** A parent and two children; the first child is already uploaded (a retry). */
    private static Message album() {
        final var parent = file("");
        final var uploaded = file("https://example.org/b.jpg|10");
        final var missing = file("");
        for (final var child : List.of(uploaded, missing)) child.setParentUuid(parent.getUuid());
        parent.setChildren(List.of(uploaded, missing));
        CONVERSATION.add(parent);
        return parent;
    }

    private static Message file(final String body) {
        final var file = new Message(CONVERSATION, body, Message.ENCRYPTION_NONE, Message.STATUS_WAITING);
        file.setType(Message.TYPE_FILE);
        file.setSfsId(java.util.UUID.randomUUID().toString());
        return file;
    }

    private static TestService service() {
        return Robolectric.buildService(TestService.class).get();
    }

    @Test
    public void onlyTheMissingFilesUploadAndTheAlbumGoesOutOnce() {
        final var service = service();
        final var parent = album();
        final var missing = parent.getChildren().get(1);
        service.uploadAlbum(parent, false);
        assertEquals(List.of(parent, missing), service.uploads);
        // the parent's URL alone is not enough
        parent.setBody("https://example.org/a.pdf|5");
        service.albumFileUploaded(parent, false);
        assertEquals(List.of(), service.events);
        missing.setBody("https://example.org/c.pdf|5");
        service.albumFileUploaded(missing, false);
        service.albumFileUploaded(missing, false); // a late duplicate sends nothing more
        assertEquals(List.of("send " + parent.getUuid()), service.events);
    }

    @Test
    public void oneFailureFailsTheAlbumOnceAndCancelsTheOthers() {
        final var service = service();
        final var parent = album();
        final var missing = parent.getChildren().get(1);
        final var cancelled = new ArrayList<Message>();
        parent.setTransferable(cancelling(cancelled, parent));
        missing.setTransferable(cancelling(cancelled, missing));
        service.uploadAlbum(parent, false);
        service.albumFileFailed(missing, "too big");
        service.albumFileFailed(parent, Message.ERROR_MESSAGE_CANCELLED); // the cancel reports back
        parent.setBody("https://example.org/a.pdf|5");
        service.albumFileUploaded(parent, false); // a late success sends nothing
        assertEquals(List.of(parent), cancelled);
        assertEquals(List.of("failed " + parent.getUuid() + " too big"), service.events);
    }

    @Test
    public void everyAlbumRowIsAddressedToThePeerBeforeItIsStored() {
        final var chat = new Conversation("c2", "Bob", null, "a1", Jid.of("bob@example.org/phone"), 0,
                Conversation.STATUS_AVAILABLE, Conversational.MODE_SINGLE, Conversation.Attributes.parse(null));
        final var files = new ArrayList<Message>();
        for (int i = 0; i < 3; i++) {
            final var file = new Message(chat, "", Message.ENCRYPTION_NONE);
            file.setCounterpart(null); // as prepareFileMessage leaves it (no next counterpart in a chat)
            files.add(file);
        }
        service().sendAlbum(files);
        for (final var file : files) {
            assertEquals(Jid.of("bob@example.org"), file.getCounterpart());
            assertEquals(file.getSfsId(), file.getSfsSourceId());
        }
    }

    @Test
    public void aCancelledUploadFailsItsAlbumAtOnceAndItsLateCallbackIsIgnored() throws Exception {
        final var service = service();
        final var parent = album();
        final var missing = parent.getChildren().get(1);
        service.uploadAlbum(parent, false);
        final var old = new HttpUploadConnection(missing, service.getHttpConnectionManager());
        missing.setTransferable(old);
        old.cancel();
        assertNull(missing.getTransferable());
        assertEquals(List.of("failed " + parent.getUuid() + " " + Message.ERROR_MESSAGE_CANCELLED),
                service.events);
        // Retry: a new attempt runs; the old one's late failure must not fail or clear it
        service.events.clear();
        service.uploadAlbum(parent, false);
        final var current = new HttpUploadConnection(missing, service.getHttpConnectionManager());
        missing.setTransferable(current);
        final var fail = HttpUploadConnection.class.getDeclaredMethod("fail", String.class);
        fail.setAccessible(true);
        fail.invoke(old, "Canceled");
        assertSame(current, missing.getTransferable());
        assertEquals(List.of(), service.events);
    }

    private static Transferable cancelling(final List<Message> cancelled, final Message message) {
        return new Transferable() {
            @Override
            public boolean start() {
                return false;
            }

            @Override
            public int getStatus() {
                return STATUS_UPLOADING;
            }

            @Override
            public Long getFileSize() {
                return null;
            }

            @Override
            public int getProgress() {
                return 0;
            }

            @Override
            public void cancel() {
                cancelled.add(message);
            }
        };
    }

    @Test
    public void anAlbumIsAckedByItsLastSourceNotByItsAnnounce() {
        final var parent = album();
        parent.setStatus(Message.STATUS_UNSEND);
        assertNull(CONVERSATION.findUnsentMessageWithUuid(parent.getUuid()));
        assertNull(CONVERSATION.findUnsentMessageWithUuid(parent.getChildren().get(0).getSfsId()));
        assertSame(parent, CONVERSATION.findUnsentMessageWithUuid(parent.getChildren().get(1).getSfsId()));
    }
    @Test
    public void anOmemoAlbumUploadsEverythingBeforeSendingAndWaitsForItsLastUuid() {
        final var service = service();
        final var parent = album();
        final var children = parent.getChildren();
        for (final var part : List.of(parent, children.get(0), children.get(1))) {
            part.setEncryption(Message.ENCRYPTION_AXOLOTL);
            part.setSfsId(part.getUuid());
        }
        service.uploadAlbum(parent, false);
        final var last = children.get(1);
        assertEquals(List.of(parent, last), service.uploads);
        parent.setBody("aesgcm://example.org/a.jpg#key|5");
        service.albumFileUploaded(parent, false);
        assertEquals(List.of(), service.events);
        last.setBody("aesgcm://example.org/c.jpg#key|5");
        service.albumFileUploaded(last, false);
        service.albumFileUploaded(last, false);
        assertEquals(List.of("send " + parent.getUuid()), service.events);
        parent.setStatus(Message.STATUS_UNSEND);
        assertNull(CONVERSATION.findUnsentMessageWithUuid(parent.getUuid()));
        assertNull(CONVERSATION.findUnsentMessageWithUuid(children.get(0).getUuid()));
        assertSame(parent, CONVERSATION.findUnsentMessageWithUuid(last.getUuid()));
    }

}
