package am.cyberhayq.chat.microblog

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Reader-side XEP-0277 records in the history database, all scoped to the reading account:
 * cached posts, local follow preference and read markers. Read markers and follows are separate
 * tables so evicting a cached post never erases them. Item IDs are opaque server strings: stored
 * as given, compared with the default binary collation.
 */
object BlogReaderSchema {
    const val POST = "tatrak_blog_post"
    const val FOLLOW = "tatrak_blog_follow"
    const val READ = "tatrak_blog_read"
    const val UNREAD = "tatrak_blog_unread"
    const val SEEN = "tatrak_blog_seen"
    const val DRAFT = "tatrak_blog_draft"

    /**
     * The item ID, which no post has, of an [UNREAD] row that says the author's last read was denied: the
     * author's other rows are kept for when access returns, and do not count meanwhile.
     */
    const val SUSPENDED = ""

    private const val ACCOUNT = "account_uuid TEXT NOT NULL REFERENCES accounts(uuid) ON DELETE CASCADE"

    /** For `DatabaseBackend.onCreate` and its upgrade step to 69, inside their transaction. */
    @JvmStatic
    fun create(db: SupportSQLiteDatabase) {
        db.execSQL(
            // atom_id is the entry's Atom ID, kept apart from the PubSub item_id; a post may have only a title
            "CREATE TABLE $POST ($ACCOUNT, publisher TEXT NOT NULL, item_id TEXT NOT NULL, atom_id TEXT," +
                " title TEXT, body TEXT, sort_at INTEGER NOT NULL, validated_at INTEGER NOT NULL," +
                " CHECK (title IS NOT NULL OR body IS NOT NULL), PRIMARY KEY(account_uuid, publisher, item_id))",
        )
        db.execSQL(
            "CREATE TABLE $FOLLOW ($ACCOUNT, publisher TEXT NOT NULL," +
                " followed INTEGER NOT NULL CHECK (followed IN (0, 1)), PRIMARY KEY(account_uuid, publisher))",
        )
        db.execSQL(
            "CREATE TABLE $READ ($ACCOUNT, publisher TEXT NOT NULL, item_id TEXT NOT NULL," +
                " read_at INTEGER NOT NULL, PRIMARY KEY(account_uuid, publisher, item_id))",
        )
    }

    /**
     * For `DatabaseBackend.onCreate` after [create] and its upgrade step to 70: when a post was last
     * validated, as `SystemClock.elapsedRealtime()` and the boot it belongs to (`Settings.Global.BOOT_COUNT`).
     * A row without both is never displayed; a negative boot marks a revalidation in progress.
     */
    @JvmStatic
    fun addValidationClock(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE $POST ADD COLUMN validated_elapsed INTEGER")
        db.execSQL("ALTER TABLE $POST ADD COLUMN validated_boot INTEGER")
    }

    /**
     * Schema 71: `baseline_at` on [FOLLOW] and the [UNREAD] table. For `DatabaseBackend.onCreate`
     * after [addValidationClock] and its upgrade step to 71.
     */
    @JvmStatic
    fun addReadState(db: SupportSQLiteDatabase) {
        // No baseline yet: the follow's next read marks its whole page read (an upgraded follow included).
        db.execSQL("ALTER TABLE $FOLLOW ADD COLUMN baseline_at INTEGER")
        db.execSQL("CREATE TABLE $UNREAD ($ACCOUNT, publisher TEXT NOT NULL, item_id TEXT NOT NULL, PRIMARY KEY(account_uuid, publisher, item_id))")
    }

    /**
     * Schema 72: `alerts` on [FOLLOW] (1 on, 0 off, null the global switch) and the [SEEN] table, whose
     * `alerted` marks the observation that raised a notification. For `DatabaseBackend.onCreate` after
     * [addReadState] and its upgrade step to 72.
     */
    @JvmStatic
    fun addAlerts(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE $FOLLOW ADD COLUMN alerts INTEGER")
        db.execSQL(
            "CREATE TABLE $SEEN ($ACCOUNT, publisher TEXT NOT NULL, item_id TEXT NOT NULL," +
                " alerted INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(account_uuid, publisher, item_id))",
        )
        // A page read looks each post up over all accounts.
        db.execSQL("CREATE INDEX ${SEEN}_item ON $SEEN (publisher, item_id)")
        // What is stored already never alerts.
        db.execSQL(
            "INSERT INTO $SEEN (account_uuid, publisher, item_id) SELECT account_uuid, publisher, item_id FROM $READ" +
                " UNION SELECT account_uuid, publisher, item_id FROM $UNREAD",
        )
    }

    /**
     * For `DatabaseBackend.onCreate` after [addAlerts] and its upgrade step to 73: whether a post was
     * edited, its [BlogPublisher.revision] (null for what an older version stored), and the account's own unsent posts and edits, one row per [BlogDrafts.Draft].
     */
    @JvmStatic
    fun addPublishing(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE $POST ADD COLUMN edited INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE $POST ADD COLUMN revision TEXT")
        db.execSQL(
            "CREATE TABLE $DRAFT ($ACCOUNT, slot TEXT NOT NULL, item_id TEXT NOT NULL, atom_id TEXT NOT NULL," +
                " title TEXT NOT NULL, body TEXT NOT NULL, base TEXT, op TEXT, op_state TEXT, op_entry TEXT," +
                " saved_at INTEGER NOT NULL, PRIMARY KEY(account_uuid, slot))",
        )
    }

    /**
     * For `DatabaseBackend.onCreate` after [addPublishing] and its upgrade step to 74: a draft's markup
     * (`plain` for every older row, which stays plain text until its author saves it) and its Post or
     * Article choice; a cached post's format and its Markdown (null for a plain or XHTML-only entry).
     */
    @JvmStatic
    fun addRich(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE $DRAFT ADD COLUMN markup TEXT NOT NULL DEFAULT 'plain'")
        db.execSQL("ALTER TABLE $DRAFT ADD COLUMN format TEXT NOT NULL DEFAULT 'auto'")
        db.execSQL("ALTER TABLE $POST ADD COLUMN format TEXT")
        db.execSQL("ALTER TABLE $POST ADD COLUMN rich TEXT")
    }
}
