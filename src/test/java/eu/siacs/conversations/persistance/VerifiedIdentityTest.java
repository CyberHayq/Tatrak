package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus;
import eu.siacs.conversations.crypto.axolotl.SQLiteAxolotlStore;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.xmpp.Jid;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Tatrak: BTBV counts a contact's fingerprint verified before any OMEMO session exists. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class VerifiedIdentityTest {

    private static final String BOB = "bob@example.com";
    private final Account alice = new Account(Jid.of("alice@example.com"), "secret");
    private final Account other = new Account(Jid.of("carol@example.com"), "secret");

    private static SQLiteDatabase identities() {
        final var db = SQLiteDatabase.create(null);
        db.execSQL("create table " + SQLiteAxolotlStore.IDENTITIES_TABLENAME + "("
                + SQLiteAxolotlStore.ACCOUNT + " TEXT, " + SQLiteAxolotlStore.NAME + " TEXT, "
                + SQLiteAxolotlStore.OWN + " INTEGER, " + SQLiteAxolotlStore.FINGERPRINT + " TEXT, "
                + SQLiteAxolotlStore.TRUST + " TEXT, " + SQLiteAxolotlStore.ACTIVE + " NUMBER, "
                + SQLiteAxolotlStore.LAST_ACTIVATION + " NUMBER, " + SQLiteAxolotlStore.KEY + " TEXT)");
        return db;
    }

    // the columns storePreVerification / storeIdentityKey write
    private static void insert(final SQLiteDatabase db, final Account account, final String name,
            final boolean own, final String fingerprint, final FingerprintStatus status) {
        final var values = new ContentValues();
        values.put(SQLiteAxolotlStore.ACCOUNT, account.getUuid());
        values.put(SQLiteAxolotlStore.NAME, name);
        values.put(SQLiteAxolotlStore.OWN, own ? 1 : 0);
        values.put(SQLiteAxolotlStore.FINGERPRINT, fingerprint);
        values.putAll(status.toContentValues());
        db.insert(SQLiteAxolotlStore.IDENTITIES_TABLENAME, null, values);
    }

    private static boolean hasVerified(final SQLiteDatabase db, final Account account, final String name) {
        try (var cursor = db.rawQuery(DatabaseBackend.HAS_VERIFIED_IDENTITY_SQL,
                DatabaseBackend.hasVerifiedIdentityArgs(account, name))) {
            return cursor.moveToFirst();
        }
    }

    @Test
    public void preVerifiedFingerprintWithoutKeyOrSessionCounts() {
        try (var db = identities()) {
            assertFalse(hasVerified(db, alice, BOB));
            insert(db, alice, BOB, false, "05aa", FingerprintStatus.createInactiveVerified());
            assertTrue(hasVerified(db, alice, BOB));
        }
    }

    @Test
    public void x509VerifiedCounts() {
        try (var db = identities()) {
            insert(db, alice, BOB, false, "05aa", FingerprintStatus.createActiveVerified(true));
            assertTrue(hasVerified(db, alice, BOB));
        }
    }

    @Test
    public void trustedOrUndecidedKeysDoNotCount() {
        try (var db = identities()) {
            insert(db, alice, BOB, false, "05aa", FingerprintStatus.createActiveTrusted());
            insert(db, alice, BOB, false, "05bb", FingerprintStatus.createActiveUndecided());
            assertFalse(hasVerified(db, alice, BOB));
        }
    }

    @Test
    public void verificationOfAnotherContactAccountOrOwnKeyDoesNotCount() {
        try (var db = identities()) {
            insert(db, alice, "dave@example.com", false, "05aa", FingerprintStatus.createInactiveVerified());
            insert(db, other, BOB, false, "05bb", FingerprintStatus.createInactiveVerified());
            insert(db, alice, BOB, true, "05cc", FingerprintStatus.createActiveVerified(false));
            assertFalse(hasVerified(db, alice, BOB));
        }
    }
}
