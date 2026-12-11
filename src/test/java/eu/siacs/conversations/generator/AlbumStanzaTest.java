package eu.siacs.conversations.generator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import am.cyberhayq.chat.xmpp.StatelessFileShare;
import android.app.Application;
import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.crypto.axolotl.XmppAxolotlMessage;
import eu.siacs.conversations.xml.Element;
import im.conversations.android.xmpp.model.attach.AttachTo;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.xmpp.Jid;
import im.conversations.android.xmpp.model.fallback.Body;
import im.conversations.android.xmpp.model.fallback.Fallback;
import im.conversations.android.xmpp.model.file.File;
import im.conversations.android.xmpp.model.file.MediaType;
import im.conversations.android.xmpp.model.file.Size;
import im.conversations.android.xmpp.model.hints.Store;
import im.conversations.android.xmpp.model.markers.Markable;
import im.conversations.android.xmpp.model.oob.OutOfBandData;
import im.conversations.android.xmpp.model.sfs.FileSharing;
import im.conversations.android.xmpp.model.sfs.Sources;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: an album goes out as one XEP-0447 announce and one attached source message per file. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class AlbumStanzaTest {
    private static final Jid FRIEND = Jid.of("friend@example.com");

    private static Message album() {
        final var account = new Account(Jid.of("tester@example.com"), "secret");
        final var contact = new Contact(FRIEND);
        contact.setAccount(account);
        final var conversation = new Conversation("friend", account, FRIEND, Conversation.MODE_SINGLE) {
            @Override
            public Contact getContact() {
                return contact;
            }
        };
        final var parent = new Message(conversation, "https://example.com/a.pdf|1234", Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        parent.setType(Message.TYPE_FILE);
        parent.setSfsId("sfs-1");
        // a prepared file is stored: its name gives the media type
        parent.setRelativeFilePath(new Message.StorageLocation(new java.io.File("a.pdf"), false));
        final var child = new Message(conversation, "https://example.com/b.jpg|10|640|480", Message.ENCRYPTION_NONE, Message.STATUS_SEND);
        child.setType(Message.TYPE_IMAGE);
        child.setSfsId("sfs-2");
        child.setRelativeFilePath(new Message.StorageLocation(new java.io.File("b.jpg"), false));
        child.setParentUuid(parent.getUuid());
        parent.setChildren(List.of(child));
        return parent;
    }

    private static MessageGenerator generator() {
        return new MessageGenerator(Robolectric.buildService(XmppConnectionService.class).get());
    }

    @Test
    public void theAnnounceNamesEveryFileWithoutBodyOrSources() {
        final var parent = album();
        final var packet = generator().generateAlbumAnnounce(parent);
        assertEquals(parent.getUuid(), packet.getId());
        assertNull(packet.getBody());
        assertTrue(packet.hasExtension(Store.class));
        assertTrue(packet.hasExtension(Markable.class));
        assertTrue(packet.hasChild("request", "urn:xmpp:receipts"));
        final var shares = new ArrayList<>(packet.getExtensions(FileSharing.class));
        assertEquals(2, shares.size());
        assertEquals("sfs-1", shares.get(0).getAttribute("id"));
        assertEquals("sfs-2", shares.get(1).getAttribute("id"));
        for (final var share : shares) {
            assertFalse(share.hasExtension(Sources.class));
        }
        assertEquals("application/pdf", shares.get(0).getExtension(File.class).getExtension(MediaType.class).getContent());
        assertEquals("1234", shares.get(0).getExtension(File.class).getExtension(Size.class).getContent());
        // what our own receiver makes of it: two files waiting for their sources
        final var announced = StatelessFileShare.announced(packet);
        assertEquals(List.of("sfs-1", "sfs-2"), announced.stream().map(StatelessFileShare.Announced::getId).toList());
    }

    @Test
    public void eachSourceIsAttachedToTheAnnounce() {
        final var parent = album();
        final var child = parent.getChildren().get(0);
        final var packet = generator().generateAlbumSource(parent, child);
        assertEquals("sfs-2", packet.getId());
        assertEquals("https://example.com/b.jpg", packet.getBody().content);
        assertEquals("https://example.com/b.jpg", packet.getExtension(OutOfBandData.class).getURL());
        assertTrue(packet.hasExtension(Markable.class));
        assertTrue(packet.hasChild("request", "urn:xmpp:receipts"));
        assertFalse(packet.hasExtension(FileSharing.class));
        final var fallback = packet.getExtension(Fallback.class);
        assertEquals("urn:xmpp:sfs:0", fallback.getFor());
        assertTrue(fallback.hasExtension(Body.class));
        final var source = StatelessFileShare.attachedSource(packet);
        assertEquals(parent.getUuid(), source.getAnnounceId());
        assertEquals("sfs-2", source.getFileId());
        assertEquals("https://example.com/b.jpg", source.getShare().getUrl());
    }
    @Test
    public void anOmemoChildExposesOnlyItsAlbumLink() {
        final var parent = album();
        final var child = parent.getChildren().get(0);
        parent.setEncryption(Message.ENCRYPTION_AXOLOTL);
        child.setEncryption(Message.ENCRYPTION_AXOLOTL);
        final var encrypted = new Element("encrypted", AxolotlService.PEP_PREFIX);
        encrypted.addChild("header").setAttribute("sid", "1")
                .addChild("iv").setContent("AAAAAAAAAAAAAAAA");
        encrypted.addChild("payload", AxolotlService.PEP_PREFIX).setContent("AQID");
        final var payload = XmppAxolotlMessage.fromElement(encrypted, FRIEND);
        final var generator = generator();
        assertNull(generator.generateAxolotlChat(parent, payload).getExtension(AttachTo.class));
        final var packet = generator.generateAxolotlChat(child, payload);
        assertEquals(child.getUuid(), packet.getId());
        assertEquals(parent.getUuid(), packet.getOnlyExtension(AttachTo.class).getId());
        assertFalse(packet.hasExtension(FileSharing.class));
        assertFalse(packet.hasExtension(Sources.class));
        assertFalse(packet.hasExtension(OutOfBandData.class));
        assertTrue(packet.hasChild("encrypted", AxolotlService.PEP_PREFIX));
        assertFalse(packet.getBody().content.contains(child.getFileParams().url));
    }

}
