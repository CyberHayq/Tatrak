package am.cyberhayq.chat.microblog

import am.cyberhayq.chat.microblog.BlogDrafts.Draft
import am.cyberhayq.chat.microblog.BlogPublisher.Exact
import am.cyberhayq.chat.microblog.BlogPublisher.Outcome
import am.cyberhayq.chat.microblog.BlogPublisher.Settings
import am.cyberhayq.chat.microblog.BlogPublisher.isBadRequest
import am.cyberhayq.chat.ui.microblog.PostReader
import am.cyberhayq.chat.ui.microblog.PostResult
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import eu.siacs.conversations.services.XmppConnectionService
import eu.siacs.conversations.xml.Element
import eu.siacs.conversations.xmpp.Jid
import eu.siacs.conversations.xmpp.manager.PepManager
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The drafts and the publications, edits and deletions of every own blog. An operation is stored as
 * `sending` before its request goes out and settled only by its answer or by reading the post back;
 * nothing is sent twice without a tap. Runs in its own scope, so a closed screen does not stop it.
 * Main thread.
 */
internal class BlogOperations(private val service: XmppConnectionService) {
    /** A draft's place: its account and [Draft.slot]. */
    data class Key(val account: String, val slot: String) {
        /** The edited or deleted post; null for a new one. */
        val item: String? get() = BlogDrafts.item(slot)
    }

    /** What a slot does now, beside its stored state. */
    sealed interface Phase {
        data object Working : Phase
        /** Goes on when the account comes online. */
        data object Waiting : Phase
        /** The server holds what it held before the unresolved operation: it may be sent again. */
        data object Resend : Phase
        data object Done : Phase
        data class Stopped(@param:StringRes val reason: Int) : Phase
        /**
         * The author has to confirm the deletion over [fresh], what the server holds now; [changed] is whether that differs from what
         * they saw. [session] is the account's connection it was read over: the answer counts only on that one.
         */
        data class Confirm(val fresh: PostResult.Content, val changed: Boolean, val session: Int) : Phase
        /** The author has to accept the limit first, null for an unknown one; [shown] is the audience of the tap that asked. */
        data class Limit(val limit: Int?, val raisable: Boolean, val shown: String?) : Phase
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = BlogDrafts(service)
    private val rows = mutableStateMapOf<Key, Draft>()
    private val phases = mutableStateMapOf<Key, Phase>()
    private val settings = mutableStateMapOf<String, Settings>()
    private val jobs = HashMap<Key, Job>()
    private val checking = HashSet<Key>()
    private val locks = HashMap<String, Mutex>()
    private val connected = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val loading = Mutex()
    private var loaded = false
    /** Stored drafts that could not be read: nothing may be stored over them. */
    private val unreadable = HashSet<Key>()
    /** Drafts newer in memory than in storage: a save is on its way or has failed. */
    private val unsaved = HashSet<Key>()
    /** Slots whose composer holds text that has not reached [rows] yet. */
    private val typing = HashSet<Key>()
    /** Each account's connections, counted from [reconnected]. Any thread. */
    private val sessions = ConcurrentHashMap<String, Int>()

    /** Snapshot reads, for the screens. */
    fun draft(key: Key): Draft? = rows[key]
    fun drafts(account: String?): List<Draft> = service.accounts.map { it.uuid }.filter { account == null || it == account }
        .flatMap { uuid -> rows.values.filter { it.account == uuid } }
    fun phase(key: Key): Phase? = phases[key]
    fun unsaved(key: Key): Boolean = key in unsaved
    /** The enabled account whose blog [publisher] is. */
    fun owner(publisher: Jid): Account? = service.accounts.firstOrNull { it.isEnabled && it.jid.asBareJid() == publisher.asBareJid() }
    fun settings(account: String): Settings? = settings[account]

    /** Reads the stored drafts once per process; what was being sent when the last one ended is unresolved. False when they cannot be read. */
    suspend fun load(): Boolean = loading.withLock {
        if (loaded) return true
        val stored = store.all() ?: return false
        loaded = true
        for ((key, row) in stored) if (row == null) unreadable += key else restore(key, row)
        true
    }

    /** As [load]; false also when the draft of [key] itself cannot be read. */
    suspend fun load(key: Key): Boolean {
        if (!load()) return false
        if (key !in unreadable) return true
        restore(key, store.load(key.account, key.slot) ?: return false)
        unreadable -= key
        return true
    }

    private suspend fun restore(key: Key, row: Draft) {
        if (row.opState == SENDING) mark(key, row.copy(opState = UNRESOLVED)) else rows[key] = row
    }

    /** A new post's identity, stored with its draft before anything is sent. */
    fun newDraft(account: Account, slot: String): Draft {
        val id = UUID.randomUUID().toString()
        return Draft(account.uuid, slot, id, "tag:${account.jid.domain},${LocalDate.now(ZoneOffset.UTC)}:$id", "", "", savedAt = 0)
    }

    /** Keeps the draft in memory even when it cannot be stored; false then. */
    suspend fun save(draft: Draft): Boolean = mark(Key(draft.account, draft.slot), draft)

    /** The author gave the draft up. */
    fun discard(key: Key) {
        typing -= key
        jobs.remove(key)?.cancel()
        phases -= key
        scope.launch { remove(key) }
    }

    /** A new composer for the slot starts without the outcome of the last one, and an answered question is gone. */
    fun opened(key: Key) {
        if (phases[key] is Phase.Done || phases[key] is Phase.Stopped || phases[key] is Phase.Confirm) phases -= key
    }

    /** The author changed the text: what waited for the old one stops. */
    fun changed(key: Key) {
        if (phases[key] == Phase.Waiting) jobs.remove(key)?.cancel()
        if (phases[key] != Phase.Working) phases -= key
    }

    /** At once when [account] comes online again, from any thread: an answer given over the last connection is void. */
    fun reconnected(account: String) {
        sessions.merge(account, 1, Int::plus)
    }

    /**
     * From every account state change, on its thread, before the blog hears of a reconnect: an account that is not online
     * starts a new count at once, so what was read over its last connection is not sent over the next one.
     */
    fun accountsChanged() {
        // A copy: the list can change on the main thread meanwhile, and a connection thread must not fail here.
        for (account in service.accounts?.toTypedArray() ?: return) if (account?.isOnlineAndConnected == false) reconnected(account.uuid)
    }

    private fun session(account: String) = sessions[account] ?: 0

    /** The composer of [key] holds text not handed to [save] yet, or no longer. */
    fun typed(key: Key, unsaved: Boolean) {
        if (unsaved) typing += key else typing -= key
    }

    fun typing(key: Key) = key in typing

    /** From [BlogFeedCache.online]: goes on with what waited and reads the unresolved operations back. */
    suspend fun online(account: String) {
        // The connection was gone meanwhile: what the server held then says nothing now.
        phases.filter { it.key.account == account && it.value is Phase.Confirm }.keys.forEach(phases::remove)
        connected.tryEmit(account)
        if (!load()) return
        checkAll(account)
    }

    /** Reads back every unresolved operation of [account], or of all. */
    fun checkAll(account: String?) = drafts(account).filter { it.opState == UNRESOLVED }.forEach { check(Key(it.account, it.slot)) }

    fun readSettings(account: String) {
        val owner = ready(account) ?: return
        scope.launch { settings[account] = BlogPublisher.settings(owner) }
    }

    /** Compares the server's copy with an unresolved operation, or with the version an unsent edit started from. */
    fun check(key: Key) {
        val row = rows[key]?.takeIf { it.opState == UNRESOLVED || it.op == null && it.base != null } ?: return
        val account = ready(key.account) ?: return
        if (!checking.add(key)) return
        scope.launch {
            val held = try {
                BlogPublisher.read(account, row.itemId)
            } finally {
                checking -= key
            }
            // Only the text may have changed meanwhile: a settled operation or a new one is not this reply's.
            val now = rows[key]
            if (now == null || now.op != row.op || now.opState != row.opState || now.opEntry != row.opEntry || now.base != row.base ||
                now.itemId != row.itemId || phases[key] == Phase.Working
            ) return@launch
            val result = settle(account, key, now, held)
            // A tap may have started the next step meanwhile, or one may still wait for the connection.
            if (phases[key] != Phase.Working && phases[key] != Phase.Waiting) show(key, result)
        }
    }

    /** Applies what the server holds to [row]; returns the slot's phase after it. */
    private suspend fun settle(account: Account, key: Key, row: Draft, held: Exact): Phase? = when (held) {
        is Exact.Entry -> when {
            // What was sent cannot be read back, so nothing tells whether this is it: the text stays locked.
            row.opState == UNRESOLVED && row.op != DELETE && BlogPublisher.parsed(row.opEntry) == null -> null
            row.op == DELETE -> if (BlogPublisher.unchanged(held.entry, row.opEntry)) Phase.Resend else settled(key, row.copy(opState = CONFLICT))
            row.op != null && BlogPublisher.same(held.entry, BlogPublisher.parsed(row.opEntry)) -> complete(account, key)
            !BlogPublisher.unchanged(held.entry, row.base) -> settled(key, row.copy(op = row.op ?: EDIT, opState = CONFLICT))
            row.op != null -> Phase.Resend
            else -> phases[key]
        }
        Exact.Absent -> when {
            // A conflict's record takes text: what was written into it after the answer is kept, to publish as new.
            row.op == DELETE && (row.opState != CONFLICT || row.title.isEmpty() && row.body.isEmpty()) -> complete(account, key, deleted = true)
            row.op == CREATE -> Phase.Resend
            else -> settled(key, row.copy(op = EDIT, opState = PAUSED))
        }
        Exact.Denied, Exact.Failed -> phases[key].takeUnless { it == Phase.Resend }
    }

    /** Stores [row], what became of an operation. Until that is stored the operation stays unresolved and its text locked, as after a restart. */
    private suspend fun settled(key: Key, row: Draft): Phase? {
        val before = rows[key] ?: return null
        val locked = before.opState == SENDING || before.opState == UNRESOLVED
        val stored = if (locked) store.save(row) else mark(key, row)
        if (stored) unsaved -= key
        // Not back into a slot that was discarded meanwhile.
        if (locked && key in rows) rows[key] = if (stored) row else before.copy(opState = UNRESOLVED)
        return if (stored) null else Phase.Stopped(R.string.tatrak_blog_draft_failed)
    }

    /** Publishes the slot's stored draft to [shown], the audience the author sees; null when none was shown yet. */
    fun publish(key: Key, shown: String?) = start(key) { publish(it, key, shown) }

    private suspend fun publish(account: Account, key: Key, shown: String?): Phase? {
        // What is read here holds only over this connection.
        val generation = session(account.uuid)
        val row = rows[key] ?: return null
        val base = row.base
        // The first request may still arrive: only the same entry may follow it, and only after another look at the server.
        val first = if (row.opState == UNRESOLVED) BlogPublisher.parsed(row.opEntry) ?: return Phase.Stopped(R.string.tatrak_blog_unresolved) else null
        if (base != null || row.opState == UNRESOLVED) {
            val held = BlogPublisher.read(account, row.itemId)
            if (held == Exact.Denied || held == Exact.Failed) return stopped(account, R.string.tatrak_blog_config_failed)
            // Something else than the version this replaces, or the unresolved operation itself, applied after all.
            val changed = if (held is Exact.Entry) !BlogPublisher.unchanged(held.entry, base) else base != null
            if (changed) return settle(account, key, row, held)
        }
        // Each step may have taken the account offline: then all of it is checked again once it is back.
        ready(account.uuid) ?: return Phase.Waiting
        if (!account.xmppConnection.getManager(PepManager::class.java).hasPublishOptions()) return Phase.Stopped(R.string.tatrak_blog_no_options)
        // An old plain draft goes out as 3a wrote it, so it reads as written (code review 3b-1, 2).
        val plain = row.markup == BlogDrafts.PLAIN
        val entry = first ?: if (base != null) BlogPublisher.edited(base, row.title, row.body, row.format, plain) else BlogPublisher.entry(account, row.atomId, row.title, row.body, row.format, plain)
        val xml = BlogPublisher.xml(entry)
        val sending = row.copy(op = if (base != null) EDIT else CREATE, opState = SENDING, opEntry = xml)
        // Its XHTML can be several times the text: an entry that cannot be read back is not sent, and nothing is written for it (rich-plan Decision 10).
        // The row is measured in the longest state it can take: a lost answer or a restart makes it unresolved.
        if (first == null && !BlogPublisher.fits(base, xml) || !BlogPublisher.fits(sending.copy(opState = UNRESOLVED))) {
            return Phase.Stopped(R.string.tatrak_blog_too_large)
        }
        BlogMarkdown.reading(BlogMarkdown.large(xml)) {
            val read = BlogPublisher.parsed(xml)
            when {
                // The writer drops some characters: the server would get another text than the author's.
                read?.let(BlogPublisher::revision) != BlogPublisher.revision(entry) -> R.string.tatrak_blog_unsendable
                // What Tatrak's own readers would drop is not sent either (review of the 3b-1 fixes, round 3, 3).
                first == null && read?.let(PostReader::bounded) == null -> R.string.tatrak_blog_too_large
                else -> null
            }
        }?.let { return Phase.Stopped(it) }
        var blog = BlogPublisher.settings(account)
        ready(account.uuid) ?: return Phase.Waiting
        val accepted = accepted(account.uuid)
        if (blog == Settings.Missing && base == null && shown in AUDIENCES) {
            val outcome = BlogPublisher.create(account, checkNotNull(shown), anyLimit = accepted == UNKNOWN)
            ready(account.uuid) ?: return Phase.Waiting
            // With an accepted unknown limit the request without a number was refused too: asking again would change nothing.
            if (outcome.isBadRequest()) return if (accepted == UNKNOWN) Phase.Stopped(R.string.tatrak_blog_refused) else Phase.Limit(null, raisable = false, shown)
            // Refused otherwise: another client may have created it meanwhile.
            blog = if (outcome == Outcome.Unknown) Settings.Failed else BlogPublisher.settings(account)
            ready(account.uuid) ?: return Phase.Waiting
            if (blog == Settings.Missing) blog = Settings.Failed
        }
        settings[account.uuid] = blog
        when {
            blog is Settings.Blog && blog.access !in AUDIENCES -> return Phase.Stopped(R.string.tatrak_blog_audience_later)
            blog is Settings.Missing || blog is Settings.Blog && blog.access != shown -> return Phase.Stopped(R.string.tatrak_blog_config_changed)
            blog !is Settings.Blog -> return Phase.Stopped(R.string.tatrak_blog_config_failed)
        }
        blog as Settings.Blog
        if (asks(blog.limit, accepted)) return Phase.Limit(blog.limit, blog.raisable, shown)
        if (!mark(key, sending)) {
            rows[key] = row
            return Phase.Stopped(R.string.tatrak_blog_draft_failed)
        }
        if (ready(account.uuid) == null || session(account.uuid) != generation) return settled(key, row) ?: Phase.Waiting
        return when (val outcome = BlogPublisher.publish(account, row.itemId, entry, blog.access)) {
            Outcome.Done -> complete(account, key)
            is Outcome.Refused -> {
                settled(key, if (first != null) row else row.copy(op = null, opState = null, opEntry = null))?.let { return it }
                if (outcome.tooBig()) return Phase.Stopped(R.string.tatrak_blog_too_large)
                if (!outcome.preconditionNotMet()) return Phase.Stopped(R.string.tatrak_blog_refused)
                settings[account.uuid] = BlogPublisher.settings(account)
                Phase.Stopped(R.string.tatrak_blog_config_changed)
            }
            Outcome.Unknown -> {
                mark(key, sending.copy(opState = UNRESOLVED))
                null
            }
        }
    }

    /** The author accepts the limit the dialog showed, for the audience of the tap before it. */
    fun accept(key: Key) {
        val limit = phases[key] as? Phase.Limit ?: return
        PreferenceManager.getDefaultSharedPreferences(service).edit { putString(ACCEPTED + key.account, limit.limit?.toString() ?: UNKNOWN) }
        publish(key, limit.shown)
    }

    /** Asks the server to keep more posts, then checks everything again before it publishes. */
    fun raise(key: Key) {
        val limit = phases[key] as? Phase.Limit ?: return
        var raised = false
        start(key) { account ->
            if (!raised) {
                val blog = BlogPublisher.settings(account)
                ready(account.uuid) ?: return@start Phase.Waiting
                // Another client may have raised it while the dialog was open: never lower it.
                if (blog is Settings.Blog && blog.raisable && blog.limit != null && blog.limit < BlogPublisher.WANTED &&
                    BlogPublisher.raise(account) == Outcome.Unknown
                ) return@start stopped(account, R.string.tatrak_blog_config_failed)
            }
            raised = true
            // A server that kept its limit is not asked a second time.
            publish(account, key, limit.shown).let { if (it is Phase.Limit) it.copy(raisable = false) else it }
        }
    }

    /**
     * The post is gone from the server: its text becomes a new post with an identity of its own, and leaves the old
     * post's slot, which a deletion of that post clears. Returns the draft's key; null when this was not stored.
     */
    suspend fun asNew(key: Key): Key? = withContext(NonCancellable) {
        val row = rows[key] ?: return@withContext null
        val account = service.accounts.firstOrNull { it.uuid == key.account } ?: return@withContext null
        val draft = newDraft(account, if (key.item == null) key.slot else BlogDrafts.replacement())
            .copy(title = row.title, body = row.body, markup = row.markup, format = row.format, savedAt = System.currentTimeMillis())
        if (!store.replace(key.slot, draft)) {
            phases[key] = Phase.Stopped(R.string.tatrak_blog_draft_failed)
            return@withContext null
        }
        rows -= key
        phases -= key
        Key(key.account, draft.slot).also { rows[it] = draft }
    }

    /** Continues the draft from the version the server holds now. */
    fun editNewer(key: Key) = start(key) { account ->
        val row = rows[key] ?: return@start null
        when (val held = BlogPublisher.read(account, row.itemId)) {
            is Exact.Entry -> {
                val base = BlogPublisher.base(held.entry) { return@start Phase.Stopped(it) }
                val own = row.title.isNotEmpty() || row.body.isNotEmpty()
                val newer = (if (own) row else BlogPublisher.held(row, held.entry)).copy(base = base, op = null, opState = null, opEntry = null)
                if (mark(key, newer)) null else Phase.Stopped(R.string.tatrak_blog_draft_failed)
            }
            // A deletion is done then.
            Exact.Absent -> settle(account, key, row, held)
            Exact.Denied, Exact.Failed -> stopped(account, R.string.tatrak_blog_connection)
        }
    }

    /**
     * Deletes the post the author saw as [shown], with the unsent edit [draft] they were told of. Anything else is asked
     * about first. [asked] is the question [shown] answers, null without one.
     */
    fun delete(key: Key, shown: PostResult.Content, draft: Draft?, asked: Phase.Confirm?) {
        // No screen of its own shows a deletion's state.
        if (ready(key.account) == null) toast(R.string.tatrak_blog_waiting)
        // Good for one try over the connection the question was read on, also after waiting for the account's turn.
        var sure = asked != null && ready(key.account) != null
        start(key) { account ->
            delete(account, key, shown, draft, asked?.session?.takeIf { sure }, answered = asked != null).also {
                sure = false
                if (it is Phase.Stopped) toast(it.reason)
            }
        }
    }

    private fun toast(@StringRes text: Int) = Toast.makeText(service, text, Toast.LENGTH_LONG).show()

    /** [asked] is the connection the answered question was read on; [answered], that a question was answered, which then counts only there. */
    private suspend fun delete(account: Account, key: Key, shown: PostResult.Content, draft: Draft?, asked: Int?, answered: Boolean): Phase? {
        if (rows[key]?.opState == UNRESOLVED) return Phase.Stopped(R.string.tatrak_blog_unresolved)
        val generation = session(account.uuid)
        val held = when (val exact = BlogPublisher.read(account, checkNotNull(key.item))) {
            is Exact.Entry -> exact.entry
            Exact.Absent -> {
                val newer = rows[key]?.takeIf { it != draft }
                return if (newer != null) settle(account, key, newer, exact) else complete(account, key, deleted = true)
            }
            Exact.Denied, Exact.Failed -> return stopped(account, R.string.tatrak_blog_connection)
        }
        val revision = BlogPublisher.revision(held)
        val large = !PostReader.within(held, BlogMarkdown.SMALL)
        if (revision != shown.revision) {
            service.blogFeedCache.reread(account, account.jid.asBareJid())
        } else if (rows[key] == draft && key !in typing && (asked == generation || !answered && BlogMarkdown.reading(large) { BlogPublisher.faithful(held) })) {
            // The revision of an entry the parser cut says nothing of what it dropped, so only a fresh answer counts there.
            return retract(account, key, held, generation)
        }
        val fresh = BlogMarkdown.reading(large) { PostReader.content(held) } ?: PostResult.Content(null, null)
        return Phase.Confirm(fresh.copy(revision = revision), changed = shown.revision != null && revision != shown.revision, generation)
    }

    /** Sends an unresolved operation again after a tap; [shown] is the audience of a post. */
    fun sendAgain(key: Key, shown: String?) {
        val row = rows[key] ?: return
        if (row.op != DELETE) return publish(key, shown)
        start(key) { account ->
            val generation = session(account.uuid)
            val held = BlogPublisher.read(account, row.itemId)
            if (held is Exact.Entry && BlogPublisher.unchanged(held.entry, row.opEntry)) return@start retract(account, key, held.entry, generation)
            settle(account, key, row, held).takeUnless { it == Phase.Working }
        }
    }

    /** Retracts [held], read over the connection [generation]: over another one it is read again first. */
    private suspend fun retract(account: Account, key: Key, held: Element, generation: Int): Phase? {
        ready(account.uuid) ?: return Phase.Waiting
        val before = rows[key]
        // Without the Atom ID, which only a new post uses: the server's can be larger than a row.
        val deleting = (before ?: Draft(key.account, key.slot, checkNotNull(key.item), "", "", "", savedAt = System.currentTimeMillis()))
            .copy(op = DELETE, opState = SENDING)
        // Without a copy that reads back as it is, or room for it, a lost answer leaves a conflict that is asked about again.
        // Measured in the longest state it can take: a lost answer or a restart makes it unresolved.
        val kept = BlogMarkdown.reading(!PostReader.within(held, BlogMarkdown.SMALL)) { BlogPublisher.xml(held).takeIf { BlogPublisher.faithful(held) } }
        val sending = deleting.copy(opEntry = kept).takeIf { BlogPublisher.fits(it.copy(opState = UNRESOLVED)) } ?: deleting.copy(opEntry = null)
        if (!BlogPublisher.fits(sending.copy(opState = UNRESOLVED))) return Phase.Stopped(R.string.tatrak_blog_too_large)
        if (!mark(key, sending)) {
            if (before == null) rows -= key else rows[key] = before
            return Phase.Stopped(R.string.tatrak_blog_draft_failed)
        }
        if (ready(account.uuid) == null || session(account.uuid) != generation) {
            if (before == null) remove(key) else settled(key, before)?.let { return it }
            return Phase.Waiting
        }
        val outcome = BlogPublisher.retract(account, sending.itemId)
        return when {
            outcome == Outcome.Done || outcome is Outcome.Refused && PostReader.failure(outcome.error) == PostResult.Failure.Unavailable ->
                complete(account, key, deleted = true)
            outcome is Outcome.Refused -> {
                if (before?.base == null) remove(key) else settled(key, before.copy(op = null, opState = null, opEntry = null))?.let { return it }
                Phase.Stopped(R.string.tatrak_blog_refused)
            }
            else -> {
                mark(key, sending.copy(opState = UNRESOLVED))
                null
            }
        }
    }

    /** One operation per slot, and one at a time per account. [Phase.Waiting] runs [step] again from its start once the account is online. */
    private fun start(key: Key, step: suspend (Account) -> Phase?) {
        if (phases[key] == Phase.Working || phases[key] == Phase.Waiting) return
        phases[key] = Phase.Working
        jobs[key] = scope.launch {
            var result: Phase?
            if (!load(key)) {
                phases[key] = Phase.Stopped(R.string.tatrak_blog_draft_failed)
                return@launch
            }
            do {
                var account = ready(key.account)
                while (account == null) {
                    phases[key] = Phase.Waiting
                    connected.first { it == key.account }
                    account = ready(key.account)
                }
                phases[key] = Phase.Working
                result = locks.getOrPut(key.account) { Mutex() }.withLock { step(account) }
            } while (result == Phase.Waiting)
            show(key, result)
        }
    }

    private fun show(key: Key, phase: Phase?) {
        // Told by [complete] already; the slot may belong to the next draft since.
        if (phase == Phase.Done) return
        if (phase == null) phases -= key else phases[key] = phase
    }

    private suspend fun complete(account: Account, key: Key, deleted: Boolean = false): Phase {
        phases[key] = Phase.Done
        // A row that cannot be removed is settled by reading the post back after the next start.
        remove(key)
        val address = account.jid.asBareJid()
        if (deleted) service.blogFeedCache.deny(account.uuid, address.toString(), checkNotNull(key.item))
        else service.blogFeedCache.reread(account, address)
        return Phase.Done
    }

    private suspend fun remove(key: Key) {
        rows -= key
        unsaved -= key
        store.delete(key.account, key.slot)
    }

    private suspend fun mark(key: Key, row: Draft): Boolean {
        rows[key] = row
        unsaved += key
        // Not when a newer text took its place meanwhile.
        return store.save(row).also { if (it && rows[key] == row) unsaved -= key }
    }

    private fun stopped(account: Account, @StringRes reason: Int): Phase =
        if (ready(account.uuid) == null) Phase.Waiting else Phase.Stopped(reason)

    private fun ready(account: String): Account? =
        service.accounts.firstOrNull { it.uuid == account && it.isConnectionEnabled && it.isOnlineAndConnected }

    private fun accepted(account: String): String? = PreferenceManager.getDefaultSharedPreferences(service).getString(ACCEPTED + account, null)

    companion object {
        const val CREATE = "create"
        const val EDIT = "edit"
        const val DELETE = "delete"
        const val SENDING = "sending"
        const val UNRESOLVED = "unresolved"
        const val PAUSED = "paused"
        const val CONFLICT = "conflict"
        val AUDIENCES = listOf(BlogPublisher.CONTACTS, BlogPublisher.EVERYONE)
        private const val ACCEPTED = "tatrak_blog_limit_ok_"
        private const val UNKNOWN = "unknown"

        /** Whether the author has to accept [limit] (null when unknown) after having accepted [accepted]. */
        fun asks(limit: Int?, accepted: String?): Boolean = when {
            limit == null -> accepted != UNKNOWN
            limit >= BlogPublisher.WANTED -> false
            else -> limit < (accepted?.toIntOrNull() ?: Int.MAX_VALUE)
        }
    }
}
