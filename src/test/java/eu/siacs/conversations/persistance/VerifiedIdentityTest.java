package eu.siacs.conversations.persistance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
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

/**
 * Tatrak: BTBV counts a contact's fingerprint verified before any OMEMO session exists; trust is
 * read and written per contact, and a key read without a contact shows its least trusted row.
 */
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

    private static final String MALLORY = "mallory@example.com";
    private static final String M = "05mm";

    private static FingerprintStatus status(final SQLiteDatabase db, final Account account,
            final String name, final String fingerprint) {
        try (var cursor = db.rawQuery(name == null ? DatabaseBackend.FINGERPRINT_STATUS_SQL
                        : DatabaseBackend.CONTACT_FINGERPRINT_STATUS_SQL,
                DatabaseBackend.fingerprintStatusArgs(account, name, fingerprint))) {
            return cursor.moveToFirst() ? FingerprintStatus.fromCursor(cursor) : null;
        }
    }

    private FingerprintStatus.Trust trust(
            final SQLiteDatabase db, final String name, final String fingerprint) {
        final var status = status(db, alice, name, fingerprint);
        return status == null ? null : status.getTrust();
    }

    @Test
    public void scopedReadIgnoresAnotherContactsRow() {
        try (var db = identities()) {
            insert(db, alice, MALLORY, false, M, FingerprintStatus.createActiveTrusted());
            assertNull(trust(db, BOB, M));
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveUndecided());
            assertEquals(FingerprintStatus.Trust.UNDECIDED, trust(db, BOB, M));
            assertEquals(FingerprintStatus.Trust.TRUSTED, trust(db, MALLORY, M));
        }
    }

    @Test
    public void scopedUpdateChangesOnlyThatContactsRow() {
        try (var db = identities()) {
            insert(db, alice, MALLORY, false, M, FingerprintStatus.createActiveUndecided());
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveUndecided());
            insert(db, other, MALLORY, false, M, FingerprintStatus.createActiveUndecided());
            assertEquals(1, db.update(SQLiteAxolotlStore.IDENTITIES_TABLENAME,
                    FingerprintStatus.createActiveVerified(false).toContentValues(),
                    DatabaseBackend.CONTACT_FINGERPRINT_WHERE,
                    DatabaseBackend.contactFingerprintArgs(alice, MALLORY, M)));
            assertEquals(FingerprintStatus.Trust.VERIFIED, trust(db, MALLORY, M));
            assertEquals(FingerprintStatus.Trust.UNDECIDED, trust(db, BOB, M));
            assertEquals(FingerprintStatus.Trust.UNDECIDED, status(db, other, MALLORY, M).getTrust());
        }
    }

    @Test
    public void unscopedReadReturnsTheLeastTrustedRow() {
        try (var db = identities()) {
            insert(db, alice, MALLORY, false, M, FingerprintStatus.createActiveTrusted());
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveUndecided());
            assertEquals(FingerprintStatus.Trust.UNDECIDED, trust(db, null, M));

            insert(db, alice, MALLORY, false, "05nn", FingerprintStatus.createActiveVerified(false));
            insert(db, alice, BOB, false, "05nn", FingerprintStatus.createActiveTrusted());
            assertEquals(FingerprintStatus.Trust.TRUSTED, trust(db, null, "05nn"));

            insert(db, alice, MALLORY, false, "05oo", FingerprintStatus.createActiveUndecided());
            insert(db, alice, BOB, false, "05oo", FingerprintStatus.createActive(false));
            assertEquals(FingerprintStatus.Trust.UNTRUSTED, trust(db, null, "05oo"));
            assertNull(trust(db, null, "05pp"));
        }
    }

    @Test
    public void unscopedReadPrefersAnInactiveRowOnATie() {
        try (var db = identities()) {
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveTrusted());
            insert(db, alice, MALLORY, false, M, FingerprintStatus.createActiveTrusted().toInactive());
            assertFalse(status(db, alice, null, M).isActive());
        }
    }

    @Test
    public void distrustLowersEveryRowButKeepsActiveFlagsAndCompromised() {
        try (var db = identities()) {
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveVerified(false));
            insert(db, alice, MALLORY, false, M, FingerprintStatus.createActiveTrusted().toInactive());
            insert(db, alice, "eve@example.com", false, M, FingerprintStatus.createActiveTrusted());
            db.execSQL("update identities set trust='COMPROMISED' where name='eve@example.com'");
            insert(db, other, BOB, false, M, FingerprintStatus.createActiveTrusted());
            db.update(SQLiteAxolotlStore.IDENTITIES_TABLENAME, DatabaseBackend.distrustValues(),
                    DatabaseBackend.DISTRUST_WHERE, DatabaseBackend.distrustArgs(alice, M));
            assertEquals(FingerprintStatus.Trust.UNTRUSTED, trust(db, BOB, M));
            assertTrue(status(db, alice, BOB, M).isActive());
            assertEquals(FingerprintStatus.Trust.UNTRUSTED, trust(db, MALLORY, M));
            assertFalse(status(db, alice, MALLORY, M).isActive());
            assertEquals(FingerprintStatus.Trust.COMPROMISED, trust(db, "eve@example.com", M));
            assertEquals(FingerprintStatus.Trust.TRUSTED, status(db, other, BOB, M).getTrust());
        }
    }

    @Test
    public void nullTrustReadsAsUntrustedAndIsDistrusted() {
        try (var db = identities()) {
            insert(db, alice, BOB, false, M, FingerprintStatus.createActiveTrusted());
            db.execSQL("update identities set trust=null");
            assertEquals(FingerprintStatus.Trust.UNTRUSTED, trust(db, null, M));
            db.update(SQLiteAxolotlStore.IDENTITIES_TABLENAME, DatabaseBackend.distrustValues(),
                    DatabaseBackend.DISTRUST_WHERE, DatabaseBackend.distrustArgs(alice, M));
            try (var c = db.rawQuery("select count(*) from identities where trust='UNTRUSTED'", null)) {
                c.moveToFirst();
                assertEquals(1, c.getInt(0));
            }
        }
    }
}
