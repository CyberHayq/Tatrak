package eu.siacs.conversations.persistance;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import net.zetetic.database.DatabaseUtils;
// Tatrak: encrypted local storage; protocol APIs are unchanged.
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SQLiteOpenHelper;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.util.Pair;
import com.google.common.base.Stopwatch;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus;
import eu.siacs.conversations.crypto.axolotl.SQLiteAxolotlStore;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.IndividualMessage;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.PresenceTemplate;
import eu.siacs.conversations.services.QuickConversationsService;
import eu.siacs.conversations.services.ShortcutService;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.utils.CursorUtils;
import eu.siacs.conversations.utils.FtsUtils;
import eu.siacs.conversations.utils.MimeUtils;
import eu.siacs.conversations.utils.Resolver;
import eu.siacs.conversations.xmpp.Jid;
import eu.siacs.conversations.xmpp.mam.MamReference;
import im.conversations.android.json.Services;
import im.conversations.android.xml.XmlElementReader;
import im.conversations.android.xmpp.EntityCapabilities;
import im.conversations.android.xmpp.EntityCapabilities2;
import im.conversations.android.xmpp.StreamElementWriter;
import im.conversations.android.xmpp.model.disco.info.InfoQuery;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jxmpp.jid.parts.Localpart;
import org.jxmpp.stringprep.XmppStringprepException;
import org.whispersystems.libsignal.IdentityKey;
import org.whispersystems.libsignal.IdentityKeyPair;
import org.whispersystems.libsignal.InvalidKeyException;
import org.whispersystems.libsignal.SignalProtocolAddress;
import org.whispersystems.libsignal.state.PreKeyRecord;
import org.whispersystems.libsignal.state.SessionRecord;
import org.whispersystems.libsignal.state.SignedPreKeyRecord;

public class DatabaseBackend extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "history";
    // Tatrak: public so DatabaseStorage accepts every schema this build can write
    public static final int DATABASE_VERSION = 74; // Tatrak: rich blog posts

    private static boolean requiresMessageIndexRebuild = false;
    private static DatabaseBackend instance = null;
    private static final String CREATE_CONTACTS_STATEMENT =
            "create table "
                    + Contact.TABLENAME
                    + "("
                    + Contact.ACCOUNT
                    + " TEXT, "
                    + Contact.SERVERNAME
                    + " TEXT, "
                    + Contact.SYSTEMNAME
                    + " TEXT,"
                    + Contact.PRESENCE_NAME
                    + " TEXT,"
                    + Contact.JID
                    + " TEXT,"
                    + Contact.KEYS
                    + " TEXT,"
                    + Contact.PHOTOURI
                    + " TEXT,"
                    + Contact.OPTIONS
                    + " NUMBER,"
                    + Contact.SYSTEMACCOUNT
                    + " NUMBER, "
                    + Contact.AVATAR
                    + " TEXT, "
                    + Contact.LAST_PRESENCE
                    + " TEXT, "
                    + Contact.LAST_TIME
                    + " NUMBER, "
                    + Contact.RTP_CAPABILITY
                    + " TEXT,"
                    + Contact.GROUPS
                    + " TEXT, FOREIGN KEY("
                    + Contact.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, UNIQUE("
                    + Contact.ACCOUNT
                    + ", "
                    + Contact.JID
                    + ") ON CONFLICT REPLACE);";

    private static final String CREATE_PRESENCE_TEMPLATES_STATEMENT =
            "CREATE TABLE "
                    + PresenceTemplate.TABELNAME
                    + "("
                    + PresenceTemplate.UUID
                    + " TEXT, "
                    + PresenceTemplate.LAST_USED
                    + " NUMBER,"
                    + PresenceTemplate.MESSAGE
                    + " TEXT,"
                    + PresenceTemplate.STATUS
                    + " TEXT,"
                    + "UNIQUE("
                    + PresenceTemplate.MESSAGE
                    + ","
                    + PresenceTemplate.STATUS
                    + ") ON CONFLICT REPLACE);";

    private static final String CREATE_PREKEYS_STATEMENT =
            "CREATE TABLE "
                    + SQLiteAxolotlStore.PREKEY_TABLENAME
                    + "("
                    + SQLiteAxolotlStore.ACCOUNT
                    + " TEXT,  "
                    + SQLiteAxolotlStore.ID
                    + " INTEGER, "
                    + SQLiteAxolotlStore.KEY
                    + " TEXT, FOREIGN KEY("
                    + SQLiteAxolotlStore.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, "
                    + "UNIQUE( "
                    + SQLiteAxolotlStore.ACCOUNT
                    + ", "
                    + SQLiteAxolotlStore.ID
                    + ") ON CONFLICT REPLACE"
                    + ");";

    private static final String CREATE_SIGNED_PREKEYS_STATEMENT =
            "CREATE TABLE "
                    + SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME
                    + "("
                    + SQLiteAxolotlStore.ACCOUNT
                    + " TEXT,  "
                    + SQLiteAxolotlStore.ID
                    + " INTEGER, "
                    + SQLiteAxolotlStore.KEY
                    + " TEXT, FOREIGN KEY("
                    + SQLiteAxolotlStore.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, "
                    + "UNIQUE( "
                    + SQLiteAxolotlStore.ACCOUNT
                    + ", "
                    + SQLiteAxolotlStore.ID
                    + ") ON CONFLICT REPLACE"
                    + ");";

    private static final String CREATE_SESSIONS_STATEMENT =
            "CREATE TABLE "
                    + SQLiteAxolotlStore.SESSION_TABLENAME
                    + "("
                    + SQLiteAxolotlStore.ACCOUNT
                    + " TEXT,  "
                    + SQLiteAxolotlStore.NAME
                    + " TEXT, "
                    + SQLiteAxolotlStore.DEVICE_ID
                    + " INTEGER, "
                    + SQLiteAxolotlStore.KEY
                    + " TEXT, FOREIGN KEY("
                    + SQLiteAxolotlStore.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, "
                    + "UNIQUE( "
                    + SQLiteAxolotlStore.ACCOUNT
                    + ", "
                    + SQLiteAxolotlStore.NAME
                    + ", "
                    + SQLiteAxolotlStore.DEVICE_ID
                    + ") ON CONFLICT REPLACE"
                    + ");";

    private static final String CREATE_IDENTITIES_STATEMENT =
            "CREATE TABLE "
                    + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                    + "("
                    + SQLiteAxolotlStore.ACCOUNT
                    + " TEXT,  "
                    + SQLiteAxolotlStore.NAME
                    + " TEXT, "
                    + SQLiteAxolotlStore.OWN
                    + " INTEGER, "
                    + SQLiteAxolotlStore.FINGERPRINT
                    + " TEXT, "
                    + SQLiteAxolotlStore.CERTIFICATE
                    + " BLOB, "
                    + SQLiteAxolotlStore.TRUST
                    + " TEXT, "
                    + SQLiteAxolotlStore.ACTIVE
                    + " NUMBER, "
                    + SQLiteAxolotlStore.LAST_ACTIVATION
                    + " NUMBER,"
                    + SQLiteAxolotlStore.KEY
                    + " TEXT, FOREIGN KEY("
                    + SQLiteAxolotlStore.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, "
                    + "UNIQUE( "
                    + SQLiteAxolotlStore.ACCOUNT
                    + ", "
                    + SQLiteAxolotlStore.NAME
                    + ", "
                    + SQLiteAxolotlStore.FINGERPRINT
                    + ") ON CONFLICT IGNORE"
                    + ");";

    private static final String CREATE_CAPS_CACHE_TABLE =
            "CREATE TABLE caps_cache (caps TEXT, caps2 TEXT, disco_info TEXT, UNIQUE (caps), UNIQUE"
                    + " (caps2));";
    private static final String CREATE_CAPS_CACHE_INDEX_CAPS =
            "CREATE INDEX idx_caps ON caps_cache(caps);";
    private static final String CREATE_CAPS_CACHE_INDEX_CAPS2 =
            "CREATE INDEX idx_caps2 ON caps_cache(caps2);";

    private static final String RESOLVER_RESULTS_TABLENAME = "resolver_results";

    private static final String CREATE_RESOLVER_RESULTS_TABLE =
            "create table "
                    + RESOLVER_RESULTS_TABLENAME
                    + "("
                    + Resolver.Result.DOMAIN
                    + " TEXT,"
                    + Resolver.Result.HOSTNAME
                    + " TEXT,"
                    + Resolver.Result.IP
                    + " BLOB,"
                    + Resolver.Result.PRIORITY
                    + " NUMBER,"
                    + Resolver.Result.DIRECT_TLS
                    + " NUMBER,"
                    + Resolver.Result.AUTHENTICATED
                    + " NUMBER,"
                    + Resolver.Result.PORT
                    + " NUMBER,"
                    + "UNIQUE("
                    + Resolver.Result.DOMAIN
                    + ") ON CONFLICT REPLACE"
                    + ");";

    private static final String CREATE_MESSAGE_TIME_INDEX =
            "CREATE INDEX message_time_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.TIME_SENT
                    + ")";
    private static final String CREATE_MESSAGE_CONVERSATION_INDEX =
            "CREATE INDEX message_conversation_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.CONVERSATION
                    + ")";
    // Tatrak: keep the original definition above for the v35 migration.
    private static final String CREATE_MESSAGE_HISTORY_INDEX =
            "CREATE INDEX message_conversation_index ON " + Message.TABLENAME
                    + "(" + Message.CONVERSATION + ", " + Message.TIME_SENT + " DESC)";
    private static final String CREATE_MESSAGE_DELETED_INDEX =
            "CREATE INDEX message_deleted_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.DELETED
                    + ")";
    private static final String CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX =
            "CREATE INDEX message_file_path_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.RELATIVE_FILE_PATH
                    + ")";
    // Tatrak: further files of a message (XEP-0447), read by their parent's uuid
    private static final String CREATE_MESSAGE_PARENT_INDEX =
            "CREATE INDEX message_parent_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.PARENT_UUID
                    + ")";
    // Tatrak: XEP-0393 <unstyled/>; existing rows read as styled, as they were shown before
    static final String ADD_UNSTYLED =
            "ALTER TABLE messages ADD COLUMN " + Message.UNSTYLED + " INTEGER DEFAULT 0";
    // Tatrak: an album file (XEP-0447 announce and sources), found by its file-sharing id
    static final String[] ADD_SFS_ID = {
        "ALTER TABLE messages ADD COLUMN " + Message.SFS_ID + " TEXT",
        "CREATE INDEX message_sfs_id_index ON " + Message.TABLENAME + "(" + Message.SFS_ID + ")"
    };
    // Tatrak: the source stanza can have a different id than the announced file.
    static final String ADD_SFS_SOURCE_ID =
            "ALTER TABLE messages ADD COLUMN " + Message.SFS_SOURCE_ID + " TEXT";

    private static void addMessageOrder(SQLiteDatabase db) {
        // Tatrak: remember the largest assigned group even when only the latest 50 rows reload.
        db.execSQL("ALTER TABLE conversations ADD COLUMN " + Conversation.MESSAGE_ORDER + " INTEGER DEFAULT 0");
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.ORDER_GROUP + " INTEGER DEFAULT 0");
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.PAGE_OFFSET + " INTEGER DEFAULT 0");
        final String group = "NEW." + Message.ORDER_GROUP;
        final String magnitude = "max(" + group + ", -" + group + ")";
        final String advance = " ON messages BEGIN UPDATE conversations SET "
                + Conversation.MESSAGE_ORDER + "=" + magnitude
                + " WHERE uuid=NEW.conversationUuid AND " + Conversation.MESSAGE_ORDER + "<" + magnitude
                + "; END;";
        db.execSQL("CREATE TRIGGER tatrak_message_order_insert AFTER INSERT" + advance);
        db.execSQL("CREATE TRIGGER tatrak_message_order_update AFTER UPDATE OF " + Message.ORDER_GROUP + advance);
    }

    // Tatrak: a message's further files are read with it, never as messages of their own
    static final String TOP_LEVEL = " AND " + Message.PARENT_UUID + " IS NULL";
    // Tatrak: a message goes with its further files
    static final String MESSAGE_AND_CHILDREN = Message.UUID + "=? OR " + Message.PARENT_UUID + "=?";

    private static final String CREATE_MESSAGE_TYPE_INDEX =
            "CREATE INDEX message_type_index ON " + Message.TABLENAME + "(" + Message.TYPE + ")";

    private static final String CREATE_MESSAGE_INDEX_TABLE =
            "CREATE VIRTUAL TABLE messages_index USING fts4"
                    + " (uuid,body,notindexed=\"uuid\",content=\""
                    + Message.TABLENAME
                    + "\",tokenize='unicode61')";
    private static final String CREATE_MESSAGE_INSERT_TRIGGER =
            "CREATE TRIGGER after_message_insert AFTER INSERT ON "
                    + Message.TABLENAME
                    + " BEGIN INSERT INTO messages_index(rowid,uuid,body)"
                    + " VALUES(NEW.rowid,NEW.uuid,NEW.body); END;";
    private static final String CREATE_MESSAGE_UPDATE_TRIGGER =
            "CREATE TRIGGER after_message_update UPDATE OF uuid,body ON "
                    + Message.TABLENAME
                    + " BEGIN UPDATE messages_index SET body=NEW.body,uuid=NEW.uuid WHERE"
                    + " rowid=OLD.rowid; END;";
    private static final String CREATE_MESSAGE_DELETE_TRIGGER =
            "CREATE TRIGGER after_message_delete BEFORE DELETE ON "
                    + Message.TABLENAME
                    + " BEGIN DELETE FROM messages_index WHERE rowid=OLD.rowid; END;";
    private static final String COPY_PREEXISTING_ENTRIES =
            "INSERT INTO messages_index(messages_index) VALUES('rebuild');";

    private final Context context;

    private DatabaseBackend(Context context) {
        this(context, am.cyberhayq.chat.storage.DatabaseStorage.historyPath(context),
                am.cyberhayq.chat.storage.DatabaseStorage.password(context));
    }

    // Tatrak: explicit destinations also support new generations and authenticated import staging.
    private DatabaseBackend(Context context, String path, byte[] password) {
        super(context, path, password, null, DATABASE_VERSION, 0,
                am.cyberhayq.chat.storage.DatabaseStorage.PRESERVE, null, false);
        this.context = context.getApplicationContext();
    }

    public static DatabaseBackend isolated(Context context, String path, byte[] password) {
        return new DatabaseBackend(context, path, password);
    }

    private static ContentValues createFingerprintStatusContentValues(
            FingerprintStatus.Trust trust, boolean active) {
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.TRUST, trust.toString());
        values.put(SQLiteAxolotlStore.ACTIVE, active ? 1 : 0);
        return values;
    }

    public static boolean requiresMessageIndexRebuild() {
        return requiresMessageIndexRebuild;
    }

    public void rebuildMessagesIndex() {
        final SQLiteDatabase db = getWritableDatabase();
        final Stopwatch stopwatch = Stopwatch.createStarted();
        db.execSQL(COPY_PREEXISTING_ENTRIES);
        Log.d(Config.LOGTAG, "rebuilt message index in " + stopwatch.stop());
    }

    // Tatrak: a backup commit or VACUUM holds the only database connection for seconds; a main-thread
    // read meanwhile would wait that long and cause an ANR, so such readers check this first.
    private static volatile boolean longWrite;

    public static boolean isLongWrite() {
        return longWrite;
    }

    public static void setLongWrite(final boolean value) {
        longWrite = value;
    }

    static final String OPTIMIZE_MESSAGE_INDEX =
            "INSERT INTO messages_index(messages_index) VALUES('optimize')";

    /**
     * Tatrak: FTS4 only marks words of changed or deleted messages as gone; merging the whole index
     * removes them from the file. Rewrites the index: not for the main thread.
     */
    public void optimizeMessageIndex() {
        final Stopwatch stopwatch = Stopwatch.createStarted();
        setLongWrite(true);
        try {
            getWritableDatabase().execSQL(OPTIMIZE_MESSAGE_INDEX);
            Log.d(Config.LOGTAG, "optimized message index in " + stopwatch.stop());
        } finally {
            setLongWrite(false);
        }
    }

    // Tatrak: deleted rows only leave free pages; VACUUM gives the space back to the system
    public void vacuum() {
        final Stopwatch stopwatch = Stopwatch.createStarted();
        setLongWrite(true);
        try {
            getWritableDatabase().execSQL("VACUUM");
            Log.d(Config.LOGTAG, "vacuumed database in " + stopwatch.stop());
        } catch (final RuntimeException e) {
            // No message: SQLCipher error text can contain key material. Needs free space ~ db size.
            Log.d(Config.LOGTAG, "vacuum failed: " + e.getClass().getName());
        } finally {
            setLongWrite(false);
        }
    }

    public static synchronized DatabaseBackend getInstance(Context context) {
        if (instance == null) {
            instance = new DatabaseBackend(context);
        }
        return instance;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.execSQL("PRAGMA temp_store=MEMORY");
        db.execSQL("PRAGMA foreign_keys=ON");
        db.rawQuery("PRAGMA secure_delete=ON", null).close();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "create table "
                        + Account.TABLENAME
                        + "("
                        + Account.UUID
                        + " TEXT PRIMARY KEY,"
                        + Account.USERNAME
                        + " TEXT,"
                        + Account.SERVER
                        + " TEXT,"
                        + Account.PASSWORD
                        + " TEXT,"
                        + Account.DISPLAY_NAME
                        + " TEXT, "
                        + Account.STATUS
                        + " TEXT,"
                        + Account.STATUS_MESSAGE
                        + " TEXT,"
                        + Account.ROSTERVERSION
                        + " TEXT,"
                        + Account.OPTIONS
                        + " NUMBER, "
                        + Account.AVATAR
                        + " TEXT, "
                        + Account.KEYS
                        + " TEXT, "
                        + Account.HOSTNAME
                        + " TEXT, "
                        + Account.RESOURCE
                        + " TEXT,"
                        + Account.PINNED_MECHANISM
                        + " TEXT,"
                        + Account.PINNED_CHANNEL_BINDING
                        + " TEXT,"
                        + Account.FAST_MECHANISM
                        + " TEXT,"
                        + Account.FAST_TOKEN
                        + " TEXT,"
                        + Account.PORT
                        + " NUMBER DEFAULT 5222)");
        db.execSQL(
                "create table "
                        + Conversation.TABLENAME
                        + " ("
                        + Conversation.UUID
                        + " TEXT PRIMARY KEY, "
                        + Conversation.NAME
                        + " TEXT, "
                        + Conversation.CONTACT
                        + " TEXT, "
                        + Conversation.ACCOUNT
                        + " TEXT, "
                        + Conversation.CONTACTJID
                        + " TEXT, "
                        + Conversation.CREATED
                        + " NUMBER, "
                        + Conversation.STATUS
                        + " NUMBER, "
                        + Conversation.MODE
                        + " NUMBER, "
                        + Conversation.ATTRIBUTES
                        + " TEXT, FOREIGN KEY("
                        + Conversation.ACCOUNT
                        + ") REFERENCES "
                        + Account.TABLENAME
                        + "("
                        + Account.UUID
                        + ") ON DELETE CASCADE);");
        db.execSQL(
                "create table "
                        + Message.TABLENAME
                        + "( "
                        + Message.UUID
                        + " TEXT PRIMARY KEY, "
                        + Message.CONVERSATION
                        + " TEXT, "
                        + Message.TIME_SENT
                        + " NUMBER, "
                        + Message.COUNTERPART
                        + " TEXT, "
                        + Message.TRUE_COUNTERPART
                        + " TEXT,"
                        + Message.BODY
                        + " TEXT, "
                        + Message.ENCRYPTION
                        + " NUMBER, "
                        + Message.STATUS
                        + " NUMBER,"
                        + Message.TYPE
                        + " NUMBER, "
                        + Message.RELATIVE_FILE_PATH
                        + " TEXT, "
                        + Message.SHARED_STORAGE
                        + " BOOLEAN NOT NULL DEFAULT 1,"
                        + Message.SERVER_MSG_ID
                        + " TEXT, "
                        + Message.FINGERPRINT
                        + " TEXT, "
                        + Message.CARBON
                        + " INTEGER, "
                        + Message.EDITED
                        + " TEXT, "
                        + Message.READ
                        + " NUMBER DEFAULT 1, "
                        + Message.OOB
                        + " INTEGER, "
                        + Message.ERROR_MESSAGE
                        + " TEXT,"
                        + Message.READ_BY_MARKERS
                        + " TEXT,"
                        + Message.MARKABLE
                        + " NUMBER DEFAULT 0,"
                        + Message.DELETED
                        + " NUMBER DEFAULT 0,"
                        + Message.BODY_LANGUAGE
                        + " TEXT,"
                        + Message.OCCUPANT_ID
                        + " TEXT,"
                        + Message.REACTIONS
                        + " TEXT,"
                        + Message.REPLY_TO
                        + " TEXT,"
                        + Message.RETRACT_ATTEMPT
                        + " NUMBER DEFAULT 0,"
                        + Message.REMOTE_MSG_ID
                        + " TEXT, FOREIGN KEY("
                        + Message.CONVERSATION
                        + ") REFERENCES "
                        + Conversation.TABLENAME
                        + "("
                        + Conversation.UUID
                        + ") ON DELETE CASCADE);");
        db.execSQL(CREATE_MESSAGE_TIME_INDEX);
        db.execSQL(CREATE_MESSAGE_HISTORY_INDEX);
        db.execSQL(CREATE_MESSAGE_DELETED_INDEX);
        db.execSQL(CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX);
        db.execSQL(CREATE_MESSAGE_TYPE_INDEX);
        db.execSQL(CREATE_CONTACTS_STATEMENT);
        db.execSQL(CREATE_SESSIONS_STATEMENT);
        db.execSQL(CREATE_PREKEYS_STATEMENT);
        db.execSQL(CREATE_SIGNED_PREKEYS_STATEMENT);
        db.execSQL(CREATE_IDENTITIES_STATEMENT);
        db.execSQL(CREATE_PRESENCE_TEMPLATES_STATEMENT);
        db.execSQL(CREATE_RESOLVER_RESULTS_TABLE);
        db.execSQL(CREATE_MESSAGE_INDEX_TABLE);
        db.execSQL(CREATE_MESSAGE_INSERT_TRIGGER);
        db.execSQL(CREATE_MESSAGE_UPDATE_TRIGGER);
        db.execSQL(CREATE_MESSAGE_DELETE_TRIGGER);
        db.execSQL(CREATE_CAPS_CACHE_TABLE);
        db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS);
        db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS2);
        // Tatrak: retained source protocol for imported, already decrypted history.
        db.execSQL("ALTER TABLE messages ADD COLUMN tatrak_source_encryption INTEGER");
        db.execSQL("ALTER TABLE messages ADD COLUMN tatrak_source_fingerprint TEXT");
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.CAPTION + " TEXT"); // Tatrak
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.TIME_RECEIVED + " INTEGER"); // Tatrak
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.FILE_NAME + " TEXT"); // Tatrak
        db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.PARENT_UUID + " TEXT"); // Tatrak
        db.execSQL(CREATE_MESSAGE_PARENT_INDEX);
        db.execSQL(ADD_UNSTYLED); // Tatrak
        for (final String sql : ADD_SFS_ID) db.execSQL(sql); // Tatrak
        db.execSQL(ADD_SFS_SOURCE_ID); // Tatrak
        am.cyberhayq.chat.activity.ActivityStore.createTable(db);
        am.cyberhayq.chat.scheduled.ScheduledStore.createTable(db); // Tatrak: scheduled messages
        addMessageOrder(db);
        am.cyberhayq.chat.microblog.BlogReaderSchema.create(db); // Tatrak: blog reader
        am.cyberhayq.chat.microblog.BlogReaderSchema.addValidationClock(db); // Tatrak
        am.cyberhayq.chat.microblog.BlogReaderSchema.addReadState(db); // Tatrak
        am.cyberhayq.chat.microblog.BlogReaderSchema.addAlerts(db); // Tatrak: blog alerts
        am.cyberhayq.chat.microblog.BlogReaderSchema.addPublishing(db); // Tatrak: blog publishing
        am.cyberhayq.chat.microblog.BlogReaderSchema.addRich(db); // Tatrak: rich blog posts
        // Tatrak: the master key of encrypted media is made only here, with a new database; there
        // is no upgrade step, so a database that lacks it never gets a replacement key
        am.cyberhayq.chat.storage.media.MediaKeyTable.create(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2 && newVersion >= 2) {
            db.execSQL(
                    "update "
                            + Account.TABLENAME
                            + " set "
                            + Account.OPTIONS
                            + " = "
                            + Account.OPTIONS
                            + " | 8");
        }
        if (oldVersion < 3 && newVersion >= 3) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.TYPE + " NUMBER");
        }
        if (oldVersion < 5 && newVersion >= 5) {
            db.execSQL("DROP TABLE " + Contact.TABLENAME);
            db.execSQL(CREATE_CONTACTS_STATEMENT);
            db.execSQL("UPDATE " + Account.TABLENAME + " SET " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 6 && newVersion >= 6) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.TRUE_COUNTERPART
                            + " TEXT");
        }
        if (oldVersion < 7 && newVersion >= 7) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.REMOTE_MSG_ID
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE " + Contact.TABLENAME + " ADD COLUMN " + Contact.AVATAR + " TEXT");
            db.execSQL(
                    "ALTER TABLE " + Account.TABLENAME + " ADD COLUMN " + Account.AVATAR + " TEXT");
        }
        if (oldVersion < 8 && newVersion >= 8) {
            db.execSQL(
                    "ALTER TABLE "
                            + Conversation.TABLENAME
                            + " ADD COLUMN "
                            + Conversation.ATTRIBUTES
                            + " TEXT");
        }
        if (oldVersion < 9 && newVersion >= 9) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.LAST_TIME
                            + " NUMBER");
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.LAST_PRESENCE
                            + " TEXT");
        }
        if (oldVersion < 10 && newVersion >= 10) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.RELATIVE_FILE_PATH
                            + " TEXT");
        }
        if (oldVersion < 11 && newVersion >= 11) {
            db.execSQL(
                    "ALTER TABLE " + Contact.TABLENAME + " ADD COLUMN " + Contact.GROUPS + " TEXT");
            db.execSQL("delete from " + Contact.TABLENAME);
            db.execSQL("update " + Account.TABLENAME + " set " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 12 && newVersion >= 12) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.SERVER_MSG_ID
                            + " TEXT");
        }
        if (oldVersion < 13 && newVersion >= 13) {
            db.execSQL("delete from " + Contact.TABLENAME);
            db.execSQL("update " + Account.TABLENAME + " set " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 14 && newVersion >= 14) {
            canonicalizeJids(db);
        }
        if (oldVersion < 15 && newVersion >= 15) {
            recreateAxolotlDb(db);
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.FINGERPRINT
                            + " TEXT");
        }
        if (oldVersion < 16 && newVersion >= 16) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.CARBON
                            + " INTEGER");
        }
        if (oldVersion < 19 && newVersion >= 19) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.DISPLAY_NAME
                            + " TEXT");
        }
        if (oldVersion < 20 && newVersion >= 20) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.HOSTNAME
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PORT
                            + " NUMBER DEFAULT 5222");
        }
        if (oldVersion < 26 && newVersion >= 26) {
            db.execSQL(
                    "ALTER TABLE " + Account.TABLENAME + " ADD COLUMN " + Account.STATUS + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.STATUS_MESSAGE
                            + " TEXT");
        }
        if (oldVersion < 40 && newVersion >= 40) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.RESOURCE
                            + " TEXT");
        }
        /* Any migrations that alter the Account table need to happen BEFORE this migration, as it
         * depends on account de-serialization.
         */
        if (oldVersion < 17 && newVersion >= 17 && newVersion < 31) {
            final var accounts = getAccounts(db);
            for (final var account : accounts) {
                final var ownDeviceId = account.getAxolotlRegistrationId();
                if (!ownDeviceId.isPresent()) {
                    continue;
                }
                SignalProtocolAddress ownAddress =
                        new SignalProtocolAddress(
                                account.getJid().asBareJid().toString(), ownDeviceId.get());
                deleteSession(db, account, ownAddress);
                IdentityKeyPair identityKeyPair = loadOwnIdentityKeyPair(db, account);
                if (identityKeyPair != null) {
                    String[] selectionArgs = {
                        account.getUuid(),
                        CryptoHelper.bytesToHex(identityKeyPair.getPublicKey().serialize())
                    };
                    ContentValues values = new ContentValues();
                    values.put(SQLiteAxolotlStore.TRUSTED, 2);
                    db.update(
                            SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                            values,
                            SQLiteAxolotlStore.ACCOUNT
                                    + " = ? AND "
                                    + SQLiteAxolotlStore.FINGERPRINT
                                    + " = ? ",
                            selectionArgs);
                } else {
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": could not load own identity key pair");
                }
            }
        }
        if (oldVersion < 18 && newVersion >= 18) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.READ
                            + " NUMBER DEFAULT 1");
        }

        if (oldVersion < 21 && newVersion >= 21) {
            final var accounts = getAccounts(db);
            for (final var account : accounts) {
                account.resetPgp();
                db.update(
                        Account.TABLENAME,
                        account.getContentValues(),
                        Account.UUID + "=?",
                        new String[] {account.getUuid()});
            }
        }

        if (oldVersion >= 15 && oldVersion < 22 && newVersion >= 22) {
            db.execSQL(
                    "ALTER TABLE "
                            + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                            + " ADD COLUMN "
                            + SQLiteAxolotlStore.CERTIFICATE);
        }

        if (oldVersion < 24 && newVersion >= 24) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.EDITED + " TEXT");
        }

        if (oldVersion < 25 && newVersion >= 25) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.OOB + " INTEGER");
        }

        if (oldVersion < 26 && newVersion >= 26) {
            db.execSQL(CREATE_PRESENCE_TEMPLATES_STATEMENT);
        }

        if (oldVersion < 28 && newVersion >= 28) {
            canonicalizeJids(db);
        }

        if (oldVersion < 29 && newVersion >= 29) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.ERROR_MESSAGE
                            + " TEXT");
        }
        if (oldVersion >= 15 && oldVersion < 31 && newVersion >= 31) {
            db.execSQL(
                    "ALTER TABLE "
                            + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                            + " ADD COLUMN "
                            + SQLiteAxolotlStore.TRUST
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                            + " ADD COLUMN "
                            + SQLiteAxolotlStore.ACTIVE
                            + " NUMBER");
            HashMap<Integer, ContentValues> migration = new HashMap<>();
            migration.put(
                    0, createFingerprintStatusContentValues(FingerprintStatus.Trust.TRUSTED, true));
            migration.put(
                    1, createFingerprintStatusContentValues(FingerprintStatus.Trust.TRUSTED, true));
            migration.put(
                    2,
                    createFingerprintStatusContentValues(FingerprintStatus.Trust.UNTRUSTED, true));
            migration.put(
                    3,
                    createFingerprintStatusContentValues(
                            FingerprintStatus.Trust.COMPROMISED, false));
            migration.put(
                    4,
                    createFingerprintStatusContentValues(FingerprintStatus.Trust.TRUSTED, false));
            migration.put(
                    5,
                    createFingerprintStatusContentValues(FingerprintStatus.Trust.TRUSTED, false));
            migration.put(
                    6,
                    createFingerprintStatusContentValues(FingerprintStatus.Trust.UNTRUSTED, false));
            migration.put(
                    7,
                    createFingerprintStatusContentValues(
                            FingerprintStatus.Trust.VERIFIED_X509, true));
            migration.put(
                    8,
                    createFingerprintStatusContentValues(
                            FingerprintStatus.Trust.VERIFIED_X509, false));
            for (Map.Entry<Integer, ContentValues> entry : migration.entrySet()) {
                String whereClause = SQLiteAxolotlStore.TRUSTED + "=?";
                String[] where = {String.valueOf(entry.getKey())};
                db.update(
                        SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                        entry.getValue(),
                        whereClause,
                        where);
            }
        }
        if (oldVersion >= 15 && oldVersion < 32 && newVersion >= 32) {
            db.execSQL(
                    "ALTER TABLE "
                            + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                            + " ADD COLUMN "
                            + SQLiteAxolotlStore.LAST_ACTIVATION
                            + " NUMBER");
            ContentValues defaults = new ContentValues();
            defaults.put(SQLiteAxolotlStore.LAST_ACTIVATION, System.currentTimeMillis());
            db.update(SQLiteAxolotlStore.IDENTITIES_TABLENAME, defaults, null, null);
        }
        if (oldVersion >= 15 && oldVersion < 33 && newVersion >= 33) {
            String whereClause = SQLiteAxolotlStore.OWN + "=1";
            db.update(
                    SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                    createFingerprintStatusContentValues(FingerprintStatus.Trust.VERIFIED, true),
                    whereClause,
                    null);
        }

        if (oldVersion < 34 && newVersion >= 34) {
            db.execSQL(CREATE_MESSAGE_TIME_INDEX);

            final File oldPicturesDirectory =
                    new File(
                            Environment.getExternalStoragePublicDirectory(
                                            Environment.DIRECTORY_PICTURES)
                                    + "/Conversations/");
            final File oldFilesDirectory =
                    new File(Environment.getExternalStorageDirectory() + "/Conversations/");
            final File newFilesDirectory =
                    new File(
                            Environment.getExternalStorageDirectory()
                                    + "/Conversations/Media/Conversations Files/");
            final File newVideosDirectory =
                    new File(
                            Environment.getExternalStorageDirectory()
                                    + "/Conversations/Media/Conversations Videos/");
            if (oldPicturesDirectory.exists() && oldPicturesDirectory.isDirectory()) {
                final File newPicturesDirectory =
                        new File(
                                Environment.getExternalStorageDirectory()
                                        + "/Conversations/Media/Conversations Images/");
                newPicturesDirectory.getParentFile().mkdirs();
                if (oldPicturesDirectory.renameTo(newPicturesDirectory)) {
                    Log.d(
                            Config.LOGTAG,
                            "moved "
                                    + oldPicturesDirectory.getAbsolutePath()
                                    + " to "
                                    + newPicturesDirectory.getAbsolutePath());
                }
            }
            if (oldFilesDirectory.exists() && oldFilesDirectory.isDirectory()) {
                newFilesDirectory.mkdirs();
                newVideosDirectory.mkdirs();
                final File[] files = oldFilesDirectory.listFiles();
                if (files == null) {
                    return;
                }
                for (File file : files) {
                    if (file.getName().equals(".nomedia")) {
                        if (file.delete()) {
                            Log.d(
                                    Config.LOGTAG,
                                    "deleted nomedia file in "
                                            + oldFilesDirectory.getAbsolutePath());
                        }
                    } else if (file.isFile()) {
                        final String name = file.getName();
                        boolean isVideo = false;
                        int start = name.lastIndexOf('.') + 1;
                        if (start < name.length()) {
                            String mime =
                                    MimeUtils.guessMimeTypeFromExtension(name.substring(start));
                            isVideo = mime != null && mime.startsWith("video/");
                        }
                        File dst =
                                new File(
                                        (isVideo ? newVideosDirectory : newFilesDirectory)
                                                        .getAbsolutePath()
                                                + "/"
                                                + file.getName());
                        if (file.renameTo(dst)) {
                            Log.d(Config.LOGTAG, "moved " + file + " to " + dst);
                        }
                    }
                }
            }
        }
        if (oldVersion < 35 && newVersion >= 35) {
            db.execSQL(CREATE_MESSAGE_CONVERSATION_INDEX);
        }
        if (oldVersion < 36 && newVersion >= 36) {
            List<Account> accounts = getAccounts(db);
            for (Account account : accounts) {
                account.setOption(Account.OPTION_REQUIRES_ACCESS_MODE_CHANGE, true);
                account.setOption(Account.OPTION_LOGGED_IN_SUCCESSFULLY, false);
                db.update(
                        Account.TABLENAME,
                        account.getContentValues(),
                        Account.UUID + "=?",
                        new String[] {account.getUuid()});
            }
        }

        if (oldVersion < 37 && newVersion >= 37) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.READ_BY_MARKERS
                            + " TEXT");
        }

        if (oldVersion < 38 && newVersion >= 38) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.MARKABLE
                            + " NUMBER DEFAULT 0");
        }

        if (oldVersion < 39 && newVersion >= 39) {
            db.execSQL(CREATE_RESOLVER_RESULTS_TABLE);
        }

        if (QuickConversationsService.isQuicksy() && oldVersion < 43 && newVersion >= 43) {
            List<Account> accounts = getAccounts(db);
            for (Account account : accounts) {
                account.setOption(Account.OPTION_MAGIC_CREATE, true);
                db.update(
                        Account.TABLENAME,
                        account.getContentValues(),
                        Account.UUID + "=?",
                        new String[] {account.getUuid()});
            }
        }

        if (oldVersion < 44 && newVersion >= 44) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.DELETED
                            + " NUMBER DEFAULT 0");
            db.execSQL(CREATE_MESSAGE_DELETED_INDEX);
            db.execSQL(CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX);
            db.execSQL(CREATE_MESSAGE_TYPE_INDEX);
        }

        if (oldVersion < 45 && newVersion >= 45) {
            db.execSQL("ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.BODY_LANGUAGE);
        }

        if (oldVersion < 46 && newVersion >= 46) {
            final long start = SystemClock.elapsedRealtime();
            db.rawQuery("PRAGMA secure_delete = FALSE", null).close();
            db.execSQL("update " + Message.TABLENAME + " set " + Message.EDITED + "=NULL");
            db.rawQuery("PRAGMA secure_delete=ON", null).close();
            final long diff = SystemClock.elapsedRealtime() - start;
            Log.d(Config.LOGTAG, "deleted old edit information in " + diff + "ms");
        }
        if (oldVersion < 47 && newVersion >= 47) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.PRESENCE_NAME
                            + " TEXT");
        }
        if (oldVersion < 48 && newVersion >= 48) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.RTP_CAPABILITY
                            + " TEXT");
        }
        if (oldVersion < 49 && newVersion >= 49) {
            db.beginTransaction();
            db.execSQL("DROP TRIGGER IF EXISTS after_message_insert;");
            db.execSQL("DROP TRIGGER IF EXISTS after_message_update;");
            db.execSQL("DROP TRIGGER IF EXISTS after_message_delete;");
            db.execSQL("DROP TABLE IF EXISTS messages_index;");
            // a hack that should not be necessary, but
            // there was at least one occurence when SQLite failed at this
            db.execSQL("DROP TABLE IF EXISTS messages_index_docsize;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_segdir;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_segments;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_stat;");
            db.execSQL(CREATE_MESSAGE_INDEX_TABLE);
            db.execSQL(CREATE_MESSAGE_INSERT_TRIGGER);
            db.execSQL(CREATE_MESSAGE_UPDATE_TRIGGER);
            db.execSQL(CREATE_MESSAGE_DELETE_TRIGGER);
            db.setTransactionSuccessful();
            db.endTransaction();
            requiresMessageIndexRebuild = true;
        }
        if (oldVersion < 50 && newVersion >= 50) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PINNED_MECHANISM
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PINNED_CHANNEL_BINDING
                            + " TEXT");
        }
        if (oldVersion < 51 && newVersion >= 51) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.FAST_MECHANISM
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.FAST_TOKEN
                            + " TEXT");
        }
        if (oldVersion < 52 && newVersion >= 52) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.OCCUPANT_ID
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.REACTIONS
                            + " TEXT");
        }
        if (oldVersion < 53 && newVersion >= 53) {
            try (final Cursor cursor =
                    db.query(
                            Account.TABLENAME,
                            new String[] {Account.UUID, Account.USERNAME},
                            null,
                            null,
                            null,
                            null,
                            null)) {
                while (cursor != null && cursor.moveToNext()) {
                    final var uuid = cursor.getString(0);
                    final var username = cursor.getString(1);
                    final Localpart localpart;
                    try {
                        localpart = Localpart.fromUnescaped(username);
                    } catch (final XmppStringprepException e) {
                        Log.d(Config.LOGTAG, "unable to parse jid");
                        continue;
                    }
                    final var contentValues = new ContentValues();
                    contentValues.putNull(Account.ROSTERVERSION);
                    contentValues.put(Account.USERNAME, localpart.toString());
                    db.update(
                            Account.TABLENAME,
                            contentValues,
                            Account.UUID + "=?",
                            new String[] {uuid});
                }
            }
        }
        if (oldVersion < 54 && newVersion >= 54) {
            db.execSQL("DROP TABLE discovery_results");
            db.execSQL(CREATE_CAPS_CACHE_TABLE);
            db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS);
            db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS2);
        }
        if (oldVersion < 55 && newVersion >= 55) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.SHARED_STORAGE
                            + " BOOLEAN NOT NULL DEFAULT 1");
        }
        if (oldVersion < 56 && newVersion >= 56) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.REPLY_TO
                            + " TEXT");
        }
        if (oldVersion < 57 && newVersion >= 57) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.RETRACT_ATTEMPT
                            + " NUMBER DEFAULT 0");
        }
        // Tatrak: provenance is historical metadata, never an OMEMO trust/session identity.
        if (oldVersion < 58 && newVersion >= 58) {
            db.execSQL("ALTER TABLE messages ADD COLUMN tatrak_source_encryption INTEGER");
            db.execSQL("ALTER TABLE messages ADD COLUMN tatrak_source_fingerprint TEXT");
        }
        if (oldVersion < 59 && newVersion >= 59) {
            // Tatrak: FTS4 external content must still exist when its index entry is deleted.
            db.execSQL("DROP TRIGGER IF EXISTS after_message_delete");
            db.execSQL(CREATE_MESSAGE_DELETE_TRIGGER);
            db.execSQL(COPY_PREEXISTING_ENTRIES);
        }
        if (oldVersion < 60 && newVersion >= 60) {
            db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.CAPTION + " TEXT"); // Tatrak
            // Tatrak: added to version 60 without a new version (no installs to upgrade, owner
            // 2026-11-15); a database already at 60 lacks it and must be recreated
            db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.TIME_RECEIVED + " INTEGER");
        }
        if (oldVersion < 61 && newVersion >= 61) {
            db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.FILE_NAME + " TEXT"); // Tatrak
            db.execSQL("ALTER TABLE messages ADD COLUMN " + Message.PARENT_UUID + " TEXT"); // Tatrak
            db.execSQL(CREATE_MESSAGE_PARENT_INDEX);
        }
        if (oldVersion < 62 && newVersion >= 62) {
            db.execSQL(ADD_UNSTYLED); // Tatrak
        }
        if (oldVersion < 63 && newVersion >= 63) {
            for (final String sql : ADD_SFS_ID) db.execSQL(sql); // Tatrak
        }
        if (oldVersion < 64 && newVersion >= 64) {
            db.execSQL(ADD_SFS_SOURCE_ID); // Tatrak
        }
        if (oldVersion < 65 && newVersion >= 65) {
            am.cyberhayq.chat.activity.ActivityStore.createTable(db);
        }
        if (oldVersion < 66 && newVersion >= 66) {
            am.cyberhayq.chat.scheduled.ScheduledStore.createTable(db); // Tatrak: scheduled messages
        }
        if (oldVersion < 67 && newVersion >= 67) {
            addMessageOrder(db);
        }
        if (oldVersion < 68 && newVersion >= 68) {
            db.execSQL("DROP INDEX IF EXISTS message_conversation_index");
            db.execSQL(CREATE_MESSAGE_HISTORY_INDEX);
        }
        if (oldVersion < 69 && newVersion >= 69) {
            am.cyberhayq.chat.microblog.BlogReaderSchema.create(db); // Tatrak: blog reader
        }
        if (oldVersion < 70 && newVersion >= 70) {
            // Tatrak: cached blog pages without this clock are never displayed again before a new read
            am.cyberhayq.chat.microblog.BlogReaderSchema.addValidationClock(db);
        }
        if (oldVersion < 71 && newVersion >= 71) {
            // Tatrak: blog read state; a follow without a baseline takes one on its next read
            am.cyberhayq.chat.microblog.BlogReaderSchema.addReadState(db);
        }
        if (oldVersion < 72 && newVersion >= 72) {
            am.cyberhayq.chat.microblog.BlogReaderSchema.addAlerts(db); // Tatrak: blog alerts
        }
        if (oldVersion < 73 && newVersion >= 73) {
            am.cyberhayq.chat.microblog.BlogReaderSchema.addPublishing(db); // Tatrak: blog publishing
        }
        if (oldVersion < 74 && newVersion >= 74) {
            am.cyberhayq.chat.microblog.BlogReaderSchema.addRich(db); // Tatrak: rich blog posts
        }
    }

    private void canonicalizeJids(SQLiteDatabase db) {
        // migrate db to new, canonicalized JID domainpart representation

        // Conversation table
        Cursor cursor = db.rawQuery("select * from " + Conversation.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newJid;
            try {
                newJid =
                        Jid.of(
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(
                                                        Conversation.CONTACTJID)))
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Conversation CONTACTJID "
                                + cursor.getString(
                                        cursor.getColumnIndexOrThrow(Conversation.CONTACTJID))
                                + ". Skipping...",
                        e);
                continue;
            }

            final String[] updateArgs = {
                newJid, cursor.getString(cursor.getColumnIndexOrThrow(Conversation.UUID)),
            };
            db.execSQL(
                    "update "
                            + Conversation.TABLENAME
                            + " set "
                            + Conversation.CONTACTJID
                            + " = ? "
                            + " where "
                            + Conversation.UUID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();

        // Contact table
        cursor = db.rawQuery("select * from " + Contact.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newJid;
            try {
                newJid =
                        Jid.of(cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID)))
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Contact JID "
                                + cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID))
                                + ":  Skipping...",
                        e);
                continue;
            }

            final String[] updateArgs = {
                newJid,
                cursor.getString(cursor.getColumnIndexOrThrow(Contact.ACCOUNT)),
                cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID)),
            };
            db.execSQL(
                    "update "
                            + Contact.TABLENAME
                            + " set "
                            + Contact.JID
                            + " = ? "
                            + " where "
                            + Contact.ACCOUNT
                            + " = ? "
                            + " AND "
                            + Contact.JID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();

        // Account table
        cursor = db.rawQuery("select * from " + Account.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newServer;
            try {
                newServer =
                        Jid.of(
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(Account.USERNAME)),
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(Account.SERVER)),
                                        null)
                                .getDomain()
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Account SERVER "
                                + cursor.getString(cursor.getColumnIndexOrThrow(Account.SERVER))
                                + ". Skipping...",
                        e);
                continue;
            }

            String[] updateArgs = {
                newServer, cursor.getString(cursor.getColumnIndexOrThrow(Account.UUID)),
            };
            db.execSQL(
                    "update "
                            + Account.TABLENAME
                            + " set "
                            + Account.SERVER
                            + " = ? "
                            + " where "
                            + Account.UUID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();
    }

    public void createConversation(Conversation conversation) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.insert(Conversation.TABLENAME, null, conversation.getContentValues());
    }

    public void createMessage(Message message) {
        stampTimeReceived(message, System.currentTimeMillis()); // Tatrak
        if (message.getConversation() instanceof Conversation chat && message.getParentUuid() == null) {
            chat.assignMessageOrder(message, false);
        }
        SQLiteDatabase db = this.getWritableDatabase();
        // Tatrak: a message and its further files (XEP-0447) are stored together or not at all
        db.beginTransaction();
        try {
            forgetLateQuote(message); // inside: its message may be deleted at this moment
            boolean stored = db.insert(Message.TABLENAME, null, message.getContentValues()) != -1;
            for (final var child : message.getChildren()) {
                stored &= db.insert(Message.TABLENAME, null, child.getContentValues()) != -1;
            }
            if (stored) db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Tatrak: stores an erased message (a retraction placeholder or a hidden row) and removes its
     * further files' rows in one transaction; their files are the caller's to delete.
     */
    public void eraseMessage(final Message message) {
        final var db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            updateMessage(message, true);
            db.delete(Message.TABLENAME, Message.PARENT_UUID + "=?", new String[] {message.getUuid()});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Tatrak: every message from someone else is first stored through createMessage (MessageParser
     * for live, carbon and MAM messages, Jingle files and calls). Our own messages, also those sent
     * from another device of ours, keep null: a carbon or MAM copy of one has the status of a
     * message sent here (STATUS_SEND), so only the parser could tell them apart. A message to our
     * own address from another device of ours is STATUS_RECEIVED, so the chat with ourselves is
     * excluded.
     */
    @androidx.annotation.VisibleForTesting
    static void stampTimeReceived(final Message message, final long now) {
        final var conversation = message.getConversation();
        final var account = conversation.getAccount();
        final boolean self = conversation.getMode() == eu.siacs.conversations.entities.Conversational.MODE_SINGLE
                && account != null && account.getJid().asBareJid().equals(conversation.getAddress().asBareJid());
        if (message.getStatus() == Message.STATUS_RECEIVED && message.getTimeReceived() == null && !self) {
            message.setTimeReceived(now);
        }
    }

    public void createAccount(Account account) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.insert(Account.TABLENAME, null, account.getContentValues());
    }

    public void saveResolverResult(String domain, Resolver.Result result) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues contentValues = result.toContentValues();
        contentValues.put(Resolver.Result.DOMAIN, domain);
        db.insert(RESOLVER_RESULTS_TABLENAME, null, contentValues);
    }

    public synchronized Resolver.Result findResolverResult(String domain) {
        SQLiteDatabase db = this.getReadableDatabase();
        String where = Resolver.Result.DOMAIN + "=?";
        String[] whereArgs = {domain};
        final Cursor cursor =
                db.query(RESOLVER_RESULTS_TABLENAME, null, where, whereArgs, null, null, null);
        Resolver.Result result = null;
        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    result = Resolver.Result.fromCursor(cursor);
                }
            } catch (Exception e) {
                Log.d(
                        Config.LOGTAG,
                        "unable to find cached resolver result in database " + e.getMessage());
                return null;
            } finally {
                cursor.close();
            }
        }
        return result;
    }

    public void insertPresenceTemplate(PresenceTemplate template) {
        SQLiteDatabase db = this.getWritableDatabase();
        String whereToDelete = PresenceTemplate.MESSAGE + "=?";
        String[] whereToDeleteArgs = {template.getStatusMessage()};
        db.delete(PresenceTemplate.TABELNAME, whereToDelete, whereToDeleteArgs);
        db.delete(
                PresenceTemplate.TABELNAME,
                PresenceTemplate.UUID
                        + " not in (select "
                        + PresenceTemplate.UUID
                        + " from "
                        + PresenceTemplate.TABELNAME
                        + " order by "
                        + PresenceTemplate.LAST_USED
                        + " desc limit 9)",
                null);
        db.insert(PresenceTemplate.TABELNAME, null, template.getContentValues());
    }

    public List<PresenceTemplate> getPresenceTemplates() {
        ArrayList<PresenceTemplate> templates = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor =
                db.query(
                        PresenceTemplate.TABELNAME,
                        null,
                        null,
                        null,
                        null,
                        null,
                        PresenceTemplate.LAST_USED + " desc");
        while (cursor.moveToNext()) {
            templates.add(PresenceTemplate.fromCursor(cursor));
        }
        cursor.close();
        return templates;
    }

    public CopyOnWriteArrayList<Conversation> getConversations(int status) {
        // Tatrak: collect rows locally to avoid copying the list on every append.
        final ArrayList<Conversation> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        String[] selectionArgs = {Integer.toString(status)};
        Cursor cursor =
                db.rawQuery(
                        "select * from "
                                + Conversation.TABLENAME
                                + " where "
                                + Conversation.STATUS
                                + " = ? and "
                                + Conversation.CONTACTJID
                                + " is not null order by "
                                + Conversation.CREATED
                                + " desc",
                        selectionArgs);
        while (cursor.moveToNext()) {
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                continue;
            }
            list.add(conversation);
        }
        cursor.close();
        return new CopyOnWriteArrayList<>(list);
    }

    public ArrayList<Message> getMessages(Conversation conversations, int limit) {
        return getMessages(conversations, limit, -1);
    }

    public ArrayList<Message> getMessages(Conversation conversation, int limit, long timestamp) {
        ArrayList<Message> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        // Tatrak: a page can split one millisecond, even if its oldest row is later deleted.
        final var loaded = new HashSet<String>();
        String where = Message.CONVERSATION + "=?" + TOP_LEVEL;
        String[] args = {conversation.getUuid()};
        if (timestamp != -1) {
            final var current = new ArrayList<Message>();
            conversation.populateWithMessages(current);
            for (final var message : current) {
                if (message.getTimeSent() == timestamp) loaded.add(message.getUuid());
            }
            where += " AND " + Message.TIME_SENT + "<=?";
            args = new String[] {conversation.getUuid(), Long.toString(timestamp)};
        }
        Cursor cursor =
                db.query(
                        // Tatrak: after ANALYZE the parent index can force a full history sort.
                        Message.TABLENAME + " INDEXED BY message_conversation_index",
                        null,
                        where,
                        args,
                        null,
                        null,
                        // We reverse the cursor below. Group zero keeps the old rowid order.
                        Message.TIME_SENT + " DESC, CAST(" + Message.ORDER_GROUP + " AS INTEGER) DESC, "
                                + Message.PAGE_OFFSET + " DESC, rowid ASC",
                        String.valueOf(limit + loaded.size()));
        CursorUtils.upgradeCursorWindowSize(cursor);
        final int uuid = cursor.getColumnIndexOrThrow(Message.UUID);
        while (list.size() < limit && cursor.moveToNext()) {
            if (!loaded.isEmpty() && loaded.contains(cursor.getString(uuid))) continue;
            try {
                list.add(0, Message.fromCursor(context, cursor, conversation));
            } catch (final Exception e) {
                Log.e(Config.LOGTAG, "unable to restore message", e);
            }
        }
        cursor.close();
        loadChildren(list);
        return list;
    }

    /** Tatrak: reads the further files (XEP-0447) of these messages, in one query. */
    public void loadChildren(final List<Message> messages) {
        if (messages.isEmpty()) return;
        final var args = new String[messages.size()];
        for (int i = 0; i < args.length; ++i) args[i] = messages.get(i).getUuid();
        try (final Cursor cursor = getReadableDatabase().rawQuery(childrenSql(args.length), args)) {
            attachChildren(context, cursor, messages);
        }
    }

    static String childrenSql(final int count) {
        return "select * from messages where "
                + Message.PARENT_UUID
                + " in ("
                + String.join(",", Collections.nCopies(count, "?"))
                + ") order by rowid";
    }

    static void attachChildren(final Context context, final Cursor cursor, final List<Message> messages) {
        final var byParent = new HashMap<String, List<Message>>();
        final var parents = new HashMap<String, Message>();
        for (final var message : messages) parents.put(message.getUuid(), message);
        while (cursor.moveToNext()) {
            final var parent = parents.get(cursor.getString(cursor.getColumnIndexOrThrow(Message.PARENT_UUID)));
            if (parent == null) continue;
            byParent.computeIfAbsent(parent.getUuid(), k -> new ArrayList<>())
                    .add(Message.fromCursor(context, cursor, (Conversation) parent.getConversation()));
        }
        for (final var entry : byParent.entrySet()) {
            final var parent = parents.get(entry.getKey());
            final var children = entry.getValue();
            if (parent.getEncryption() == Message.ENCRYPTION_AXOLOTL) {
                // Tatrak: keep child retraction ids in storage, and sort remote parts by server
                // time. Stable sort preserves rowid (arrival or pick order) when times tie.
                children.removeIf(child -> child.getType() == Message.TYPE_RETRACTED
                        || child.getType() == Message.TYPE_HIDDEN);
                children.sort(java.util.Comparator.comparingLong(Message::getTimeSent));
            }
            parent.setChildren(children);
        }
    }

    public Cursor getMessageSearchCursor(final List<String> term, final String uuid) {
        return getMessageSearchCursor(term, uuid, null);
    }

    // Tatrak: limit global searches within the selected account.
    public Cursor getMessageSearchCursor(
            final List<String> term, final String uuid, final String accountUuid) {
        final var query = messageSearchQuery(term, uuid, accountUuid);
        Log.d(Config.LOGTAG, "search term: " + query.second[0]);
        return this.getReadableDatabase().rawQuery(query.first, query.second);
    }

    // Tatrak: exercise the same SQL on Robolectric's platform SQLite.
    static Pair<String, String[]> messageSearchQuery(
            final List<String> term, final String uuid, final String accountUuid) {
        final StringBuilder SQL = new StringBuilder();
        final String[] selectionArgs;
        SQL.append(
                "SELECT "
                        + Message.TABLENAME
                        + ".*,"
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.CONTACTJID
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.ACCOUNT
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.MODE
                        // Tatrak: CROSS JOIN fixes the order to the FTS index first; SQLCipher's
                        // SQLite 3.54 otherwise starts from message_type_index and runs the MATCH
                        // once per message (minutes on 150k messages)
                        + " FROM messages_index CROSS JOIN "
                        + Message.TABLENAME
                        + " ON messages.rowid=messages_index.rowid JOIN "
                        + Conversation.TABLENAME
                        + " ON "
                        + Message.TABLENAME
                        + "."
                        + Message.CONVERSATION
                        + "="
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.UUID
                        + " WHERE "
                        + Message.ENCRYPTION
                        + " NOT IN("
                        + Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE
                        + ","
                        + Message.ENCRYPTION_PGP
                        + ","
                        + Message.ENCRYPTION_DECRYPTION_FAILED
                        + ","
                        + Message.ENCRYPTION_AXOLOTL_FAILED
                        + ") AND "
                        + Message.TYPE
                        + " IN("
                        + Message.TYPE_TEXT
                        + ","
                        + Message.TYPE_PRIVATE
                        + ")"
                        + TOP_LEVEL
                        + " AND messages_index.body MATCH ?");
        if (uuid != null) {
            selectionArgs = new String[] {FtsUtils.toMatchString(term), uuid};
            SQL.append(" AND " + Conversation.TABLENAME + '.' + Conversation.UUID + "=?");
        } else if (accountUuid != null) {
            selectionArgs = new String[] {FtsUtils.toMatchString(term), accountUuid};
            SQL.append(" AND " + Conversation.TABLENAME + '.' + Conversation.ACCOUNT + "=?");
        } else {
            selectionArgs = new String[] {FtsUtils.toMatchString(term)};
        }
        SQL.append(" ORDER BY " + Message.TIME_SENT + " DESC limit " + Config.MAX_SEARCH_RESULTS);
        return Pair.create(SQL.toString(), selectionArgs);
    }

    public List<String> markFileAsDeleted(final File file) {
        final var uuids = getMessagesWithFile(file);
        markFileAsDeleted(uuids);
        return uuids;
    }

    public List<String> getMessagesWithFile(final File file) {
        final var db = this.getReadableDatabase();
        final var selection = Message.RELATIVE_FILE_PATH + "=? and type in (1,2,5)";
        final var selectionArgs = new String[] {file.getAbsolutePath()};
        final var builder = new ImmutableList.Builder<String>();
        try (final var cursor =
                db.query(
                        Message.TABLENAME,
                        new String[] {Message.UUID},
                        selection,
                        selectionArgs,
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                builder.add(cursor.getString(0));
            }
        }
        return builder.build();
    }

    public ListenableFuture<List<String>> getMessagesWithFileFuture(final File file) {
        return Futures.submit(
                () -> getMessagesWithFile(file), XmppConnectionService.DATABASE_READER);
    }

    private void markFileAsDeleted(final List<String> uuids) {
        SQLiteDatabase db = this.getReadableDatabase();
        final ContentValues contentValues = new ContentValues();
        final String where = Message.UUID + "=?";
        contentValues.put(Message.DELETED, 1);
        db.beginTransaction();
        for (final String uuid : uuids) {
            db.update(Message.TABLENAME, contentValues, where, new String[] {uuid});
        }
        db.setTransactionSuccessful();
        db.endTransaction();
    }

    public void markFilesAsChanged(final List<FilePathInfo> files) {
        SQLiteDatabase db = this.getReadableDatabase();
        final String where = Message.UUID + "=?";
        db.beginTransaction();
        for (final var info : files) {
            final ContentValues contentValues = new ContentValues();
            contentValues.put(Message.DELETED, info.deleted ? 1 : 0);
            db.update(Message.TABLENAME, contentValues, where, new String[] {info.uuid.toString()});
        }
        db.setTransactionSuccessful();
        db.endTransaction();
    }

    public List<FilePathInfo> getFilePathInfo() {
        final var selection = "type in (1,2,5) and relativeFilePath is not null";
        return getFilePathInfoInternal(selection, null);
    }

    private List<FilePathInfo> getFilePathInfoInternal(
            final String selection, final String[] selectionArgs) {
        final var builder = new ImmutableList.Builder<FilePathInfo>();
        final var db = this.getReadableDatabase();
        try (final Cursor cursor =
                db.query(
                        Message.TABLENAME,
                        new String[] {Message.UUID, Message.RELATIVE_FILE_PATH, Message.DELETED},
                        selection,
                        selectionArgs,
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                builder.add(
                        new FilePathInfo(
                                cursor.getString(0), cursor.getString(1), cursor.getInt(2) > 0));
            }
        } catch (final Throwable throwable) {
            Log.e(Config.LOGTAG, "could not get file infos from database", throwable);
        }
        return builder.build();
    }

    // Tatrak: the files of an album share a timeSent, rowid keeps them in the order they were added
    static final String RELATIVE_FILE_PATHS_SQL =
            "select uuid,relativeFilePath from messages where type in (1,2,5) and deleted=0 and"
                + " relativeFilePath is not null and conversationUuid=(select uuid from"
                + " conversations where accountUuid=? and (contactJid=? or contactJid like ?))"
                + " GROUP BY relativeFilePath ORDER BY timeSent desc, rowid desc";

    public List<FilePath> getRelativeFilePaths(
            final String account, final Jid jid, final int limit) {
        final var db = this.getReadableDatabase();
        final String[] args = {account, jid.toString(), jid + "/%"};
        final var builder = new ImmutableList.Builder<FilePath>();
        try (final var cursor = db.rawQuery(
                        RELATIVE_FILE_PATHS_SQL + (limit > 0 ? " limit " + limit : ""), args)) {
            while (cursor.moveToNext()) {
                builder.add(new FilePath(cursor.getString(0), cursor.getString(1)));
            }
        }
        return builder.build();
    }

    /** Tatrak: the name the sender announced for a stored file, as it came; null when none is known. */
    public String getAnnouncedFileName(final File file) {
        try (final var cursor =
                getReadableDatabase()
                        .rawQuery(ANNOUNCED_FILE_NAME_SQL, new String[] {file.getAbsolutePath()})) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    static final String ANNOUNCED_FILE_NAME_SQL =
            "select " + Message.FILE_NAME + " from messages where relativeFilePath=? and "
                    + Message.FILE_NAME + " is not null limit 1";

    public Set<String> getExistingUrlsForPath(
            final String account, final String path, final int encryption) {
        final var builder = new ImmutableList.Builder<Message.FileParams>();
        SQLiteDatabase db = this.getReadableDatabase();
        final String sql =
                "select body from messages join conversations on"
                    + " messages.conversationUuid=conversations.uuid where relativeFilePath=? and"
                    + " conversations.accountUuid=? and messages.status<>0 and"
                    + " messages.encryption=? ORDER BY messages.timeSent desc LIMIT 3";
        final String[] args = {path, account, String.valueOf(encryption)};
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                builder.add(Message.FileParams.of(cursor.getString(0)));
            }
        }
        final var parameters = builder.build();
        return ImmutableSet.copyOf(
                Collections2.transform(
                        Collections2.filter(parameters, p -> Objects.requireNonNull(p).url != null),
                        p -> Objects.requireNonNull(p).url));
    }

    public Message getMessageWithServerMsgId(
            final Conversation conversation, final String messageId) {
        final var db = this.getReadableDatabase();
        final var sql = "select * from messages where conversationUuid=? and serverMsgId=? LIMIT 1";
        final String[] args = {conversation.getUuid(), messageId};
        final Message message;
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                message = Message.fromCursor(context, cursor, conversation);
            } else {
                message = null;
            }
        }
        return message;
    }

    /**
     * Tatrak: the replies of a chat that name one of the ids (a JSON array, given twice), now or in
     * an earlier version.
     */
    static final String REPLIES =
            "select * from messages where conversationUuid=? and (case when json_valid("
                    + Message.REPLY_TO
                    + ") then json_extract("
                    + Message.REPLY_TO
                    + ", '$.id') in (select value from json_each(?)) else 0 end or case when json_valid("
                    + Message.EDITED
                    + ") then exists (select 1 from json_each(messages."
                    + Message.EDITED
                    + ") where json_extract(value, '$.tatrak_reply_to.id') in"
                    + " (select value from json_each(?))) else 0 end)";

    static ContentValues quoteValues(final Message message) {
        final var values = message.getContentValues();
        values.keySet().retainAll(Set.of(Message.BODY, Message.ENCRYPTION, Message.REPLY_TO, Message.EDITED));
        return values;
    }

    /**
     * Tatrak: removes the quote of the deleted message known by these ids from the stored replies
     * to it. Reads the whole chat: not for the main thread.
     */
    public void forgetQuotes(final Conversation conversation, final Set<String> ids) {
        final var db = this.getWritableDatabase();
        final String json = Services.GSON.toJson(ids);
        final String[] args = {conversation.getUuid(), json, json};
        db.beginTransaction();
        try {
            final var replies = new ArrayList<Message>();
            try (final Cursor cursor = db.rawQuery(REPLIES, args)) {
                while (cursor.moveToNext()) {
                    final var reply = Message.fromCursor(context, cursor, conversation);
                    if (reply.forgetQuote(ids)) replies.add(reply);
                }
            }
            for (final var reply : replies) updateQuote(reply);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Tatrak: stores what {@link Message#forgetQuote} changed. */
    public void updateQuote(final Message reply) {
        getWritableDatabase().update(Message.TABLENAME, quoteValues(reply), Message.UUID + "=?",
                new String[] {reply.getUuid()});
    }

    /**
     * Tatrak: {@link #forgetQuotes} for every erased row: what was deleted before quotes were
     * removed, or just before the app died.
     */
    public void forgetErasedQuotes() {
        final var chats = new ArrayList<String>();
        final String erased = Message.TYPE + " in (" + Message.TYPE_RETRACTED + "," + Message.TYPE_HIDDEN + ")";
        try (final Cursor cursor = getReadableDatabase()
                .rawQuery("select distinct conversationUuid from messages where " + erased, null)) {
            while (cursor.moveToNext()) chats.add(cursor.getString(0));
        }
        for (final String chat : chats) {
            final var conversation = findConversation(chat);
            if (conversation == null) continue;
            final var ids = new HashSet<String>();
            try (final Cursor cursor = getReadableDatabase().rawQuery(
                    "select * from messages where conversationUuid=? and " + erased, new String[] {chat})) {
                while (cursor.moveToNext()) {
                    ids.addAll(Message.fromCursor(context, cursor, conversation).getReplyIds());
                }
            }
            if (!ids.isEmpty()) forgetQuotes(conversation, ids);
        }
    }

    /** Tatrak: finds the erased row (retracted or deleted for me) that a reply names. */
    static String erasedParentSql(final Message reply) {
        return "select 1 from messages where conversationUuid=? and type in ("
                + Message.TYPE_RETRACTED + "," + Message.TYPE_HIDDEN + ") and "
                + (namesStanzaId(reply) ? "(serverMsgId=?" : "(uuid=? or remoteMsgId=?")
                + " or " + namesEdit(namesStanzaId(reply))
                + ") limit 1";
    }

    static String[] erasedParentArgs(final Message reply) {
        final String chat = reply.getConversation().getUuid();
        final String id = reply.getReplyTo().id;
        return namesStanzaId(reply) ? new String[] {chat, id, id} : new String[] {chat, id, id, id};
    }

    private static boolean namesStanzaId(final Message reply) {
        return reply.getConversation().getMode() == Conversational.MODE_MULTI
                && !reply.isPrivateMessage();
    }

    // Tatrak: a reply that arrives (or is corrected) after its message was deleted brings the quote again
    private void forgetLateQuote(final Message message) {
        if (message.getReplyTo() == null) return;
        try (final Cursor cursor = getReadableDatabase()
                .rawQuery(erasedParentSql(message), erasedParentArgs(message))) {
            if (cursor.moveToFirst()) message.forgetQuote(Set.of(message.getReplyTo().id));
        }
    }

    /** Tatrak: rows of a chat whose stored corrections (JSON) carry the id in that field. */
    static String editIdSql(final boolean byServerId) {
        return "select * from messages where conversationUuid=? and " + namesEdit(byServerId);
    }

    private static String namesEdit(final boolean byServerId) {
        // CASE: json_each fails the whole query on a row whose edits are not valid JSON
        return "case when json_valid("
                + Message.EDITED
                + ") then exists (select 1 from json_each(messages."
                + Message.EDITED
                + ") where json_extract(value, '$."
                + (byServerId ? "server_msg_id" : "id")
                + "') = ?) else 0 end";
    }

    /** Tatrak: the message one of whose XEP-0308 corrections has this id (XEP-0424 0.6.0). */
    public Message getMessageWithEditId(
            final Conversation conversation,
            final String id,
            final boolean byServerId,
            final java.util.function.Predicate<Message> eligible) {
        final String[] args = {conversation.getUuid(), id};
        try (final Cursor cursor = getReadableDatabase().rawQuery(editIdSql(byServerId), args)) {
            return withEditId(context, cursor, conversation, id, byServerId, eligible);
        }
    }

    /** The first row that really carries the correction id and passes {@code eligible}. */
    static Message withEditId(
            final Context context,
            final Cursor cursor,
            final Conversation conversation,
            final String id,
            final boolean byServerId,
            final java.util.function.Predicate<Message> eligible) {
        while (cursor.moveToNext()) {
            final var message = Message.fromCursor(context, cursor, conversation);
            if (message.hasEditId(id, byServerId) && eligible.test(message)) {
                return message;
            }
        }
        return null;
    }

    public Message getMessageWithUuidOrRemoteId(
            final Conversation conversation, final String messageId) {
        final var db = this.getReadableDatabase();
        final var sql =
                "select * from messages where conversationUuid=? and (uuid=? OR remoteMsgId=?)"
                        + TOP_LEVEL // Tatrak: a protocol id never names a further file
                        + " LIMIT 1";
        final String[] args = {conversation.getUuid(), messageId, messageId};
        final Message message;
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                message = Message.fromCursor(context, cursor, conversation);
            } else {
                message = null;
            }
        }
        return message;
    }

    // Tatrak: the same sender-side id can occur in each direction of a 1:1 conversation.
    public Message getOmemoAlbumMessage(
            final Conversation conversation, final String id,
            final boolean received, final boolean child) {
        final var sql = "SELECT * FROM messages WHERE conversationUuid=? AND encryption="
                + Message.ENCRYPTION_AXOLOTL
                + " AND " + albumDirectionSql(received)
                + (child ? " AND " + Message.PARENT_UUID + " IS NOT NULL" : TOP_LEVEL)
                + (received ? " AND remoteMsgId=?" : " AND (remoteMsgId=? OR uuid=?)")
                + " LIMIT 1";
        final String[] args = received
                ? new String[] {conversation.getUuid(), id}
                : new String[] {conversation.getUuid(), id, id};
        try (final Cursor cursor = getReadableDatabase().rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                final var message = Message.fromCursor(context, cursor, conversation);
                if (!child) loadChildren(List.of(message));
                return message;
            }
        }
        return null;
    }

    // Tatrak: re-link parts that were stored as ordinary files before their first file arrived.
    public List<Message> getWaitingOmemoAlbumParts(
            final Conversation conversation, final Message parent, final long windowMillis) {
        final var sql = "SELECT * FROM messages WHERE conversationUuid=? AND encryption="
                + Message.ENCRYPTION_AXOLOTL
                + " AND " + albumDirectionSql(parent.getStatus() == Message.STATUS_RECEIVED)
                + TOP_LEVEL + " AND " + Message.SFS_ID + " IS NULL"
                + " AND " + Message.SFS_SOURCE_ID + "=?"
                + " AND timeSent BETWEEN ? - ? AND ? + ? ORDER BY rowid";
        final var time = Long.toString(parent.getTimeSent());
        final var window = Long.toString(windowMillis);
        final String[] args = {conversation.getUuid(), parent.getMessageId(), time, window, time, window};
        final var parts = new ArrayList<Message>();
        try (final Cursor cursor = getReadableDatabase().rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                parts.add(Message.fromCursor(context, cursor, conversation));
            }
        }
        return parts;
    }

    private static String albumDirectionSql(final boolean received) {
        return "status" + (received ? "=" : "!=") + Message.STATUS_RECEIVED;
    }

    // Tatrak: one statement, so a crash cannot leave the parts pointing at a retracted file.
    public void promoteOmemoAlbumPart(final Message parent, final Message head) {
        // promoteNext appends the new head, even if it previously belonged to an archive page.
        final long group = ((Conversation) parent.getConversation()).assignMessageOrder(head, true);
        getWritableDatabase().execSQL("UPDATE " + Message.TABLENAME + " SET " + Message.PARENT_UUID
                + "=CASE WHEN uuid=?1 THEN NULL ELSE ?1 END, "
                + Message.ORDER_GROUP + "=CASE WHEN uuid=?1 THEN ?2 ELSE " + Message.ORDER_GROUP + " END, "
                + Message.PAGE_OFFSET + "=CASE WHEN uuid=?1 THEN 0 ELSE " + Message.PAGE_OFFSET + " END "
                + "WHERE " + Message.PARENT_UUID + "=?3",
                new Object[] {head.getUuid(), group, parent.getUuid()});
    }

    public boolean linkOmemoAlbumPart(final Message part, final Message parent) {
        final var values = new ContentValues();
        values.put(Message.PARENT_UUID, parent.getUuid());
        final var updated = getWritableDatabase().update(Message.TABLENAME, values,
                "uuid=?" + TOP_LEVEL, new String[] {part.getUuid()});
        if (updated != 1) return false;
        part.setParentUuid(parent.getUuid());
        return true;
    }

    // Tatrak: a delayed source may name an announce outside the loaded message page.
    static String albumAnnounceSql(final boolean groupChat) {
        return "select * from messages where conversationUuid=? and " + Message.SFS_ID
                + " IS NOT NULL" + TOP_LEVEL
                + (groupChat ? " AND serverMsgId=?" : " AND (uuid=? OR remoteMsgId=?)");
    }

    public Message getAlbumAnnounce(
            final Conversation conversation,
            final String id,
            final boolean groupChat,
            final java.util.function.Predicate<Message> sameSender) {
        final String[] args = groupChat
                ? new String[] {conversation.getUuid(), id}
                : new String[] {conversation.getUuid(), id, id};
        try (final Cursor cursor = getReadableDatabase().rawQuery(albumAnnounceSql(groupChat), args)) {
            while (cursor.moveToNext()) {
                final var message = Message.fromCursor(context, cursor, conversation);
                if (sameSender.test(message)) {
                    loadChildren(List.of(message));
                    return message;
                }
            }
        }
        return null;
    }

    // Tatrak: look up the sent parent by the actual acknowledgement id of any of its files.
    static String sentAlbumSql() {
        return "select p.* from messages f join messages p"
                + " on p.uuid=coalesce(f." + Message.PARENT_UUID + ", f.uuid)"
                + " where p.conversationUuid=? and f.conversationUuid=p.conversationUuid"
                + " and p.status!=" + Message.STATUS_RECEIVED
                + " and p." + Message.PARENT_UUID + " IS NULL"
                + " and (case when p.encryption=" + Message.ENCRYPTION_AXOLOTL
                + " and (p." + Message.SFS_ID + " IS NOT NULL OR f." + Message.PARENT_UUID + " IS NOT NULL)"
                + " then coalesce(f.remoteMsgId, f.uuid)"
                + " when p." + Message.SFS_ID + " IS NOT NULL"
                + " then coalesce(f." + Message.SFS_SOURCE_ID + ", f." + Message.SFS_ID + ") end)=? LIMIT 1";
    }

    public Message getSentAlbum(final Conversation conversation, final String id) {
        final String[] args = {conversation.getUuid(), id};
        try (final Cursor cursor = getReadableDatabase().rawQuery(sentAlbumSql(), args)) {
            if (cursor.moveToFirst()) {
                final var message = Message.fromCursor(context, cursor, conversation);
                loadChildren(List.of(message));
                return message;
            }
        }
        return null;
    }

    // Tatrak: public for the media viewer (exact uuid, further files included)
    public Message getMessageWithUuid(final Conversation conversation, final String uuid) {
        final var db = this.getReadableDatabase();
        final var sql = "select * from messages where conversationUuid=? and uuid=? LIMIT 1";
        final String[] args = {conversation.getUuid(), uuid};
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                return Message.fromCursor(context, cursor, conversation);
            }
        }
        throw new IllegalStateException("No message found with uuid");
    }

    // Tatrak: whether a message row exists; getMessageWithUuid throws when it does not (scheduled messages)
    public boolean hasMessageWithUuid(final String uuid) {
        try (final Cursor cursor =
                getReadableDatabase()
                        .rawQuery("SELECT 1 FROM messages WHERE uuid=? LIMIT 1", new String[] {uuid})) {
            return cursor.moveToFirst();
        }
    }

    public ListenableFuture<Message> getMessageWithUuidFuture(
            final Conversation conversation, final String uuid) {
        return Futures.submit(
                () -> getMessageWithUuid(conversation, uuid),
                XmppConnectionService.DATABASE_READER);
    }

    public Message getIndividualMessage(final String uuid) {
        final var db = this.getReadableDatabase();
        final String sql = "select * from messages where uuid=? LIMIT 1";
        final String[] args = {uuid};
        final Cursor cursor = db.rawQuery(sql, args);
        final Message message;
        if (cursor.moveToFirst()) {
            message = IndividualMessage.fromCursor(context, cursor, null);
        } else {
            message = null;
        }
        cursor.close();
        return message;
    }

    public void insertCapsCache(
            EntityCapabilities.EntityCapsHash caps,
            EntityCapabilities2.EntityCaps2Hash caps2,
            InfoQuery infoQuery) {
        try {
            final var contentValues = new ContentValues();
            contentValues.put("caps", caps.encoded());
            contentValues.put("caps2", caps2.encoded());
            contentValues.put("disco_info", StreamElementWriter.asString(infoQuery));
            getWritableDatabase()
                    .insertWithOnConflict(
                            "caps_cache", null, contentValues, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (final IOException e) {
            Log.w(Config.LOGTAG, "could not write caps to cache", e);
        }
    }

    public InfoQuery getInfoQuery(final EntityCapabilities.Hash hash) {
        final String selection;
        final String[] args;
        if (hash instanceof EntityCapabilities.EntityCapsHash) {
            selection = "caps=?";
            args = new String[] {hash.encoded()};
        } else if (hash instanceof EntityCapabilities2.EntityCaps2Hash) {
            selection = "caps2=?";
            args = new String[] {hash.encoded()};
        } else {
            return null;
        }
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                "caps_cache",
                                new String[] {"disco_info"},
                                selection,
                                args,
                                null,
                                null,
                                null)) {
            if (cursor.moveToFirst()) {
                final var cached = cursor.getString(0);
                try {
                    return XmlElementReader.read(cached, InfoQuery.class);
                } catch (final IOException e) {
                    Log.e(Config.LOGTAG, "could not restore info query from cache", e);
                    return null;
                }
            } else {
                return null;
            }
        }
    }

    public static class FilePath {
        public final UUID uuid;
        public final String path;

        private FilePath(String uuid, String path) {
            this.uuid = UUID.fromString(uuid);
            this.path = path;
        }
    }

    public static class FilePathInfo extends FilePath {
        public boolean deleted;

        private FilePathInfo(String uuid, String path, boolean deleted) {
            super(uuid, path);
            this.deleted = deleted;
        }

        public boolean setDeleted(boolean deleted) {
            final boolean changed = deleted != this.deleted;
            this.deleted = deleted;
            return changed;
        }
    }

    public Conversation findConversation(final String uuid) {
        final var db = this.getReadableDatabase();
        final String[] selectionArgs = {uuid};
        try (final Cursor cursor =
                db.query(
                        Conversation.TABLENAME,
                        null,
                        Conversation.UUID + "=?",
                        selectionArgs,
                        null,
                        null,
                        null)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                return null;
            }
            return conversation;
        }
    }

    public Conversation findConversation(final Account account, final Jid contactJid) {
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] selectionArgs = {
            account.getUuid(),
            contactJid.asBareJid().toString() + "/%",
            contactJid.asBareJid().toString()
        };
        try (final Cursor cursor =
                db.query(
                        Conversation.TABLENAME,
                        null,
                        Conversation.ACCOUNT
                                + "=? AND ("
                                + Conversation.CONTACTJID
                                + " like ? OR "
                                + Conversation.CONTACTJID
                                + "=?)",
                        selectionArgs,
                        null,
                        null,
                        null)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                return null;
            }
            conversation.setAccount(account);
            return conversation;
        }
    }

    public String findConversationUuid(final Jid account, final Jid jid) {
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] selectionArgs = {
            account.getLocal(),
            account.getDomain().toString(),
            jid.asBareJid().toString() + "/%",
            jid.asBareJid().toString()
        };
        try (final Cursor cursor =
                db.rawQuery(
                        "SELECT conversations.uuid FROM conversations JOIN accounts ON"
                            + " conversations.accountUuid=accounts.uuid WHERE accounts.username=?"
                            + " AND accounts.server=? AND (contactJid=? OR contactJid LIKE ?)",
                        selectionArgs)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            return cursor.getString(0);
        }
    }

    public void updateConversation(final Conversation conversation) {
        final SQLiteDatabase db = this.getWritableDatabase();
        final String[] args = {conversation.getUuid()};
        db.update(
                Conversation.TABLENAME,
                conversation.getContentValues(),
                Conversation.UUID + "=?",
                args);
    }

    public List<Account> getAccounts() {
        SQLiteDatabase db = this.getReadableDatabase();
        return getAccounts(db);
    }

    public Collection<Jid> getAccountAddresses() {
        return AccountWithOptions.getAddresses(getAccountWithOptions());
    }

    public Set<AccountWithOptions> getAccountWithOptions() {
        final SQLiteDatabase db = this.getReadableDatabase();
        final var addresses = new ImmutableSet.Builder<AccountWithOptions>();
        final String[] columns = new String[] {Account.USERNAME, Account.SERVER, Account.OPTIONS};
        try (final Cursor cursor =
                db.query(Account.TABLENAME, columns, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                final var address = Jid.of(cursor.getString(0), cursor.getString(1), null);
                addresses.add(new AccountWithOptions(address, cursor.getInt(2)));
            }
        } catch (final Exception e) {
            return Collections.emptySet();
        }
        return addresses.build();
    }

    private List<Account> getAccounts(final SQLiteDatabase db) {
        final List<Account> list = new ArrayList<>();
        try (final Cursor cursor =
                db.query(Account.TABLENAME, null, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                list.add(Account.fromCursor(cursor));
            }
        }
        return list;
    }

    public boolean updateAccount(final Account account) {
        final var db = this.getWritableDatabase();
        final String[] args = {account.getUuid()};
        final int rows =
                db.update(Account.TABLENAME, account.getContentValues(), Account.UUID + "=?", args);
        return rows == 1;
    }

    public boolean deleteAccount(final Account account) {
        final var db = this.getWritableDatabase();
        final String[] args = {account.getUuid()};
        final int rows = db.delete(Account.TABLENAME, Account.UUID + "=?", args);
        return rows == 1;
    }

    // Tatrak: an edit or a stale copy must never replace the original insertion order.
    private static ContentValues updateValues(Message message) {
        final var values = message.getContentValues();
        values.remove(Message.ORDER_GROUP);
        values.remove(Message.PAGE_OFFSET);
        return values;
    }

    public boolean updateMessage(final Message message, final boolean includeBody) {
        final var db = this.getWritableDatabase();
        final String[] args = {message.getUuid()};
        final var contentValues = updateValues(message);
        contentValues.remove(Message.UUID);
        // Tatrak: a download may still hold a copy of a part from before it was re-linked.
        // Only the insert or linkOmemoAlbumPart writes the album membership.
        if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL) {
            contentValues.remove(Message.PARENT_UUID);
        }
        if (!includeBody) {
            contentValues.remove(Message.BODY);
        }
        final int rows = db.update(Message.TABLENAME, contentValues, Message.UUID + "=?", args);
        return rows == 1;
    }

    public boolean updateMessage(final Message message, final String uuid) {
        final var db = this.getWritableDatabase();
        final String[] args = {uuid};
        // Tatrak: the check and the write together, as in createMessage
        db.beginTransaction();
        try {
            forgetLateQuote(message);
            final int rows =
                    db.update(Message.TABLENAME, updateValues(message), Message.UUID + "=?", args);
            db.setTransactionSuccessful();
            return rows == 1;
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteMessage(String uuid) {
        final var db = this.getWritableDatabase();
        final String[] args = {uuid, uuid};
        // Tatrak: with its further files
        final int rows = db.delete(Message.TABLENAME, MESSAGE_AND_CHILDREN, args);
        return rows >= 1;
    }

    public Map<Jid, Contact> readRoster(final Account account) {
        final var builder = new ImmutableMap.Builder<Jid, Contact>();
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] args = {account.getUuid()};
        try (final Cursor cursor =
                db.query(Contact.TABLENAME, null, Contact.ACCOUNT + "=?", args, null, null, null)) {
            while (cursor.moveToNext()) {
                final var contact = Contact.fromCursor(cursor);
                if (contact != null) {
                    contact.setAccount(account);
                    builder.put(contact.getAddress(), contact);
                }
            }
        }
        return builder.buildKeepingLast();
    }

    public void writeRoster(
            final Account account, final String version, final List<Contact> contacts) {
        final long start = SystemClock.elapsedRealtime();
        final SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        for (final Contact contact : contacts) {
            if (contact.getOption(Contact.Options.IN_ROSTER)
                    || contact.hasAvatarOrPresenceName()
                    || contact.getOption(Contact.Options.SYNCED_VIA_OTHER)) {
                db.insert(Contact.TABLENAME, null, contact.getContentValues());
            } else {
                String where = Contact.ACCOUNT + "=? AND " + Contact.JID + "=?";
                String[] whereArgs = {account.getUuid(), contact.getAddress().toString()};
                db.delete(Contact.TABLENAME, where, whereArgs);
            }
        }
        db.setTransactionSuccessful();
        db.endTransaction();
        account.setRosterVersion(version);
        updateAccount(account);
        long duration = SystemClock.elapsedRealtime() - start;
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid() + ": persisted roster in " + duration + "ms");
    }

    public List<FilePathInfo> deleteMessagesInConversation(final Conversation conversation) {
        long start = SystemClock.elapsedRealtime();
        final SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        final String[] args = {conversation.getUuid()};
        final var selection =
                "conversationUuid=? AND type in (1,2,5) AND relativeFilePath is not null AND"
                        + " sharedStorage=0";
        final var filePathInfos = getFilePathInfoInternal(selection, args);
        final int num = db.delete(Message.TABLENAME, Message.CONVERSATION + "=?", args);
        db.setTransactionSuccessful();
        db.endTransaction();
        Log.d(
                Config.LOGTAG,
                "deleted "
                        + num
                        + " messages for "
                        + conversation.getAddress().asBareJid()
                        + " in "
                        + (SystemClock.elapsedRealtime() - start)
                        + "ms");
        updateConversation(conversation);
        return filterUnusedFiles(filePathInfos);
    }

    /** Tatrak: whether {@link #expireOldMessages} would remove anything. */
    public boolean hasMessagesBefore(final Instant instant) {
        try (final Cursor cursor = getReadableDatabase().rawQuery(
                "select 1 from messages where timeSent<? limit 1",
                new String[] {String.valueOf(instant.toEpochMilli())})) {
            return cursor.moveToFirst();
        }
    }

    public List<FilePathInfo> expireOldMessages(final Instant instant) {
        final String[] args = {String.valueOf(instant.toEpochMilli())};
        final var db = this.getWritableDatabase();
        final var selection =
                "type in (1,2,5) AND relativeFilePath is not null AND sharedStorage=0 AND"
                        + " timeSent<?";
        final var files = getFilePathInfoInternal(selection, args);
        db.beginTransaction();
        db.delete(Message.TABLENAME, "timeSent<?", args);
        db.setTransactionSuccessful();
        db.endTransaction();
        return filterUnusedFiles(files);
    }

    private List<FilePathInfo> filterUnusedFiles(final List<FilePathInfo> filePathInfos) {
        final var builder = new ImmutableList.Builder<FilePathInfo>();
        for (final var info : filePathInfos) {
            if (Strings.isNullOrEmpty(info.path) || info.deleted) {
                continue;
            }
            if (info.path.charAt(0) == '/') {
                final var uuids = getMessagesWithFile(new File(info.path));
                if (uuids.isEmpty()) {
                    builder.add(info);
                } else {
                    Log.d(Config.LOGTAG, "omitting " + info.path + " used by " + uuids);
                }
            }
        }
        return builder.build();
    }

    public MamReference getLastMessageReceived(Account account) {
        Cursor cursor = null;
        try {
            SQLiteDatabase db = this.getReadableDatabase();
            String sql =
                    "select messages.timeSent,messages.serverMsgId from accounts join conversations"
                        + " on accounts.uuid=conversations.accountUuid join messages on"
                        + " conversations.uuid=messages.conversationUuid where accounts.uuid=? and"
                        + " (messages.status=0 or messages.carbon=1 or messages.serverMsgId not"
                        + " null) and (conversations.mode=0 or (messages.serverMsgId not null and"
                        + " messages.type=4))"
                        + TOP_LEVEL // Tatrak: a further file has no server id
                        + " order by messages.timesent desc limit 1";
            String[] args = {account.getUuid()};
            cursor = db.rawQuery(sql, args);
            if (cursor.getCount() == 0) {
                return null;
            } else {
                cursor.moveToFirst();
                return new MamReference(cursor.getLong(0), cursor.getString(1));
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    public long getLastTimeFingerprintUsed(Account account, String fingerprint) {
        String SQL =
                "select messages.timeSent from accounts join conversations on"
                        + " accounts.uuid=conversations.accountUuid join messages on"
                        + " conversations.uuid=messages.conversationUuid where accounts.uuid=? and"
                        + " messages.axolotl_fingerprint=? order by messages.timesent desc limit 1";
        String[] args = {account.getUuid(), fingerprint};
        Cursor cursor = getReadableDatabase().rawQuery(SQL, args);
        long time;
        if (cursor.moveToFirst()) {
            time = cursor.getLong(0);
        } else {
            time = 0;
        }
        cursor.close();
        return time;
    }

    public MamReference getLastClearDate(Account account) {
        SQLiteDatabase db = this.getReadableDatabase();
        String[] columns = {Conversation.ATTRIBUTES};
        String selection = Conversation.ACCOUNT + "=?";
        String[] args = {account.getUuid()};
        Cursor cursor =
                db.query(Conversation.TABLENAME, columns, selection, args, null, null, null);
        MamReference maxClearDate = new MamReference(0);
        while (cursor.moveToNext()) {
            try {
                final var attributes = Conversation.Attributes.parse(cursor.getString(0));
                maxClearDate = MamReference.max(maxClearDate, attributes.lastClearHistory());
            } catch (Exception e) {
                // ignored
            }
        }
        cursor.close();
        return maxClearDate;
    }

    private Cursor getCursorForSession(Account account, SignalProtocolAddress contact) {
        final SQLiteDatabase db = this.getReadableDatabase();
        String[] selectionArgs = {
            account.getUuid(), contact.getName(), Integer.toString(contact.getDeviceId())
        };
        return db.query(
                SQLiteAxolotlStore.SESSION_TABLENAME,
                null,
                SQLiteAxolotlStore.ACCOUNT
                        + " = ? AND "
                        + SQLiteAxolotlStore.NAME
                        + " = ? AND "
                        + SQLiteAxolotlStore.DEVICE_ID
                        + " = ? ",
                selectionArgs,
                null,
                null,
                null);
    }

    public SessionRecord loadSession(Account account, SignalProtocolAddress contact) {
        SessionRecord session = null;
        Cursor cursor = getCursorForSession(account, contact);
        if (cursor.getCount() != 0) {
            cursor.moveToFirst();
            try {
                session =
                        new SessionRecord(
                                Base64.decode(
                                        cursor.getString(
                                                cursor.getColumnIndex(SQLiteAxolotlStore.KEY)),
                                        Base64.DEFAULT));
            } catch (IOException e) {
                cursor.close();
                throw new AssertionError(e);
            }
        }
        cursor.close();
        return session;
    }

    public List<Integer> getSubDeviceSessions(Account account, SignalProtocolAddress contact) {
        final SQLiteDatabase db = this.getReadableDatabase();
        return getSubDeviceSessions(db, account, contact);
    }

    private List<Integer> getSubDeviceSessions(
            SQLiteDatabase db, Account account, SignalProtocolAddress contact) {
        List<Integer> devices = new ArrayList<>();
        String[] columns = {SQLiteAxolotlStore.DEVICE_ID};
        String[] selectionArgs = {account.getUuid(), contact.getName()};
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.SESSION_TABLENAME,
                        columns,
                        SQLiteAxolotlStore.ACCOUNT + " = ? AND " + SQLiteAxolotlStore.NAME + " = ?",
                        selectionArgs,
                        null,
                        null,
                        null);

        while (cursor.moveToNext()) {
            devices.add(cursor.getInt(cursor.getColumnIndex(SQLiteAxolotlStore.DEVICE_ID)));
        }

        cursor.close();
        return devices;
    }

    public List<String> getKnownSignalAddresses(Account account) {
        List<String> addresses = new ArrayList<>();
        String[] colums = {"DISTINCT " + SQLiteAxolotlStore.NAME};
        String[] selectionArgs = {account.getUuid()};
        Cursor cursor =
                getReadableDatabase()
                        .query(
                                SQLiteAxolotlStore.SESSION_TABLENAME,
                                colums,
                                SQLiteAxolotlStore.ACCOUNT + " = ?",
                                selectionArgs,
                                null,
                                null,
                                null);
        while (cursor.moveToNext()) {
            addresses.add(cursor.getString(0));
        }
        cursor.close();
        return addresses;
    }

    public boolean containsSession(Account account, SignalProtocolAddress contact) {
        Cursor cursor = getCursorForSession(account, contact);
        int count = cursor.getCount();
        cursor.close();
        return count != 0;
    }

    public void storeSession(
            Account account, SignalProtocolAddress contact, SessionRecord session) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.NAME, contact.getName());
        values.put(SQLiteAxolotlStore.DEVICE_ID, contact.getDeviceId());
        values.put(
                SQLiteAxolotlStore.KEY, Base64.encodeToString(session.serialize(), Base64.DEFAULT));
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        db.insert(SQLiteAxolotlStore.SESSION_TABLENAME, null, values);
    }

    public void deleteSession(Account account, SignalProtocolAddress contact) {
        SQLiteDatabase db = this.getWritableDatabase();
        deleteSession(db, account, contact);
    }

    private void deleteSession(SQLiteDatabase db, Account account, SignalProtocolAddress contact) {
        String[] args = {
            account.getUuid(), contact.getName(), Integer.toString(contact.getDeviceId())
        };
        db.delete(
                SQLiteAxolotlStore.SESSION_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT
                        + " = ? AND "
                        + SQLiteAxolotlStore.NAME
                        + " = ? AND "
                        + SQLiteAxolotlStore.DEVICE_ID
                        + " = ? ",
                args);
    }

    public void deleteAllSessions(Account account, SignalProtocolAddress contact) {
        SQLiteDatabase db = this.getWritableDatabase();
        String[] args = {account.getUuid(), contact.getName()};
        db.delete(
                SQLiteAxolotlStore.SESSION_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + "=? AND " + SQLiteAxolotlStore.NAME + " = ?",
                args);
    }

    private Cursor getCursorForPreKey(Account account, int preKeyId) {
        SQLiteDatabase db = this.getReadableDatabase();
        String[] columns = {SQLiteAxolotlStore.KEY};
        String[] selectionArgs = {account.getUuid(), Integer.toString(preKeyId)};
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.PREKEY_TABLENAME,
                        columns,
                        SQLiteAxolotlStore.ACCOUNT + "=? AND " + SQLiteAxolotlStore.ID + "=?",
                        selectionArgs,
                        null,
                        null,
                        null);

        return cursor;
    }

    public PreKeyRecord loadPreKey(Account account, int preKeyId) {
        PreKeyRecord record = null;
        Cursor cursor = getCursorForPreKey(account, preKeyId);
        if (cursor.getCount() != 0) {
            cursor.moveToFirst();
            try {
                record =
                        new PreKeyRecord(
                                Base64.decode(
                                        cursor.getString(
                                                cursor.getColumnIndex(SQLiteAxolotlStore.KEY)),
                                        Base64.DEFAULT));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
        cursor.close();
        return record;
    }

    public boolean containsPreKey(Account account, int preKeyId) {
        Cursor cursor = getCursorForPreKey(account, preKeyId);
        int count = cursor.getCount();
        cursor.close();
        return count != 0;
    }

    public void storePreKey(Account account, PreKeyRecord record) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.ID, record.getId());
        values.put(
                SQLiteAxolotlStore.KEY, Base64.encodeToString(record.serialize(), Base64.DEFAULT));
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        db.insert(SQLiteAxolotlStore.PREKEY_TABLENAME, null, values);
    }

    public int deletePreKey(Account account, int preKeyId) {
        SQLiteDatabase db = this.getWritableDatabase();
        String[] args = {account.getUuid(), Integer.toString(preKeyId)};
        return db.delete(
                SQLiteAxolotlStore.PREKEY_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + "=? AND " + SQLiteAxolotlStore.ID + "=?",
                args);
    }

    private Cursor getCursorForSignedPreKey(Account account, int signedPreKeyId) {
        SQLiteDatabase db = this.getReadableDatabase();
        String[] columns = {SQLiteAxolotlStore.KEY};
        String[] selectionArgs = {account.getUuid(), Integer.toString(signedPreKeyId)};
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME,
                        columns,
                        SQLiteAxolotlStore.ACCOUNT + "=? AND " + SQLiteAxolotlStore.ID + "=?",
                        selectionArgs,
                        null,
                        null,
                        null);

        return cursor;
    }

    public SignedPreKeyRecord loadSignedPreKey(Account account, int signedPreKeyId) {
        SignedPreKeyRecord record = null;
        Cursor cursor = getCursorForSignedPreKey(account, signedPreKeyId);
        if (cursor.getCount() != 0) {
            cursor.moveToFirst();
            try {
                record =
                        new SignedPreKeyRecord(
                                Base64.decode(
                                        cursor.getString(
                                                cursor.getColumnIndex(SQLiteAxolotlStore.KEY)),
                                        Base64.DEFAULT));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
        cursor.close();
        return record;
    }

    public List<SignedPreKeyRecord> loadSignedPreKeys(Account account) {
        List<SignedPreKeyRecord> prekeys = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        String[] columns = {SQLiteAxolotlStore.KEY};
        String[] selectionArgs = {account.getUuid()};
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME,
                        columns,
                        SQLiteAxolotlStore.ACCOUNT + "=?",
                        selectionArgs,
                        null,
                        null,
                        null);

        while (cursor.moveToNext()) {
            try {
                prekeys.add(
                        new SignedPreKeyRecord(
                                Base64.decode(
                                        cursor.getString(
                                                cursor.getColumnIndex(SQLiteAxolotlStore.KEY)),
                                        Base64.DEFAULT)));
            } catch (IOException ignored) {
            }
        }
        cursor.close();
        return prekeys;
    }

    public int getSignedPreKeysCount(Account account) {
        String[] columns = {"count(" + SQLiteAxolotlStore.KEY + ")"};
        String[] selectionArgs = {account.getUuid()};
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME,
                        columns,
                        SQLiteAxolotlStore.ACCOUNT + "=?",
                        selectionArgs,
                        null,
                        null,
                        null);
        final int count;
        if (cursor.moveToFirst()) {
            count = cursor.getInt(0);
        } else {
            count = 0;
        }
        cursor.close();
        return count;
    }

    public boolean containsSignedPreKey(Account account, int signedPreKeyId) {
        Cursor cursor = getCursorForPreKey(account, signedPreKeyId);
        int count = cursor.getCount();
        cursor.close();
        return count != 0;
    }

    public void storeSignedPreKey(Account account, SignedPreKeyRecord record) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.ID, record.getId());
        values.put(
                SQLiteAxolotlStore.KEY, Base64.encodeToString(record.serialize(), Base64.DEFAULT));
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        db.insert(SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME, null, values);
    }

    public void deleteSignedPreKey(Account account, int signedPreKeyId) {
        SQLiteDatabase db = this.getWritableDatabase();
        String[] args = {account.getUuid(), Integer.toString(signedPreKeyId)};
        db.delete(
                SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + "=? AND " + SQLiteAxolotlStore.ID + "=?",
                args);
    }

    private Cursor getIdentityKeyCursor(Account account, String name, boolean own) {
        final SQLiteDatabase db = this.getReadableDatabase();
        return getIdentityKeyCursor(db, account, name, own);
    }

    private Cursor getIdentityKeyCursor(
            SQLiteDatabase db, Account account, String name, boolean own) {
        return getIdentityKeyCursor(db, account, name, own, null);
    }

    private Cursor getIdentityKeyCursor(
            SQLiteDatabase db, Account account, String name, Boolean own, String fingerprint) {
        String[] columns = {
            SQLiteAxolotlStore.TRUST,
            SQLiteAxolotlStore.ACTIVE,
            SQLiteAxolotlStore.LAST_ACTIVATION,
            SQLiteAxolotlStore.KEY
        };
        ArrayList<String> selectionArgs = new ArrayList<>(4);
        selectionArgs.add(account.getUuid());
        String selectionString = SQLiteAxolotlStore.ACCOUNT + " = ?";
        if (name != null) {
            selectionArgs.add(name);
            selectionString += " AND " + SQLiteAxolotlStore.NAME + " = ?";
        }
        if (fingerprint != null) {
            selectionArgs.add(fingerprint);
            selectionString += " AND " + SQLiteAxolotlStore.FINGERPRINT + " = ?";
        }
        if (own != null) {
            selectionArgs.add(own ? "1" : "0");
            selectionString += " AND " + SQLiteAxolotlStore.OWN + " = ?";
        }
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                        columns,
                        selectionString,
                        selectionArgs.toArray(new String[selectionArgs.size()]),
                        null,
                        null,
                        null);

        return cursor;
    }

    public IdentityKeyPair loadOwnIdentityKeyPair(Account account) {
        SQLiteDatabase db = getReadableDatabase();
        return loadOwnIdentityKeyPair(db, account);
    }

    private IdentityKeyPair loadOwnIdentityKeyPair(SQLiteDatabase db, Account account) {
        String name = account.getJid().asBareJid().toString();
        IdentityKeyPair identityKeyPair = null;
        Cursor cursor = getIdentityKeyCursor(db, account, name, true);
        if (cursor.getCount() != 0) {
            cursor.moveToFirst();
            try {
                identityKeyPair =
                        new IdentityKeyPair(
                                Base64.decode(
                                        cursor.getString(
                                                cursor.getColumnIndex(SQLiteAxolotlStore.KEY)),
                                        Base64.DEFAULT));
            } catch (InvalidKeyException e) {
                Log.d(
                        Config.LOGTAG,
                        AxolotlService.getLogprefix(account)
                                + "Encountered invalid IdentityKey in database for account"
                                + account.getJid().asBareJid()
                                + ", address: "
                                + name);
            }
        }
        cursor.close();

        return identityKeyPair;
    }

    public Set<IdentityKey> loadIdentityKeys(Account account, String name) {
        return loadIdentityKeys(account, name, null);
    }

    public Set<IdentityKey> loadIdentityKeys(
            Account account, String name, FingerprintStatus status) {
        Set<IdentityKey> identityKeys = new HashSet<>();
        Cursor cursor = getIdentityKeyCursor(account, name, false);

        while (cursor.moveToNext()) {
            if (status != null && !FingerprintStatus.fromCursor(cursor).equals(status)) {
                continue;
            }
            try {
                String key = cursor.getString(cursor.getColumnIndex(SQLiteAxolotlStore.KEY));
                if (key != null) {
                    identityKeys.add(new IdentityKey(Base64.decode(key, Base64.DEFAULT), 0));
                } else {
                    Log.d(
                            Config.LOGTAG,
                            AxolotlService.getLogprefix(account)
                                    + "Missing key (possibly preverified) in database for account"
                                    + account.getJid().asBareJid()
                                    + ", address: "
                                    + name);
                }
            } catch (InvalidKeyException e) {
                Log.d(
                        Config.LOGTAG,
                        AxolotlService.getLogprefix(account)
                                + "Encountered invalid IdentityKey in database for account"
                                + account.getJid().asBareJid()
                                + ", address: "
                                + name);
            }
        }
        cursor.close();

        return identityKeys;
    }

    public long numTrustedKeys(Account account, String name) {
        SQLiteDatabase db = getReadableDatabase();
        String[] args = {
            account.getUuid(),
            name,
            FingerprintStatus.Trust.TRUSTED.toString(),
            FingerprintStatus.Trust.VERIFIED.toString(),
            FingerprintStatus.Trust.VERIFIED_X509.toString()
        };
        return DatabaseUtils.queryNumEntries(
                db,
                SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT
                        + " = ?"
                        + " AND "
                        + SQLiteAxolotlStore.NAME
                        + " = ?"
                        + " AND ("
                        + SQLiteAxolotlStore.TRUST
                        + " = ? OR "
                        + SQLiteAxolotlStore.TRUST
                        + " = ? OR "
                        + SQLiteAxolotlStore.TRUST
                        + " = ?)"
                        + " AND "
                        + SQLiteAxolotlStore.ACTIVE
                        + " > 0",
                args);
    }

    // Tatrak: BTBV must see verified fingerprints that have no session, e.g. pre-verified ones
    static final String HAS_VERIFIED_IDENTITY_SQL =
            "select 1 from "
                    + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                    + " where "
                    + SQLiteAxolotlStore.ACCOUNT
                    + "=? and "
                    + SQLiteAxolotlStore.NAME
                    + "=? and "
                    + SQLiteAxolotlStore.OWN
                    + "=0 and "
                    + SQLiteAxolotlStore.TRUST
                    + " in (?,?) limit 1";

    static String[] hasVerifiedIdentityArgs(final Account account, final String name) {
        return new String[] {
            account.getUuid(),
            name,
            FingerprintStatus.Trust.VERIFIED.toString(),
            FingerprintStatus.Trust.VERIFIED_X509.toString()
        };
    }

    public boolean hasVerifiedIdentity(final Account account, final String name) {
        try (Cursor cursor =
                getReadableDatabase()
                        .rawQuery(HAS_VERIFIED_IDENTITY_SQL, hasVerifiedIdentityArgs(account, name))) {
            return cursor.moveToFirst();
        }
    }

    private void storeIdentityKey(
            Account account,
            String name,
            boolean own,
            String fingerprint,
            String base64Serialized,
            FingerprintStatus status) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        values.put(SQLiteAxolotlStore.NAME, name);
        values.put(SQLiteAxolotlStore.OWN, own ? 1 : 0);
        values.put(SQLiteAxolotlStore.FINGERPRINT, fingerprint);
        values.put(SQLiteAxolotlStore.KEY, base64Serialized);
        values.putAll(status.toContentValues());
        String where =
                SQLiteAxolotlStore.ACCOUNT
                        + "=? AND "
                        + SQLiteAxolotlStore.NAME
                        + "=? AND "
                        + SQLiteAxolotlStore.FINGERPRINT
                        + " =?";
        String[] whereArgs = {account.getUuid(), name, fingerprint};
        int rows = db.update(SQLiteAxolotlStore.IDENTITIES_TABLENAME, values, where, whereArgs);
        if (rows == 0) {
            db.insert(SQLiteAxolotlStore.IDENTITIES_TABLENAME, null, values);
        }
    }

    public void storePreVerification(
            Account account, String name, String fingerprint, FingerprintStatus status) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        values.put(SQLiteAxolotlStore.NAME, name);
        values.put(SQLiteAxolotlStore.OWN, 0);
        values.put(SQLiteAxolotlStore.FINGERPRINT, fingerprint);
        values.putAll(status.toContentValues());
        db.insert(SQLiteAxolotlStore.IDENTITIES_TABLENAME, null, values);
    }

    public FingerprintStatus getFingerprintStatus(Account account, String fingerprint) {
        return getFingerprintStatus(account, null, fingerprint);
    }

    // Tatrak: trust is per (contact, key) row; without a contact, a key listed under several JIDs
    // shows its least trusted row, so another JID's trust never makes it look better
    public FingerprintStatus getFingerprintStatus(
            Account account, String name, String fingerprint) {
        try (Cursor cursor =
                getReadableDatabase()
                        .rawQuery(
                                name == null
                                        ? FINGERPRINT_STATUS_SQL
                                        : CONTACT_FINGERPRINT_STATUS_SQL,
                                fingerprintStatusArgs(account, name, fingerprint))) {
            return cursor.moveToFirst() ? FingerprintStatus.fromCursor(cursor) : null;
        }
    }

    private static final String FINGERPRINT_STATUS_SELECT =
            "select "
                    + SQLiteAxolotlStore.TRUST
                    + ", "
                    + SQLiteAxolotlStore.ACTIVE
                    + ", "
                    + SQLiteAxolotlStore.LAST_ACTIVATION
                    + " from "
                    + SQLiteAxolotlStore.IDENTITIES_TABLENAME
                    + " where "
                    + SQLiteAxolotlStore.ACCOUNT
                    + "=? and "
                    + SQLiteAxolotlStore.FINGERPRINT
                    + "=?";

    // least trusted first (unknown values count as UNTRUSTED, as in FingerprintStatus.fromCursor),
    // an inactive row first on a tie
    private static final String LEAST_TRUSTED_FIRST =
            " order by case "
                    + SQLiteAxolotlStore.TRUST
                    + " when '"
                    + FingerprintStatus.Trust.COMPROMISED
                    + "' then 0 when '"
                    + FingerprintStatus.Trust.UNDECIDED
                    + "' then 2 when '"
                    + FingerprintStatus.Trust.TRUSTED
                    + "' then 3 when '"
                    + FingerprintStatus.Trust.VERIFIED
                    + "' then 4 when '"
                    + FingerprintStatus.Trust.VERIFIED_X509
                    + "' then 4 else 1 end, "
                    + SQLiteAxolotlStore.ACTIVE
                    + " limit 1";

    static final String FINGERPRINT_STATUS_SQL = FINGERPRINT_STATUS_SELECT + LEAST_TRUSTED_FIRST;

    static final String CONTACT_FINGERPRINT_STATUS_SQL =
            FINGERPRINT_STATUS_SELECT + " and " + SQLiteAxolotlStore.NAME + "=?" + LEAST_TRUSTED_FIRST;

    static String[] fingerprintStatusArgs(
            final Account account, final String name, final String fingerprint) {
        return name == null
                ? new String[] {account.getUuid(), fingerprint}
                : new String[] {account.getUuid(), fingerprint, name};
    }

    // Tatrak: a trust decision changes only that contact's row of the key, not other JIDs listing it
    static final String CONTACT_FINGERPRINT_WHERE =
            SQLiteAxolotlStore.ACCOUNT
                    + " = ? AND "
                    + SQLiteAxolotlStore.NAME
                    + " = ? AND "
                    + SQLiteAxolotlStore.FINGERPRINT
                    + " = ?";

    static String[] contactFingerprintArgs(
            final Account account, final String name, final String fingerprint) {
        return new String[] {account.getUuid(), name, fingerprint};
    }

    public boolean setIdentityKeyTrust(
            Account account, String name, String fingerprint, FingerprintStatus status) {
        return getWritableDatabase()
                        .update(
                                SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                                status.toContentValues(),
                                CONTACT_FINGERPRINT_WHERE,
                                contactFingerprintArgs(account, name, fingerprint))
                > 0;
    }

    // Tatrak: only the trust column changes, so each row keeps its active flag and COMPROMISED stays
    static final String DISTRUST_WHERE =
            SQLiteAxolotlStore.ACCOUNT
                    + " = ? AND "
                    + SQLiteAxolotlStore.FINGERPRINT
                    + " = ? AND "
                    + SQLiteAxolotlStore.TRUST
                    + " IS NOT ?";

    static String[] distrustArgs(final Account account, final String fingerprint) {
        return new String[] {
            account.getUuid(), fingerprint, FingerprintStatus.Trust.COMPROMISED.toString()
        };
    }

    static ContentValues distrustValues() {
        final ContentValues values = new ContentValues();
        values.put(SQLiteAxolotlStore.TRUST, FingerprintStatus.Trust.UNTRUSTED.toString());
        return values;
    }

    public void distrustIdentityKey(Account account, String fingerprint) {
        getWritableDatabase()
                .update(
                        SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                        distrustValues(),
                        DISTRUST_WHERE,
                        distrustArgs(account, fingerprint));
    }

    public boolean setIdentityKeyCertificate(
            Account account, String fingerprint, X509Certificate x509Certificate) {
        SQLiteDatabase db = this.getWritableDatabase();
        String[] selectionArgs = {account.getUuid(), fingerprint};
        try {
            ContentValues values = new ContentValues();
            values.put(SQLiteAxolotlStore.CERTIFICATE, x509Certificate.getEncoded());
            return db.update(
                            SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                            values,
                            SQLiteAxolotlStore.ACCOUNT
                                    + " = ? AND "
                                    + SQLiteAxolotlStore.FINGERPRINT
                                    + " = ? ",
                            selectionArgs)
                    == 1;
        } catch (CertificateEncodingException e) {
            Log.d(Config.LOGTAG, "could not encode certificate");
            return false;
        }
    }

    public X509Certificate getIdentityKeyCertifcate(Account account, String fingerprint) {
        SQLiteDatabase db = this.getReadableDatabase();
        String[] selectionArgs = {account.getUuid(), fingerprint};
        String[] colums = {SQLiteAxolotlStore.CERTIFICATE};
        String selection =
                SQLiteAxolotlStore.ACCOUNT + " = ? AND " + SQLiteAxolotlStore.FINGERPRINT + " = ? ";
        Cursor cursor =
                db.query(
                        SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                        colums,
                        selection,
                        selectionArgs,
                        null,
                        null,
                        null);
        if (cursor.getCount() < 1) {
            return null;
        } else {
            cursor.moveToFirst();
            byte[] certificate =
                    cursor.getBlob(cursor.getColumnIndex(SQLiteAxolotlStore.CERTIFICATE));
            cursor.close();
            if (certificate == null || certificate.length == 0) {
                return null;
            }
            try {
                CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
                return (X509Certificate)
                        certificateFactory.generateCertificate(
                                new ByteArrayInputStream(certificate));
            } catch (CertificateException e) {
                Log.d(Config.LOGTAG, "certificate exception " + e.getMessage());
                return null;
            }
        }
    }

    public void storeIdentityKey(
            Account account, String name, IdentityKey identityKey, FingerprintStatus status) {
        storeIdentityKey(
                account,
                name,
                false,
                CryptoHelper.bytesToHex(identityKey.getPublicKey().serialize()),
                Base64.encodeToString(identityKey.serialize(), Base64.DEFAULT),
                status);
    }

    public void storeOwnIdentityKeyPair(Account account, IdentityKeyPair identityKeyPair) {
        storeIdentityKey(
                account,
                account.getJid().asBareJid().toString(),
                true,
                CryptoHelper.bytesToHex(identityKeyPair.getPublicKey().serialize()),
                Base64.encodeToString(identityKeyPair.serialize(), Base64.DEFAULT),
                FingerprintStatus.createActiveVerified(false));
    }

    private void recreateAxolotlDb(SQLiteDatabase db) {
        Log.d(
                Config.LOGTAG,
                AxolotlService.LOGPREFIX + " : " + ">>> (RE)CREATING AXOLOTL DATABASE <<<");
        db.execSQL("DROP TABLE IF EXISTS " + SQLiteAxolotlStore.SESSION_TABLENAME);
        db.execSQL(CREATE_SESSIONS_STATEMENT);
        db.execSQL("DROP TABLE IF EXISTS " + SQLiteAxolotlStore.PREKEY_TABLENAME);
        db.execSQL(CREATE_PREKEYS_STATEMENT);
        db.execSQL("DROP TABLE IF EXISTS " + SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME);
        db.execSQL(CREATE_SIGNED_PREKEYS_STATEMENT);
        db.execSQL("DROP TABLE IF EXISTS " + SQLiteAxolotlStore.IDENTITIES_TABLENAME);
        db.execSQL(CREATE_IDENTITIES_STATEMENT);
    }

    public void wipeAxolotlDb(Account account) {
        String accountName = account.getUuid();
        Log.d(
                Config.LOGTAG,
                AxolotlService.getLogprefix(account)
                        + ">>> WIPING AXOLOTL DATABASE FOR ACCOUNT "
                        + accountName
                        + " <<<");
        SQLiteDatabase db = this.getWritableDatabase();
        String[] deleteArgs = {accountName};
        db.delete(
                SQLiteAxolotlStore.SESSION_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + " = ?",
                deleteArgs);
        db.delete(
                SQLiteAxolotlStore.PREKEY_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + " = ?",
                deleteArgs);
        db.delete(
                SQLiteAxolotlStore.SIGNED_PREKEY_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + " = ?",
                deleteArgs);
        db.delete(
                SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                SQLiteAxolotlStore.ACCOUNT + " = ?",
                deleteArgs);
    }

    public List<ShortcutService.FrequentContact> getFrequentContacts(final int days) {
        final var db = this.getReadableDatabase();
        final String SQL =
                "select "
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.UUID
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.ACCOUNT
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.CONTACTJID
                        + " from "
                        + Conversation.TABLENAME
                        + " join "
                        + Message.TABLENAME
                        + " on conversations.uuid=messages.conversationUuid where"
                        + " messages.status!=0 and carbon==0  and conversations.mode=0 and"
                        + " messages.timeSent>=? group by conversations.uuid order by count(body)"
                        + " desc limit 6;";

        // ^ we only want 4 but we are removing self contacts in a later step

        final String[] whereArgs =
                new String[] {
                    String.valueOf(System.currentTimeMillis() - (Config.MILLISECONDS_IN_DAY * days))
                };
        final var builder = new ImmutableList.Builder<ShortcutService.FrequentContact>();
        try (final var cursor = db.rawQuery(SQL, whereArgs)) {

            while (cursor.moveToNext()) {
                builder.add(
                        new ShortcutService.FrequentContact(
                                cursor.getString(0),
                                cursor.getString(1),
                                Jid.of(cursor.getString(2))));
            }
        }
        return builder.build();
    }

    public record AccountWithOptions(Jid jid, int options) {
        public boolean isOptionSet(final int option) {
            return ((options & (1 << option)) != 0);
        }

        public static boolean hasEnabledAccount(final Collection<AccountWithOptions> accounts) {
            return Iterables.any(
                    accounts,
                    a ->
                            !Objects.requireNonNull(a).isOptionSet(Account.OPTION_DISABLED)
                                    && !a.isOptionSet(Account.OPTION_SOFT_DISABLED));
        }

        public static Collection<Jid> getAddresses(final Collection<AccountWithOptions> accounts) {
            return Collections2.transform(accounts, a -> Objects.requireNonNull(a).jid);
        }
    }
}
