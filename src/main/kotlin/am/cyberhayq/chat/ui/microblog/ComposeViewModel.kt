package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogDrafts.Draft
import am.cyberhayq.chat.microblog.BlogFeedCache
import am.cyberhayq.chat.microblog.BlogOperations
import am.cyberhayq.chat.microblog.BlogOperations.Phase
import am.cyberhayq.chat.microblog.BlogPublisher
import am.cyberhayq.chat.microblog.BlogPublisher.Exact
import am.cyberhayq.chat.microblog.BlogPublisher.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.siacs.conversations.R
import eu.siacs.conversations.entities.Account
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The composer's text and its draft; the publication itself is [BlogOperations]'. */
internal class ComposeViewModel : ViewModel() {
    var title by mutableStateOf("")
        private set
    var body by mutableStateOf("")
        private set
    /** Who may read a blog that does not exist yet. */
    var audience by mutableStateOf(BlogPublisher.CONTACTS)
        private set
    /** Why there is no text to edit. */
    var problem by mutableStateOf<Int?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    private var operations by mutableStateOf<BlogOperations?>(null)
    private lateinit var account: Account
    private var key by mutableStateOf(BlogOperations.Key("", ""))
    private lateinit var initial: Draft
    private var loading: Job? = null
    private var saving: Job? = null
    private var settingsAsked = false
    // From a tap until its operation has the text: what is sent is what was on screen.
    private var frozen by mutableStateOf(false)
    /** Nothing is left to keep: the composer may go away. */
    var closed by mutableStateOf(false)
        private set
    /** Whether to ask before the draft is discarded. */
    var discarding by mutableStateOf(false)

    /** The draft's place once it is bound; a replacement of a deleted post moves to a new one. */
    val slot: String? get() = if (operations == null) null else key.slot
    val isNew: Boolean get() = operations == null || key.item == null
    val row: Draft? get() = operations?.draft(key)
    val phase: Phase? get() = operations?.phase(key)
    val settings: Settings? get() = operations?.settings(key.account)
    /** The audience on screen; null while it is not known. */
    val shownAudience: String? get() = when (val blog = settings) {
        is Settings.Blog -> blog.access
        Settings.Missing -> audience
        Settings.Failed, null -> null
    }
    /** While an operation is on its way or unresolved the text belongs to it; once it is done, to nothing. */
    val editable: Boolean get() = loaded && !frozen && phase != Phase.Working && phase != Phase.Done && !row.locked()
    /** A deletion's record has no version to edit until Edit newer gives it one, so nothing typed there is lost without a warning. */
    val writable: Boolean get() = editable && (row?.op != BlogOperations.DELETE || row?.base != null)
    val bytesLeft: Int get() = bytesLeft(title, body)

    private fun bytesLeft(title: String, body: String) = BlogFeedCache.POST_BYTES - title.toByteArray().size - body.toByteArray().size

    fun bind(operations: BlogOperations, account: Account, slot: String) {
        this.account = account
        if (this.operations == null) {
            key = BlogOperations.Key(account.uuid, slot)
            this.operations = operations
            operations.opened(key)
        }
        if (!account.isOnlineAndConnected) settingsAsked = false else if (!settingsAsked) {
            settingsAsked = true
            operations.readSettings(account.uuid)
        }
        if (problem == null || problem == R.string.tatrak_blog_waiting) load()
    }

    fun load() {
        if (loaded || loading?.isActive == true) return
        val operations = operations ?: return
        loading = viewModelScope.launch {
            problem = open(operations)
            loaded = problem == null
            if (!loaded) return@launch
            operations.check(key)
            // Its last save failed.
            if (operations.unsaved(key)) save()
            // The newer version's text, taken into a draft that had none of its own.
            snapshotFlow { operations.draft(key)?.base }.distinctUntilChanged().drop(1).collect {
                if (title.isEmpty() && body.isEmpty()) operations.draft(key)?.let(::show)
            }
        }
    }

    /** Loads the draft, or the post to edit; the reason when it cannot. */
    private suspend fun open(operations: BlogOperations): Int? {
        if (!operations.load(key)) return R.string.tatrak_blog_draft_failed
        val draft = operations.draft(key) ?: operations.newDraft(account, key.slot).let { new ->
            val item = key.item ?: return@let new
            if (!account.isConnectionEnabled || !account.isOnlineAndConnected) return R.string.tatrak_blog_waiting
            when (val held = BlogPublisher.read(account, item)) {
                is Exact.Entry -> {
                    if (!BlogPublisher.editable(held.entry)) return R.string.tatrak_blog_formatting
                    val base = BlogPublisher.xml(held.entry)
                    if (!BlogPublisher.fits(base)) return R.string.tatrak_blog_too_large
                    new.copy(
                        itemId = item, atomId = BlogPublisher.text(held.entry, "id"), title = BlogPublisher.text(held.entry, "title"),
                        body = BlogPublisher.text(held.entry, "content"), base = base,
                    )
                }
                Exact.Absent -> return R.string.tatrak_blog_unavailable
                Exact.Denied -> return R.string.tatrak_blog_denied
                Exact.Failed -> return if (account.isOnlineAndConnected) R.string.tatrak_blog_connection else R.string.tatrak_blog_waiting
            }
        }
        initial = draft
        show(draft)
        return null
    }

    private fun show(draft: Draft) {
        title = draft.title
        body = draft.body
    }

    /** Over the limit only a shorter text is taken, so nothing typed is lost to a draft that cannot be stored or read. */
    fun write(title: String = this.title, body: String = this.body) {
        val left = bytesLeft(title, body)
        if (!writable || left < 0 && left <= bytesLeft) return
        this.title = title
        this.body = body
        // At once: a deletion confirmed before the save below must not take this text with it.
        operations?.typed(key, true)
        operations?.changed(key)
        saving?.cancel()
        saving = viewModelScope.launch {
            delay(SAVE_AFTER_MS)
            // Not cancelled with this wait: a save that has begun ends.
            viewModelScope.launch { save() }
        }
    }

    fun choose(audience: String) {
        if (!editable) return
        this.audience = audience
        operations?.changed(key)
    }

    fun saveNow() {
        saving?.cancel()
        viewModelScope.launch { save() }
    }

    /** False when the text is not in storage. An unchanged text is stored only [always] or when its last save has not ended well. */
    private suspend fun save(always: Boolean = false): Boolean {
        val operations = operations ?: return false
        if (!loaded || closed) return !saveFailed
        // The operation removed the row: only text typed before it ended is still the author's, or the slot would be made again.
        if (phase == Phase.Done && !operations.typing(key)) return true
        val last = row ?: initial
        // Either way the text is in [row] or the same as it from here on.
        operations.typed(key, false)
        if (row.locked() || !always && title == last.title && body == last.body && !operations.unsaved(key)) return true
        saveFailed = !operations.save(last.copy(title = title, body = body, savedAt = System.currentTimeMillis()))
        return !saveFailed
    }

    /** Runs [action] on the stored text: nothing is sent that a restart would lose. */
    private fun saved(always: Boolean = false, action: suspend BlogOperations.() -> Unit) {
        val operations = operations ?: return
        if (!editable) return
        frozen = true
        saving?.cancel()
        viewModelScope.launch {
            try {
                if (save(always)) operations.action()
            } finally {
                frozen = false
            }
        }
    }

    // [shown] is the audience drawn with the tapped button: the settings may have changed since.
    // An unchanged text has no row yet, and the operation needs one.
    fun publish(shown: String?) = saved(always = row == null) { publish(key, shown) }

    fun publishAsNew(shown: String?) = saved {
        val new = asNew(key) ?: return@saved
        key = new
        publish(new, shown)
    }
    fun editNewer() = saved { editNewer(key) }
    fun check() { operations?.check(key) }
    fun sendAgain(shown: String?) { operations?.sendAgain(key, shown) }
    fun accept() { operations?.accept(key) }
    fun raise() { operations?.raise(key) }
    /** The author closed the question about the limit. */
    fun decline() { operations?.changed(key) }

    fun discard() {
        closed = true
        saving?.cancel()
        operations?.discard(key)
    }

    /** Back and Cancel: a text that cannot be stored stays on screen, and the next time the author is asked to give it up. */
    fun leave() {
        if (!loaded || phase == Phase.Done) closed = true
        if (closed) return
        if (empty()) return discard()
        val failed = saveFailed
        saving?.cancel()
        // Nothing may be typed that this save would miss.
        frozen = true
        viewModelScope.launch {
            if (save()) closed = true else {
                frozen = false
                discarding = failed
            }
        }
    }

    /** The composer goes away for good: an empty draft is not kept. */
    fun close() {
        if (!loaded || closed || phase == Phase.Done) return
        if (empty()) discard() else saveNow()
        closed = true
    }

    private fun empty() = editable && title.isEmpty() && body.isEmpty() && row?.op == null

    private fun Draft?.locked() = this?.opState == BlogOperations.SENDING || this?.opState == BlogOperations.UNRESOLVED

    private companion object {
        const val SAVE_AFTER_MS = 1_000L
    }
}
