package eu.siacs.conversations.generator;

import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.crypto.axolotl.XmppAxolotlMessage;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.xml.Namespace;
import eu.siacs.conversations.xmpp.Jid;
import im.conversations.android.xmpp.model.attach.AttachTo;
import im.conversations.android.xmpp.model.reply.Reply;
import im.conversations.android.xmpp.model.correction.Replace;
import im.conversations.android.xmpp.model.fallback.Body;
import im.conversations.android.xmpp.model.fallback.Fallback;
import im.conversations.android.xmpp.model.file.File;
import im.conversations.android.xmpp.model.hints.Store;
import im.conversations.android.xmpp.model.markers.Markable;
import im.conversations.android.xmpp.model.oob.OutOfBandData;
import im.conversations.android.xmpp.model.sfs.FileSharing;
import im.conversations.android.xmpp.model.sfs.Sources;
import im.conversations.android.xmpp.model.unique.OriginId;
import im.conversations.android.xmpp.model.url.UrlData;

public class MessageGenerator extends AbstractGenerator {
    private static final String OMEMO_FALLBACK_MESSAGE =
            "I sent you an OMEMO encrypted message but your client doesn’t seem to support that."
                    + " Find more information on https://conversations.im/omemo";
    private static final String PGP_FALLBACK_MESSAGE =
            "I sent you a PGP encrypted message but your client doesn’t seem to support that.";

    public MessageGenerator(XmppConnectionService service) {
        super(service);
    }

    private im.conversations.android.xmpp.model.stanza.Message preparePacket(
            final Message message) {
        Conversation conversation = (Conversation) message.getConversation();
        Account account = conversation.getAccount();
        im.conversations.android.xmpp.model.stanza.Message packet =
                new im.conversations.android.xmpp.model.stanza.Message();
        final boolean isWithSelf = conversation.getContact().isSelf();
        if (conversation.getMode() == Conversation.MODE_SINGLE) {
            packet.setTo(message.getCounterpart());
            packet.setType(im.conversations.android.xmpp.model.stanza.Message.Type.CHAT);
            if (!isWithSelf) {
                packet.addChild("request", "urn:xmpp:receipts");
            }
        } else if (message.isPrivateMessage()) {
            packet.setTo(message.getCounterpart());
            packet.setType(im.conversations.android.xmpp.model.stanza.Message.Type.CHAT);
            packet.addChild("x", "http://jabber.org/protocol/muc#user");
            packet.addChild("request", "urn:xmpp:receipts");
        } else {
            packet.setTo(message.getCounterpart().asBareJid());
            packet.setType(im.conversations.android.xmpp.model.stanza.Message.Type.GROUPCHAT);
        }
        if (conversation.isSingleOrPrivateAndNonAnonymous() && !message.isPrivateMessage()) {
            packet.addExtension(new Markable());
        }
        packet.setFrom(account.getJid());
        packet.setId(message.getUuid());
        if (conversation.getMode() == Conversational.MODE_MULTI
                && !message.isPrivateMessage()
                && !conversation.getMucOptions().stableId()) {
            packet.addExtension(new OriginId(message.getUuid()));
        }
        if (message.edited()) {
            packet.addExtension(new Replace(message.getMessageId()));
        }
        // XEP-0461; outside the encryption like reactions, so only ids and offsets are visible
        final var replyTo = message.getReplyTo();
        if (replyTo != null) {
            packet.addExtension(new Reply(replyTo.to, replyTo.id));
            if (replyTo.hasFallback()) {
                final var fallback = packet.addExtension(new Fallback(Namespace.REPLY));
                final var range = fallback.addExtension(new Body());
                range.setAttribute("start", replyTo.fallbackStart);
                range.setAttribute("end", replyTo.fallbackEnd);
            }
        }
        return packet;
    }

    public im.conversations.android.xmpp.model.stanza.Message generateAxolotlChat(
            Message message, XmppAxolotlMessage axolotlMessage) {
        im.conversations.android.xmpp.model.stanza.Message packet = preparePacket(message);
        if (axolotlMessage == null) {
            return null;
        }
        // Tatrak: only the album link is public; the file URL remains in the encrypted body.
        if (message.getParentUuid() != null) {
            packet.addExtension(new AttachTo(message.getParentUuid()));
        }
        packet.setAxolotlMessage(axolotlMessage.toElement());
        packet.setBody(OMEMO_FALLBACK_MESSAGE);
        packet.addExtension(new Store());
        packet.addChild("encryption", "urn:xmpp:eme:0")
                .setAttribute("name", "OMEMO")
                .setAttribute("namespace", AxolotlService.PEP_PREFIX);
        return packet;
    }

    public im.conversations.android.xmpp.model.stanza.Message generateKeyTransportMessage(
            Jid to, XmppAxolotlMessage axolotlMessage) {
        im.conversations.android.xmpp.model.stanza.Message packet =
                new im.conversations.android.xmpp.model.stanza.Message();
        packet.setType(im.conversations.android.xmpp.model.stanza.Message.Type.CHAT);
        packet.setTo(to);
        packet.setAxolotlMessage(axolotlMessage.toElement());
        packet.addChild(new Store());
        return packet;
    }

    public im.conversations.android.xmpp.model.stanza.Message generateChat(final Message message) {
        final im.conversations.android.xmpp.model.stanza.Message packet = preparePacket(message);
        final String content;
        if (message.hasFileOnRemoteHost()) {
            final Message.FileParams fileParams = message.getFileParams();
            content = fileParams.url;
            packet.addExtension(new OutOfBandData(fileParams.url));
            final var fileSharing = fileSharing(packet, message);
            fileSharing.addExtension(new Sources()).addExtension(new UrlData(fileParams.url));
            packet.addExtension(new Fallback(FileSharing.class, new Body()));
        } else {
            content = message.getBody();
        }
        packet.setBody(content);
        return packet;
    }

    /** A {@code <file-sharing>} with the file's XEP-0446 metadata, without sources. */
    private static FileSharing fileSharing(
            final im.conversations.android.xmpp.model.stanza.Message packet, final Message message) {
        final Message.FileParams fileParams = message.getFileParams();
        final var fileSharing = packet.addExtension(new FileSharing());
        fileSharing.setDisposition(FileSharing.Disposition.INLINE);
        final var fileMetadata = fileSharing.addExtension(new File());
        final var relativeFilePath = message.getRelativeFilePath();
        final var height = fileParams.height;
        final var width = fileParams.width;
        final var mime = message.getMimeType();
        if (mime != null) {
            fileMetadata.setMediaType(mime);
        }
        if (relativeFilePath != null) {
            // Tatrak: the name the upload carried, never the stored name (FileBackend.transferName)
            fileMetadata.setFileName(
                    eu.siacs.conversations.persistance.FileBackend.transferName(
                            message, relativeFilePath.file()));
        }
        if (fileParams.size != null) { // Tatrak: a restored message can lack its size
            fileMetadata.setFileSize(fileParams.size);
        }
        if (height > 0 && width > 0) {
            fileMetadata.setDimensions(width, height);
        }
        return fileSharing;
    }

    /**
     * Tatrak: an album's announce (XEP-0447 example 7): one {@code <file-sharing id>} with metadata
     * per file, no sources and no body; the files' sources follow in {@link #generateAlbumSource}.
     */
    public im.conversations.android.xmpp.model.stanza.Message generateAlbumAnnounce(
            final Message parent) {
        final var packet = preparePacket(parent);
        packet.addExtension(new Store());
        for (final Message file : albumFiles(parent)) {
            fileSharing(packet, file).setAttribute("id", file.getSfsId());
        }
        return packet;
    }

    /** Tatrak: one album file's source, attached (XEP-0367) to the announce, with a whole-body fallback. */
    public im.conversations.android.xmpp.model.stanza.Message generateAlbumSource(
            final Message parent, final Message file) {
        final var packet = preparePacket(file);
        packet.setId(file.getSfsId());
        final String url = file.getFileParams().url;
        packet.addExtension(
                new im.conversations.android.xmpp.model.attach.AttachTo(parent.getUuid()));
        final var sources = packet.addExtension(new Sources());
        sources.setAttribute("id", file.getSfsId());
        sources.addExtension(new UrlData(url));
        packet.addExtension(new Fallback(FileSharing.class, new Body()));
        packet.setBody(url);
        packet.addExtension(new OutOfBandData(url));
        return packet;
    }

    /** Tatrak: an album's files in order, the parent first. */
    public static java.util.List<Message> albumFiles(final Message parent) {
        final var files = new java.util.ArrayList<Message>();
        files.add(parent);
        files.addAll(parent.getChildren());
        return files;
    }

    public im.conversations.android.xmpp.model.stanza.Message generatePgpChat(Message message) {
        final im.conversations.android.xmpp.model.stanza.Message packet = preparePacket(message);
        if (message.hasFileOnRemoteHost()) {
            Message.FileParams fileParams = message.getFileParams();
            final String url = fileParams.url;
            packet.setBody(url);
            packet.addChild("x", Namespace.OOB).addChild("url").setContent(url);
        } else {
            packet.setBody(PGP_FALLBACK_MESSAGE);
            if (message.getEncryption() == Message.ENCRYPTION_DECRYPTED) {
                packet.addChild("x", "jabber:x:encrypted").setContent(message.getEncryptedBody());
            } else if (message.getEncryption() == Message.ENCRYPTION_PGP) {
                packet.addChild("x", "jabber:x:encrypted").setContent(message.getBody());
            }
            packet.addChild("encryption", "urn:xmpp:eme:0")
                    .setAttribute("namespace", "jabber:x:encrypted");
        }
        return packet;
    }
}
