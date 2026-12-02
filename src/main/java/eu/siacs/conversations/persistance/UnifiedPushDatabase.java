package eu.siacs.conversations.persistance;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
// Tatrak: encrypted local storage; protocol APIs are unchanged.
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SQLiteOpenHelper;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.google.common.base.Optional;
import com.google.common.collect.ImmutableList;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.services.UnifiedPushBroker;
import java.time.Instant;
import java.util.List;

public class UnifiedPushDatabase extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "unified-push-distributor";
    private static final int DATABASE_VERSION = 1;

    private static UnifiedPushDatabase instance;

    public static UnifiedPushDatabase getInstance(final Context context) {
        synchronized (UnifiedPushDatabase.class) {
            if (instance == null) {
                instance = new UnifiedPushDatabase(context.getApplicationContext());
            }
            return instance;
        }
    }

    private UnifiedPushDatabase(@Nullable Context context) {
        this(context, am.cyberhayq.chat.storage.DatabaseStorage.pushPath(context),
                am.cyberhayq.chat.storage.DatabaseStorage.password(context));
    }

    private UnifiedPushDatabase(Context context, String path, byte[] password) {
        super(context, path, password, null, DATABASE_VERSION, 0,
                am.cyberhayq.chat.storage.DatabaseStorage.PRESERVE, null, false);
    }

    public static UnifiedPushDatabase isolated(Context context, String path, byte[] password) {
        return new UnifiedPushDatabase(context, path, password);
    }

    @Override public void onConfigure(SQLiteDatabase db) { db.execSQL("PRAGMA temp_store=MEMORY"); }

    static final String CREATE_PUSH_TABLE =
            "CREATE TABLE push (account TEXT, transport TEXT, application TEXT NOT NULL,"
                    + " instance TEXT NOT NULL UNIQUE, endpoint TEXT, expiration NUMBER DEFAULT"
                    + " 0)";

    @Override
    public void onCreate(final SQLiteDatabase sqLiteDatabase) {
        sqLiteDatabase.execSQL(CREATE_PUSH_TABLE);
    }

    @Override
    public void onOpen(final SQLiteDatabase sqLiteDatabase) {
        addMessageCount(sqLiteDatabase);
    }

    // Tatrak: messages delivered per registration, for the settings list. Added on open instead of
    // a version bump: DatabaseStorage accepts only version 1 of this database.
    static void addMessageCount(final SupportSQLiteDatabase db) {
        try (final Cursor cursor =
                db.query("SELECT 1 FROM pragma_table_info('push') WHERE name = 'msg_count'")) {
            if (cursor.moveToFirst()) {
                return;
            }
        }
        db.execSQL("ALTER TABLE push ADD COLUMN msg_count INTEGER NOT NULL DEFAULT 0");
    }

    static void countMessage(final SupportSQLiteDatabase db, final String instance) {
        db.execSQL(
                "UPDATE push SET msg_count = msg_count + 1 WHERE instance = ?",
                new Object[] {instance});
    }

    public void countMessage(final String instance) {
        countMessage(getWritableDatabase(), instance);
    }

    // connected: an endpoint from the current account and push server that has not expired
    static List<Registration> registrations(
            final SupportSQLiteDatabase db,
            final String account,
            final String transport,
            final long now) {
        final ImmutableList.Builder<Registration> builder = ImmutableList.builder();
        try (final Cursor cursor =
                db.query(
                        "SELECT application, instance, endpoint IS NOT NULL AND account = ? AND"
                            + " transport = ? AND expiration > ?, msg_count FROM push ORDER BY"
                            + " application, instance",
                        new Object[] {account, transport, now})) {
            while (cursor.moveToNext()) {
                builder.add(
                        new Registration(
                                cursor.getString(0),
                                cursor.getString(1),
                                cursor.getInt(2) != 0,
                                cursor.getInt(3)));
            }
        }
        return builder.build();
    }

    public List<Registration> getRegistrations(final UnifiedPushBroker.Transport transport) {
        return registrations(
                getReadableDatabase(),
                transport.account.getUuid(),
                transport.transport.toString(),
                System.currentTimeMillis());
    }

    public boolean register(final String application, final String instance) {
        final SQLiteDatabase sqLiteDatabase = getWritableDatabase();
        sqLiteDatabase.beginTransaction();
        final Optional<String> existingApplication;
        try (final Cursor cursor =
                sqLiteDatabase.query(
                        "push",
                        new String[] {"application"},
                        "instance=?",
                        new String[] {instance},
                        null,
                        null,
                        null)) {
            if (cursor.moveToFirst()) {
                existingApplication = Optional.of(cursor.getString(0));
            } else {
                existingApplication = Optional.absent();
            }
        }
        if (existingApplication.isPresent()) {
            sqLiteDatabase.setTransactionSuccessful();
            sqLiteDatabase.endTransaction();
            return application.equals(existingApplication.get());
        }
        final ContentValues contentValues = new ContentValues();
        contentValues.put("application", application);
        contentValues.put("instance", instance);
        contentValues.put("expiration", 0);
        final long inserted = sqLiteDatabase.insert("push", null, contentValues);
        if (inserted > 0) {
            Log.d(Config.LOGTAG, "inserted new application/instance tuple into unified push db");
        }
        sqLiteDatabase.setTransactionSuccessful();
        sqLiteDatabase.endTransaction();
        return true;
    }

    public List<PushTarget> getRenewals(final String account, final String transport) {
        final ImmutableList.Builder<PushTarget> renewalBuilder = ImmutableList.builder();
        final var expiration = Instant.now().plus(UnifiedPushBroker.TIME_TO_RENEW).toEpochMilli();
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        try (final Cursor cursor =
                sqLiteDatabase.query(
                        "push",
                        new String[] {"application", "instance"},
                        "account <> ? OR transport <> ? OR expiration < " + expiration,
                        new String[] {account, transport},
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                renewalBuilder.add(
                        new PushTarget(
                                cursor.getString(cursor.getColumnIndexOrThrow("application")),
                                cursor.getString(cursor.getColumnIndexOrThrow("instance"))));
            }
        }
        return renewalBuilder.build();
    }

    public ApplicationEndpoint getEndpoint(
            final String account, final String transport, final String instance) {
        final long expiration = Instant.now().plus(UnifiedPushBroker.TIME_TO_RENEW).toEpochMilli();
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        try (final Cursor cursor =
                sqLiteDatabase.query(
                        "push",
                        new String[] {"application", "endpoint"},
                        "account = ? AND transport = ? AND instance = ? AND endpoint IS NOT NULL"
                                + " AND expiration >= "
                                + expiration,
                        new String[] {account, transport, instance},
                        null,
                        null,
                        null)) {
            if (cursor.moveToFirst()) {
                return new ApplicationEndpoint(
                        cursor.getString(cursor.getColumnIndexOrThrow("application")),
                        cursor.getString(cursor.getColumnIndexOrThrow("endpoint")));
            }
        }
        return null;
    }

    public List<PushTarget> deletePushTargets() {
        return deletePushTargets(getWritableDatabase());
    }

    // Tatrak: every target, not only the first, must hear UNREGISTERED; one transaction, so a
    // registration made meanwhile is either listed and deleted or kept, and a failed read deletes
    // nothing and lists nothing
    static List<PushTarget> deletePushTargets(final SupportSQLiteDatabase db) {
        final ImmutableList.Builder<PushTarget> builder = new ImmutableList.Builder<>();
        db.beginTransaction();
        try {
            try (final Cursor cursor = db.query("SELECT application, instance FROM push")) {
                while (cursor.moveToNext()) {
                    builder.add(new PushTarget(cursor.getString(0), cursor.getString(1)));
                }
            }
            db.execSQL("DELETE FROM push");
            db.setTransactionSuccessful();
        } catch (final Exception e) {
            Log.d(Config.LOGTAG, "unable to delete push targets", e);
            return ImmutableList.of();
        } finally {
            db.endTransaction();
        }
        return builder.build();
    }

    public boolean hasEndpoints(final UnifiedPushBroker.Transport transport) {
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        try (final Cursor cursor =
                sqLiteDatabase.rawQuery(
                        "SELECT EXISTS(SELECT endpoint FROM push WHERE account = ? AND transport ="
                                + " ?)",
                        new String[] {
                            transport.account.getUuid(), transport.transport.toString()
                        })) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0) > 0;
            }
        }
        return false;
    }

    @Override
    public void onUpgrade(
            final SQLiteDatabase sqLiteDatabase, final int oldVersion, final int newVersion) {}

    public boolean updateEndpoint(
            final String instance,
            final String account,
            final String transport,
            final String endpoint,
            final long expiration) {
        final SQLiteDatabase sqLiteDatabase = getWritableDatabase();
        sqLiteDatabase.beginTransaction();
        final String existingEndpoint;
        try (final Cursor cursor =
                sqLiteDatabase.query(
                        "push",
                        new String[] {"endpoint"},
                        "instance=?",
                        new String[] {instance},
                        null,
                        null,
                        null)) {
            if (cursor != null && cursor.moveToFirst()) {
                existingEndpoint = cursor.getString(0);
            } else {
                existingEndpoint = null;
            }
        }
        final ContentValues contentValues = new ContentValues();
        contentValues.put("account", account);
        contentValues.put("transport", transport);
        contentValues.put("endpoint", endpoint);
        contentValues.put("expiration", expiration);
        final int rows =
                sqLiteDatabase.update(
                        "push", contentValues, "instance=?", new String[] {instance});
        sqLiteDatabase.setTransactionSuccessful();
        sqLiteDatabase.endTransaction();
        // Tatrak: a registration deleted while its renewal ran gets no NEW_ENDPOINT
        return rows > 0 && !endpoint.equals(existingEndpoint);
    }

    public List<PushTarget> getPushTargets(final String account, final String transport) {
        final ImmutableList.Builder<PushTarget> renewalBuilder = ImmutableList.builder();
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        try (final Cursor cursor =
                sqLiteDatabase.query(
                        "push",
                        new String[] {"application", "instance"},
                        "account = ?",
                        new String[] {account},
                        null,
                        null,
                        null)) {
            while (cursor != null && cursor.moveToNext()) {
                renewalBuilder.add(
                        new PushTarget(
                                cursor.getString(cursor.getColumnIndexOrThrow("application")),
                                cursor.getString(cursor.getColumnIndexOrThrow("instance"))));
            }
        }
        return renewalBuilder.build();
    }

    public boolean deleteInstance(final String instance) {
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        final int rows = sqLiteDatabase.delete("push", "instance=?", new String[] {instance});
        return rows >= 1;
    }

    public boolean deleteApplication(final String application) {
        final SQLiteDatabase sqLiteDatabase = getReadableDatabase();
        final int rows = sqLiteDatabase.delete("push", "application=?", new String[] {application});
        return rows >= 1;
    }

    public record ApplicationEndpoint(String application, String endpoint) {}

    public record PushTarget(String application, String instance) {}

    public record Registration(
            String application, String instance, boolean connected, int messages) {}
}
