package eu.siacs.conversations.parser;

import android.util.Log;
import android.util.Pair;
import am.cyberhayq.chat.xmpp.OmemoAlbum;
import am.cyberhayq.chat.xmpp.StatelessFileShare;
import com.google.common.base.Strings;
import eu.siacs.conversations.AppSettings;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.crypto.axolotl.BrokenSessionException;
import eu.siacs.conversations.crypto.axolotl.NotEncryptedForThisDeviceException;
import eu.siacs.conversations.crypto.axolotl.OutdatedSenderException;
import eu.siacs.conversations.crypto.axolotl.XmppAxolotlMessage;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.ReplyTo;
import eu.siacs.conversations.http.HttpConnectionManager;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.generator.MessageGenerator;
import eu.siacs.conversations.utils.MessageUtils;
import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xml.LocalizedContent;
import eu.siacs.conversations.xml.Namespace;
import eu.siacs.conversations.xmpp.Jid;
import eu.siacs.conversations.xmpp.XmppConnection;
import eu.siacs.conversations.xmpp.jingle.JingleRtpConnection;
import eu.siacs.conversations.xmpp.manager.ActivityManager;
import eu.siacs.conversations.xmpp.manager.ChatStateManager;
import eu.siacs.conversations.xmpp.manager.DeliveryReceiptManager;
import eu.siacs.conversations.xmpp.manager.DisplayedManager;
import eu.siacs.conversations.xmpp.manager.JingleManager;
import eu.siacs.conversations.xmpp.manager.JingleMessageManager;
import eu.siacs.conversations.xmpp.manager.MessageArchiveManager;
import eu.siacs.conversations.xmpp.manager.ModerationManager;
import eu.siacs.conversations.xmpp.manager.MultiUserChatManager;
import eu.siacs.conversations.xmpp.manager.PubSubManager;
import eu.siacs.conversations.xmpp.manager.ReactionManager;
import eu.siacs.conversations.xmpp.manager.RosterManager;
import eu.siacs.conversations.xmpp.manager.StanzaIdManager;
import im.conversations.android.xmpp.model.Extension;
import im.conversations.android.xmpp.model.axolotl.Encrypted;
import im.conversations.android.xmpp.model.axolotl.Payload;
import im.conversations.android.xmpp.model.carbons.Received;
import im.conversations.android.xmpp.model.carbons.Sent;
import im.conversations.android.xmpp.model.conference.DirectInvite;
import im.conversations.android.xmpp.model.correction.Replace;
import im.conversations.android.xmpp.model.fallback.Body;
import im.conversations.android.xmpp.model.fallback.Fallback;
import im.conversations.android.xmpp.model.forward.Forwarded;
import im.conversations.android.xmpp.model.jmi.JingleMessage;
import im.conversations.android.xmpp.model.mam.Result;
import im.conversations.android.xmpp.model.markers.Displayed;
import im.conversations.android.xmpp.model.markers.Markable;
import im.conversations.android.xmpp.model.muc.user.MucUser;
import im.conversations.android.xmpp.model.nick.Nick;
import im.conversations.android.xmpp.model.occupant.OccupantId;
import im.conversations.android.xmpp.model.oob.OutOfBandData;
import im.conversations.android.xmpp.model.pubsub.event.Event;
import im.conversations.android.xmpp.model.reactions.Reactions;
import im.conversations.android.xmpp.model.reply.Reply;
import im.conversations.android.xmpp.model.retraction.Retract;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public class MessageParser extends AbstractParser
        implements Consumer<im.conversations.android.xmpp.model.stanza.Message> {

    public MessageParser(final XmppConnectionService service, final XmppConnection connection) {
        super(service, connection);
    }

    private Message parseAxolotlChat(
            final Encrypted axolotlMessage,
            final Jid from,
            final Conversation conversation,
            final int status,
            final boolean checkedForDuplicates,
            final boolean postpone) {
        final AxolotlService service = conversation.getAccount().getAxolotlService();
        final XmppAxolotlMessage xmppAxolotlMessage;
        try {
            xmppAxolotlMessage = XmppAxolotlMessage.fromElement(axolotlMessage, from.asBareJid());
        } catch (final Exception e) {
            Log.d(
                    Config.LOGTAG,
                    conversation.getAccount().getJid().asBareJid()
                            + ": invalid omemo message received "
                            + e.getMessage());
            return null;
        }
        if (xmppAxolotlMessage.hasPayload()) {
            final XmppAxolotlMessage.XmppAxolotlPlaintextMessage plaintextMessage;
            try {
                plaintextMessage =
                        service.processReceivingPayloadMessage(xmppAxolotlMessage, postpone);
            } catch (BrokenSessionException e) {
                if (checkedForDuplicates) {
                    if (service.trustedOrPreviouslyResponded(from.asBareJid())) {
                        service.reportBrokenSessionException(e, postpone);
                        return new Message(
                                conversation, "", Message.ENCRYPTION_AXOLOTL_FAILED, status);
                    } else {
                        Log.d(
                                Config.LOGTAG,
                                "ignoring broken session exception because contact was not"
                                        + " trusted");
                        return new Message(
                                conversation, "", Message.ENCRYPTION_AXOLOTL_FAILED, status);
                    }
                } else {
                    Log.d(
                            Config.LOGTAG,
                            "ignoring broken session exception because checkForDuplicates failed");
                    return null;
                }
            } catch (NotEncryptedForThisDeviceException e) {
                return new Message(
                        conversation, "", Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE, status);
            } catch (OutdatedSenderException e) {
                return new Message(conversation, "", Message.ENCRYPTION_AXOLOTL_FAILED, status);
            }
            if (plaintextMessage != null) {
                Message finishedMessage =
                        new Message(
                                conversation,
                                plaintextMessage.getPlaintext(),
                                Message.ENCRYPTION_AXOLOTL,
                                status);
                finishedMessage.setFingerprint(plaintextMessage.getFingerprint());
                Log.d(
                        Config.LOGTAG,
                        AxolotlService.getLogprefix(finishedMessage.getConversation().getAccount())
                                + " Received Message with session fingerprint: "
                                + plaintextMessage.getFingerprint());
                return finishedMessage;
            }
        } else {
            Log.d(
                    Config.LOGTAG,
                    conversation.getAccount().getJid().asBareJid()
                            + ": received OMEMO key transport message");
            service.processReceivingKeyTransportMessage(xmppAxolotlMessage, postpone);
        }
        return null;
    }

    private boolean handleErrorMessage(
            final Account account,
            final im.conversations.android.xmpp.model.stanza.Message packet) {
        if (packet.getType() == im.conversations.android.xmpp.model.stanza.Message.Type.ERROR) {
            if (packet.fromServer(account)) {
                final var forwarded =
                        getForwardedMessagePacket(packet, "received", Namespace.CARBONS);
                if (forwarded != null) {
                    return handleErrorMessage(account, forwarded.first);
                }
            }
            final Jid from = packet.getFrom();
            final String id = packet.getId();
            if (from != null && id != null) {
                if (id.startsWith(JingleRtpConnection.JINGLE_MESSAGE_PROPOSE_ID_PREFIX)) {
                    final String sessionId =
                            id.substring(
                                    JingleRtpConnection.JINGLE_MESSAGE_PROPOSE_ID_PREFIX.length());
                    getManager(JingleManager.class)
                            .updateProposedSessionDiscovered(
                                    from, sessionId, JingleManager.DeviceDiscoveryState.FAILED);
                    return true;
                }
                if (id.startsWith(JingleRtpConnection.JINGLE_MESSAGE_PROCEED_ID_PREFIX)) {
                    final String sessionId =
                            id.substring(
                                    JingleRtpConnection.JINGLE_MESSAGE_PROCEED_ID_PREFIX.length());
                    final String message = extractErrorMessage(packet);
                    getManager(JingleManager.class).failProceed(from, sessionId, message);
                    return true;
                }
                mXmppConnectionService.markMessage(
                        account,
                        from.asBareJid(),
                        id,
                        Message.STATUS_SEND_FAILED,
                        extractErrorMessage(packet));
                final Element error = packet.findChild("error");
                final boolean pingWorthyError =
                        error != null
                                && (error.hasChild("not-acceptable")
                                        || error.hasChild("remote-server-timeout")
                                        || error.hasChild("remote-server-not-found"));
                if (pingWorthyError) {
                    Conversation conversation = mXmppConnectionService.find(account, from);
                    if (conversation != null
                            && conversation.getMode() == Conversational.MODE_MULTI) {
                        if (getManager(MultiUserChatManager.class)
                                .getOrCreateState(conversation)
                                .online()) {
                            Log.d(
                                    Config.LOGTAG,
                                    account.getJid().asBareJid()
                                            + ": received ping worthy error for seemingly online"
                                            + " muc at "
                                            + from);
                            getManager(MultiUserChatManager.class).pingAndRejoin(conversation);
                        }
                    }
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public void accept(final im.conversations.android.xmpp.model.stanza.Message original) {
        final var originalFrom = original.getFrom();
        final var account = this.getAccount();
        if (handleErrorMessage(account, original)) {
            return;
        }
        final im.conversations.android.xmpp.model.stanza.Message packet;
        Long timestamp = null;
        boolean isCarbon = false;
        String serverMsgId = null;
        final var result = original.getExtension(Result.class);
        final String queryId = result == null ? null : result.getQueryId();
        final MessageArchiveManager.Query query =
                queryId == null ? null : getManager(MessageArchiveManager.class).findQuery(queryId);
        final boolean offlineMessagesRetrieved = connection.isOfflineMessagesRetrieved();
        if (query != null
                && getManager(MessageArchiveManager.class).validFrom(query, original.getFrom())) {
            final var f = result.getForwarded();
            final var stamp = f == null ? null : f.getStamp();
            final var m = f == null ? null : f.getMessage();
            if (stamp == null || m == null) {
                return;
            }

            timestamp = stamp.toEpochMilli();
            packet = m;
            serverMsgId = result.getId();
            query.incrementMessageCount();

            if (query.isImplausibleFrom(packet.getFrom())) {
                Log.d(Config.LOGTAG, "found implausible from in MUC MAM archive");
                return;
            }

            if (handleErrorMessage(account, packet)) {
                return;
            }
        } else if (query != null) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": received mam result with invalid from ("
                            + original.getFrom()
                            + ") or queryId ("
                            + queryId
                            + ")");
            return;
        } else if (original.fromServer(account)
                && original.getType()
                        != im.conversations.android.xmpp.model.stanza.Message.Type.GROUPCHAT) {
            Pair<im.conversations.android.xmpp.model.stanza.Message, Long> f;
            f = getForwardedMessagePacket(original, Received.class);
            f = f == null ? getForwardedMessagePacket(original, Sent.class) : f;
            packet = f != null ? f.first : original;
            if (handleErrorMessage(account, packet)) {
                return;
            }
            timestamp = f != null ? f.second : null;
            isCarbon = f != null;
        } else {
            packet = original;
        }

        if (timestamp == null) {
            timestamp =
                    AbstractParser.parseTimestamp(original, AbstractParser.parseTimestamp(packet));
        }
        final LocalizedContent body = packet.getBody();
        final Element mucUserElement = packet.findChild("x", Namespace.MUC_USER);
        final boolean isTypeGroupChat =
                packet.getType()
                        == im.conversations.android.xmpp.model.stanza.Message.Type.GROUPCHAT;
        final var encrypted =
                packet.getOnlyExtension(im.conversations.android.xmpp.model.pgp.Encrypted.class);
        final String pgpEncrypted = encrypted == null ? null : encrypted.getContent();

        final var axolotlEncrypted = packet.getOnlyExtension(Encrypted.class);
        final var oob = packet.getExtension(OutOfBandData.class);
        // Tatrak: XEP-0447, the HTTP file shares of an unencrypted message; when OOB names another
        // file, OOB wins as before
        final List<StatelessFileShare> shares =
                axolotlEncrypted == null && pgpEncrypted == null
                        ? StatelessFileShare.all(packet)
                        : List.of();
        final String oobElementUrl = oob != null ? oob.getURL() : null;
        final var sharedFiles = StatelessFileShare.files(shares, oobElementUrl);
        final var sharedFile = sharedFiles.isEmpty() ? null : sharedFiles.get(0);
        final String oobUrl =
                oobElementUrl != null
                        ? oobElementUrl
                        : sharedFile != null ? sharedFile.getUrl() : null;
        // Tatrak: a body-less XEP-0447 announce (example 7), its sources to follow in messages of
        // their own
        final List<StatelessFileShare.Announced> announced =
                axolotlEncrypted == null && pgpEncrypted == null && body == null && oob == null
                        ? StatelessFileShare.announced(packet)
                        : List.of();
        // Tatrak: XEP-0447 example 7, the source of a file an earlier announce named; it may come
        // without a body or OOB
        final var attached =
                pgpEncrypted == null && axolotlEncrypted == null && !packet.hasExtension(Retract.class)
                        ? StatelessFileShare.attachedSource(packet)
                        : null;
        final var replace = packet.getExtension(Replace.class);
        final var replacementId = replace == null ? null : replace.getId();
        // TODO this can probably be refactored to be final
        int status;
        final Jid counterpart;
        final Jid to = packet.getTo();
        final Jid from = packet.getFrom();
        final Element originId = packet.findChild("origin-id", Namespace.STANZA_IDS);
        final String remoteMsgId;
        if (originId != null && originId.getAttribute("id") != null) {
            remoteMsgId = originId.getAttribute("id");
        } else {
            remoteMsgId = packet.getId();
        }
        boolean notify = false;

        if (from == null || !Jid.Invalid.isValid(from) || !Jid.Invalid.isValid(to)) {
            Log.e(Config.LOGTAG, "encountered invalid message from='" + from + "' to='" + to + "'");
            return;
        }
        if (query != null && !query.muc() && isTypeGroupChat) {
            Log.e(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": received group chat ("
                            + from
                            + ") message on regular MAM request. skipping");
            return;
        }
        final boolean selfAddressed;
        if (packet.fromAccount(account)) {
            status = Message.STATUS_SEND;
            selfAddressed = to == null || account.getJid().asBareJid().equals(to.asBareJid());
            if (selfAddressed) {
                counterpart = from;
            } else {
                counterpart = to;
            }
        } else {
            status = Message.STATUS_RECEIVED;
            counterpart = from;
            selfAddressed = false;
        }

        if (packet.hasExtension(MucUser.class)
                && packet.getExtension(MucUser.class)
                        .hasExtension(im.conversations.android.xmpp.model.muc.user.Invite.class)) {
            // Tatrak: outgoing copies and older history are never new actionable invitations.
            if (status != Message.STATUS_RECEIVED || (query != null && !query.isCatchup())
                    || getManager(MultiUserChatManager.class).handleMediatedInvite(packet, timestamp)) {
                return;
            }
        }
        if (packet.hasExtension(DirectInvite.class)) {
            if (status != Message.STATUS_RECEIVED || (query != null && !query.isCatchup())
                    || getManager(MultiUserChatManager.class).handleDirectInvite(packet, timestamp)) {
                return;
            }
        }

        if (original.hasSingleExtension(MucUser.class)) {
            if (getManager(MultiUserChatManager.class).handleStatusMessage(original)) {
                return;
            }
        }
        final boolean bodyIsFallback;
        if (body != null && packet.hasExtension(Reactions.class)) {
            final var range = Fallback.get(packet, Reactions.class, Body.class);
            bodyIsFallback = range.isPresent() && range.get().isEntire(body);
        } else if (body != null && packet.hasExtension(Retract.class)) {
            final var range = Fallback.get(packet, Retract.class, Body.class);
            bodyIsFallback = range.isPresent() && range.get().isEntire(body);
        } else {
            bodyIsFallback = false;
        }
        // Tatrak: a body that is only the file share's fallback (XEP-0428) is not shown; text of
        // the sender's own becomes the file's caption
        final String shareText =
                !shares.isEmpty() && body != null
                        // shares that OOB overrules hide the body only through explicit fallback spans
                        ? StatelessFileShare.text(packet, body.content, sharedFiles)
                        : null;
        final boolean bodyIsFileFallback = !shares.isEmpty() && body != null && shareText == null;

        // Tatrak: an OMEMO reaction's payload is only a fallback (Cheogram 3f4589d sends
        // "> quote\n\n👍" encrypted, without fallback markers); Cheogram's parser drops every body
        // sent with <reactions>, here only this one so plain text, PGP and files still show
        final boolean encryptedReaction =
                packet.hasExtension(Reactions.class)
                        && axolotlEncrypted != null
                        && axolotlEncrypted.hasExtension(Payload.class)
                        && pgpEncrypted == null
                        && oobUrl == null;
        if (!encryptedReaction
                && ((body != null && !bodyIsFallback)
                        || pgpEncrypted != null
                        || (axolotlEncrypted != null
                                && axolotlEncrypted.hasExtension(Payload.class))
                        || oobUrl != null
                        || !announced.isEmpty()
                        || attached != null)) { // Tatrak
            final boolean conversationIsProbablyMuc =
                    isTypeGroupChat
                            || mucUserElement != null
                            || connection
                                    .getMucServersWithholdAccount()
                                    .contains(counterpart.getDomain());
            final Conversation conversation =
                    mXmppConnectionService.findOrCreateConversation(
                            account,
                            counterpart.asBareJid(),
                            conversationIsProbablyMuc,
                            false,
                            query,
                            false);
            final boolean conversationMultiMode = conversation.getMode() == Conversation.MODE_MULTI;

            if (serverMsgId == null) {
                serverMsgId =
                        getManager(StanzaIdManager.class)
                                .get(packet, isTypeGroupChat, conversation);
            }

            // Tatrak: the source is a separate stanza even though its URL goes on the album row.
            final String sourceId;
            final String sourceOccupantId;
            if (attached == null) {
                sourceId = null;
                sourceOccupantId = null;
            } else {
                sourceId = sourceStanzaId(packet.getId(), remoteMsgId, serverMsgId, isTypeGroupChat);
                final var occupant = conversationMultiMode
                                && getManager(MultiUserChatManager.class)
                                        .getOrCreateState(conversation).occupantId()
                        ? packet.getOnlyExtension(OccupantId.class)
                        : null;
                sourceOccupantId = occupant == null ? null : occupant.getId();
                if (getManager(ModerationManager.class).isRetractedSource(
                        conversation, sourceId, isTypeGroupChat, sourceOccupantId,
                        status == Message.STATUS_RECEIVED)) {
                    return;
                }
            }

            if (selfAddressed) {
                // don’t store serverMsgId on reflections for edits
                final var reflectedServerMsgId =
                        Strings.isNullOrEmpty(replacementId) ? serverMsgId : null;
                if (mXmppConnectionService.markMessage(
                        conversation,
                        remoteMsgId,
                        Message.STATUS_SEND_RECEIVED,
                        reflectedServerMsgId)) {
                    return;
                }
                // Tatrak: a source of our own album, sent to ourselves, matches it while still ours
                if (attached != null
                        && fillAnnouncedFile(conversation, attached, isTypeGroupChat, status,
                                        sourceOccupantId, sourceId)
                                != null) {
                    return;
                }
                status = Message.STATUS_RECEIVED;
                if (remoteMsgId != null
                        && conversation.findMessageWithRemoteId(remoteMsgId, counterpart) != null) {
                    return;
                }
            }

            if (isTypeGroupChat) {
                // this should probably remain a counterpart check
                if (getManager(MultiUserChatManager.class)
                        .getOrCreateState(conversation)
                        .isSelf(counterpart)) {
                    status = Message.STATUS_SEND_RECEIVED;
                    isCarbon = true; // not really carbon but received from another resource
                    // don’t store serverMsgId on reflections for edits
                    final var reflectedServerMsgId =
                            Strings.isNullOrEmpty(replacementId) ? serverMsgId : null;
                    if (mXmppConnectionService.markMessage(
                            conversation, remoteMsgId, status, reflectedServerMsgId, body)) {
                        return;
                    } else if (remoteMsgId == null || Config.IGNORE_ID_REWRITE_IN_MUC) {
                        if (body != null) {
                            Message message = conversation.findSentMessageWithBody(body.content);
                            if (message != null) {
                                mXmppConnectionService.markMessage(message, status);
                                return;
                            }
                        }
                    }
                } else {
                    final var user =
                            getManager(MultiUserChatManager.class).getMucUser(packet, query);
                    if (user != null) {
                        final var mucOptions =
                                getManager(MultiUserChatManager.class).getState(from.asBareJid());
                        if (mucOptions != null && mucOptions.isOurAccount(user)) {
                            status = Message.STATUS_SEND_RECEIVED;
                            isCarbon = true;
                        } else {
                            status = Message.STATUS_RECEIVED;
                        }
                    } else {
                        status = Message.STATUS_RECEIVED;
                    }
                }
            }
            // Tatrak: the source fills the announced file's row; the source message is not stored
            final var announce =
                    attached == null
                            ? null
                            : fillAnnouncedFile(conversation, attached, isTypeGroupChat, status,
                                    sourceOccupantId, sourceId);
            if (announce != null) {
                if (status == Message.STATUS_RECEIVED
                        && (announce.trusted() || announce.isPrivateMessage())
                        && remoteMsgId != null
                        && !selfAddressed
                        && !isTypeGroupChat) {
                    getManager(DeliveryReceiptManager.class).processRequest(packet, query);
                }
                return;
            }
            if (attached != null && body == null && oobUrl == null) {
                return; // Tatrak: a source of no known announce, nothing else to show
            }
            final Message message;
            if (pgpEncrypted != null) {
                message = new Message(conversation, pgpEncrypted, Message.ENCRYPTION_PGP, status);
            } else if (axolotlEncrypted != null) {
                final Jid origin;
                if (conversationMultiMode) {
                    final var user =
                            getManager(MultiUserChatManager.class).getMucUser(packet, query);
                    origin = user == null ? null : user.getRealJid();
                    if (origin == null) {
                        Log.d(Config.LOGTAG, "received omemo message in anonymous conference");
                        return;
                    }

                } else {
                    origin = from;
                }

                final boolean liveMessage =
                        query == null && !isTypeGroupChat && mucUserElement == null;
                final boolean checkedForDuplicates =
                        liveMessage
                                || (serverMsgId != null
                                        && remoteMsgId != null
                                        && !conversation.possibleDuplicate(
                                                serverMsgId, remoteMsgId));

                message =
                        parseAxolotlChat(
                                axolotlEncrypted,
                                origin,
                                conversation,
                                status,
                                checkedForDuplicates,
                                query != null);
                if (message == null) {
                    if (query != null) {
                        getManager(ChatStateManager.class).process(packet);
                    }
                    if (query != null && status == Message.STATUS_SEND && remoteMsgId != null) {
                        Message previouslySent = conversation.findSentMessageWithUuid(remoteMsgId);
                        if (previouslySent != null
                                && previouslySent.getServerMsgId() == null
                                && serverMsgId != null) {
                            previouslySent.setServerMsgId(serverMsgId);
                            mXmppConnectionService.databaseBackend.updateMessage(
                                    previouslySent, false);
                            Log.d(
                                    Config.LOGTAG,
                                    account.getJid().asBareJid()
                                            + ": encountered previously sent OMEMO message without"
                                            + " serverId. updating...");
                        }
                    }
                    return;
                }
                if (conversationMultiMode) {
                    message.setTrueCounterpart(origin);
                }
            } else if ((body == null || bodyIsFileFallback || sharedFile != null)
                    && oobUrl != null) {
                message = new Message(conversation, oobUrl, Message.ENCRYPTION_NONE, status);
                message.setOob(true);
                if (CryptoHelper.isPgpEncryptedUrl(oobUrl)) {
                    message.setEncryption(Message.ENCRYPTION_DECRYPTED);
                }
            } else if (body == null) { // Tatrak: an announce, its files wait for their sources
                message = new Message(conversation, "", Message.ENCRYPTION_NONE, status);
            } else {
                message = new Message(conversation, body.content, Message.ENCRYPTION_NONE, status);
                if (body.count > 1) {
                    message.setBodyLanguage(body.language);
                }
            }

            // Tatrak: taken before the outer OOB check below can relabel a decrypted OMEMO message
            final boolean decryptedOmemo = message.getEncryption() == Message.ENCRYPTION_AXOLOTL;
            message.setCounterpart(counterpart);
            message.setRemoteMsgId(remoteMsgId);
            message.setServerMsgId(serverMsgId);
            message.setCarbon(isCarbon);
            message.setTime(timestamp);
            if (body != null && body.content != null && body.content.equals(oobUrl)) {
                message.setOob(true);
                if (CryptoHelper.isPgpEncryptedUrl(oobUrl)) {
                    message.setEncryption(Message.ENCRYPTION_DECRYPTED);
                }
            }
            message.markable = packet.hasExtension(Markable.class);
            // Tatrak: XEP-0393, read outside the encryption like <markable/>: a forged one only shows the text plain
            message.setUnstyled(isUnstyled(packet));
            if (conversationMultiMode) {
                final var mucOptions =
                        getManager(MultiUserChatManager.class).getOrCreateState(conversation);
                final var occupantId =
                        mucOptions.occupantId() ? packet.getOnlyExtension(OccupantId.class) : null;
                if (occupantId != null) {
                    message.setOccupantId(occupantId.getId());
                }
                final var user = getManager(MultiUserChatManager.class).getMucUser(packet, query);
                final var trueCounterpart = user == null ? null : user.getRealJid();
                message.setTrueCounterpart(trueCounterpart);
                if (!isTypeGroupChat) {
                    message.setType(Message.TYPE_PRIVATE);
                }
            } else {
                updateLastseen(account, from);
            }

            // a retraction whose body isn't a plain fallback (e.g. an OMEMO-encrypted one): it
            // was decrypted above so the session stays in step, but the text is never shown
            // Tatrak: an OMEMO message counts as a retraction only when its decrypted body says
            // so; otherwise the unencrypted <retract> was added in transit and the message is shown
            if (isUserRetraction(packet)
                    && (!decryptedOmemo
                            || ModerationManager.isRetractionNotice(message.getBody()))) {
                // the key it was encrypted with proves who sent it (see ModerationManager)
                final String retractionFingerprint =
                        decryptedOmemo ? message.getFingerprint() : null;
                getManager(ModerationManager.class)
                        .handleUserRetraction(
                                packet,
                                counterpart,
                                retractionFingerprint,
                                retractionFingerprint == null ? null : message.getBody());
                return;
            }
            // Tatrak: XEP-0424 0.5.0+, the body of a <retract/> is never shown: the room's own
            // moderation is applied, anything else dropped, except the OMEMO case above
            if (isRoomModeration(packet, originalFrom)) {
                getManager(ModerationManager.class).handleRetraction(packet);
                return;
            }
            if (packet.hasExtension(Retract.class) && !decryptedOmemo) {
                Log.d(Config.LOGTAG, "dropping a retraction that was not applied, from " + counterpart);
                return;
            }

            // Tatrak: the fallback range travels outside the OMEMO encryption, so it may hide only
            // quoted lines of the decrypted text, never the text itself
            // Tatrak: nor for a shared file (XEP-0447), whose caption is already without it and
            // whose body is the URL
            final ReplyTo replyTo = replyTo(packet);
            message.setReplyTo(
                    replyTo != null
                                    && (sharedFile != null
                                            || (decryptedOmemo
                                                    && !replyTo.coversQuote(message.getBody())))
                            ? new ReplyTo(replyTo.id, replyTo.to, -1, -1)
                            : replyTo);

            // Tatrak: whatever the correction setting, a correction never brings back a retracted
            // or hidden message; same sender lookup as below
            final Message replaced =
                    replacementId == null
                            ? null
                            : conversation.findMessageWithUuidOrRemoteId(
                                    replacementId,
                                    conversationMultiMode
                                            ? Strings.nullToEmpty(message.getOccupantId())
                                            : null,
                                    message.getStatus() == Message.STATUS_RECEIVED);
            if (replacementId != null
                    && (getManager(ModerationManager.class)
                                    .isCorrectionOfRetracted(
                                            conversation, message, replacementId, replaced)
                            // XEP-0424 0.6.0: a retraction that named this correction came first
                            || getManager(ModerationManager.class)
                                    .isRetractedCorrection(
                                            conversation, message, replacementId, replaced))) {
                return;
            }

            if (replacementId != null
                    && message.acceptMessageCorrection()
                    && mXmppConnectionService.allowMessageCorrection()) {
                final String occupantIdFilter;
                if (conversationMultiMode) {
                    // a non-null filter ensures that we actually do filter even when we don't have
                    // one
                    occupantIdFilter = Strings.nullToEmpty(message.getOccupantId());
                } else {
                    occupantIdFilter = null;
                }

                final var replacedMessage =
                        conversation.findMessageWithUuidOrRemoteId(
                                replacementId,
                                occupantIdFilter,
                                message.getStatus() == Message.STATUS_RECEIVED);
                if (replacedMessage != null && replacedMessage.acceptMessageCorrection()) {
                    synchronized (replacedMessage) {
                        if (!replacedMessage.putEdited(message)) {
                            Log.d(
                                    Config.LOGTAG,
                                    account.getJid().asBareJid()
                                            + ": skipping already applied edit");
                            return;
                        }
                        final var previousReply = replacedMessage.getReplyTo();
                        if (message.getReplyTo() != null || previousReply == null) {
                            replacedMessage.setReplyTo(message.getReplyTo());
                        } else {
                            // the new body may not carry the old quote; keep the link only
                            replacedMessage.setReplyTo(
                                    new ReplyTo(previousReply.id, previousReply.to, -1, -1));
                        }
                        replacedMessage.setUnstyled(message.isUnstyled()); // Tatrak: the new body's
                        final String uuid = replacedMessage.getUuid();
                        replacedMessage.setUuid(UUID.randomUUID().toString());
                        replacedMessage.setEncryption(message.getEncryption());
                        if (replacedMessage.getStatus() == Message.STATUS_RECEIVED) {
                            replacedMessage.markUnread();
                        }
                        getManager(ChatStateManager.class).process(packet);
                        mXmppConnectionService.updateMessage(replacedMessage, uuid);
                        if (replacedMessage.getStatus() == Message.STATUS_RECEIVED
                                && (replacedMessage.trusted()
                                        || replacedMessage
                                                .isPrivateMessage()) // TODO do we really want
                                // to send receipts for all
                                // PMs?
                                && remoteMsgId != null
                                && !selfAddressed
                                && !isTypeGroupChat) {
                            getManager(DeliveryReceiptManager.class).processRequest(packet, query);
                        }
                        if (replacedMessage.getEncryption() == Message.ENCRYPTION_PGP) {
                            conversation
                                    .getAccount()
                                    .getPgpDecryptionService()
                                    .discard(replacedMessage);
                            conversation
                                    .getAccount()
                                    .getPgpDecryptionService()
                                    .decrypt(replacedMessage, false);
                        }
                    }
                    mXmppConnectionService.getNotificationService().updateNotification();
                    return;
                } else {
                    Log.d(Config.LOGTAG, "replaced message not found");
                }
            }

            final var deletion =
                    new AppSettings(mXmppConnectionService).getAutomaticMessageDeletionInstant();
            if (deletion.isPresent() && message.getTimeSent() < deletion.get().toEpochMilli()) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid()
                                + ": skipping message from "
                                + message.getCounterpart().toString()
                                + " because it was sent prior to our deletion date");
                return;
            }

            boolean checkForDuplicates =
                    (isTypeGroupChat && packet.hasChild("delay", "urn:xmpp:delay"))
                            || message.isPrivateMessage()
                            || message.getServerMsgId() != null
                            || (query == null
                                    && getManager(MessageArchiveManager.class)
                                            .isCatchupInProgress(conversation));
            if (checkForDuplicates) {
                // TODO the duplicate message check seems very legacy.
                final Message duplicate = conversation.findDuplicateMessage(message);
                if (duplicate != null) {
                    final boolean serverMsgIdUpdated;
                    if (duplicate.getStatus() != Message.STATUS_RECEIVED
                            && duplicate.getMessageId().equals(message.getRemoteMsgId())
                            && duplicate.getServerMsgId() == null
                            && message.getServerMsgId() != null) {
                        duplicate.setServerMsgId(message.getServerMsgId());
                        if (mXmppConnectionService.databaseBackend.updateMessage(
                                duplicate, false)) {
                            serverMsgIdUpdated = true;
                        } else {
                            serverMsgIdUpdated = false;
                            Log.e(Config.LOGTAG, "failed to update message");
                        }
                    } else {
                        serverMsgIdUpdated = false;
                    }
                    Log.d(
                            Config.LOGTAG,
                            "skipping duplicate message with "
                                    + message.getCounterpart()
                                    + ". serverMsgIdUpdated="
                                    + serverMsgIdUpdated);
                    return;
                }
            }

            // Tatrak: a legacy OMEMO part has its own encrypted file message and a public link.
            final boolean omemoAlbumChat = decryptedOmemo
                    && message.getEncryption() == Message.ENCRYPTION_AXOLOTL
                    && !conversationMultiMode && !isTypeGroupChat;
            if (omemoAlbumChat && OmemoAlbum.isDuplicatePart(
                    mXmppConnectionService.databaseBackend, conversation, message)) {
                return;
            }
            if (getManager(ModerationManager.class).isRetracted(conversation, message)) {
                return;
            }

            // Tatrak: XEP-0447/0446, the announced size, name and description of the file; set
            // after the duplicate check, which compares the body as OOB alone left it
            if (sharedFile != null && message.isOOb()) {
                // a private room message keeps the bare URL: url|size is read for TYPE_TEXT only
                if (message.getType() == Message.TYPE_TEXT) message.setBody(sharedFile.getBody());
                message.setFileName(sharedFile.getName());
                message.setCaption(shareText != null ? shareText : sharedFile.getDesc());
                // each further file is a row of its own that names this message (built after the
                // duplicate check, so a replayed message never adds files)
                final var children = new ArrayList<Message>();
                for (final var file : sharedFiles.subList(1, sharedFiles.size())) {
                    final var child =
                            new Message(
                                    conversation,
                                    message.getType() == Message.TYPE_TEXT
                                            ? file.getBody()
                                            : file.getUrl(),
                                    Message.ENCRYPTION_NONE,
                                    status);
                    child.setType(message.getType());
                    child.setOob(true);
                    child.setCounterpart(message.getCounterpart());
                    child.setTrueCounterpart(message.getTrueCounterpart());
                    child.setCarbon(message.isCarbon());
                    child.setTime(message.getTimeSent());
                    child.setFileName(file.getName());
                    child.setParentUuid(message.getUuid());
                    children.add(child);
                }
                message.setChildren(children);
            }
            // Tatrak: an announce's files, each waiting for its source (no URL yet); a replayed
            // announce whose files were filled no longer matches the duplicate check above
            if (!announced.isEmpty()) {
                if (remoteMsgId != null
                        && conversation.findMessageWithRemoteId(remoteMsgId, counterpart) != null) {
                    return;
                }
                setAnnouncedFiles(message, announced);
            }

            final Message omemoParent;
            if (omemoAlbumChat) {
                message.setOmemoAttachTo(OmemoAlbum.attachTo(packet));
                omemoParent = OmemoAlbum.parentFor(
                        mXmppConnectionService.databaseBackend, conversation, message);
            } else {
                omemoParent = null;
            }

            if (omemoParent != null) {
                message.setParentUuid(omemoParent.getUuid());
            } else if (query != null
                    && query.getPagingOrder() == MessageArchiveManager.PagingOrder.REVERSE) {
                conversation.prepend(query.getActualInThisQuery(), message);
            } else {
                conversation.add(message);
            }
            if (query != null && omemoParent == null) {
                query.incrementActualMessageCount();
            }

            if (query == null || query.isCatchup()) { // either no mam or catchup
                if (status == Message.STATUS_SEND || status == Message.STATUS_SEND_RECEIVED) {
                    mXmppConnectionService.markRead(conversation);
                    if (query == null) {
                        getManager(ActivityManager.class)
                                .record(from, ActivityManager.ActivityType.MESSAGE);
                    }
                } else {
                    message.markUnread();
                    notify = omemoParent == null;
                }
            }

            if (message.getEncryption() == Message.ENCRYPTION_PGP) {
                notify =
                        conversation
                                .getAccount()
                                .getPgpDecryptionService()
                                .decrypt(message, notify);
            } else if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE
                    || message.getEncryption() == Message.ENCRYPTION_AXOLOTL_FAILED) {
                notify = false;
            }

            if (query == null) {
                getManager(ChatStateManager.class).process(packet);
            }

            if (message.getStatus() == Message.STATUS_RECEIVED
                    && (message.trusted() || message.isPrivateMessage())
                    && remoteMsgId != null
                    && !selfAddressed
                    && !isTypeGroupChat) {
                getManager(DeliveryReceiptManager.class).processRequest(packet, query);
            }

            mXmppConnectionService.databaseBackend.createMessage(message); // Tatrak: with its further files
            if (omemoParent != null) {
                OmemoAlbum.append(omemoParent, message);
            } else if (omemoAlbumChat) {
                for (final var part : OmemoAlbum.relink(
                        mXmppConnectionService.databaseBackend, conversation, message)) {
                    mXmppConnectionService.getNotificationService().clear(part);
                }
            }
            final HttpConnectionManager manager =
                    this.mXmppConnectionService.getHttpConnectionManager();
            final var autoAcceptFileSize =
                    new AppSettings(mXmppConnectionService).getAutoAcceptFileSize();
            // Tatrak: with an announced size the body is url|size (XEP-0447)
            // a file without TLS waits for the user, so it is announced as any other message
            if (message.trusted()
                    && (message.treatAsDownloadable()
                            || MessageUtils.unInitiatedButKnownSize(message))
                    && autoAcceptFileSize.isPresent()
                    && !HttpConnectionManager.withoutTls(message)) {
                manager.createNewDownloadConnection(message);
            } else if (notify) {
                if (query != null && query.isCatchup()) {
                    mXmppConnectionService.getNotificationService().pushFromBacklog(message);
                } else {
                    mXmppConnectionService.getNotificationService().push(message);
                }
            }
            // Tatrak: further files download under the message's own rule
            for (final var child : message.getChildren()) {
                if (!omemoAlbumChat && message.trusted()
                        && (child.treatAsDownloadable()
                                || MessageUtils.unInitiatedButKnownSize(child))
                        && autoAcceptFileSize.isPresent()) {
                    manager.createNewDownloadConnection(child);
                }
            }
            this.mXmppConnectionService.updateConversationUi();
        } else { // no body

            final var conversation = mXmppConnectionService.find(account, counterpart.asBareJid());
            if (axolotlEncrypted != null) {
                final Jid origin;
                if (conversation != null && conversation.getMode() == Conversation.MODE_MULTI) {
                    final var user =
                            getManager(MultiUserChatManager.class).getMucUser(packet, query);
                    origin = user == null ? null : user.getRealJid();
                    if (origin == null) {
                        Log.d(
                                Config.LOGTAG,
                                "omemo key transport message in anonymous conference received");
                        return;
                    }
                } else if (isTypeGroupChat) {
                    return;
                } else {
                    origin = from;
                }
                try {
                    final XmppAxolotlMessage xmppAxolotlMessage =
                            XmppAxolotlMessage.fromElement(axolotlEncrypted, origin.asBareJid());
                    account.getAxolotlService()
                            .processReceivingKeyTransportMessage(xmppAxolotlMessage, query != null);
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": omemo key transport message received from "
                                    + origin);
                } catch (Exception e) {
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": invalid omemo key transport message received "
                                    + e.getMessage());
                    return;
                }
            }

            if (query == null) {
                getManager(ChatStateManager.class).process(packet);
            }

            if (isTypeGroupChat) {
                if (packet.hasChild("subject")
                        && !packet.hasChild("thread")) { // We already know it has no body per above
                    if (conversation != null && conversation.getMode() == Conversation.MODE_MULTI) {
                        conversation.setHasMessagesLeftOnServer(conversation.countMessages() > 0);
                        final LocalizedContent subject = packet.getSubject();
                        if (subject != null
                                && getManager(MultiUserChatManager.class)
                                        .getOrCreateState(conversation)
                                        .setSubject(subject.content)) {
                            mXmppConnectionService.updateConversation(conversation);
                        }
                        mXmppConnectionService.updateConversationUi();
                        return;
                    }
                }
            }

            // begin JMI parsing
            if (packet.hasExtension(JingleMessage.class)) {
                getManager(JingleMessageManager.class)
                        .processJingleMessage(
                                packet,
                                counterpart,
                                query,
                                offlineMessagesRetrieved,
                                serverMsgId,
                                timestamp,
                                status);
            }

            if (packet.hasExtension(im.conversations.android.xmpp.model.receipts.Received.class)) {
                getManager(DeliveryReceiptManager.class).processReceived(packet, query);
            }

            if (packet.hasExtension(Displayed.class)) {
                getManager(DisplayedManager.class)
                        .processDisplayed(packet, selfAddressed, counterpart, query);
            }

            if (packet.hasExtension(Reactions.class)) {
                getManager(ReactionManager.class).processReactions(packet, counterpart, query);
            }

            // Tatrak: read the retraction from the unwrapped packet, so a moderation found in the
            // room's own archive applies too; only the room itself may send one
            if (isRoomModeration(packet, originalFrom)) {
                getManager(ModerationManager.class).handleRetraction(packet);
            } else if (isUserRetraction(packet)) {
                // no body, so nothing encrypted: proves nothing for an encrypted target
                getManager(ModerationManager.class).handleUserRetraction(packet, counterpart, null);
            }

            // end no body
        }

        if (original.hasExtension(Event.class)) {
            getManager(PubSubManager.class).handleEvent(original);
        }

        final var nick = packet.getExtension(Nick.class);
        if (nick != null && Jid.Invalid.isValid(from)) {
            if (getManager(MultiUserChatManager.class).isOpenMultiUserChat(from)) {
                return;
            }
            final Contact contact = account.getRoster().getContact(from);
            if (contact.setPresenceName(nick.getContent())) {
                connection.getManager(RosterManager.class).writeToDatabaseAsync();
                mXmppConnectionService.getAvatarService().clear(contact);
            }
        }
    }

    private static Pair<im.conversations.android.xmpp.model.stanza.Message, Long>
            getForwardedMessagePacket(
                    final im.conversations.android.xmpp.model.stanza.Message original,
                    Class<? extends Extension> clazz) {
        final var extension = original.getExtension(clazz);
        final var forwarded = extension == null ? null : extension.getExtension(Forwarded.class);
        if (forwarded == null) {
            return null;
        }
        final Long timestamp = AbstractParser.parseTimestamp(forwarded, null);
        final var forwardedMessage = forwarded.getMessage();
        if (forwardedMessage == null) {
            return null;
        }
        return new Pair<>(forwardedMessage, timestamp);
    }

    private static Pair<im.conversations.android.xmpp.model.stanza.Message, Long>
            getForwardedMessagePacket(
                    final im.conversations.android.xmpp.model.stanza.Message original,
                    final String name,
                    final String namespace) {
        final Element wrapper = original.findChild(name, namespace);
        final var forwardedElement =
                wrapper == null ? null : wrapper.findChild("forwarded", Namespace.FORWARD);
        if (forwardedElement instanceof Forwarded forwarded) {
            final Long timestamp = AbstractParser.parseTimestamp(forwarded, null);
            final var forwardedMessage = forwarded.getMessage();
            if (forwardedMessage == null) {
                return null;
            }
            return new Pair<>(forwardedMessage, timestamp);
        }
        return null;
    }

    /** Tatrak: a retraction only the room itself may send (live, or found in its archive). */
    static boolean isRoomModeration(
            final im.conversations.android.xmpp.model.stanza.Message packet,
            final Jid originalFrom) {
        return packet.hasExtension(Retract.class)
                && packet.getType() == im.conversations.android.xmpp.model.stanza.Message.Type.GROUPCHAT
                && originalFrom != null
                && originalFrom.isBareJid()
                && originalFrom.equals(packet.getFrom());
    }

    private static boolean isUserRetraction(
            final im.conversations.android.xmpp.model.stanza.Message packet) {
        final var retract = packet.getExtension(Retract.class);
        return retract != null && retract.getModerated() == null;
    }

    /** Tatrak: the announce's files (XEP-0447), each without a URL until its source comes. */
    static void setAnnouncedFiles(
            final Message message, final List<StatelessFileShare.Announced> announced) {
        message.setSfsId(announced.get(0).getId());
        message.setFileName(announced.get(0).getName());
        final var children = new ArrayList<Message>();
        for (final var file : announced.subList(1, announced.size())) {
            final var child =
                    new Message(
                            message.getConversation(),
                            "",
                            Message.ENCRYPTION_NONE,
                            message.getStatus());
            child.setType(message.getType());
            child.setCounterpart(message.getCounterpart());
            child.setTrueCounterpart(message.getTrueCounterpart());
            child.setCarbon(message.isCarbon());
            child.setTime(message.getTimeSent());
            child.setParentUuid(message.getUuid());
            child.setSfsId(file.getId());
            child.setFileName(file.getName());
            children.add(child);
        }
        message.setChildren(children);
    }

    /**
     * Tatrak: the announce (XEP-0447) a source message names, when the same sender sent it: in a
     * chat the conversation is the peer, so the direction makes the sender; in a room the occupant
     * id, and no match without one. A room names messages by the stanza id it assigned.
     */
    static Message sourceAnnounce(
            final Conversation conversation,
            final String announceId,
            final boolean isTypeGroupChat,
            final int status,
            final String occupantId) {
        final boolean multi = conversation.getMode() == Conversation.MODE_MULTI;
        if (multi && occupantId == null) return null;
        final var announce =
                isTypeGroupChat
                        ? conversation.findMessageWithServerMsgId(announceId)
                        : conversation.findMessageWithUuidOrRemoteId(
                                announceId, occupantId, status == Message.STATUS_RECEIVED);
        return isSourceAnnounce(announce, multi, isTypeGroupChat, status, occupantId)
                ? announce : null;
    }

    static boolean isSourceAnnounce(
            final Message announce,
            final boolean multi,
            final boolean groupChat,
            final int status,
            final String occupantId) {
        return announce != null
                && announce.getSfsId() != null
                && (!multi || (occupantId != null && occupantId.equals(announce.getOccupantId())
                        && announce.isPrivateMessage() != groupChat))
                && (groupChat || (announce.getStatus() == Message.STATUS_RECEIVED)
                        == (status == Message.STATUS_RECEIVED));
    }

    // Tatrak: use the room's trusted id in public rooms and the sender's <message id> elsewhere.
    static String sourceStanzaId(
            final String packetId, final String remoteId, final String serverId,
            final boolean groupChat) {
        if (groupChat) return Strings.emptyToNull(serverId);
        return Strings.emptyToNull(Strings.isNullOrEmpty(packetId) ? remoteId : packetId);
    }

    /**
     * Tatrak: the file of {@code announce} this source is for; the caller drops the source when
     * the file already has a URL (a reflection, replay or second source). Null for no such file.
     */
    static Message sourceFile(
            final Message announce, final StatelessFileShare.AttachedSource source) {
        for (final var file : MessageGenerator.albumFiles(announce)) {
            if (source.getFileId().equals(file.getSfsId())) {
                return file;
            }
        }
        return null;
    }

    /**
     * Tatrak: fills the file row an earlier XEP-0447 announce of the same sender named with this
     * source's URL and returns the announce; also returns it, unchanged, when that row already has
     * a URL. Null when the source belongs to no known announce file.
     */
    private Message fillAnnouncedFile(
            final Conversation conversation,
            final StatelessFileShare.AttachedSource source,
            final boolean isTypeGroupChat,
            final int status,
            final String occupantId,
            final String sourceId) {
        final boolean multi = conversation.getMode() == Conversation.MODE_MULTI;
        if (multi && occupantId == null) return null;
        var announce = sourceAnnounce(
                conversation, source.getAnnounceId(), isTypeGroupChat, status, occupantId);
        if (announce == null) {
            announce = mXmppConnectionService.databaseBackend.getAlbumAnnounce(
                    conversation, source.getAnnounceId(), isTypeGroupChat,
                    candidate -> isSourceAnnounce(candidate, multi, isTypeGroupChat, status, occupantId));
            if (announce == null) return null;
        } else if (announce.getChildren().isEmpty()) {
            mXmppConnectionService.databaseBackend.loadChildren(List.of(announce));
        }
        final var file = sourceFile(announce, source);
        if (file == null) return null;
        if (file.getFileParams().url != null) return announce;
        final var share = source.getShare();
        // a private room message keeps the bare URL: url|size is read for TYPE_TEXT only
        file.setBody(file.getType() == Message.TYPE_TEXT ? share.getBody() : share.getUrl());
        file.setOob(true);
        file.setSfsSourceId(sourceId);
        mXmppConnectionService.databaseBackend.updateMessage(file, true);
        if (announce.trusted()
                && (file.treatAsDownloadable() || MessageUtils.unInitiatedButKnownSize(file))
                && new AppSettings(mXmppConnectionService).getAutoAcceptFileSize().isPresent()) {
            mXmppConnectionService.getHttpConnectionManager().createNewDownloadConnection(file);
        }
        mXmppConnectionService.updateConversationUi();
        return announce;
    }

    /** Tatrak: XEP-0393, the sender asked for the body not to be styled. */
    static boolean isUnstyled(final im.conversations.android.xmpp.model.stanza.Message packet) {
        return packet.hasChild("unstyled", Namespace.STYLING);
    }

    private static ReplyTo replyTo(final im.conversations.android.xmpp.model.stanza.Message packet) {
        final var reply = packet.getExtension(Reply.class);
        final var id = reply == null ? null : reply.getId();
        if (id == null) {
            return null;
        }
        final var range = Fallback.get(packet, Reply.class, Body.class);
        if (range.isPresent() && range.get() instanceof Fallback.StartEndRange r) {
            return new ReplyTo(id, reply.getTo(), r.start(), r.end());
        }
        return new ReplyTo(id, reply.getTo(), -1, -1);
    }
}
