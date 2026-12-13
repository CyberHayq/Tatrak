package am.cyberhayq.chat.activity;

import android.content.ContentValues;
import android.database.Cursor;

import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.xmpp.Jid;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.zetetic.database.sqlcipher.SQLiteDatabase;

/** Device-local, pending activity. Room credentials stay out of the read model. */
public final class ActivityStore {
    private static final String TABLE = "tatrak_activity";
    private static final String KEY = "account=? AND address=? AND invite=?";
    private static final String[] ENTRY_COLUMNS = {
        "token", "account", "address", "invite", "author", "source", "note", "received"
    };

    private final XmppConnectionService service;

    public ActivityStore(final XmppConnectionService service) {
        this.service = service;
    }

    public static void createTable(final androidx.sqlite.db.SupportSQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE " + TABLE
                        + " (token TEXT NOT NULL, account TEXT NOT NULL, address TEXT NOT NULL,"
                        + " invite INTEGER NOT NULL, author TEXT NOT NULL, source TEXT,"
                        + " note TEXT, password TEXT, delivery_id TEXT, received INTEGER NOT NULL,"
                        + " resolved INTEGER NOT NULL DEFAULT 0,"
                        + " PRIMARY KEY(account,address,invite),"
                        + " FOREIGN KEY(account) REFERENCES " + Account.TABLENAME
                        + "(" + Account.UUID + ") ON DELETE CASCADE)");
    }

    public List<Entry> pending() {
        final var backend = service.databaseBackend;
        if (backend == null) {
            return List.of();
        }
        final var entries = new ArrayList<Entry>();
        try (final Cursor cursor = backend.getReadableDatabase().query(
                TABLE, ENTRY_COLUMNS, "resolved=0", null, null, null, "received DESC")) {
            while (cursor.moveToNext()) {
                entries.add(new Entry(
                        cursor.getString(0), cursor.getString(1), Jid.of(cursor.getString(2)),
                        cursor.getInt(3) != 0, Jid.of(cursor.getString(4)),
                        cursor.isNull(5) ? null : Jid.of(cursor.getString(5)),
                        cursor.getString(6), cursor.getLong(7)));
            }
        }
        return entries;
    }

    public void recordSubscription(final Account account, final Jid address, final String note) {
        record(account, address, false, address, null, note, null, null, System.currentTimeMillis());
    }

    public void recordInvite(
            final Account account, final Jid address, final Jid author, final Jid source,
            final String password, final String deliveryId, final long received) {
        record(account, address, true, author, source, null, password, deliveryId, received);
    }

    private void record(
            final Account account, final Jid address, final boolean invite, final Jid author,
            final Jid source, final String note, final String password, final String deliveryId,
            final long received) {
        final var db = service.databaseBackend.getWritableDatabase();
        final String[] key = {account.getUuid(), address.toString(), invite ? "1" : "0"};
        db.beginTransaction();
        try {
            // An account can be removed while the connection still has a queued inbound stanza.
            try (final Cursor cursor = db.query(Account.TABLENAME, new String[] {Account.UUID},
                    Account.UUID + "=?", new String[] {account.getUuid()}, null, null, null)) {
                if (!cursor.moveToFirst()) {
                    return;
                }
            }
            if (invite) {
                try (final Cursor cursor = db.query(TABLE,
                        new String[] {"delivery_id", "received", "resolved"},
                        KEY, key, null, null, null)) {
                    if (cursor.moveToFirst()
                            && ((deliveryId != null && Objects.equals(deliveryId, cursor.getString(0)))
                                    || received <= Math.max(cursor.getLong(1), cursor.getLong(2)))) {
                        return;
                    }
                }
            }
            final var values = new ContentValues();
            values.put("token", UUID.randomUUID().toString());
            values.put("account", account.getUuid());
            values.put("address", address.toString());
            values.put("invite", invite ? 1 : 0);
            values.put("author", author.toString());
            values.put("source", source == null ? null : source.toString());
            values.put("note", note);
            values.put("password", password);
            values.put("delivery_id", deliveryId);
            values.put("received", received);
            db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        service.updateConversationUi();
    }

    public boolean isPending(final Entry entry) {
        try (final Cursor cursor = service.databaseBackend.getReadableDatabase().query(
                TABLE, new String[] {"token"}, "token=? AND resolved=0",
                new String[] {entry.token()}, null, null, null)) {
            return cursor.moveToFirst();
        }
    }

    public String password(final Entry entry) {
        try (final Cursor cursor = service.databaseBackend.getReadableDatabase().query(
                TABLE, new String[] {"password"}, "token=? AND invite=1 AND resolved=0",
                new String[] {entry.token()}, null, null, null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    public void resolveInvite(final Entry entry) {
        final var values = new ContentValues();
        values.put("resolved", System.currentTimeMillis());
        values.putNull("password");
        service.databaseBackend.getWritableDatabase().update(TABLE, values,
                "token=? AND invite=1 AND resolved=0", new String[] {entry.token()});
        service.updateConversationUi();
    }

    public void removeSubscription(final Account account, final Jid address) {
        final var backend = service.databaseBackend;
        if (backend == null) {
            return;
        }
        final var removed = backend.getWritableDatabase().delete(
                TABLE, KEY, new String[] {account.getUuid(), address.asBareJid().toString(), "0"});
        if (removed != 0) {
            service.updateConversationUi();
        }
    }

    public Set<Jid> pendingSubscriptionAddresses(final Account account) {
        final var backend = service.databaseBackend;
        if (backend == null) {
            return Set.of();
        }
        final var addresses = new HashSet<Jid>();
        try (final Cursor cursor = backend.getReadableDatabase().query(
                TABLE, new String[] {"address"}, "account=? AND invite=0",
                new String[] {account.getUuid()}, null, null, null)) {
            while (cursor.moveToNext()) {
                addresses.add(Jid.of(cursor.getString(0)));
            }
        }
        return addresses;
    }

    public void dismissSubscription(final Entry entry) {
        // A redelivery can replace the row after the user sees it.
        final var removed = service.databaseBackend.getWritableDatabase().delete(
                TABLE, "token=? AND invite=0", new String[] {entry.token()});
        if (removed != 0) {
            service.updateConversationUi();
        }
    }

    public record Entry(
            String token, String account, Jid address, boolean invite,
            Jid author, Jid source, String note, long received) {}
}
