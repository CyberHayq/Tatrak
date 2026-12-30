package eu.siacs.conversations.services;

import static eu.siacs.conversations.utils.Compatibility.s;

import am.cyberhayq.chat.lock.AppLock;
import am.cyberhayq.chat.notifications.NotificationContent;
import am.cyberhayq.chat.notifications.ReactionNotifications;
import am.cyberhayq.chat.ui.settings.LanguageSettingsKt;
import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.ActivityCompat;
import androidx.core.app.LocaleManagerCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationCompat.BigPictureStyle;
import androidx.core.app.NotificationCompat.Builder;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.content.ContextCompat;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.core.os.LocaleListCompat;
import com.google.common.base.Joiner;
import com.google.common.base.Optional;
import com.google.common.base.Splitter;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.common.primitives.Ints;
import eu.siacs.conversations.AppSettings;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.android.Device;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.ui.ConversationsActivity;
import eu.siacs.conversations.ui.EditAccountActivity;
import eu.siacs.conversations.ui.RtpSessionActivity;
import eu.siacs.conversations.utils.AccountUtils;
import eu.siacs.conversations.utils.Compatibility;
import eu.siacs.conversations.utils.GeoHelper;
import eu.siacs.conversations.utils.TorServiceUtils;
import eu.siacs.conversations.utils.UIHelper;
import eu.siacs.conversations.xmpp.XmppConnection;
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection;
import eu.siacs.conversations.xmpp.jingle.Media;
import eu.siacs.conversations.xmpp.manager.ActivityManager;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NotificationService {

    public static final Object CATCHUP_LOCK = new Object();

    private static final int LED_COLOR = 0xff00ff00;

    private static final long[] CALL_PATTERN = {0, 500, 300, 600, 3000};

    private static final String MESSAGES_GROUP = "eu.siacs.conversations.messages";
    private static final String MISSED_CALLS_GROUP = "eu.siacs.conversations.missed_calls";
    private static final int NOTIFICATION_ID_MULTIPLIER = 1024 * 1024;
    static final int FOREGROUND_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 4;
    public static final int NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 2; // Tatrak: public
    private static final int ERROR_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 6;
    private static final int INCOMING_CALL_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 8;
    public static final int ONGOING_CALL_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 10;
    public static final int MISSED_CALL_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 12;
    private static final int DELIVERY_FAILED_SUMMARY_NOTIFICATION_ID =
            NOTIFICATION_ID_MULTIPLIER * 13;
    private static final int DELIVERY_FAILED_NOTIFICATION_ID = NOTIFICATION_ID_MULTIPLIER * 14;
    public static final int ONGOING_VIDEO_TRANSCODING_NOTIFICATION_ID =
            NOTIFICATION_ID_MULTIPLIER * 14;
    private final XmppConnectionService mXmppConnectionService;
    private final LinkedHashMap<String, ArrayList<Message>> notifications = new LinkedHashMap<>();
    private final HashMap<Conversation, AtomicInteger> mBacklogMessageCounter = new HashMap<>();
    private final LinkedHashMap<Conversational, MissedCallsInfo> mMissedCalls =
            new LinkedHashMap<>();
    private Conversation mOpenConversation;
    private boolean mIsInForeground;

    private static final String INCOMING_CALLS_NOTIFICATION_CHANNEL = "incoming_calls_channel";
    private static final String INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX =
            "incoming_calls_channel#";
    public static final String MESSAGES_NOTIFICATION_CHANNEL = "messages";

    // Tatrak: the context every notification text and channel name comes from (see tatrakLanguage())
    private volatile Context tatrakLanguage;
    // Tatrak: the in-app language tatrakLanguage was made for (empty: the system's)
    private LocaleListCompat tatrakLocales = LocaleListCompat.getEmptyLocaleList();
    // Tatrak: chats whose notification says that the app lock refused a reply; guarded by notifications
    private final Set<String> refusedReplies = new HashSet<>();
    // Tatrak: the newest reply of a chat known as not sent, until a later one is; of all services, as a reply may
    // outlive its own
    private static final Map<String, Long> failedReplies = new HashMap<>();
    // Tatrak: posts again what a redraw had to remove for a moment
    private final Handler returns = new Handler(Looper.getMainLooper());
    // Tatrak: the service was destroyed; its work goes on, but messages and calls are the next one's to show
    private volatile boolean ended;

    NotificationService(final XmppConnectionService service) {
        this.mXmppConnectionService = service;
    }

    // Tatrak: below API 33 the service keeps the system language; texts follow the in-app one
    private Context tatrakLanguage() {
        final Context language = tatrakLanguage;
        return language == null ? mXmppConnectionService : language;
    }

    private static boolean displaySnoozeAction(List<Message> messages) {
        int numberOfMessagesWithoutReply = 0;
        for (Message message : messages) {
            if (message.getStatus() == Message.STATUS_RECEIVED) {
                ++numberOfMessagesWithoutReply;
            } else {
                return false;
            }
        }
        return numberOfMessagesWithoutReply >= 3;
    }

    public static Pattern generateNickHighlightPattern(final String nick) {
        return Pattern.compile("(?<=(^|\\s))" + Pattern.quote(nick) + "(?=\\s|$|\\p{Punct})");
    }

    private static boolean isImageMessage(Message message) {
        return message.getType() != Message.TYPE_TEXT
                && message.getTransferable() == null
                && !message.isDeleted()
                && message.getEncryption() != Message.ENCRYPTION_PGP
                && message.getFileParams().height > 0;
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    void initializeChannels() {
        // Tatrak: texts in the stored in-app language; lookups and settings through the service
        tatrakLocales = LocaleManagerCompat.getApplicationLocales(mXmppConnectionService);
        tatrakLanguage = LanguageSettingsKt.languageContext(mXmppConnectionService, tatrakLocales);
        final Context c = tatrakLanguage;
        final NotificationManager notificationManager =
                mXmppConnectionService.getSystemService(NotificationManager.class);
        if (notificationManager == null) {
            return;
        }

        notificationManager.deleteNotificationChannel("export");
        notificationManager.deleteNotificationChannel("incoming_calls");
        notificationManager.deleteNotificationChannel(INCOMING_CALLS_NOTIFICATION_CHANNEL);

        notificationManager.createNotificationChannelGroup(
                new NotificationChannelGroup(
                        "status", c.getString(R.string.notification_group_status_information)));
        notificationManager.createNotificationChannelGroup(
                new NotificationChannelGroup(
                        "chats", c.getString(R.string.notification_group_messages)));
        notificationManager.createNotificationChannelGroup(
                new NotificationChannelGroup(
                        "calls", c.getString(R.string.notification_group_calls)));
        final NotificationChannel foregroundServiceChannel =
                new NotificationChannel(
                        "foreground",
                        c.getString(R.string.foreground_service_channel_name),
                        NotificationManager.IMPORTANCE_MIN);
        foregroundServiceChannel.setDescription(
                c.getString(
                        R.string.foreground_service_channel_description,
                        c.getString(R.string.app_name)));
        foregroundServiceChannel.setShowBadge(false);
        foregroundServiceChannel.setGroup("status");
        notificationManager.createNotificationChannel(foregroundServiceChannel);
        final NotificationChannel errorChannel =
                new NotificationChannel(
                        "error",
                        c.getString(R.string.error_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
        errorChannel.setDescription(c.getString(R.string.error_channel_description));
        errorChannel.setShowBadge(false);
        errorChannel.setGroup("status");
        notificationManager.createNotificationChannel(errorChannel);

        final NotificationChannel videoCompressionChannel =
                new NotificationChannel(
                        "compression",
                        c.getString(R.string.video_compression_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
        videoCompressionChannel.setShowBadge(false);
        videoCompressionChannel.setGroup("status");
        notificationManager.createNotificationChannel(videoCompressionChannel);

        final NotificationChannel exportChannel =
                new NotificationChannel(
                        "backup",
                        c.getString(R.string.backup_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
        exportChannel.setShowBadge(false);
        exportChannel.setGroup("status");
        notificationManager.createNotificationChannel(exportChannel);

        createInitialIncomingCallChannelIfNecessary(mXmppConnectionService); // Tatrak: service

        final NotificationChannel ongoingCallsChannel =
                new NotificationChannel(
                        "ongoing_calls",
                        c.getString(R.string.ongoing_calls_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
        ongoingCallsChannel.setShowBadge(false);
        ongoingCallsChannel.setGroup("calls");
        notificationManager.createNotificationChannel(ongoingCallsChannel);

        final NotificationChannel missedCallsChannel =
                new NotificationChannel(
                        "missed_calls",
                        c.getString(R.string.missed_calls_channel_name),
                        NotificationManager.IMPORTANCE_HIGH);
        missedCallsChannel.setShowBadge(true);
        missedCallsChannel.setSound(null, null);
        missedCallsChannel.setLightColor(LED_COLOR);
        missedCallsChannel.enableLights(true);
        missedCallsChannel.setGroup("calls");
        notificationManager.createNotificationChannel(missedCallsChannel);

        final var messagesChannel =
                prepareMessagesChannel(c, MESSAGES_NOTIFICATION_CHANNEL); // Tatrak: c
        notificationManager.createNotificationChannel(messagesChannel);
        final NotificationChannel silentMessagesChannel =
                new NotificationChannel(
                        "silent_messages",
                        c.getString(R.string.silent_messages_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
        silentMessagesChannel.setDescription(
                c.getString(R.string.silent_messages_channel_description));
        silentMessagesChannel.setShowBadge(true);
        silentMessagesChannel.setLightColor(LED_COLOR);
        silentMessagesChannel.enableLights(true);
        silentMessagesChannel.setGroup("chats");
        notificationManager.createNotificationChannel(silentMessagesChannel);

        final NotificationChannel deliveryFailedChannel =
                new NotificationChannel(
                        "delivery_failed",
                        c.getString(R.string.delivery_failed_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT);
        deliveryFailedChannel.setShowBadge(false);
        deliveryFailedChannel.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .build());
        deliveryFailedChannel.setGroup("chats");
        notificationManager.createNotificationChannel(deliveryFailedChannel);
        relabelChannels(); // Tatrak: the existing incoming-call channel too
    }

    /**
     * Tatrak: a choice in the Language list (just made, or before the service was bound; AppCompat
     * stores it asynchronously, so it is passed): texts and the existing channels' labels.
     */
    @RequiresApi(api = Build.VERSION_CODES.O)
    public void setLanguage(final LocaleListCompat locales) {
        if (locales.equals(tatrakLocales)) {
            return;
        }
        tatrakLocales = locales;
        tatrakLanguage = LanguageSettingsKt.languageContext(mXmppConnectionService, locales);
        relabelChannels();
    }

    /**
     * Tatrak: names and descriptions of the existing channels and groups, by the ids
     * initializeChannels registers; re-creating an existing id changes only its labels, so the
     * user's channel settings stay.
     */
    @RequiresApi(api = Build.VERSION_CODES.O)
    private void relabelChannels() {
        final Context c = tatrakLanguage();
        final NotificationManager notificationManager =
                mXmppConnectionService.getSystemService(NotificationManager.class);
        if (notificationManager == null) {
            return;
        }
        final Map<String, Integer> groups =
                ImmutableMap.of(
                        "status", R.string.notification_group_status_information,
                        "chats", R.string.notification_group_messages,
                        "calls", R.string.notification_group_calls);
        for (final NotificationChannelGroup group :
                notificationManager.getNotificationChannelGroups()) {
            final Integer name = groups.get(group.getId());
            if (name != null) {
                notificationManager.createNotificationChannelGroup(
                        new NotificationChannelGroup(group.getId(), c.getString(name)));
            }
        }
        for (final NotificationChannel channel : notificationManager.getNotificationChannels()) {
            final String id = channel.getId();
            switch (id.startsWith(INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX)
                    ? INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX
                    : id) {
                case "foreground" -> {
                    channel.setName(c.getString(R.string.foreground_service_channel_name));
                    channel.setDescription(
                            c.getString(
                                    R.string.foreground_service_channel_description,
                                    c.getString(R.string.app_name)));
                }
                case "error" -> {
                    channel.setName(c.getString(R.string.error_channel_name));
                    channel.setDescription(c.getString(R.string.error_channel_description));
                }
                case "compression" ->
                        channel.setName(c.getString(R.string.video_compression_channel_name));
                case "backup" -> channel.setName(c.getString(R.string.backup_channel_name));
                case INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX ->
                        channel.setName(c.getString(R.string.incoming_calls_channel_name));
                case "ongoing_calls" ->
                        channel.setName(c.getString(R.string.ongoing_calls_channel_name));
                case "missed_calls" ->
                        channel.setName(c.getString(R.string.missed_calls_channel_name));
                case MESSAGES_NOTIFICATION_CHANNEL ->
                        channel.setName(c.getString(R.string.messages_channel_name));
                case "silent_messages" -> {
                    channel.setName(c.getString(R.string.silent_messages_channel_name));
                    channel.setDescription(
                            c.getString(R.string.silent_messages_channel_description));
                }
                case "delivery_failed" ->
                        channel.setName(c.getString(R.string.delivery_failed_channel_name));
                default -> {
                    continue;
                }
            }
            notificationManager.createNotificationChannel(channel);
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.R)
    public static void createConversationChannel(
            final Context context, final ShortcutInfoCompat shortcut) {
        final var messagesChannel = prepareMessagesChannel(context, UUID.randomUUID().toString());
        messagesChannel.setName(shortcut.getShortLabel());
        messagesChannel.setConversationId(MESSAGES_NOTIFICATION_CHANNEL, shortcut.getId());
        final var notificationManager = context.getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(messagesChannel);
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static NotificationChannel prepareMessagesChannel(
            final Context context, final String id) {
        final NotificationChannel messagesChannel =
                new NotificationChannel(
                        id,
                        context.getString(R.string.messages_channel_name),
                        NotificationManager.IMPORTANCE_HIGH);
        messagesChannel.setShowBadge(true);
        messagesChannel.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .build());
        messagesChannel.setLightColor(LED_COLOR);
        final int dat = 70;
        final long[] pattern = {0, 3 * dat, dat, dat};
        messagesChannel.setVibrationPattern(pattern);
        messagesChannel.enableVibration(true);
        messagesChannel.enableLights(true);
        messagesChannel.setGroup("chats");
        return messagesChannel;
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static void createInitialIncomingCallChannelIfNecessary(final Context context) {
        final var currentIteration = getCurrentIncomingCallChannelIteration(context);
        if (currentIteration.isPresent()) {
            return;
        }
        createInitialIncomingCallChannel(context);
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    public static Optional<Integer> getCurrentIncomingCallChannelIteration(final Context context) {
        final var notificationManager = context.getSystemService(NotificationManager.class);
        for (final NotificationChannel channel : notificationManager.getNotificationChannels()) {
            final String id = channel.getId();
            if (Strings.isNullOrEmpty(id)) {
                continue;
            }
            if (id.startsWith(INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX)) {
                final var parts = Splitter.on('#').splitToList(id);
                if (parts.size() == 2) {
                    final var iteration = Ints.tryParse(parts.get(1));
                    if (iteration != null) {
                        return Optional.of(iteration);
                    }
                }
            }
        }
        return Optional.absent();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    public static Optional<NotificationChannel> getCurrentIncomingCallChannel(
            final Context context) {
        final var iteration = getCurrentIncomingCallChannelIteration(context);
        return iteration.transform(i -> {
            final var notificationManager = context.getSystemService(NotificationManager.class);
            return notificationManager.getNotificationChannel(
                    INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX + i);
        });
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static void createInitialIncomingCallChannel(final Context context) {
        final var appSettings = new AppSettings(context);
        final var ringtoneUri = appSettings.getRingtone();
        createIncomingCallChannel(context, ringtoneUri, 0);
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    public static void recreateIncomingCallChannel(final Context context, final Uri ringtone) {
        final var currentIteration = getCurrentIncomingCallChannelIteration(context);
        final int nextIteration;
        if (currentIteration.isPresent()) {
            final var notificationManager = context.getSystemService(NotificationManager.class);
            notificationManager.deleteNotificationChannel(
                    INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX + currentIteration.get());
            nextIteration = currentIteration.get() + 1;
        } else {
            nextIteration = 0;
        }
        createIncomingCallChannel(context, ringtone, nextIteration);
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static void createIncomingCallChannel(
            final Context context, final Uri ringtoneUri, final int iteration) {
        final var notificationManager = context.getSystemService(NotificationManager.class);
        final var id = INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX + iteration;
        Log.d(Config.LOGTAG, "creating incoming call channel with id " + id);
        final NotificationChannel incomingCallsChannel =
                new NotificationChannel(
                        id,
                        context.getString(R.string.incoming_calls_channel_name),
                        NotificationManager.IMPORTANCE_HIGH);
        incomingCallsChannel.setSound(
                ringtoneUri,
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        incomingCallsChannel.setShowBadge(false);
        incomingCallsChannel.setLightColor(LED_COLOR);
        incomingCallsChannel.enableLights(true);
        incomingCallsChannel.setGroup("calls");
        incomingCallsChannel.setBypassDnd(true);
        incomingCallsChannel.enableVibration(true);
        incomingCallsChannel.setVibrationPattern(CALL_PATTERN);
        notificationManager.createNotificationChannel(incomingCallsChannel);
    }

    private boolean notifyMessage(final Message message) {
        final var appSettings = new AppSettings(mXmppConnectionService.getApplicationContext());
        final Conversation conversation = (Conversation) message.getConversation();
        return message.getStatus() == Message.STATUS_RECEIVED
                && !conversation.isMuted()
                && (conversation.alwaysNotify()
                        || wasHighlightedOrPrivate(message)
                        // Tatrak: a reaction to our own message counts as a mention
                        || ReactionNotifications.isReaction(message))
                && (!conversation.isWithStranger() || appSettings.isNotificationsFromStrangers())
                && message.getType() != Message.TYPE_RTP_SESSION;
    }

    private boolean notifyMissedCall(final Message message) {
        return message.getType() == Message.TYPE_RTP_SESSION
                && message.getStatus() == Message.STATUS_RECEIVED;
    }

    public void pushFromBacklog(final Message message) {
        if (notifyMessage(message)) {
            synchronized (notifications) {
                getBacklogMessageCounter((Conversation) message.getConversation())
                        .incrementAndGet();
                pushToStack(message);
            }
        } else if (notifyMissedCall(message)) {
            synchronized (mMissedCalls) {
                pushMissedCall(message);
            }
        }
    }

    private AtomicInteger getBacklogMessageCounter(Conversation conversation) {
        synchronized (mBacklogMessageCounter) {
            if (!mBacklogMessageCounter.containsKey(conversation)) {
                mBacklogMessageCounter.put(conversation, new AtomicInteger(0));
            }
            return mBacklogMessageCounter.get(conversation);
        }
    }

    // Tatrak: right behind the message it answers, as others may have come while it was encrypted; those stay unanswered
    void pushFromDirectReply(final Message message, final String answered) {
        final var conversation = message.getConversationUuid();
        synchronized (notifications) {
            final var messages = notifications.get(conversation);
            if (messages == null) {
                clearMessages(conversation, false); // a reply alone is no notification
                return;
            }
            final int index = Iterables.indexOf(messages, m -> m.getUuid().equals(answered));
            if (index >= 0) {
                int position = index + 1;
                while (position < messages.size()
                        && (messages.get(position).getStatus() != Message.STATUS_RECEIVED
                                || ReactionNotifications.isReaction(messages.get(position)))) {
                    position++;
                }
                messages.add(position, message);
            }
            updateNotification(false); // also ends the reply field's spinner
        }
    }

    public void finishBacklog(boolean notify, Account account) {
        synchronized (notifications) {
            mXmppConnectionService.updateUnreadCountBadge();
            if (account == null || !notify) {
                updateFromBacklog(notify, null);
            } else {
                final int count;
                final List<String> conversations;
                synchronized (this.mBacklogMessageCounter) {
                    conversations = getBacklogConversations(account);
                    count = getBacklogMessageCount(account);
                }
                updateFromBacklog(count > 0, conversations);
            }
        }
        synchronized (mMissedCalls) {
            updateMissedCallNotifications(mMissedCalls.keySet());
        }
    }

    // Tatrak: nothing unread is no reason to remove what an earlier process left, such as a reaction
    private void updateFromBacklog(final boolean notify, final List<String> conversations) {
        if (!notifications.isEmpty()) {
            updateNotification(notify, conversations);
        }
    }

    private List<String> getBacklogConversations(Account account) {
        final List<String> conversations = new ArrayList<>();
        for (Map.Entry<Conversation, AtomicInteger> entry : mBacklogMessageCounter.entrySet()) {
            if (entry.getKey().getAccount() == account) {
                conversations.add(entry.getKey().getUuid());
            }
        }
        return conversations;
    }

    private int getBacklogMessageCount(Account account) {
        int count = 0;
        for (Iterator<Map.Entry<Conversation, AtomicInteger>> it =
                        mBacklogMessageCounter.entrySet().iterator();
                it.hasNext(); ) {
            Map.Entry<Conversation, AtomicInteger> entry = it.next();
            if (entry.getKey().getAccount() == account) {
                count += entry.getValue().get();
                it.remove();
            }
        }
        Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": backlog message count=" + count);
        return count;
    }

    void finishBacklog() {
        finishBacklog(false, null);
    }

    private void pushToStack(final Message message) {
        final String conversationUuid = message.getConversationUuid();
        if (notifications.containsKey(conversationUuid)) {
            notifications.get(conversationUuid).add(message);
        } else {
            final ArrayList<Message> mList = new ArrayList<>();
            mList.add(message);
            notifications.put(conversationUuid, mList);
        }
    }

    public void push(final Message message) {
        // Tatrak: a message's further file (XEP-0447, e.g. its download offer) is announced by the message
        if (message.getParentUuid() != null) return;
        synchronized (CATCHUP_LOCK) {
            final XmppConnection connection =
                    message.getConversation().getAccount().getXmppConnection();
            if (connection != null && connection.isWaitingForSmCatchup()) {
                connection.incrementSmCatchupMessageCounter();
                pushFromBacklog(message);
            } else {
                pushNow(message);
            }
        }
    }

    public void pushFailedDelivery(final Message message) {
        final Conversation conversation = (Conversation) message.getConversation();
        if (this.mIsInForeground
                && !new Device(mXmppConnectionService).isScreenLocked()
                && this.mOpenConversation == message.getConversation()) {
            Log.d(
                    Config.LOGTAG,
                    message.getConversation().getAccount().getJid().asBareJid()
                            + ": suppressing failed delivery notification because conversation is"
                            + " open");
            return;
        }
        final PendingIntent pendingIntent = createContentIntent(conversation);
        final int failedDeliveries = conversation.countFailedDeliveries();
        final Notification notification =
                new Builder(mXmppConnectionService, "delivery_failed")
                        .setContentTitle(
                                NotificationContent.showsName(mXmppConnectionService)
                                        ? conversation.getName()
                                        : tatrakLanguage().getString(R.string.app_name))
                        .setAutoCancel(true)
                        .setSmallIcon(R.drawable.ic_error_24dp)
                        .setContentText(
                                tatrakLanguage()
                                        .getResources()
                                        .getQuantityText(
                                                R.plurals.some_messages_could_not_be_delivered,
                                                failedDeliveries))
                        .setGroup("delivery_failed")
                        .setContentIntent(pendingIntent)
                        .build();
        final Notification summaryNotification =
                new Builder(mXmppConnectionService, "delivery_failed")
                        .setContentTitle(
                                tatrakLanguage().getString(R.string.failed_deliveries))
                        .setContentText(
                                tatrakLanguage()
                                        .getResources()
                                        .getQuantityText(
                                                R.plurals.some_messages_could_not_be_delivered,
                                                1024))
                        .setSmallIcon(R.drawable.ic_error_24dp)
                        .setGroup("delivery_failed")
                        .setGroupSummary(true)
                        .setAutoCancel(true)
                        .build();
        notify(conversation.getUuid(), DELIVERY_FAILED_NOTIFICATION_ID, notification);
        notify(DELIVERY_FAILED_SUMMARY_NOTIFICATION_ID, summaryNotification);
    }

    public void clearFailedDelivery(final Message message) {
        if (message.getConversation() instanceof Conversation conversation) {
            this.cancel(conversation.getUuid(), DELIVERY_FAILED_NOTIFICATION_ID);
        }
    }

    public synchronized void startRinging(
            final AbstractJingleConnection.Id id, final Set<Media> media) {
        showIncomingCallNotification(id, media, false);
    }

    private void showIncomingCallNotification(
            final AbstractJingleConnection.Id id,
            final Set<Media> media,
            final boolean onlyAlertOnce) {
        final Intent fullScreenIntent =
                new Intent(mXmppConnectionService, RtpSessionActivity.class);
        fullScreenIntent.putExtra(
                RtpSessionActivity.EXTRA_ACCOUNT, id.account.getJid().asBareJid().toString());
        fullScreenIntent.putExtra(RtpSessionActivity.EXTRA_WITH, id.with.toString());
        fullScreenIntent.putExtra(RtpSessionActivity.EXTRA_SESSION_ID, id.sessionId);
        fullScreenIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        fullScreenIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        final int channelIteration;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            channelIteration = getCurrentIncomingCallChannelIteration(mXmppConnectionService).or(0);
        } else {
            channelIteration = 0;
        }
        final var channelId = INCOMING_CALLS_NOTIFICATION_CHANNEL_PREFIX + channelIteration;
        Log.d(
                Config.LOGTAG,
                "showing incoming call notification on channel "
                        + channelId
                        + ", onlyAlertOnce="
                        + onlyAlertOnce);
        final NotificationCompat.Builder builder =
                new NotificationCompat.Builder(mXmppConnectionService, channelId);
        if (media.contains(Media.VIDEO)) {
            builder.setSmallIcon(R.drawable.ic_videocam_24dp);
            builder.setContentTitle(
                    tatrakLanguage().getString(R.string.rtp_state_incoming_video_call));
        } else {
            builder.setSmallIcon(R.drawable.ic_call_24dp);
            builder.setContentTitle(
                    tatrakLanguage().getString(R.string.rtp_state_incoming_call));
        }
        if (NotificationContent.showsName(mXmppConnectionService)) { // Tatrak: only the condition
            final Contact contact = id.getContact();
            builder.setLargeIcon(
                    mXmppConnectionService
                            .getAvatarService()
                            .get(
                                    contact,
                                    AvatarService.getSystemUiAvatarSize(mXmppConnectionService)));
            final Uri systemAccount = contact.getSystemAccount();
            if (systemAccount != null) {
                builder.addPerson(systemAccount.toString());
            }
            builder.setContentText(id.account.getRoster().getContact(id.with).getDisplayName());
        }
        if (!onlyAlertOnce) {
            final var appSettings = new AppSettings(mXmppConnectionService);
            final var ringtone = appSettings.getRingtone();
            if (ringtone != null) {
                builder.setSound(ringtone, AudioManager.STREAM_RING);
            }
            builder.setVibrate(CALL_PATTERN);
        }
        builder.setOnlyAlertOnce(onlyAlertOnce);
        builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC);
        builder.setPriority(NotificationCompat.PRIORITY_HIGH);
        builder.setCategory(NotificationCompat.CATEGORY_CALL);
        final PendingIntent pendingIntent = createPendingRtpSession(id, Intent.ACTION_VIEW, 101);
        builder.setFullScreenIntent(pendingIntent, true);
        builder.setContentIntent(pendingIntent); // old androids need this?
        builder.setOngoing(true);
        builder.addAction(
                new NotificationCompat.Action.Builder(
                                R.drawable.ic_call_end_24dp,
                                tatrakLanguage().getString(R.string.dismiss_call),
                                createCallAction(
                                        id.sessionId,
                                        XmppConnectionService.ACTION_DISMISS_CALL,
                                        102))
                        .build());
        builder.addAction(
                new NotificationCompat.Action.Builder(
                                R.drawable.ic_call_24dp,
                                tatrakLanguage().getString(R.string.answer_call),
                                createPendingRtpSession(
                                        id, RtpSessionActivity.ACTION_ACCEPT_CALL, 103))
                        .build());
        modifyIncomingCall(builder);
        final Notification notification = builder.build();
        notification.audioAttributes =
                new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build();
        notification.flags = notification.flags | Notification.FLAG_INSISTENT;
        notify(INCOMING_CALL_NOTIFICATION_ID, notification);
    }

    public Notification getOngoingCallNotification(
            final XmppConnectionService.OngoingCall ongoingCall) {
        final AbstractJingleConnection.Id id = ongoingCall.id;
        final NotificationCompat.Builder builder =
                new NotificationCompat.Builder(mXmppConnectionService, "ongoing_calls");
        if (ongoingCall.media.contains(Media.VIDEO)) {
            builder.setSmallIcon(R.drawable.ic_videocam_24dp);
            if (ongoingCall.reconnecting) {
                builder.setContentTitle(
                        tatrakLanguage().getString(R.string.reconnecting_video_call));
            } else {
                builder.setContentTitle(
                        tatrakLanguage().getString(R.string.ongoing_video_call));
            }
        } else {
            builder.setSmallIcon(R.drawable.ic_call_24dp);
            if (ongoingCall.reconnecting) {
                builder.setContentTitle(
                        tatrakLanguage().getString(R.string.reconnecting_call));
            } else {
                builder.setContentTitle(tatrakLanguage().getString(R.string.ongoing_call));
            }
        }
        if (NotificationContent.showsName(mXmppConnectionService)) { // Tatrak: only the condition
            builder.setContentText(id.account.getRoster().getContact(id.with).getDisplayName());
        }
        builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC);
        builder.setPriority(NotificationCompat.PRIORITY_HIGH);
        builder.setCategory(NotificationCompat.CATEGORY_CALL);
        builder.setContentIntent(createPendingRtpSession(id, Intent.ACTION_VIEW, 101));
        builder.setOngoing(true);
        builder.addAction(
                new NotificationCompat.Action.Builder(
                                R.drawable.ic_call_end_24dp,
                                tatrakLanguage().getString(R.string.hang_up),
                                createCallAction(
                                        id.sessionId, XmppConnectionService.ACTION_END_CALL, 104))
                        .build());
        builder.setLocalOnly(true);
        return builder.build();
    }

    private PendingIntent createPendingRtpSession(
            final AbstractJingleConnection.Id id, final String action, final int requestCode) {
        final Intent fullScreenIntent =
                new Intent(mXmppConnectionService, RtpSessionActivity.class);
        fullScreenIntent.setAction(action);
        fullScreenIntent.putExtra(
                RtpSessionActivity.EXTRA_ACCOUNT, id.account.getJid().asBareJid().toString());
        fullScreenIntent.putExtra(RtpSessionActivity.EXTRA_WITH, id.with.toString());
        fullScreenIntent.putExtra(RtpSessionActivity.EXTRA_SESSION_ID, id.sessionId);
        return PendingIntent.getActivity(
                mXmppConnectionService,
                requestCode,
                fullScreenIntent,
                s()
                        ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public void cancelIncomingCallNotification() {
        cancel(INCOMING_CALL_NOTIFICATION_ID);
    }

    public boolean stopSoundAndVibration() {
        final var jingleRtpConnection = mXmppConnectionService.getOngoingRtpConnection();
        if (jingleRtpConnection == null) {
            return false;
        }
        final var notificationManager =
                mXmppConnectionService.getSystemService(NotificationManager.class);
        if (Iterables.any(
                Arrays.asList(notificationManager.getActiveNotifications()),
                n -> n.getId() == INCOMING_CALL_NOTIFICATION_ID)) {
            Log.d(Config.LOGTAG, "stopping sound and vibration for incoming call notification");
            showIncomingCallNotification(
                    jingleRtpConnection.getId(), jingleRtpConnection.getMedia(), true);
            return true;
        }
        return false;
    }

    public static void cancelIncomingCallNotification(final Context context) {
        final NotificationManagerCompat notificationManager =
                NotificationManagerCompat.from(context);
        try {
            notificationManager.cancel(INCOMING_CALL_NOTIFICATION_ID);
        } catch (RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to cancel incoming call notification after crash", e);
        }
    }

    private void pushNow(final Message message) {
        mXmppConnectionService.updateUnreadCountBadge();
        if (!notifyMessage(message)) {
            Log.d(
                    Config.LOGTAG,
                    message.getConversation().getAccount().getJid().asBareJid()
                            + ": suppressing notification because turned off");
            return;
        }
        final boolean isScreenLocked = new Device(mXmppConnectionService).isScreenLocked();
        if (this.mIsInForeground
                && !isScreenLocked
                && this.mOpenConversation == message.getConversation()) {
            Log.d(
                    Config.LOGTAG,
                    message.getConversation().getAccount().getJid().asBareJid()
                            + ": suppressing notification because conversation is open");
            return;
        }
        synchronized (notifications) {
            pushToStack(message);
            final Conversational conversation = message.getConversation();
            final Account account = conversation.getAccount();
            final var chatOverviewInForeground =
                    (this.mIsInForeground && this.mOpenConversation == null) && !isScreenLocked;
            final boolean doNotify;
            if (chatOverviewInForeground) {
                doNotify = false;
                Log.d(
                        Config.LOGTAG,
                        "silencing notification because chat overview is in foreground");
            } else if (account.getXmppConnection()
                    .getManager(ActivityManager.class)
                    .isInGracePeriod()) {
                doNotify = false;
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid()
                                + ": silencing notification because activity on other client (grace"
                                + " period)");
            } else {
                doNotify = true;
            }
            updateNotification(doNotify, Collections.singletonList(conversation.getUuid()));
        }
    }

    private void pushMissedCall(final Message message) {
        final Conversational conversation = message.getConversation();
        final MissedCallsInfo info = mMissedCalls.get(conversation);
        if (info == null) {
            mMissedCalls.put(conversation, new MissedCallsInfo(message.getTimeSent()));
        } else {
            info.newMissedCall(message.getTimeSent());
        }
    }

    public void pushMissedCallNow(final Message message) {
        synchronized (mMissedCalls) {
            pushMissedCall(message);
            updateMissedCallNotifications(Collections.singleton(message.getConversation()));
        }
    }

    public void clear(final Conversation conversation) {
        clearMessages(conversation);
        clearMissedCalls(conversation);
    }

    public void clear(final Message message) {
        // Tatrak: a removed message takes the reaction notifications that quote it
        ReactionNotifications.onCleared(this, message);
        synchronized (this.notifications) {
            final var conversation = message.getConversation().getUuid();
            final var list = this.notifications.get(conversation);
            if (list != null && list.remove(message)) {
                // Tatrak: the chat's own notification goes with its last message; the user's replies do not keep it
                if (list.stream().noneMatch(m -> m.getStatus() == Message.STATUS_RECEIVED)) {
                    clearMessages(conversation, false);
                } else {
                    updateNotification(false);
                }
            }
        }
    }

    // Tatrak: mayRead, whether Tatrak was unlocked when the notification was dismissed
    void clearMessages(final boolean mayRead) {
        synchronized (notifications) {
            for (ArrayList<Message> messages : notifications.values()) {
                if (mayRead) markAsReadIfHasDirectReply(messages);
            }
            notifications.clear();
            refusedReplies.clear(); // Tatrak
            cancel(NOTIFICATION_ID); // Tatrak: with all those of an earlier process
        }
    }

    public void clearMessages(final Conversation conversation) {
        clearMessages(conversation, true, false);
    }

    // Tatrak: swiped, so Android has removed it already
    void clearMessages(
            final Conversation conversation, final boolean mayRead, final boolean swiped) {
        synchronized (this.mBacklogMessageCounter) {
            this.mBacklogMessageCounter.remove(conversation);
        }
        synchronized (notifications) {
            if (mayRead) markAsReadIfHasDirectReply(conversation);
            clearMessages(conversation.getUuid(), swiped);
        }
    }

    // Tatrak: also of a chat that is gone, and what an earlier process left of it, which is not on the stack
    void clearMessages(final String conversation, final boolean swiped) {
        synchronized (notifications) {
            refusedReplies.remove(conversation);
            final boolean stacked = notifications.remove(conversation) != null;
            final Set<String> others = shownChats();
            if (!others.remove(conversation) && !stacked && !swiped) return;
            cancel(conversation, NOTIFICATION_ID);
            if (notifications.isEmpty()) {
                updateSummaryOfLeft(others);
            } else {
                updateNotification(false, null, others);
            }
        }
    }

    private Set<String> shownChats() {
        final Set<String> chats = new HashSet<>();
        try {
            for (final var shown : NotificationManagerCompat.from(mXmppConnectionService).getActiveNotifications()) {
                if (shown.getId() == NOTIFICATION_ID && shown.getTag() != null) chats.add(shown.getTag());
            }
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to list notifications", e);
        }
        return chats;
    }

    // Tatrak: nothing on the stack. Removing the summary takes the chats an earlier process left along, and the one it
    // left may open a chat that was cleared
    private void updateSummaryOfLeft(final Set<String> left) {
        if (left.isEmpty()) {
            cancel(NOTIFICATION_ID);
            return;
        }
        final Builder summary = buildNamelessSummary(false).setContentText(null);
        setNotificationColor(summary);
        NotificationContent.allowed(mXmppConnectionService).mark(summary.getExtras());
        notify(NOTIFICATION_ID, summary.build());
    }

    public void clearMissedCall(final Message message) {
        synchronized (mMissedCalls) {
            final Iterator<Map.Entry<Conversational, MissedCallsInfo>> iterator =
                    mMissedCalls.entrySet().iterator();
            while (iterator.hasNext()) {
                final Map.Entry<Conversational, MissedCallsInfo> entry = iterator.next();
                final Conversational conversational = entry.getKey();
                final MissedCallsInfo missedCallsInfo = entry.getValue();
                if (conversational.getUuid().equals(message.getConversation().getUuid())) {
                    if (missedCallsInfo.removeMissedCall()) {
                        cancel(conversational.getUuid(), MISSED_CALL_NOTIFICATION_ID);
                        Log.d(
                                Config.LOGTAG,
                                conversational.getAccount().getJid().asBareJid()
                                        + ": dismissed missed call because call was picked up on"
                                        + " other device");
                        iterator.remove();
                    }
                }
            }
            updateMissedCallNotifications(null);
        }
    }

    public void clearMissedCalls() {
        synchronized (mMissedCalls) {
            for (final Conversational conversation : mMissedCalls.keySet()) {
                cancel(conversation.getUuid(), MISSED_CALL_NOTIFICATION_ID);
            }
            mMissedCalls.clear();
            updateMissedCallNotifications(null);
        }
    }

    public void clearMissedCalls(final Conversation conversation) {
        clearMissedCalls(conversation.getUuid());
    }

    // Tatrak: also of a chat that is gone
    void clearMissedCalls(final String conversation) {
        synchronized (mMissedCalls) {
            if (mMissedCalls.keySet().removeIf(chat -> chat.getUuid().equals(conversation))) {
                cancel(conversation, MISSED_CALL_NOTIFICATION_ID);
                updateMissedCallNotifications(null);
            }
        }
    }

    private void markAsReadIfHasDirectReply(final Conversation conversation) {
        markAsReadIfHasDirectReply(notifications.get(conversation.getUuid()));
    }

    private void markAsReadIfHasDirectReply(final ArrayList<Message> messages) {
        if (AppLock.locked()) { // Tatrak: whoever dismisses it may not be the user
            return;
        }
        if (messages != null && !messages.isEmpty()) {
            Message last = messages.get(messages.size() - 1);
            if (last.getStatus() != Message.STATUS_RECEIVED) {
                if (mXmppConnectionService.markRead((Conversation) last.getConversation(), false)) {
                    mXmppConnectionService.updateConversationUi();
                }
            }
        }
    }

    private void setNotificationColor(final Builder mBuilder) {
        // Tatrak: brand blue instead of Conversations green
        mBuilder.setColor(ContextCompat.getColor(mXmppConnectionService, R.color.tatrak_accent_blue_primary));
    }

    public void updateNotification() {
        synchronized (notifications) {
            updateNotification(false);
        }
    }

    /** Tatrak: changes a message on the stack and redraws without a sound, under the stack lock. */
    public void updateNotification(final Runnable change) {
        synchronized (notifications) {
            change.run();
            updateNotification(false);
        }
    }

    /**
     * Tatrak: draws everything again without a sound, after Tatrak locked or unlocked and after another choice of what
     * notifications show. With the lock a chat's notification that is not on the stack (left by an earlier process)
     * goes: its text cannot be taken out.
     */
    public void redraw(final boolean locked, final boolean choice) {
        synchronized (notifications) {
            if (locked) {
                removeMessages(mXmppConnectionService, notifications.keySet());
            }
            // with none, unlocking would take away what an earlier process left
            if (!notifications.isEmpty()) updateNotification(false);
            if ((choice || !notifications.isEmpty())
                    && !NotificationContent.removeStale(mXmppConnectionService, NOTIFICATION_ID)
                            .isEmpty()) {
                returns.postDelayed(this::updateNotification, NotificationContent.RETURN_MS);
            }
        }
        if (choice) {
            redrawMissedCalls();
            final var allowed = NotificationContent.allowed(mXmppConnectionService).nameOnly();
            if (!NotificationContent.removeStale(
                            mXmppConnectionService, MISSED_CALL_NOTIFICATION_ID, allowed)
                    .isEmpty()) {
                returns.postDelayed(this::redrawMissedCalls, NotificationContent.RETURN_MS);
            }
        }
    }

    private void redrawMissedCalls() {
        synchronized (mMissedCalls) {
            updateMissedCallNotifications(mMissedCalls.keySet(), true);
        }
    }

    /** Tatrak: the service ends, and the next one draws its own. */
    void end() {
        ended = true;
        returns.removeCallbacksAndMessages(null);
    }

    /** Tatrak: removes the messages' notifications except those of the chats in keep; needs no service. */
    public static void removeMessages(final Context context, final Set<String> keep) {
        final var notificationManager = context.getSystemService(NotificationManager.class);
        try {
            for (final StatusBarNotification shown : notificationManager.getActiveNotifications()) {
                // the group's summary has no tag, and removing it takes the whole group along
                final boolean keeps =
                        shown.getTag() == null ? !keep.isEmpty() : keep.contains(shown.getTag());
                if (shown.getId() == NOTIFICATION_ID && !keeps) {
                    notificationManager.cancel(shown.getTag(), NOTIFICATION_ID);
                }
            }
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to remove notifications", e);
        }
    }

    /** Tatrak: the app lock refused a reply; its notification says so, which also ends the reply field's spinner. */
    void replyRefused(final String conversation, final long reply) {
        synchronized (notifications) {
            if (ended || !notifications.containsKey(conversation)) {
                replyNotSent(conversation, reply, true);
                return;
            }
            synchronized (failedReplies) {
                failedReplies.merge(conversation, reply, Math::max);
            }
            refusedReplies.add(conversation);
            updateNotification(false);
        }
        // Android silently drops updates beyond about five a second. Not among the returns: the user is told also when
        // this service ends before
        new Handler(Looper.getMainLooper())
                .postDelayed(
                        () -> {
                            synchronized (failedReplies) {
                                if (Objects.equals(failedReplies.get(conversation), reply)
                                        && !saysNotSent(conversation)) {
                                    replyNotSent(conversation, reply, true);
                                }
                            }
                        },
                        NotificationContent.RETURN_MS);
    }

    /** Tatrak: ends what is said about an earlier reply; false when a later one was not sent, which stays said. */
    boolean replySent(final String conversation, final long reply) {
        synchronized (notifications) {
            synchronized (failedReplies) {
                final Long failed = failedReplies.get(conversation);
                if (failed != null && failed > reply) return false;
                failedReplies.remove(conversation);
                // also what an earlier process said
                cancel("reply " + conversation, DELIVERY_FAILED_NOTIFICATION_ID);
            }
            if (refusedReplies.remove(conversation)) {
                returns.postDelayed(() -> removeStaleNote(conversation), NotificationContent.RETURN_MS);
            }
            return true;
        }
    }

    // Tatrak: Android dropped the update without the note
    private void removeStaleNote(final String conversation) {
        synchronized (notifications) {
            if (refusedReplies.contains(conversation) || !saysNotSent(conversation)) return;
            cancel(conversation, NOTIFICATION_ID);
            returns.postDelayed(this::updateNotification, NotificationContent.RETURN_MS);
        }
    }

    private boolean saysNotSent(final String conversation) {
        final String note = tatrakLanguage().getString(R.string.tatrak_lock_not_sent);
        try {
            for (final var shown : NotificationManagerCompat.from(mXmppConnectionService).getActiveNotifications()) {
                if (shown.getId() == NOTIFICATION_ID && conversation.equals(shown.getTag())) {
                    return note.equals(
                            String.valueOf(shown.getNotification().extras.getCharSequence(Notification.EXTRA_SUB_TEXT)));
                }
            }
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to list notifications", e);
        }
        return false;
    }

    /** Tatrak: a reply is lost and its chat's notification cannot say so. Names nobody, so it needs no redraw. */
    void replyNotSent(final String conversation, final long reply, final boolean locked) {
        final var texts = tatrakLanguage().getResources();
        final Notification notification =
                new Builder(mXmppConnectionService, "delivery_failed")
                        .setContentTitle(texts.getString(R.string.app_name))
                        .setContentText(
                                locked
                                        ? texts.getString(R.string.tatrak_lock_not_sent)
                                        : texts.getQuantityText(
                                                R.plurals.some_messages_could_not_be_delivered, 1))
                        .setSmallIcon(R.drawable.ic_error_24dp)
                        .setAutoCancel(true)
                        .setContentIntent(createContentIntent(conversation, null))
                        .build();
        synchronized (failedReplies) {
            failedReplies.merge(conversation, reply, Math::max);
            notify("reply " + conversation, DELIVERY_FAILED_NOTIFICATION_ID, notification);
        }
    }

    private void updateNotification(final boolean notify) {
        updateNotification(notify, null, null);
    }

    private void updateNotification(final boolean notify, final List<String> conversations) {
        updateNotification(notify, conversations, null);
    }

    // Tatrak: with others, only the summary; they are the other chats still shown
    private void updateNotification(
            final boolean notify, final List<String> conversations, final Set<String> others) {
        if (ended) return; // Tatrak: also builds nothing, its intents would be the next service's
        final SharedPreferences preferences =
                PreferenceManager.getDefaultSharedPreferences(mXmppConnectionService);

        final boolean notifyOnlyOneChild =
                notify
                        && conversations != null
                        && conversations.size()
                                == 1; // if this check is changed to > 0 catchup messages will
        // create one notification per conversation

        if (notifications.isEmpty()) {
            updateSummaryOfLeft(shownChats()); // Tatrak
        } else {
            final var allowed = NotificationContent.allowed(mXmppConnectionService); // Tatrak
            final Builder mBuilder;
            if (notifications.size() == 1 && Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                mBuilder =
                        buildSingleConversations(
                                notifications.values().iterator().next(), notify, allowed);
                modifyForSoundVibrationAndLight(mBuilder, notify, preferences);
                notify(NOTIFICATION_ID, mBuilder.build());
            } else {
                // Tatrak: what an earlier process left is in the group, but not on the stack
                final var left = others == null ? shownChats() : others;
                mBuilder =
                        notifications.keySet().containsAll(left)
                                ? buildMultipleConversation(notify, allowed)
                                : buildNamelessSummary(notify).setContentText(null);
                if (notifyOnlyOneChild) {
                    mBuilder.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN);
                }
                modifyForSoundVibrationAndLight(mBuilder, notify, preferences);
                if (others == null) {
                    for (Map.Entry<String, ArrayList<Message>> entry : notifications.entrySet()) {
                        String uuid = entry.getKey();
                        final boolean notifyThis =
                                notifyOnlyOneChild ? conversations.contains(uuid) : notify;
                        Builder singleBuilder =
                                buildSingleConversations(entry.getValue(), notifyThis, allowed);
                        if (!notifyOnlyOneChild) {
                            singleBuilder.setGroupAlertBehavior(
                                    NotificationCompat.GROUP_ALERT_SUMMARY);
                        }
                        modifyForSoundVibrationAndLight(singleBuilder, notifyThis, preferences);
                        singleBuilder.setGroup(MESSAGES_GROUP);
                        setNotificationColor(singleBuilder);
                        allowed.mark(singleBuilder.getExtras()); // Tatrak
                        notify(entry.getKey(), NOTIFICATION_ID, singleBuilder.build());
                    }
                }
                allowed.mark(mBuilder.getExtras()); // Tatrak
                notify(NOTIFICATION_ID, mBuilder.build());
            }
        }
    }

    private void updateMissedCallNotifications(final Set<Conversational> update) {
        updateMissedCallNotifications(update, false);
    }

    // Tatrak: silent for a redraw
    private void updateMissedCallNotifications(
            final Set<Conversational> update, final boolean silent) {
        if (ended) return;
        if (mMissedCalls.isEmpty()) {
            cancel(MISSED_CALL_NOTIFICATION_ID);
            return;
        }
        final var allowed = NotificationContent.allowed(mXmppConnectionService).nameOnly(); // Tatrak
        if (mMissedCalls.size() == 1 && Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            final Conversational conversation = mMissedCalls.keySet().iterator().next();
            final MissedCallsInfo info = mMissedCalls.values().iterator().next();
            final Notification notification = missedCall(conversation, info, allowed, silent);
            notify(MISSED_CALL_NOTIFICATION_ID, notification);
        } else {
            final Notification summary = missedCallsSummary(allowed);
            notify(MISSED_CALL_NOTIFICATION_ID, summary);
            if (update != null) {
                for (final Conversational conversation : update) {
                    final MissedCallsInfo info = mMissedCalls.get(conversation);
                    if (info != null) {
                        final Notification notification =
                                missedCall(conversation, info, allowed, silent);
                        notify(conversation.getUuid(), MISSED_CALL_NOTIFICATION_ID, notification);
                    }
                }
            }
        }
    }

    private void modifyForSoundVibrationAndLight(
            final Builder mBuilder, final boolean notify, final SharedPreferences preferences) {
        final Resources resources = mXmppConnectionService.getResources();
        final String ringtone =
                preferences.getString(
                        AppSettings.NOTIFICATION_RINGTONE,
                        resources.getString(R.string.notification_ringtone));
        final boolean vibrate =
                preferences.getBoolean(
                        AppSettings.NOTIFICATION_VIBRATE,
                        resources.getBoolean(R.bool.vibrate_on_notification));
        final boolean led =
                preferences.getBoolean(
                        AppSettings.NOTIFICATION_LED, resources.getBoolean(R.bool.led));
        final boolean headsup =
                preferences.getBoolean(
                        AppSettings.NOTIFICATION_HEADS_UP,
                        resources.getBoolean(R.bool.headsup_notifications));
        if (notify) {
            if (vibrate) {
                final int dat = 70;
                final long[] pattern = {0, 3 * dat, dat, dat};
                mBuilder.setVibrate(pattern);
            } else {
                mBuilder.setVibrate(new long[] {0});
            }
            Uri uri = Uri.parse(ringtone);
            try {
                mBuilder.setSound(fixRingtoneUri(uri));
            } catch (SecurityException e) {
                Log.d(Config.LOGTAG, "unable to use custom notification sound " + uri.toString());
            }
        } else {
            mBuilder.setLocalOnly(true);
        }
        mBuilder.setCategory(Notification.CATEGORY_MESSAGE);
        mBuilder.setPriority(
                notify
                        ? (headsup
                                ? NotificationCompat.PRIORITY_HIGH
                                : NotificationCompat.PRIORITY_DEFAULT)
                        : NotificationCompat.PRIORITY_LOW);
        setNotificationColor(mBuilder);
        mBuilder.setDefaults(0);
        if (led) {
            mBuilder.setLights(LED_COLOR, 2000, 3000);
        }
    }

    private void modifyIncomingCall(final Builder mBuilder) {
        mBuilder.setPriority(NotificationCompat.PRIORITY_HIGH);
        setNotificationColor(mBuilder);
        mBuilder.setLights(LED_COLOR, 2000, 3000);
    }

    private Uri fixRingtoneUri(Uri uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && "file".equals(uri.getScheme())) {
            return FileBackend.getUriForFile(mXmppConnectionService, new File(uri.getPath()));
        } else {
            return uri;
        }
    }

    private Notification missedCallsSummary(final NotificationContent.Allowed allowed) {
        final Builder publicBuilder = buildMissedCallsSummary(true);
        allowed.mark(publicBuilder.getExtras()); // Tatrak
        if (!allowed.name) { // Tatrak
            return publicBuilder.build();
        }
        final Builder builder = buildMissedCallsSummary(false);
        allowed.mark(builder.getExtras()); // Tatrak
        builder.setPublicVersion(publicBuilder.build());
        return builder.build();
    }

    private Builder buildMissedCallsSummary(boolean publicVersion) {
        final Builder builder =
                new NotificationCompat.Builder(mXmppConnectionService, "missed_calls");
        int totalCalls = 0;
        final List<String> names = new ArrayList<>();
        long lastTime = 0;
        for (final Map.Entry<Conversational, MissedCallsInfo> entry : mMissedCalls.entrySet()) {
            final Conversational conversation = entry.getKey();
            final MissedCallsInfo missedCallsInfo = entry.getValue();
            names.add(conversation.getContact().getDisplayName());
            totalCalls += missedCallsInfo.getNumberOfCalls();
            lastTime = Math.max(lastTime, missedCallsInfo.getLastTime());
        }
        final String title =
                (totalCalls == 1)
                        ? tatrakLanguage().getString(R.string.missed_call)
                        : (mMissedCalls.size() == 1)
                                ? tatrakLanguage()
                                        .getResources()
                                        .getQuantityString(
                                                R.plurals.n_missed_calls, totalCalls, totalCalls)
                                : tatrakLanguage()
                                        .getResources()
                                        .getQuantityString(
                                                R.plurals.n_missed_calls_from_m_contacts,
                                                mMissedCalls.size(),
                                                totalCalls,
                                                mMissedCalls.size());
        builder.setContentTitle(title);
        builder.setTicker(title);
        if (!publicVersion) {
            builder.setContentText(Joiner.on(", ").join(names));
        }
        builder.setSmallIcon(R.drawable.ic_call_missed_24db);
        builder.setGroupSummary(true);
        builder.setGroup(MISSED_CALLS_GROUP);
        builder.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN);
        builder.setCategory(NotificationCompat.CATEGORY_CALL);
        builder.setWhen(lastTime);
        if (!mMissedCalls.isEmpty()) {
            final Conversational firstConversation = mMissedCalls.keySet().iterator().next();
            builder.setContentIntent(createContentIntent(firstConversation));
        }
        builder.setDeleteIntent(createMissedCallsDeleteIntent(null));
        modifyMissedCall(builder);
        return builder;
    }

    private Notification missedCall(
            final Conversational conversation,
            final MissedCallsInfo info,
            final NotificationContent.Allowed allowed,
            final boolean silent) {
        final Builder publicBuilder = buildMissedCall(conversation, info, true);
        allowed.mark(publicBuilder.getExtras()); // Tatrak
        publicBuilder.setSilent(silent); // Tatrak
        if (!allowed.name) { // Tatrak
            return publicBuilder.build();
        }
        final Builder builder = buildMissedCall(conversation, info, false);
        allowed.mark(builder.getExtras()); // Tatrak
        builder.setSilent(silent); // Tatrak
        builder.setPublicVersion(publicBuilder.build());
        return builder.build();
    }

    private Builder buildMissedCall(
            final Conversational conversation, final MissedCallsInfo info, boolean publicVersion) {
        final Builder builder =
                new NotificationCompat.Builder(mXmppConnectionService, "missed_calls");
        final String title =
                (info.getNumberOfCalls() == 1)
                        ? tatrakLanguage().getString(R.string.missed_call)
                        : tatrakLanguage()
                                .getResources()
                                .getQuantityString(
                                        R.plurals.n_missed_calls,
                                        info.getNumberOfCalls(),
                                        info.getNumberOfCalls());
        builder.setContentTitle(title);
        final String name = conversation.getContact().getDisplayName();
        if (publicVersion) {
            builder.setTicker(title);
        } else {
            builder.setTicker(
                    tatrakLanguage()
                            .getResources()
                            .getQuantityString(
                                    R.plurals.n_missed_calls_from_x,
                                    info.getNumberOfCalls(),
                                    info.getNumberOfCalls(),
                                    name));
            builder.setContentText(name);
        }
        builder.setSmallIcon(R.drawable.ic_call_missed_24db);
        builder.setGroup(MISSED_CALLS_GROUP);
        builder.setCategory(NotificationCompat.CATEGORY_CALL);
        builder.setWhen(info.getLastTime());
        builder.setContentIntent(createContentIntent(conversation));
        builder.setDeleteIntent(createMissedCallsDeleteIntent(conversation));
        if (!publicVersion && conversation instanceof Conversation) {
            builder.setLargeIcon(
                    mXmppConnectionService
                            .getAvatarService()
                            .get(
                                    (Conversation) conversation,
                                    AvatarService.getSystemUiAvatarSize(mXmppConnectionService)));
        }
        modifyMissedCall(builder);
        return builder;
    }

    private void modifyMissedCall(final Builder builder) {
        final SharedPreferences preferences =
                PreferenceManager.getDefaultSharedPreferences(mXmppConnectionService);
        final Resources resources = mXmppConnectionService.getResources();
        final boolean led = preferences.getBoolean("led", resources.getBoolean(R.bool.led));
        if (led) {
            builder.setLights(LED_COLOR, 2000, 3000);
        }
        builder.setPriority(NotificationCompat.PRIORITY_HIGH);
        builder.setSound(null);
        setNotificationColor(builder);
    }

    // Tatrak: the number shown in place of the text leaves out the user's own replies from the notification
    private static int received(final List<Message> messages) {
        final long count =
                messages.stream().filter(m -> m.getStatus() == Message.STATUS_RECEIVED).count();
        return Math.max(1, (int) count);
    }

    // Tatrak: the group's summary when notifications show no names
    private Builder buildNamelessSummary(final boolean notify) {
        final int count = notifications.values().stream().mapToInt(NotificationService::received).sum();
        final String text =
                tatrakLanguage()
                        .getResources()
                        .getQuantityString(R.plurals.x_messages, count, count);
        return new NotificationCompat.Builder(
                        mXmppConnectionService,
                        notify ? MESSAGES_NOTIFICATION_CHANNEL : "silent_messages")
                .setContentTitle(tatrakLanguage().getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(createOpenConversationsIntent())
                .setGroupSummary(true)
                .setGroup(MESSAGES_GROUP)
                .setDeleteIntent(createDeleteIntent(null))
                .setSmallIcon(R.drawable.ic_app_icon_notification);
    }

    private Builder buildMultipleConversation(
            final boolean notify, final NotificationContent.Allowed allowed) {
        if (!allowed.name) { // Tatrak
            return buildNamelessSummary(notify);
        }
        final Builder mBuilder =
                new NotificationCompat.Builder(
                        mXmppConnectionService,
                        notify ? MESSAGES_NOTIFICATION_CHANNEL : "silent_messages");
        final NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle();
        style.setBigContentTitle(
                tatrakLanguage()
                        .getResources()
                        .getQuantityString(
                                R.plurals.x_unread_conversations,
                                notifications.size(),
                                notifications.size()));
        final List<String> names = new ArrayList<>();
        Conversation conversation = null;
        for (final ArrayList<Message> messages : notifications.values()) {
            if (messages.isEmpty()) {
                continue;
            }
            conversation = (Conversation) messages.get(0).getConversation();
            final String name = conversation.getName().toString();
            SpannableString styledString;
            if (!allowed.text) { // Tatrak
                int count = received(messages);
                styledString =
                        new SpannableString(
                                name
                                        + ": "
                                        + tatrakLanguage()
                                                .getResources()
                                                .getQuantityString(
                                                        R.plurals.x_messages, count, count));
                styledString.setSpan(new StyleSpan(Typeface.BOLD), 0, name.length(), 0);
                style.addLine(styledString);
            } else {
                styledString =
                        new SpannableString(
                                name
                                        + ": "
                                        + UIHelper.getMessagePreview(
                                                        tatrakLanguage(), messages.get(0))
                                                .first);
                styledString.setSpan(new StyleSpan(Typeface.BOLD), 0, name.length(), 0);
                style.addLine(styledString);
            }
            names.add(name);
        }
        final String contentTitle =
                tatrakLanguage()
                        .getResources()
                        .getQuantityString(
                                R.plurals.x_unread_conversations,
                                notifications.size(),
                                notifications.size());
        mBuilder.setContentTitle(contentTitle);
        mBuilder.setTicker(contentTitle);
        mBuilder.setContentText(Joiner.on(", ").join(names));
        mBuilder.setStyle(style);
        if (conversation != null) {
            mBuilder.setContentIntent(createContentIntent(conversation));
        }
        mBuilder.setGroupSummary(true);
        mBuilder.setGroup(MESSAGES_GROUP);
        mBuilder.setDeleteIntent(createDeleteIntent(null));
        mBuilder.setSmallIcon(R.drawable.ic_app_icon_notification);
        return mBuilder;
    }

    private Builder buildSingleConversations(
            final ArrayList<Message> messages,
            final boolean notify,
            final NotificationContent.Allowed allowed) {
        final var channel = notify ? MESSAGES_NOTIFICATION_CHANNEL : "silent_messages";
        final Builder notificationBuilder =
                new NotificationCompat.Builder(mXmppConnectionService, channel);
        if (messages.isEmpty()) {
            return notificationBuilder;
        }
        final Conversation conversation = (Conversation) messages.get(0).getConversation();
        // Tatrak: what the user chose to show and what the app lock lets through
        final boolean showsName = allowed.name;
        final boolean hidesText = !allowed.text;
        if (showsName) {
            notificationBuilder.setLargeIcon(
                    mXmppConnectionService
                            .getAvatarService()
                            .get(
                                    conversation,
                                    AvatarService.getSystemUiAvatarSize(mXmppConnectionService)));
        }
        notificationBuilder.setContentTitle(
                showsName ? conversation.getName() : tatrakLanguage().getString(R.string.app_name));
        if (refusedReplies.contains(conversation.getUuid())) {
            notificationBuilder.setSubText(tatrakLanguage().getString(R.string.tatrak_lock_not_sent));
        }
        if (hidesText) {
            int count = received(messages);
            notificationBuilder.setContentText(
                    tatrakLanguage()
                            .getResources()
                            .getQuantityString(R.plurals.x_messages, count, count));
        } else {
            final Message message;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P
                    && (message = getImage(messages)) != null) {
                modifyForImage(notificationBuilder, message, messages);
            } else {
                modifyForTextOnly(notificationBuilder, messages);
            }
        }
        if (allowed.buttons) { // Tatrak
            RemoteInput remoteInput =
                    new RemoteInput.Builder("text_reply")
                            .setLabel(UIHelper.getMessageHint(tatrakLanguage(), conversation))
                            .build();
            PendingIntent markAsReadPendingIntent = createReadPendingIntent(conversation);
            NotificationCompat.Action markReadAction =
                    new NotificationCompat.Action.Builder(
                                    R.drawable.ic_mark_chat_read_24dp,
                                    tatrakLanguage().getString(R.string.mark_as_read),
                                    markAsReadPendingIntent)
                            .setSemanticAction(
                                    NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                            .setShowsUserInterface(false)
                            .build();
            final String replyLabel = tatrakLanguage().getString(R.string.reply);
            // Tatrak: a reaction notification is no anchor; with only those, no reply or mark-read
            final Message anchor = ReactionNotifications.lastRealMessage(messages);
            final NotificationCompat.Action replyAction =
                    new NotificationCompat.Action.Builder(
                                    R.drawable.ic_send_24dp,
                                    replyLabel,
                                    createReplyIntent(conversation, anchor, false))
                            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                            .setShowsUserInterface(false)
                            .addRemoteInput(remoteInput)
                            .build();
            final NotificationCompat.Action wearReplyAction =
                    new NotificationCompat.Action.Builder(
                                    R.drawable.ic_reply_24dp,
                                    replyLabel,
                                    createReplyIntent(conversation, anchor, true))
                            .addRemoteInput(remoteInput)
                            .build();
            int addedActionsCount = 0;
            if (anchor != null) { // Tatrak
                notificationBuilder.extend(
                        new NotificationCompat.WearableExtender().addAction(wearReplyAction));
                addedActionsCount = 1;
                notificationBuilder.addAction(markReadAction);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    notificationBuilder.addAction(replyAction);
                    ++addedActionsCount;
                }
            }

            if (displaySnoozeAction(messages)) {
                String label = tatrakLanguage().getString(R.string.snooze);
                PendingIntent pendingSnoozeIntent = createSnoozeIntent(conversation);
                NotificationCompat.Action snoozeAction =
                        new NotificationCompat.Action.Builder(
                                        R.drawable.ic_notifications_paused_24dp,
                                        label,
                                        pendingSnoozeIntent)
                                .build();
                notificationBuilder.addAction(snoozeAction);
                ++addedActionsCount;
            }
            if (addedActionsCount < 3 && !hidesText) { // Tatrak: the button tells what was sent
                final Message firstLocationMessage = getFirstLocationMessage(messages);
                if (firstLocationMessage != null) {
                    final PendingIntent pendingShowLocationIntent =
                            createShowLocationIntent(firstLocationMessage);
                    if (pendingShowLocationIntent != null) {
                        final String label =
                                tatrakLanguage()
                                        .getResources()
                                        .getString(R.string.show_location);
                        NotificationCompat.Action locationAction =
                                new NotificationCompat.Action.Builder(
                                                R.drawable.ic_location_pin_24dp,
                                                label,
                                                pendingShowLocationIntent)
                                        .build();
                        notificationBuilder.addAction(locationAction);
                        ++addedActionsCount;
                    }
                }
            }
            if (addedActionsCount < 3 && !hidesText) { // Tatrak: as above
                Message firstDownloadableMessage = getFirstDownloadableMessage(messages);
                if (firstDownloadableMessage != null) {
                    String label =
                            tatrakLanguage()
                                    .getResources()
                                    .getString(
                                            R.string.download_x_file,
                                            UIHelper.getFileDescriptionString(
                                                    tatrakLanguage(),
                                                    firstDownloadableMessage));
                    PendingIntent pendingDownloadIntent =
                            createDownloadIntent(firstDownloadableMessage);
                    NotificationCompat.Action downloadAction =
                            new NotificationCompat.Action.Builder(
                                            R.drawable.ic_download_24dp,
                                            label,
                                            pendingDownloadIntent)
                                    .build();
                    notificationBuilder.addAction(downloadAction);
                    ++addedActionsCount;
                }
            }
        }
        final ShortcutInfoCompat info;
        if (!showsName) { // Tatrak
            info = null;
        } else if (conversation.getMode() == Conversation.MODE_SINGLE) {
            final Contact contact = conversation.getContact();
            if (contact.isSelf()) {
                info = null;
            } else {
                final Uri systemAccount = contact.getSystemAccount();
                if (systemAccount != null) {
                    notificationBuilder.addPerson(systemAccount.toString());
                }
                info =
                        mXmppConnectionService
                                .getShortcutService()
                                .getShortcutInfo(contact, conversation.getUuid());
            }
        } else {
            info =
                    mXmppConnectionService
                            .getShortcutService()
                            .getShortcutInfo(conversation.getMucOptions());
        }
        notificationBuilder.setWhen(conversation.getLatestMessage().getTimeSent());
        notificationBuilder.setSmallIcon(R.drawable.ic_app_icon_notification);
        notificationBuilder.setDeleteIntent(createDeleteIntent(conversation));
        notificationBuilder.setContentIntent(createContentIntent(conversation));
        if (channel.equals(MESSAGES_NOTIFICATION_CHANNEL) && info != null) {
            // when do not want 'customized' notifications for silent notifications in their
            // respective channels
            notificationBuilder.setShortcutInfo(info);
            if (Build.VERSION.SDK_INT >= 30) {
                mXmppConnectionService
                        .getSystemService(ShortcutManager.class)
                        .pushDynamicShortcut(info.toShortcutInfo());
            }
        }
        return notificationBuilder;
    }

    private void modifyForImage(
            final Builder builder, final Message message, final ArrayList<Message> messages) {
        try {
            final Bitmap bitmap =
                    mXmppConnectionService
                            .getFileBackend()
                            .getThumbnail(message, getPixel(288), false);
            final ArrayList<Message> tmp = new ArrayList<>();
            for (final Message msg : messages) {
                if (msg.getType() == Message.TYPE_TEXT && msg.getTransferable() == null) {
                    tmp.add(msg);
                }
            }
            final BigPictureStyle bigPictureStyle = new NotificationCompat.BigPictureStyle();
            bigPictureStyle.bigPicture(bitmap);
            if (tmp.isEmpty()) {
                final String description =
                        UIHelper.getFileDescriptionString(tatrakLanguage(), message);
                builder.setContentText(description);
                builder.setTicker(description);
            } else {
                final CharSequence text = getMergedBodies(tmp);
                bigPictureStyle.setSummaryText(text);
                builder.setContentText(text);
                builder.setTicker(text);
            }
            builder.setStyle(bigPictureStyle);
        } catch (final IOException e) {
            modifyForTextOnly(builder, messages);
        }
    }

    private Person getPerson(Message message) {
        final Contact contact = message.getContact();
        final Person.Builder builder = new Person.Builder();
        if (contact != null) {
            builder.setName(contact.getDisplayName());
            final Uri uri = contact.getSystemAccount();
            if (uri != null) {
                builder.setUri(uri.toString());
            }
        } else {
            builder.setName(UIHelper.getMessageDisplayName(message));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIcon(
                    IconCompat.createWithBitmap(
                            mXmppConnectionService
                                    .getAvatarService()
                                    .get(
                                            message,
                                            AvatarService.getSystemUiAvatarSize(
                                                    mXmppConnectionService),
                                            false)));
        }
        return builder.build();
    }

    private void modifyForTextOnly(final Builder builder, final ArrayList<Message> messages) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            final Conversation conversation = (Conversation) messages.get(0).getConversation();
            final Person.Builder meBuilder =
                    new Person.Builder().setName(tatrakLanguage().getString(R.string.me));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                meBuilder.setIcon(
                        IconCompat.createWithBitmap(
                                mXmppConnectionService
                                        .getAvatarService()
                                        .get(
                                                conversation.getAccount(),
                                                AvatarService.getSystemUiAvatarSize(
                                                        mXmppConnectionService))));
            }
            final Person me = meBuilder.build();
            NotificationCompat.MessagingStyle messagingStyle =
                    new NotificationCompat.MessagingStyle(me);
            final boolean multiple = conversation.getMode() == Conversation.MODE_MULTI;
            if (multiple) {
                messagingStyle.setConversationTitle(conversation.getName());
            }
            for (Message message : messages) {
                final Person sender =
                        message.getStatus() == Message.STATUS_RECEIVED ? getPerson(message) : null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isImageMessage(message)) {
                    final Uri dataUri =
                            FileBackend.getUriForFile(
                                    mXmppConnectionService,
                                    mXmppConnectionService.getFileBackend().getFile(message));
                    NotificationCompat.MessagingStyle.Message imageMessage =
                            new NotificationCompat.MessagingStyle.Message(
                                    UIHelper.getMessagePreview(tatrakLanguage(), message)
                                            .first,
                                    message.getTimeSent(),
                                    sender);
                    imageMessage.setData(message.getMimeType(), dataUri);
                    messagingStyle.addMessage(imageMessage);
                } else {
                    messagingStyle.addMessage(
                            UIHelper.getMessagePreview(tatrakLanguage(), message, '\n').first,
                            message.getTimeSent(),
                            sender);
                }
            }
            messagingStyle.setGroupConversation(multiple);
            builder.setStyle(messagingStyle);
        } else {
            if (messages.get(0).getConversation().getMode() == Conversation.MODE_SINGLE) {
                builder.setStyle(
                        new NotificationCompat.BigTextStyle().bigText(getMergedBodies(messages)));
                final CharSequence preview =
                        UIHelper.getMessagePreview(
                                        tatrakLanguage(), Iterables.getLast(messages))
                                .first;
                builder.setContentText(preview);
                builder.setTicker(preview);
                builder.setNumber(messages.size());
            } else {
                final NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle();
                SpannableString styledString;
                for (Message message : messages) {
                    final String name = UIHelper.getMessageDisplayName(message);
                    styledString = new SpannableString(name + ": " + message.getBody());
                    styledString.setSpan(new StyleSpan(Typeface.BOLD), 0, name.length(), 0);
                    style.addLine(styledString);
                }
                builder.setStyle(style);
                int count = messages.size();
                if (count == 1) {
                    final String name = UIHelper.getMessageDisplayName(messages.get(0));
                    styledString = new SpannableString(name + ": " + messages.get(0).getBody());
                    styledString.setSpan(new StyleSpan(Typeface.BOLD), 0, name.length(), 0);
                    builder.setContentText(styledString);
                    builder.setTicker(styledString);
                } else {
                    final String text =
                            tatrakLanguage()
                                    .getResources()
                                    .getQuantityString(R.plurals.x_messages, count, count);
                    builder.setContentText(text);
                    builder.setTicker(text);
                }
            }
        }
    }

    private Message getImage(final Iterable<Message> messages) {
        Message image = null;
        for (final Message message : messages) {
            if (message.getStatus() != Message.STATUS_RECEIVED) {
                return null;
            }
            if (isImageMessage(message)) {
                image = message;
            }
        }
        return image;
    }

    private Message getFirstDownloadableMessage(final Iterable<Message> messages) {
        for (final Message message : messages) {
            if (message.getTransferable() != null
                    || (message.getType() == Message.TYPE_TEXT && message.treatAsDownloadable())) {
                return message;
            }
        }
        return null;
    }

    private Message getFirstLocationMessage(final Iterable<Message> messages) {
        for (final Message message : messages) {
            if (message.isGeoUri()) {
                return message;
            }
        }
        return null;
    }

    private CharSequence getMergedBodies(final ArrayList<Message> messages) {
        return Joiner.on('\n')
                .join(
                        Collections2.transform(
                                messages,
                                m ->
                                        UIHelper.getMessagePreview(tatrakLanguage(), m, '\n')
                                                .first));
    }

    private PendingIntent createShowLocationIntent(final Message message) {
        final Intent intent;
        try {
            intent = GeoHelper.showLocationIntent(mXmppConnectionService, message);
        } catch (final IllegalArgumentException e) {
            return null;
        }
        return PendingIntent.getActivity(
                mXmppConnectionService,
                generateRequestCode(message.getConversation(), 18),
                intent,
                s()
                        ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createContentIntent(
            final String conversationUuid, final String downloadMessageUuid) {
        final Intent viewConversationIntent =
                new Intent(mXmppConnectionService, ConversationsActivity.class);
        viewConversationIntent.setAction(ConversationsActivity.ACTION_VIEW_CONVERSATION);
        viewConversationIntent.putExtra(ConversationsActivity.EXTRA_CONVERSATION, conversationUuid);
        if (downloadMessageUuid != null) {
            viewConversationIntent.putExtra(
                    ConversationsActivity.EXTRA_DOWNLOAD_UUID, downloadMessageUuid);
            return PendingIntent.getActivity(
                    mXmppConnectionService,
                    generateRequestCode(conversationUuid, 8),
                    viewConversationIntent,
                    s()
                            ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                            : PendingIntent.FLAG_UPDATE_CURRENT);
        } else {
            return PendingIntent.getActivity(
                    mXmppConnectionService,
                    generateRequestCode(conversationUuid, 10),
                    viewConversationIntent,
                    s()
                            ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                            : PendingIntent.FLAG_UPDATE_CURRENT);
        }
    }

    private int generateRequestCode(String uuid, int actionId) {
        return (actionId * NOTIFICATION_ID_MULTIPLIER)
                + (uuid.hashCode() % NOTIFICATION_ID_MULTIPLIER);
    }

    private int generateRequestCode(Conversational conversation, int actionId) {
        return generateRequestCode(conversation.getUuid(), actionId);
    }

    private PendingIntent createDownloadIntent(final Message message) {
        return createContentIntent(message.getConversationUuid(), message.getUuid());
    }

    private PendingIntent createContentIntent(final Conversational conversation) {
        return createContentIntent(conversation.getUuid(), null);
    }

    private PendingIntent createDeleteIntent(final Conversation conversation) {
        final Intent intent = new Intent(mXmppConnectionService, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_CLEAR_MESSAGE_NOTIFICATION);
        if (conversation != null) {
            intent.putExtra("uuid", conversation.getUuid());
            return PendingIntent.getService(
                    mXmppConnectionService,
                    generateRequestCode(conversation, 20),
                    intent,
                    s()
                            ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                            : PendingIntent.FLAG_UPDATE_CURRENT);
        }
        return PendingIntent.getService(
                mXmppConnectionService,
                0,
                intent,
                s()
                        ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createMissedCallsDeleteIntent(final Conversational conversation) {
        final Intent intent = new Intent(mXmppConnectionService, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_CLEAR_MISSED_CALL_NOTIFICATION);
        if (conversation != null) {
            intent.putExtra("uuid", conversation.getUuid());
            return PendingIntent.getService(
                    mXmppConnectionService,
                    generateRequestCode(conversation, 21),
                    intent,
                    s()
                            ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                            : PendingIntent.FLAG_UPDATE_CURRENT);
        }
        return PendingIntent.getService(
                mXmppConnectionService,
                1,
                intent,
                s()
                        ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createReplyIntent(
            final Conversation conversation,
            final Message lastMessage,
            final boolean dismissAfterReply) {
        final String lastMessageUuid = lastMessage == null ? null : lastMessage.getUuid();
        final Intent intent = new Intent(mXmppConnectionService, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_REPLY_TO_CONVERSATION);
        intent.putExtra("uuid", conversation.getUuid());
        intent.putExtra("dismiss_notification", dismissAfterReply);
        intent.putExtra("last_message_uuid", lastMessageUuid);
        // Tatrak: one intent per message answered, so a card that is shown keeps its recipient
        intent.setData(Uri.fromParts("reply", conversation.getUuid() + "/" + lastMessageUuid, null));
        intent.putExtra("private_message", lastMessage != null && lastMessage.isPrivateMessage());
        final int id = generateRequestCode(conversation, dismissAfterReply ? 12 : 14);
        return PendingIntent.getService(
                mXmppConnectionService,
                id,
                intent,
                s()
                        ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createReadPendingIntent(Conversation conversation) {
        final Intent intent = new Intent(mXmppConnectionService, XmppConnectionService.class);
        intent.setAction(XmppConnectionService.ACTION_MARK_AS_READ);
        intent.putExtra("uuid", conversation.getUuid());
        intent.setPackage(mXmppConnectionService.getPackageName());
        return PendingIntent.getService(
                mXmppConnectionService,
                generateRequestCode(conversation, 16),
                intent,
                s()
                        ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createCallAction(String sessionId, final String action, int requestCode) {
        return pendingServiceIntent(
                mXmppConnectionService,
                action,
                requestCode,
                ImmutableMap.of(RtpSessionActivity.EXTRA_SESSION_ID, sessionId));
    }

    private PendingIntent createSnoozeIntent(final Conversation conversation) {
        return pendingServiceIntent(
                mXmppConnectionService,
                XmppConnectionService.ACTION_SNOOZE,
                generateRequestCode(conversation, 22),
                ImmutableMap.of("uuid", conversation.getUuid()));
    }

    private static PendingIntent pendingServiceIntent(
            final Context context, final String action, final int requestCode) {
        return pendingServiceIntent(context, action, requestCode, ImmutableMap.of());
    }

    private static PendingIntent pendingServiceIntent(
            final Context context,
            final String action,
            final int requestCode,
            final Map<String, String> extras) {
        final Intent intent = new Intent(context, XmppConnectionService.class);
        intent.setAction(action);
        for (final Map.Entry<String, String> entry : extras.entrySet()) {
            intent.putExtra(entry.getKey(), entry.getValue());
        }
        return PendingIntent.getService(
                context,
                requestCode,
                intent,
                s()
                        ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private boolean wasHighlightedOrPrivate(final Message message) {
        if (message.getConversation() instanceof Conversation conversation) {
            final String nick = conversation.getMucOptions().getActualNick();
            final Pattern highlight = generateNickHighlightPattern(nick);
            if (message.getBody() == null || nick == null) {
                return false;
            }
            final Matcher m = highlight.matcher(message.getBody());
            return (m.find() || message.isPrivateMessage());
        } else {
            return false;
        }
    }

    public void setOpenConversation(final Conversation conversation) {
        this.mOpenConversation = conversation;
    }

    public void setIsInForeground(final boolean foreground) {
        this.mIsInForeground = foreground;
    }

    private int getPixel(final int dp) {
        final DisplayMetrics metrics = mXmppConnectionService.getResources().getDisplayMetrics();
        return ((int) (dp * metrics.density));
    }

    Notification createForegroundNotification() {
        final Notification.Builder mBuilder = new Notification.Builder(mXmppConnectionService);
        mBuilder.setContentTitle(tatrakLanguage().getString(R.string.app_name));
        final List<Account> accounts = mXmppConnectionService.getAccounts();
        final int enabled;
        final int connected;
        if (accounts == null) {
            enabled = 0;
            connected = 0;
        } else {
            enabled = Iterables.size(Iterables.filter(accounts, Account::isEnabled));
            connected = Iterables.size(Iterables.filter(accounts, Account::isOnlineAndConnected));
        }
        mBuilder.setContentText(
                tatrakLanguage().getString(R.string.connected_accounts, connected, enabled));
        final PendingIntent openIntent = createOpenConversationsIntent();
        if (openIntent != null) {
            mBuilder.setContentIntent(openIntent);
        }
        mBuilder.setWhen(0)
                // Tatrak: re-posted on every ping and error change; alert only the first time
                .setOnlyAlertOnce(true)
                .setPriority(Notification.PRIORITY_MIN)
                .setSmallIcon(connected > 0 ? R.drawable.ic_link_24dp : R.drawable.ic_link_off_24dp)
                .setLocalOnly(true);

        if (Compatibility.twentySix()) {
            mBuilder.setChannelId("foreground");
            if (!AppLock.locked()) { // Tatrak: only the condition
                mBuilder.addAction(
                        R.drawable.ic_logout_24dp,
                        tatrakLanguage().getString(R.string.log_out),
                        pendingServiceIntent(
                                mXmppConnectionService,
                                XmppConnectionService.ACTION_TEMPORARILY_DISABLE,
                                87));
            }
            mBuilder.addAction(
                    R.drawable.ic_notifications_off_24dp,
                    tatrakLanguage().getString(R.string.hide_notification),
                    pendingNotificationSettingsIntent(mXmppConnectionService));
        }

        return mBuilder.build();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static PendingIntent pendingNotificationSettingsIntent(final Context context) {
        final Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        intent.putExtra(Settings.EXTRA_CHANNEL_ID, "foreground");
        return PendingIntent.getActivity(
                context,
                89,
                intent,
                s()
                        ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                        : PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent createOpenConversationsIntent() {
        try {
            return PendingIntent.getActivity(
                    mXmppConnectionService,
                    0,
                    new Intent(mXmppConnectionService, ConversationsActivity.class),
                    s()
                            ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                            : PendingIntent.FLAG_UPDATE_CURRENT);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void updateErrorNotification() {
        if (Config.SUPPRESS_ERROR_NOTIFICATION) {
            cancel(ERROR_NOTIFICATION_ID);
            return;
        }
        final var showAllErrors = QuickConversationsService.isConversations();
        final var errorBuilder = new ImmutableList.Builder<Account>();
        final var torNotAvailable = new AtomicBoolean();
        for (final var account : mXmppConnectionService.getAccounts()) {
            if (account.hasErrorStatus()
                    && account.showErrorNotification()
                    && (showAllErrors
                            || account.getLastErrorStatus() == Account.State.UNAUTHORIZED)) {
                errorBuilder.add(account);
                if (account.getStatus() == Account.State.TOR_NOT_AVAILABLE) {
                    torNotAvailable.set(true);
                }
            }
        }
        final var errors = errorBuilder.build();
        if (mXmppConnectionService.foregroundNotificationNeedsUpdatingWhenErrorStateChanges()) {
            try {
                notify(FOREGROUND_NOTIFICATION_ID, createForegroundNotification());
            } catch (final RuntimeException e) {
                Log.d(
                        Config.LOGTAG,
                        "not refreshing foreground service notification because service has died",
                        e);
            }
        }
        final Notification.Builder mBuilder = new Notification.Builder(mXmppConnectionService);
        if (errors.isEmpty()) {
            cancel(ERROR_NOTIFICATION_ID);
            return;
        } else if (errors.size() == 1) {
            mBuilder.setContentTitle(
                    tatrakLanguage().getString(R.string.problem_connecting_to_account));
            mBuilder.setContentText(
                    Iterables.getOnlyElement(errors).getJid().asBareJid().toString());
        } else {
            mBuilder.setContentTitle(
                    tatrakLanguage().getString(R.string.problem_connecting_to_accounts));
            mBuilder.setContentText(tatrakLanguage().getString(R.string.touch_to_fix));
        }
        try {
            mBuilder.addAction(
                    R.drawable.ic_autorenew_24dp,
                    tatrakLanguage().getString(R.string.try_again),
                    pendingServiceIntent(
                            mXmppConnectionService, XmppConnectionService.ACTION_TRY_AGAIN, 45));
            mBuilder.setDeleteIntent(
                    pendingServiceIntent(
                            mXmppConnectionService,
                            XmppConnectionService.ACTION_DISMISS_ERROR_NOTIFICATIONS,
                            69));
        } catch (final RuntimeException e) {
            Log.d(
                    Config.LOGTAG,
                    "not including some actions in error notification because service has died",
                    e);
        }
        if (torNotAvailable.get()) {
            if (TorServiceUtils.isOrbotInstalled(mXmppConnectionService)) {
                mBuilder.addAction(
                        R.drawable.ic_play_circle_24dp,
                        tatrakLanguage().getString(R.string.start_orbot),
                        PendingIntent.getActivity(
                                mXmppConnectionService,
                                147,
                                TorServiceUtils.LAUNCH_INTENT,
                                s()
                                        ? PendingIntent.FLAG_IMMUTABLE
                                                | PendingIntent.FLAG_UPDATE_CURRENT
                                        : PendingIntent.FLAG_UPDATE_CURRENT));
            } else {
                mBuilder.addAction(
                        R.drawable.ic_download_24dp,
                        tatrakLanguage().getString(R.string.install_orbot),
                        PendingIntent.getActivity(
                                mXmppConnectionService,
                                146,
                                TorServiceUtils.INSTALL_INTENT,
                                s()
                                        ? PendingIntent.FLAG_IMMUTABLE
                                                | PendingIntent.FLAG_UPDATE_CURRENT
                                        : PendingIntent.FLAG_UPDATE_CURRENT));
            }
        }
        mBuilder.setVisibility(Notification.VISIBILITY_PRIVATE);
        mBuilder.setSmallIcon(R.drawable.ic_warning_24dp);
        mBuilder.setLocalOnly(true);
        mBuilder.setPriority(Notification.PRIORITY_LOW);
        final Intent intent;
        if (AccountUtils.MANAGE_ACCOUNT_ACTIVITY != null) {
            intent = new Intent(mXmppConnectionService, AccountUtils.MANAGE_ACCOUNT_ACTIVITY);
        } else {
            intent = new Intent(mXmppConnectionService, EditAccountActivity.class);
            intent.putExtra(
                    "jid",
                    Objects.requireNonNull(Iterables.getFirst(errors, null))
                            .getJid()
                            .asBareJid()
                            .toString());
            intent.putExtra(EditAccountActivity.EXTRA_OPENED_FROM_NOTIFICATION, true);
        }
        mBuilder.setContentIntent(
                PendingIntent.getActivity(
                        mXmppConnectionService,
                        145,
                        intent,
                        s()
                                ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                                : PendingIntent.FLAG_UPDATE_CURRENT));
        if (Compatibility.twentySix()) {
            mBuilder.setChannelId("error");
        }
        notify(ERROR_NOTIFICATION_ID, mBuilder.build());
    }

    void updateFileAddingNotification(final int current, final Message message) {

        final Notification notification = videoTranscoding(current, message);
        notify(ONGOING_VIDEO_TRANSCODING_NOTIFICATION_ID, notification);
    }

    private Notification videoTranscoding(final int current, @Nullable final Message message) {
        final Notification.Builder builder = new Notification.Builder(mXmppConnectionService);
        builder.setContentTitle(tatrakLanguage().getString(R.string.transcoding_video));
        if (current >= 0) {
            builder.setProgress(100, current, false);
        } else {
            builder.setProgress(100, 0, true);
        }
        builder.setSmallIcon(R.drawable.ic_hourglass_top_24dp);
        if (message != null) {
            builder.setContentIntent(createContentIntent(message.getConversation()));
        }
        builder.setOngoing(true);
        if (Compatibility.twentySix()) {
            builder.setChannelId("compression");
        }
        return builder.build();
    }

    public Notification getIndeterminateVideoTranscoding() {
        return videoTranscoding(-1, null);
    }

    // Tatrak: this service ended, and what is shown of messages and calls is the next one's
    private boolean isOfNextService(final int id) {
        return ended && (id == NOTIFICATION_ID || id == MISSED_CALL_NOTIFICATION_ID);
    }

    private void notify(final String tag, final int id, final Notification notification) {
        if (isOfNextService(id)) return; // Tatrak
        if (ActivityCompat.checkSelfPermission(
                        mXmppConnectionService, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        final var notificationManager =
                mXmppConnectionService.getSystemService(NotificationManager.class);
        try {
            notificationManager.notify(tag, id, notification);
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to make notification", e);
        }
    }

    public void notify(final int id, final Notification notification) {
        if (isOfNextService(id)) return; // Tatrak
        try {
            if (ActivityCompat.checkSelfPermission(
                            mXmppConnectionService, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            final var notificationManager =
                    mXmppConnectionService.getSystemService(NotificationManager.class);
            notificationManager.notify(id, notification);
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to make notification", e);
        }
    }

    public void cancel(final int id) {
        if (isOfNextService(id)) return; // Tatrak
        final NotificationManagerCompat notificationManager =
                NotificationManagerCompat.from(mXmppConnectionService);
        try {
            notificationManager.cancel(id);
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to cancel notification", e);
        }
    }

    private void cancel(final String tag, final int id) {
        if (isOfNextService(id)) return; // Tatrak
        final NotificationManagerCompat notificationManager =
                NotificationManagerCompat.from(mXmppConnectionService);
        try {
            notificationManager.cancel(tag, id);
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, "unable to cancel notification", e);
        }
    }

    private static class MissedCallsInfo {
        private int numberOfCalls;
        private long lastTime;

        MissedCallsInfo(final long time) {
            numberOfCalls = 1;
            lastTime = time;
        }

        public void newMissedCall(final long time) {
            ++numberOfCalls;
            lastTime = time;
        }

        public boolean removeMissedCall() {
            --numberOfCalls;
            return numberOfCalls <= 0;
        }

        public int getNumberOfCalls() {
            return numberOfCalls;
        }

        public long getLastTime() {
            return lastTime;
        }
    }
}
